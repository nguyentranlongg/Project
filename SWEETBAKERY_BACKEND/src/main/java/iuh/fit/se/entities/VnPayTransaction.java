package iuh.fit.se.entities;

import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Entity
@Table(name = "vnpay_transaction")
@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@FieldDefaults(level = AccessLevel.PRIVATE)
public class VnPayTransaction {
    @Id
    private String id; // txnRef

    @Column(name = "user_id")
    private String userId;

    @Column(columnDefinition = "TEXT")
    private String payload; // JSON of items and other data

    private Double amount;

    private String status; // PENDING, PAID, FAILED

    private LocalDateTime createdAt;

    // Địa chỉ deep link quay về app mobile sau khi thanh toán (null = web)
    @Column(name = "client_return_url", length = 500)
    private String clientReturnUrl;

    /** true = đã giữ chỗ tồn kho khi tạo giao dịch (bản ghi cũ trước khi có giữ chỗ là null). */
    @Column(name = "stock_reserved")
    private Boolean stockReserved;

    /** JSON {pastryId: đơn giá} chốt lúc tạo giao dịch, để đơn tạo sau thanh toán đúng số tiền khách đã trả. */
    @Column(name = "price_snapshot", columnDefinition = "TEXT")
    private String priceSnapshot;
}
