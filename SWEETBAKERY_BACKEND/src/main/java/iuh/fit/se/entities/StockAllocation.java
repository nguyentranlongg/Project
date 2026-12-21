package iuh.fit.se.entities;

import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

/**
 * Phân bổ xuất kho: một lần xuất (đơn hàng hoặc giao dịch VNPay đang giữ chỗ) đã lấy bao nhiêu cái từ lô nào.
 * Dùng để hủy đơn / hết hạn giữ chỗ thì trả hàng về ĐÚNG lô đã xuất.
 */
@NoArgsConstructor
@Getter
@Setter
@FieldDefaults(level = AccessLevel.PRIVATE)
@Entity
@Table(name = "stock_allocations", indexes = @Index(name = "idx_stock_alloc_ref", columnList = "ref_id"))
public class StockAllocation {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    String id;

    /** Mã đơn hàng (= mã giao dịch VNPay với đơn thanh toán online). */
    @Column(name = "ref_id", nullable = false)
    String refId;

    @ManyToOne(optional = false)
    @JoinColumn(name = "pastry_id", nullable = false)
    Pastry pastry;

    /** null = phần tồn kho cũ chưa quản lý theo lô. */
    @ManyToOne
    @JoinColumn(name = "batch_id")
    PastryBatch batch;

    @Column(nullable = false)
    int quantity;

    @Column(name = "created_at")
    LocalDateTime createdAt;

    @Column(nullable = false)
    boolean released;
}
