package iuh.fit.se.entities;

import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@FieldDefaults(level = AccessLevel.PRIVATE)
@Entity
public class OrderDetail {
    @Id
    private String id;

    private int soLuong;

    @ManyToOne
    @JoinColumn(name = "don_hang_id")
    private Order order;

    @ManyToOne
    @JoinColumn(name = "banh_ngot_id")
    private Pastry pastry;

    /** Đơn giá tại thời điểm đặt (đã tính giảm giá nếu có). Đơn cũ chưa có thì dùng giá hiện tại của bánh. */
    @Column(name = "unit_price")
    private Double unitPrice;

    public double effectiveUnitPrice() {
        if (unitPrice != null) return unitPrice;
        return pastry != null && pastry.getPrice() != null ? pastry.getPrice() : 0.0;
    }
}
