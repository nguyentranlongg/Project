package iuh.fit.se.entities;

import iuh.fit.se.entities.enums.PastryStatus;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;
import java.util.List;

@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@FieldDefaults(level = AccessLevel.PRIVATE)
@Entity
@Table(name = "pastries")
public class Pastry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    String id;

    @Column(name = "name")
    String name;

    @Column(name = "price")
    Double price;

    @Column(name = "description")
    String description;

    @Column(name = "image_url")
    String imageUrl;

    @Column(name = "stock_quantity")
    private int stockQuantity = 0;

    @Column(name = "min_threshold", nullable = false)
    private int minThreshold = 5;

    /** Số ngày bánh tươi giữ được sau khi ra lò. Dùng để tính hạn của từng mẻ. */
    @Column(name = "shelf_life_days")
    private Integer shelfLifeDays = 2;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private PastryStatus status = PastryStatus.DRAFT;

    @ManyToOne
    @JoinColumn(name = "category_id")
    private PastryCategory category;

    @OneToMany(mappedBy = "pastry")
    private List<OrderDetail> orderDetails;

    /** Giảm giá cho lô cận hạn (%). Chỉ có hiệu lực trước discountUntil. */
    @Column(name = "discount_percent")
    private Integer discountPercent;

    /** Hết hiệu lực giảm giá = hạn sử dụng của lô được giảm. */
    @Column(name = "discount_until")
    private LocalDateTime discountUntil;

    /** Lô đang được giảm giá; bán hết / hủy / hết hạn lô này thì tự tắt giảm giá. */
    @Column(name = "discount_batch_id")
    private String discountBatchId;

    public boolean isDiscountActive() {
        return discountPercent != null && discountPercent > 0
                && discountUntil != null && discountUntil.isAfter(LocalDateTime.now());
    }

    /** Giá bán thực tế: giá gốc, hoặc giá đã giảm (làm tròn 500đ) nếu đang giảm giá lô cận hạn. */
    public Double getSalePrice() {
        if (price == null || !isDiscountActive()) {
            return price;
        }
        return Math.round(price * (100 - discountPercent) / 100.0 / 500.0) * 500.0;
    }

    public void clearDiscount() {
        discountPercent = null;
        discountUntil = null;
        discountBatchId = null;
    }
}
