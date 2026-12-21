package iuh.fit.se.dtos.response;

import iuh.fit.se.entities.enums.PastryStatus;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PastryCreationResponse {
    String id;
    String name;
    Double price;
    Double salePrice;           // giá bán thực tế (giảm giá lô cận hạn nếu có)
    Integer discountPercent;
    LocalDateTime discountUntil;
    String description;
    String imageUrl;

    Integer stockQuantity;      // tồn kho hiện tại
    Integer minThreshold;
    Integer shelfLifeDays;
    LocalDateTime nearestExpiryDate;
    PastryStatus status;        // DRAFT / ACTIVE / OUT_OF_STOCK / DISCONTINUED

    String categoryId;
    String categoryName;
}
