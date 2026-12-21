package iuh.fit.se.services.impl;

import iuh.fit.se.entities.Pastry;
import iuh.fit.se.entities.PastryBatch;
import iuh.fit.se.entities.StockAdjustment;
import iuh.fit.se.entities.StockAllocation;
import iuh.fit.se.entities.enums.PastryStatus;
import iuh.fit.se.repositories.PastryBatchRepository;
import iuh.fit.se.repositories.PastryRepository;
import iuh.fit.se.repositories.StockAdjustmentRepository;
import iuh.fit.se.repositories.StockAllocationRepository;
import iuh.fit.se.repositories.WarehouseNotificationRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Kiểm thử nghiệp vụ xuất kho FEFO, tự loại lô quá hạn, ghi phân bổ lô và trả hàng về đúng lô.
 * Repository được giả lập bằng danh sách trong bộ nhớ.
 */
class WarehouseFefoTest {

    final List<PastryBatch> batches = new ArrayList<>();
    final List<StockAllocation> allocations = new ArrayList<>();
    final List<StockAdjustment> adjustments = new ArrayList<>();

    WarehouseInventoryServiceImpl service;
    Pastry pastry;
    PastryBatch lotA, lotB, expired;

    @BeforeEach
    void setUp() {
        PastryRepository pastryRepo = mock(PastryRepository.class);
        PastryBatchRepository batchRepo = mock(PastryBatchRepository.class);
        WarehouseNotificationRepository notiRepo = mock(WarehouseNotificationRepository.class);
        StockAdjustmentRepository adjRepo = mock(StockAdjustmentRepository.class);
        StockAllocationRepository allocRepo = mock(StockAllocationRepository.class);
        EntityManager em = mock(EntityManager.class); // contains() = false -> lock() không làm gì trong unit test

        when(batchRepo.findByPastry_IdAndQuantityRemainingGreaterThanOrderByExpiryDateAsc(anyString(), anyInt()))
                .thenAnswer(inv -> batches.stream()
                        .filter(b -> b.getQuantityRemaining() > 0)
                        .sorted(Comparator.comparing(PastryBatch::getExpiryDate))
                        .toList());
        when(batchRepo.findById(anyString())).thenAnswer(inv ->
                batches.stream().filter(b -> b.getId().equals(inv.getArgument(0))).findFirst());
        when(allocRepo.save(any())).thenAnswer(inv -> {
            StockAllocation a = inv.getArgument(0);
            if (!allocations.contains(a)) allocations.add(a);
            return a;
        });
        when(allocRepo.existsByRefId(anyString())).thenAnswer(inv -> allocations.stream()
                .anyMatch(a -> a.getRefId().equals(inv.getArgument(0))));
        when(allocRepo.findByRefIdAndReleasedFalse(anyString())).thenAnswer(inv -> allocations.stream()
                .filter(a -> a.getRefId().equals(inv.getArgument(0)) && !a.isReleased()).toList());
        when(adjRepo.save(any())).thenAnswer(inv -> {
            adjustments.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
        when(notiRepo.existsByPastryIdAndTypeAndAcknowledgedIsFalse(anyString(), any())).thenReturn(true);

        service = new WarehouseInventoryServiceImpl(pastryRepo, batchRepo, notiRepo, adjRepo, allocRepo, em);

        LocalDateTime now = LocalDateTime.now();
        pastry = new Pastry();
        pastry.setId("su-kem");
        pastry.setName("Bánh su kem");
        pastry.setPrice(35000.0);
        pastry.setMinThreshold(2);
        pastry.setStatus(PastryStatus.ACTIVE);
        expired = batch("C-quaHan", 3, now.minusHours(1));
        lotA = batch("A", 5, now.plusDays(1));
        lotB = batch("B", 30, now.plusDays(2));
        pastry.setStockQuantity(38);
    }

    PastryBatch batch(String id, int qty, LocalDateTime expiry) {
        PastryBatch b = new PastryBatch();
        b.setId(id);
        b.setPastry(pastry);
        b.setQuantityRemaining(qty);
        b.setProducedAt(expiry.minusDays(2));
        b.setExpiryDate(expiry);
        batches.add(b);
        return b;
    }

    @Test
    @DisplayName("FEFO: lấy hết lô hết hạn sớm (A) rồi mới lấy lô sau (B); lô quá hạn bị loại và ghi hủy")
    void consumeFefo() {
        service.consume(pastry, 8, "DON-1");

        assertEquals(0, expired.getQuantityRemaining(), "lô quá hạn phải bị loại");
        assertEquals(0, lotA.getQuantityRemaining(), "lô A (hết hạn sớm hơn) được lấy trước");
        assertEquals(27, lotB.getQuantityRemaining(), "lô B chỉ bị lấy phần còn thiếu");
        assertEquals(27, pastry.getStockQuantity(), "38 - 3 (hủy) - 8 (bán)");

        assertEquals(1, adjustments.size());
        assertTrue(adjustments.get(0).getReason().startsWith("[HỦY]"));

        Map<String, Integer> byBatch = new LinkedHashMap<>();
        allocations.forEach(a -> byBatch.put(a.getBatch().getId(), a.getQuantity()));
        assertEquals(Map.of("A", 5, "B", 3), byBatch, "ghi lại đã lấy 5 cái lô A và 3 cái lô B");
    }

    @Test
    @DisplayName("Không đủ hàng -> báo lỗi, không trừ lô nào")
    void notEnoughStock() {
        RuntimeException ex = assertThrows(RuntimeException.class, () -> service.consume(pastry, 40, "DON-2"));
        assertTrue(ex.getMessage().contains("không đủ"));
        assertEquals(5, lotA.getQuantityRemaining());
        assertEquals(30, lotB.getQuantityRemaining());
        assertTrue(allocations.isEmpty());
    }

    @Test
    @DisplayName("Bán hết -> chuyển trạng thái Hết hàng")
    void soldOut() {
        service.consume(pastry, 35, null);
        assertEquals(0, pastry.getStockQuantity());
        assertEquals(PastryStatus.OUT_OF_STOCK, pastry.getStatus());
    }

    @Test
    @DisplayName("Hủy đơn -> trả hàng về ĐÚNG lô đã xuất")
    void releaseToSameBatches() {
        service.consume(pastry, 8, "DON-3");
        int restored = service.release("DON-3", "khách hủy đơn");

        assertEquals(8, restored);
        assertEquals(5, lotA.getQuantityRemaining());
        assertEquals(30, lotB.getQuantityRemaining());
        assertEquals(35, pastry.getStockQuantity());
        assertTrue(allocations.stream().allMatch(StockAllocation::isReleased));
        assertEquals(0, service.release("DON-3", "gọi lại"), "trả rồi thì không trả lần nữa");
    }

    @Test
    @DisplayName("Trả hàng khi lô đã quá hạn -> ghi hủy, không nhập lại để bán")
    void releaseExpiredBatchIsWrittenOff() {
        service.consume(pastry, 8, "DON-4");
        lotA.setExpiryDate(LocalDateTime.now().minusMinutes(1)); // lô A hết hạn trong lúc chờ
        adjustments.clear();

        service.release("DON-4", "khách hủy đơn");

        assertEquals(0, lotA.getQuantityRemaining(), "lô A quá hạn: không nhập lại");
        assertEquals(30, lotB.getQuantityRemaining(), "lô B còn hạn: nhập lại 3 cái");
        assertEquals(30, pastry.getStockQuantity());
        assertEquals(1, adjustments.size());
        StockAdjustment writeOff = adjustments.get(0);
        assertTrue(writeOff.getReason().startsWith("[HỦY]"));
        assertEquals(5, writeOff.getOldQuantity() - writeOff.getNewQuantity());
    }

    @Test
    @DisplayName("Đơn cũ chưa có phân bổ lô -> release trả về -1 để dùng cách cũ")
    void releaseWithoutAllocations() {
        assertEquals(-1, service.release("DON-CU", "khách hủy đơn"));
    }

    @Test
    @DisplayName("Kiểm tra trước tất cả dòng: thiếu một dòng thì không xuất dòng nào")
    void tryConsumeAllIsAllOrNothing() {
        Pastry other = new Pastry();
        other.setId("tiramisu");
        other.setName("Tiramisu");
        other.setStockQuantity(1);
        other.setStatus(PastryStatus.ACTIVE);

        Map<Pastry, Integer> order = new LinkedHashMap<>();
        order.put(pastry, 8);
        order.put(other, 5); // không đủ

        assertFalse(service.tryConsumeAll(order, "VNP-1"));
        assertEquals(5, lotA.getQuantityRemaining());
        assertEquals(30, lotB.getQuantityRemaining());
        assertTrue(allocations.isEmpty());
    }

    @Test
    @DisplayName("Lô đang giảm giá bán hết -> tự tắt giảm giá")
    void discountEndsWhenBatchSoldOut() {
        pastry.setDiscountPercent(30);
        pastry.setDiscountUntil(lotA.getExpiryDate());
        pastry.setDiscountBatchId("A");
        assertEquals(24500.0, pastry.getSalePrice());

        service.consume(pastry, 5, null); // bán hết lô A (FEFO)

        assertNull(pastry.getDiscountPercent());
        assertEquals(35000.0, pastry.getSalePrice());
    }

    @Test
    @DisplayName("Giá giảm làm tròn 500đ và hết hiệu lực sau hạn")
    void salePrice() {
        pastry.setDiscountPercent(20);
        pastry.setDiscountUntil(LocalDateTime.now().plusHours(3));
        assertEquals(28000.0, pastry.getSalePrice());
        pastry.setDiscountPercent(50);
        assertEquals(17500.0, pastry.getSalePrice());
        pastry.setDiscountUntil(LocalDateTime.now().minusMinutes(1));
        assertEquals(35000.0, pastry.getSalePrice());
    }

    @Test
    @DisplayName("Lô không quản lý theo lô (tồn cũ) vẫn được ghi phân bổ")
    void legacyStockWithoutBatch() {
        pastry.setStockQuantity(45); // 35 trong lô còn hạn + 3 quá hạn + 7 tồn cũ không có lô
        service.consume(pastry, 40, "DON-5");
        StockAllocation legacy = allocations.stream().filter(a -> a.getBatch() == null).findFirst().orElseThrow();
        assertEquals(5, legacy.getQuantity(), "45 - 3 hủy = 42; 35 lấy từ lô, 5 lấy từ tồn cũ");
        assertEquals(2, pastry.getStockQuantity());
    }
}
