package iuh.fit.se.services.impl;

import iuh.fit.se.dtos.response.PastryCreationResponse;
import iuh.fit.se.dtos.response.WarehouseNotificationResponse;
import iuh.fit.se.entities.Pastry;
import iuh.fit.se.entities.PastryBatch;
import iuh.fit.se.entities.StockAdjustment;
import iuh.fit.se.entities.StockAllocation;
import iuh.fit.se.entities.WarehouseNotification;
import iuh.fit.se.entities.enums.HttpCode;
import iuh.fit.se.entities.enums.PastryStatus;
import iuh.fit.se.entities.enums.WarehouseAlertType;
import iuh.fit.se.exceptions.AppException;
import iuh.fit.se.repositories.PastryBatchRepository;
import iuh.fit.se.repositories.PastryRepository;
import iuh.fit.se.repositories.StockAdjustmentRepository;
import iuh.fit.se.repositories.StockAllocationRepository;
import iuh.fit.se.repositories.WarehouseNotificationRepository;
import iuh.fit.se.services.WarehouseInventoryService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class WarehouseInventoryServiceImpl implements WarehouseInventoryService {
    PastryRepository pastryRepository;
    PastryBatchRepository pastryBatchRepository;
    WarehouseNotificationRepository warehouseNotificationRepository;
    StockAdjustmentRepository stockAdjustmentRepository;
    StockAllocationRepository stockAllocationRepository;
    EntityManager entityManager;

    /** Lý do bắt đầu bằng tiền tố này được báo cáo kho xếp vào cột "Hủy" (hao hụt). */
    public static final String DISPOSAL_PREFIX = "[HỦY]";

    // ======================== KHÓA ĐỒNG THỜI ========================

    /**
     * Khóa bi quan mức dòng: SELECT ... FOR UPDATE trên bánh rồi đọc lại tồn mới nhất.
     * Hai giao dịch cùng mua một bánh sẽ phải xếp hàng: giao dịch sau chỉ đọc tồn kho
     * SAU KHI giao dịch trước commit, nên không thể bán vượt số đang có.
     */
    @Override
    public void lock(Pastry pastry) {
        if (pastry == null || pastry.getId() == null || !entityManager.contains(pastry)) {
            return;
        }
        entityManager.flush(); // ghi các thay đổi đang chờ trước khi đọc lại, tránh mất số vừa trừ
        entityManager.refresh(pastry, LockModeType.PESSIMISTIC_WRITE);
    }

    // ======================== XUẤT KHO (FEFO) ========================

    @Override
    @Transactional
    public void consume(Pastry pastry, int quantity) {
        consume(pastry, quantity, null);
    }

    @Override
    @Transactional
    public void consume(Pastry pastry, int quantity, String refId) {
        lock(pastry);
        expirePastry(pastry);
        if (pastry.getStockQuantity() < quantity) {
            throw new RuntimeException("Sản phẩm " + pastry.getName()
                    + " không đủ số lượng tồn kho (Còn: " + pastry.getStockQuantity() + ")");
        }
        deductBatches(pastry, quantity, refId);
        int newStock = pastry.getStockQuantity() - quantity;
        pastry.setStockQuantity(newStock);
        if (newStock <= 0) {
            pastry.setStatus(PastryStatus.OUT_OF_STOCK);
        }
        clearDiscountIfBatchGone(pastry);
        pastryRepository.save(pastry);
        alertIfLow(pastry);
    }

    @Override
    @Transactional
    public boolean tryConsumeAll(Map<Pastry, Integer> items, String refId) {
        for (Map.Entry<Pastry, Integer> e : items.entrySet()) {
            Pastry pastry = e.getKey();
            lock(pastry);
            expirePastry(pastry);
            if (pastry.getStockQuantity() < e.getValue()) {
                return false;
            }
        }
        for (Map.Entry<Pastry, Integer> e : items.entrySet()) {
            consume(e.getKey(), e.getValue(), refId);
        }
        return true;
    }

    // ======================== TRẢ HÀNG VỀ ĐÚNG LÔ ========================

    @Override
    @Transactional
    public int release(String refId, String reason) {
        if (refId == null) {
            return -1;
        }
        List<StockAllocation> allocations = stockAllocationRepository.findByRefIdAndReleasedFalse(refId);
        if (allocations.isEmpty()) {
            // Đã trả rồi -> 0 (không trả lần nữa); chưa từng ghi phân bổ (đơn cũ) -> -1
            return stockAllocationRepository.existsByRefId(refId) ? 0 : -1;
        }
        LocalDateTime now = LocalDateTime.now();
        Set<String> locked = new HashSet<>();
        int total = 0;
        for (StockAllocation allocation : allocations) {
            Pastry pastry = allocation.getPastry();
            if (locked.add(pastry.getId())) {
                lock(pastry);
            }
            int qty = allocation.getQuantity();
            PastryBatch batch = allocation.getBatch();
            if (batch != null && entityManager.contains(batch)) {
                entityManager.refresh(batch); // đọc lại sau khi đã giữ khóa bánh
            }
            if (batch != null && batch.getExpiryDate() != null && !batch.getExpiryDate().isAfter(now)) {
                // Lô đã quá hạn: hàng trả về không được bán lại -> ghi hủy để báo cáo không lệch
                int stock = pastry.getStockQuantity();
                recordWriteOff(pastry, stock + qty, stock,
                        "Hàng trả về (" + reason + ") nhưng lô đã hết hạn " + batch.getExpiryDate());
            } else {
                if (batch != null) {
                    batch.setQuantityRemaining(batch.getQuantityRemaining() + qty);
                    pastryBatchRepository.save(batch);
                }
                pastry.setStockQuantity(pastry.getStockQuantity() + qty);
                if (pastry.getStockQuantity() > 0 && pastry.getStatus() == PastryStatus.OUT_OF_STOCK) {
                    pastry.setStatus(PastryStatus.ACTIVE);
                }
                pastryRepository.save(pastry);
            }
            allocation.setReleased(true);
            stockAllocationRepository.save(allocation);
            total += qty;
        }
        return total;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasActiveAllocation(String refId) {
        return refId != null && stockAllocationRepository.existsByRefIdAndReleasedFalse(refId);
    }

    // ======================== NHẬP / ĐIỀU CHỈNH ========================

    @Override
    @Transactional
    public void registerProduction(Pastry pastry, int quantity, LocalDateTime producedAt) {
        PastryBatch batch = new PastryBatch();
        batch.setPastry(pastry);
        batch.setQuantityRemaining(quantity);
        batch.setProducedAt(producedAt);
        int days = pastry.getShelfLifeDays() == null || pastry.getShelfLifeDays() <= 0 ? 2 : pastry.getShelfLifeDays();
        batch.setExpiryDate(producedAt.plusDays(days));
        pastryBatchRepository.save(batch);
    }

    @Override
    @Transactional
    public void syncAdjustment(Pastry pastry, int oldQuantity, int newQuantity) {
        if (newQuantity < oldQuantity) {
            deductBatches(pastry, oldQuantity - newQuantity, null);
        }
        if (newQuantity <= 0) {
            zeroBatches(pastry);
        }
        clearDiscountIfBatchGone(pastry);
        alertIfLow(pastry);
    }

    // ======================== TỰ LOẠI LÔ HẾT HẠN ========================

    @Override
    @Scheduled(fixedDelay = 900000)
    @Transactional
    public void expireDueBatches() {
        List<PastryBatch> expired = pastryBatchRepository
                .findByQuantityRemainingGreaterThanAndExpiryDateBefore(0, LocalDateTime.now());
        Map<String, Pastry> touched = new HashMap<>();
        for (PastryBatch batch : expired) {
            Pastry pastry = batch.getPastry();
            if (pastry == null) {
                continue;
            }
            if (!touched.containsKey(pastry.getId())) {
                lock(pastry);
            }
            entityManager.refresh(batch);
            int removed = batch.getQuantityRemaining();
            if (removed <= 0) {
                continue; // vừa được bán/hủy bởi giao dịch khác
            }
            batch.setQuantityRemaining(0);
            pastryBatchRepository.save(batch);
            int oldStock = pastry.getStockQuantity();
            int newStock = Math.max(0, oldStock - removed);
            pastry.setStockQuantity(newStock);
            recordWriteOff(pastry, oldStock, newStock, "Hủy tự động: lô hết hạn " + batch.getExpiryDate());
            if (newStock <= 0 && pastry.getStatus() != PastryStatus.DISCONTINUED) {
                pastry.setStatus(PastryStatus.OUT_OF_STOCK);
            }
            clearDiscountIfBatchGone(pastry);
            pastryRepository.save(pastry);
            touched.put(pastry.getId(), pastry);
        }
        for (Pastry pastry : touched.values()) {
            if (!warehouseNotificationRepository.existsByPastryIdAndTypeAndAcknowledgedIsFalse(
                    pastry.getId(), WarehouseAlertType.EXPIRY)) {
                saveAlert(WarehouseAlertType.EXPIRY, pastry,
                        "Sản phẩm " + pastry.getName() + " đã hết hạn và được đưa khỏi tủ bán.");
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public void attachNearestExpiry(List<PastryCreationResponse> pastries) {
        Map<String, LocalDateTime> nearest = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        for (PastryBatch batch : pastryBatchRepository.findByQuantityRemainingGreaterThan(0)) {
            if (batch.getPastry() == null || batch.getExpiryDate() == null) {
                continue;
            }
            String pastryId = batch.getPastry().getId();
            LocalDateTime current = nearest.get(pastryId);
            if (current == null || batch.getExpiryDate().isBefore(current)) {
                nearest.put(pastryId, batch.getExpiryDate());
            }
            if (batch.getExpiryDate().isBefore(now) && (current == null || batch.getExpiryDate().isBefore(current))) {
                nearest.put(pastryId, batch.getExpiryDate());
            }
        }
        for (PastryCreationResponse pastry : pastries) {
            pastry.setNearestExpiryDate(nearest.get(pastry.getId()));
        }
    }

    // ======================== CẢNH BÁO ========================

    @Override
    @Transactional
    public WarehouseNotificationResponse requestProduction(String pastryId) {
        Pastry pastry = pastryRepository.findById(pastryId).orElseThrow(() -> new AppException(HttpCode.NOT_FOUND));
        if (warehouseNotificationRepository.existsByPastryIdAndTypeAndAcknowledgedIsFalse(
                pastry.getId(), WarehouseAlertType.PRODUCTION_REQUEST)) {
            throw new AppException(HttpCode.BAD_REQUEST);
        }
        String message = "Yêu cầu bếp nướng: " + pastry.getName()
                + " (Tồn: " + pastry.getStockQuantity() + ", Ngưỡng: " + pastry.getMinThreshold() + ").";
        return toResponse(saveAlert(WarehouseAlertType.PRODUCTION_REQUEST, pastry, message));
    }

    @Override
    @Transactional
    public List<WarehouseNotificationResponse> listNotifications() {
        syncCurrentLowStockAlerts();
        return warehouseNotificationRepository.findTop50ByOrderByCreatedAtDesc().stream()
                .map(this::toResponse)
                .toList();
    }

    @Override
    @Transactional
    public WarehouseNotificationResponse acknowledge(String notificationId) {
        WarehouseNotification notification = warehouseNotificationRepository.findById(notificationId)
                .orElseThrow(() -> new AppException(HttpCode.NOT_FOUND));
        notification.setAcknowledged(true);
        return toResponse(warehouseNotificationRepository.save(notification));
    }

    // ======================== HÀM PHỤ ========================

    private void expirePastry(Pastry pastry) {
        List<PastryBatch> batches = pastryBatchRepository
                .findByPastry_IdAndQuantityRemainingGreaterThanOrderByExpiryDateAsc(pastry.getId(), 0);
        LocalDateTime now = LocalDateTime.now();
        int removed = 0;
        for (PastryBatch batch : batches) {
            if (batch.getExpiryDate() != null && batch.getExpiryDate().isBefore(now)) {
                removed += batch.getQuantityRemaining();
                batch.setQuantityRemaining(0);
                pastryBatchRepository.save(batch);
            }
        }
        if (removed > 0) {
            int oldStock = pastry.getStockQuantity();
            pastry.setStockQuantity(Math.max(0, oldStock - removed));
            recordWriteOff(pastry, oldStock, pastry.getStockQuantity(), "Hủy tự động: lô hết hạn khi bán");
            if (pastry.getStockQuantity() <= 0 && pastry.getStatus() != PastryStatus.DISCONTINUED) {
                pastry.setStatus(PastryStatus.OUT_OF_STOCK);
            }
            pastryRepository.save(pastry);
        }
    }

    /** Ghi nhận phần hàng bị hủy (hết hạn) để báo cáo xuất – nhập – tồn và hao hụt có số liệu. */
    private void recordWriteOff(Pastry pastry, int oldStock, int newStock, String reason) {
        if (oldStock == newStock) {
            return;
        }
        StockAdjustment adjustment = new StockAdjustment();
        adjustment.setProduct(pastry);
        adjustment.setOldQuantity(oldStock);
        adjustment.setNewQuantity(newStock);
        adjustment.setReason(DISPOSAL_PREFIX + " " + reason);
        adjustment.setAdjustedAt(LocalDateTime.now());
        stockAdjustmentRepository.save(adjustment);
    }

    /**
     * Trừ lần lượt từ lô hết hạn sớm nhất (FEFO), bỏ qua lô đã quá hạn.
     * Có refId thì ghi phân bổ (lô nào, bao nhiêu) để sau này trả về đúng lô.
     */
    void deductBatches(Pastry pastry, int quantity, String refId) {
        int left = quantity;
        LocalDateTime now = LocalDateTime.now();
        List<PastryBatch> batches = pastryBatchRepository
                .findByPastry_IdAndQuantityRemainingGreaterThanOrderByExpiryDateAsc(pastry.getId(), 0);
        for (PastryBatch batch : batches) {
            if (left <= 0) {
                break;
            }
            if (batch.getExpiryDate() != null && batch.getExpiryDate().isBefore(now)) {
                continue;
            }
            int take = Math.min(left, batch.getQuantityRemaining());
            batch.setQuantityRemaining(batch.getQuantityRemaining() - take);
            pastryBatchRepository.save(batch);
            recordAllocation(refId, pastry, batch, take);
            left -= take;
        }
        if (left > 0) {
            // Phần tồn cũ nhập trước khi có quản lý lô
            recordAllocation(refId, pastry, null, left);
        }
    }

    private void recordAllocation(String refId, Pastry pastry, PastryBatch batch, int quantity) {
        if (refId == null || quantity <= 0) {
            return;
        }
        StockAllocation allocation = new StockAllocation();
        allocation.setRefId(refId);
        allocation.setPastry(pastry);
        allocation.setBatch(batch);
        allocation.setQuantity(quantity);
        allocation.setCreatedAt(LocalDateTime.now());
        allocation.setReleased(false);
        stockAllocationRepository.save(allocation);
    }

    /** Lô đang giảm giá đã bán hết / bị hủy / hết hạn thì tắt giảm giá, các lô sau bán giá gốc. */
    private void clearDiscountIfBatchGone(Pastry pastry) {
        if (pastry.getDiscountBatchId() == null) {
            return;
        }
        boolean gone = pastryBatchRepository.findById(pastry.getDiscountBatchId())
                .map(b -> b.getQuantityRemaining() <= 0
                        || (b.getExpiryDate() != null && !b.getExpiryDate().isAfter(LocalDateTime.now())))
                .orElse(true);
        if (gone) {
            pastry.clearDiscount();
        }
    }

    private void zeroBatches(Pastry pastry) {
        List<PastryBatch> batches = pastryBatchRepository
                .findByPastry_IdAndQuantityRemainingGreaterThanOrderByExpiryDateAsc(pastry.getId(), 0);
        for (PastryBatch batch : batches) {
            batch.setQuantityRemaining(0);
            pastryBatchRepository.save(batch);
        }
    }

    private void syncCurrentLowStockAlerts() {
        for (Pastry pastry : pastryRepository.findLowStock()) {
            alertIfLow(pastry);
        }
    }

    private void alertIfLow(Pastry pastry) {
        if (pastry.getStockQuantity() > pastry.getMinThreshold()) {
            return;
        }
        if (warehouseNotificationRepository.existsByPastryIdAndTypeAndAcknowledgedIsFalse(
                pastry.getId(), WarehouseAlertType.LOW_STOCK)) {
            return;
        }
        String message = "Cảnh báo: Sản phẩm " + pastry.getName()
                + " sắp hết hàng (Tồn: " + pastry.getStockQuantity()
                + ", Ngưỡng: " + pastry.getMinThreshold() + ").";
        saveAlert(WarehouseAlertType.LOW_STOCK, pastry, message);
    }

    private WarehouseNotification saveAlert(WarehouseAlertType type, Pastry pastry, String message) {
        WarehouseNotification notification = new WarehouseNotification();
        notification.setType(type);
        notification.setMessage(message);
        notification.setPastryId(pastry.getId());
        notification.setPastryName(pastry.getName());
        notification.setAcknowledged(false);
        notification.setCreatedAt(LocalDateTime.now());
        return warehouseNotificationRepository.save(notification);
    }

    private WarehouseNotificationResponse toResponse(WarehouseNotification notification) {
        return WarehouseNotificationResponse.builder()
                .id(notification.getId())
                .type(notification.getType())
                .message(notification.getMessage())
                .pastryId(notification.getPastryId())
                .pastryName(notification.getPastryName())
                .acknowledged(notification.isAcknowledged())
                .createdAt(notification.getCreatedAt())
                .build();
    }
}
