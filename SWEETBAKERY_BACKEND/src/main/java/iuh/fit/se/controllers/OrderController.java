package iuh.fit.se.controllers;

import iuh.fit.se.dtos.request.CancelOrderRequest;
import iuh.fit.se.dtos.request.OrderRequest;
import iuh.fit.se.dtos.response.OrderResponse;
import iuh.fit.se.dtos.response.QrPaymentResponse;
import iuh.fit.se.services.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.AccessLevel;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import iuh.fit.se.services.InvoiceService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import java.util.List;

@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class OrderController {
    OrderService orderService;
    InvoiceService invoiceService;

    // Khách tải hoá đơn PDF của đơn đã thanh toán (chỉ đơn của chính mình)
    @GetMapping("/{id}/invoice")
    public ResponseEntity<byte[]> downloadInvoice(@PathVariable String id) {
        return pdf(invoiceService.generateInvoiceForCurrentCustomer(id), id);
    }

    public static ResponseEntity<byte[]> pdf(byte[] bytes, String orderId) {
        String filename = "hoa-don-" + orderId + ".pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(bytes);
    }

    @PostMapping("/checkout")
    public ResponseEntity<?> checkout(@RequestBody OrderRequest request) {
        try {
            OrderResponse res = orderService.placeOrder(request);
            if (res == null)
                return ResponseEntity.status(400).body("Could not place order");
            return ResponseEntity.ok().body(res);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(e.getMessage());
        }
    }

    @GetMapping("")
    public ResponseEntity<?> listOrders() {
        try {
            List<OrderResponse> list = orderService.getOrdersForCurrentUser();
            return ResponseEntity.ok().body(list);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(e.getMessage());
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getOrder(@PathVariable String id) {
        try {
            OrderResponse r = orderService.getOrderById(id);
            if (r == null)
                return ResponseEntity.notFound().build();
            return ResponseEntity.ok().body(r);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(e.getMessage());
        }
    }

    @GetMapping("/{id}/qr-payment")
    public ResponseEntity<?> qrPayment(@PathVariable String id) {
        try {
            QrPaymentResponse qr = orderService.generateQrPaymentForCurrentUser(id);
            return ResponseEntity.ok().body(qr);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(e.getMessage());
        }
    }

    @PutMapping("/{id}/cancel")
    public ResponseEntity<?> cancelOrder(
            @PathVariable String id,
            @Valid @RequestBody CancelOrderRequest request) {
        try {
            OrderResponse r = orderService.cancelOrder(id, request);
            return ResponseEntity.ok().body(r);
        } catch (Exception e) {
            return ResponseEntity.status(500).body(e.getMessage());
        }
    }
}
