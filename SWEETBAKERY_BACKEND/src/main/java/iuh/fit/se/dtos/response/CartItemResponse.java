package iuh.fit.se.dtos.response;

import lombok.*;
import lombok.experimental.FieldDefaults;

@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class CartItemResponse {
    String pastryId;
    String name;
    Double price;          // giá bán thực tế (đã giảm nếu có)
    Double originalPrice;  // giá gốc
    Integer qty;
    String imageUrl;
    String size;
}
