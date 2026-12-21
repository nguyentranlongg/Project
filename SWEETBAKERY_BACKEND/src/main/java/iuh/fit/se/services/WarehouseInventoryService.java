package iuh.fit.se.services;

import iuh.fit.se.dtos.response.PastryCreationResponse;
import iuh.fit.se.dtos.response.WarehouseNotificationResponse;
import iuh.fit.se.entities.Pastry;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface WarehouseInventoryService {
    /** Xuất kho theo FEFO, không ghi phân bổ lô. */
    void consume(Pastry pastry, int quantity);

    /** Xuất kho theo FEFO và ghi lại đã lấy từ lô nào cho chứng từ refId (mã đơn / mã giao dịch). */
    void consume(Pastry pastry, int quantity, String refId);

    /**
     * Kiểm tra đủ hàng cho TẤT CẢ dòng rồi mới xuất (khóa các bánh liên quan trước khi kiểm tra).
     * Thiếu bất kỳ dòng nào thì không xuất gì và trả về false.
     */
    boolean tryConsumeAll(Map<Pastry, Integer> items, String refId);

    /**
     * Trả hàng của chứng từ refId về đúng các lô đã xuất. Lô đã hết hạn thì ghi hủy (hao hụt) thay vì nhập lại.
     * @return số cái đã xử lý; 0 nếu đã trả trước đó; -1 nếu chứng từ chưa từng có phân bổ lô (đơn cũ).
     */
    int release(String refId, String reason);

    /** Chứng từ refId còn đang giữ hàng (đã xuất/giữ chỗ và chưa trả về)? */
    boolean hasActiveAllocation(String refId);

    /** Khóa dòng tồn kho của bánh (SELECT ... FOR UPDATE) và đọc lại số mới nhất. */
    void lock(Pastry pastry);

    void registerProduction(Pastry pastry, int quantity, LocalDateTime producedAt);

    void syncAdjustment(Pastry pastry, int oldQuantity, int newQuantity);

    void expireDueBatches();

    void attachNearestExpiry(List<PastryCreationResponse> pastries);

    WarehouseNotificationResponse requestProduction(String pastryId);

    List<WarehouseNotificationResponse> listNotifications();

    WarehouseNotificationResponse acknowledge(String notificationId);
}
