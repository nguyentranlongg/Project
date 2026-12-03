package iuh.fit.se.controllers.admin;

import iuh.fit.se.dtos.request.OrderRequest;
import iuh.fit.se.dtos.request.OrderUpdateStatusRequest;
import iuh.fit.se.dtos.response.ApiResponse;
import iuh.fit.se.dtos.response.OrderResponse;
import iuh.fit.se.entities.enums.HttpCode;
import iuh.fit.se.services.admin.OrderAdminService;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import iuh.fit.se.services.InvoiceService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("admin/api/v1/orders")
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequiredArgsConstructor
public class OrderAdminController {
    OrderAdminService orderAdminService;
    InvoiceService invoiceService;

    // Nhân viên tải hoá đơn PDF của mọi đơn đã thanh toán
    @GetMapping("/{id}/invoice")
    ResponseEntity<byte[]> downloadInvoice(@PathVariable String id) {
        return iuh.fit.se.controllers.OrderController.pdf(invoiceService.generateInvoiceForStaff(id), id);
    }

    @GetMapping
    ApiResponse<List<OrderResponse>> getAllOrders() {
        return ApiResponse.<List<OrderResponse>>builder()
                .code(HttpCode.OK.getCODE())
                .message(HttpCode.OK.getMESSAGE())
                .data(orderAdminService.getAllOrders())
                .build();
    }

    @GetMapping("/{id}")
    ApiResponse<OrderResponse> getOrderById(@PathVariable String id) {
        return ApiResponse.<OrderResponse>builder()
                .code(HttpCode.OK.getCODE())
                .message(HttpCode.OK.getMESSAGE())
                .data(orderAdminService.getOrderById(id))
                .build();
    }

    @PostMapping("/create-counter-order")
    ApiResponse<OrderResponse> createCounterOrder(@RequestBody OrderRequest request) {
        return ApiResponse.<OrderResponse>builder()
                .code(HttpCode.OK.getCODE())
                .message(HttpCode.OK.getMESSAGE())
                .data(orderAdminService.createCounterOrder(request))
                .build();
    }

    @PutMapping("/{id}/status")
    ApiResponse<OrderResponse> updateOrderStatus(
            @PathVariable String id,
            @Valid @RequestBody OrderUpdateStatusRequest request) {
        return ApiResponse.<OrderResponse>builder()
                .code(HttpCode.OK.getCODE())
                .message(HttpCode.OK.getMESSAGE())
                .data(orderAdminService.updateOrderStatus(id, request))
                .build();
    }
}

