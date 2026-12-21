package iuh.fit.se.services.impl;

import iuh.fit.se.entities.Pastry;
import iuh.fit.se.entities.enums.PastryStatus;
import iuh.fit.se.repositories.PastryBatchRepository;
import iuh.fit.se.repositories.PastryRepository;
import iuh.fit.se.services.WarehouseInventoryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kiểm thử tích hợp trên CSDL thật (MariaDB local): nhiều khách cùng lúc mua chiếc bánh cuối cùng.
 * Nhờ khóa dòng (SELECT ... FOR UPDATE) chỉ đúng 1 người mua được, tồn kho không bị âm / bán vượt.
 * Dữ liệu thử được tạo riêng và xóa sạch sau khi chạy.
 */
@SpringBootTest
class ConcurrentStockDeductionTest {

    @Autowired WarehouseInventoryService warehouseInventoryService;
    @Autowired PastryRepository pastryRepository;
    @Autowired PastryBatchRepository pastryBatchRepository;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired JdbcTemplate jdbc;

    String pastryId;

    @Test
    @DisplayName("5 khách cùng mua 1 chiếc bánh cuối cùng -> chỉ 1 người mua được")
    void onlyOneBuyerGetsTheLastPastry() throws Exception {
        final int stock = 1;
        final int buyers = 5;
        pastryId = transactionTemplate.execute(status -> {
            Pastry p = new Pastry();
            p.setName("TEST-KHOA-DONG-THOI");
            p.setPrice(10000.0);
            p.setStockQuantity(stock);
            p.setMinThreshold(0);
            p.setShelfLifeDays(2);
            p.setStatus(PastryStatus.ACTIVE);
            p = pastryRepository.save(p);
            warehouseInventoryService.registerProduction(p, stock, LocalDateTime.now());
            return p.getId();
        });

        ExecutorService pool = Executors.newFixedThreadPool(buyers);
        CountDownLatch startTogether = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < buyers; i++) {
            results.add(pool.submit(() -> {
                startTogether.await();
                try {
                    transactionTemplate.executeWithoutResult(status -> {
                        Pastry p = pastryRepository.findById(pastryId).orElseThrow();
                        warehouseInventoryService.consume(p, 1);
                    });
                    return true;
                } catch (RuntimeException ex) {
                    return false;
                }
            }));
        }
        startTogether.countDown();
        int success = 0;
        for (Future<Boolean> f : results) {
            if (f.get(30, TimeUnit.SECONDS)) success++;
        }
        pool.shutdown();

        assertEquals(1, success, "chỉ đúng 1 khách mua được chiếc bánh cuối");
        Pastry after = pastryRepository.findById(pastryId).orElseThrow();
        assertEquals(0, after.getStockQuantity(), "tồn kho về 0, không bị âm");
        assertEquals(PastryStatus.OUT_OF_STOCK, after.getStatus());
        int batchLeft = jdbc.queryForObject(
                "select coalesce(sum(quantity_remaining),0) from pastry_batches where pastry_id = ?", Integer.class, pastryId);
        assertEquals(0, batchLeft, "lô cũng về 0, khớp với tồn kho");
    }

    @AfterEach
    void cleanUp() {
        if (pastryId == null) return;
        jdbc.update("delete from stock_allocations where pastry_id = ?", pastryId);
        jdbc.update("delete from warehouse_notifications where pastry_id = ?", pastryId);
        jdbc.update("delete from stock_adjustments where pastry_id = ?", pastryId);
        jdbc.update("delete from pastry_batches where pastry_id = ?", pastryId);
        jdbc.update("delete from pastries where id = ?", pastryId);
    }
}
