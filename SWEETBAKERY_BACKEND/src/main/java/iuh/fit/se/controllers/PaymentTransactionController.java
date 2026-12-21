package iuh.fit.se.controllers;

import com.fasterxml.jackson.databind.ObjectMapper;
import iuh.fit.se.dtos.request.OrderRequest;
import iuh.fit.se.entities.VnPayTransaction;
import iuh.fit.se.repositories.VnPayTransactionRepository;
import iuh.fit.se.repositories.PastryRepository;
import iuh.fit.se.entities.Pastry;
import iuh.fit.se.services.VnPayService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/payments/vnpay")
@RequiredArgsConstructor
@Slf4j
public class PaymentTransactionController {
    private final VnPayService vnPayService;
    private final VnPayTransactionRepository txRepo;
    private final PastryRepository pastryRepository;
    private final ObjectMapper objectMapper;
    private final iuh.fit.se.services.OrderService orderService;

    /** Địa chỉ công khai của backend (vd https://xxx.ngrok.app). Để trống = tự lấy theo request. */
    @Value("${vnpay.public-base-url:}")
    private String publicBaseUrl;

    // Chỉ cho phép quay về app của mình (tránh open redirect)
    private static final java.util.List<String> ALLOWED_APP_SCHEMES = java.util.List.of("exp://", "exps://", "sweetbakerymobile://");

    @PostMapping("/create")
    public ResponseEntity<?> createTransaction(@RequestBody OrderRequest request, HttpServletRequest servletRequest) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            // Endpoint đang permitAll -> khách chưa đăng nhập sẽ là AnonymousAuthenticationToken (không phải null)
            if (auth == null || !auth.isAuthenticated()
                    || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)
                return ResponseEntity.status(401).body(java.util.Map.of("error", "Vui lòng đăng nhập để thanh toán"));
            String username = auth.getName();
            // assume AccountCredentialRepository can find account by credential; we'll
            // store username as userId for now

            String txnRef = generateTxnRef();
            if (request.getItems() == null || request.getItems().isEmpty()) {
                return ResponseEntity.status(400).body(java.util.Map.of("error", "Giỏ hàng trống"));
            }
            for (var it : request.getItems()) {
                if (it != null && it.getPastryId() != null && pastryRepository.findById(it.getPastryId()).isEmpty()) {
                    return ResponseEntity.status(400)
                            .body(java.util.Map.of("error", "Invalid pastry id: " + it.getPastryId()));
                }
            }

            String appReturnUrl = request.getAppReturnUrl();
            if (appReturnUrl != null && !appReturnUrl.isBlank()
                    && ALLOWED_APP_SCHEMES.stream().noneMatch(appReturnUrl::startsWith)) {
                return ResponseEntity.status(400).body(java.util.Map.of("error", "appReturnUrl không hợp lệ"));
            }

            // 1) GIỮ CHỖ TỒN KHO TRƯỚC KHI THANH TOÁN: kiểm tra đủ hàng + trừ kho theo FEFO (có khóa dòng).
            //    Thiếu hàng -> báo ngay, khách không phải trả tiền cho đơn không giao được.
            java.util.Map<String, Double> prices;
            try {
                prices = orderService.reserveStockForTransaction(txnRef, request.getItems());
            } catch (RuntimeException ex) {
                return ResponseEntity.status(409).body(java.util.Map.of("error", ex.getMessage() == null
                        ? "Sản phẩm không đủ số lượng tồn kho" : ex.getMessage()));
            }

            try {
                // 2) Tính tiền ở server theo đơn giá đã chốt (đã gồm giảm giá lô cận hạn nếu có)
                long amount = 0L;
                for (var it : request.getItems()) {
                    if (it == null || it.getPastryId() == null || it.getQty() == null || it.getQty() <= 0) continue;
                    amount += Math.round(prices.getOrDefault(it.getPastryId(), 0.0) * it.getQty());
                }
                if (amount <= 0) {
                    throw new IllegalArgumentException("Invalid order amount");
                }

                // VNPay chuyển trình duyệt về địa chỉ này: web gọi qua localhost -> localhost,
                // điện thoại gọi qua IP LAN -> IP LAN (localhost trên điện thoại là chính điện thoại)
                String base = (publicBaseUrl != null && !publicBaseUrl.isBlank())
                        ? publicBaseUrl.replaceAll("/+$", "")
                        : ServletUriComponentsBuilder.fromContextPath(servletRequest).build().toUriString();
                String returnUrl = base + "/payments/vnpay/return";

                String clientIp = extractClientIp(servletRequest);
                String orderInfo = "Thanh toan don hang " + txnRef;
                String url = vnPayService.createPaymentUrl(txnRef, amount, clientIp, orderInfo, returnUrl);

                VnPayTransaction tx = new VnPayTransaction();
                tx.setId(txnRef);
                tx.setUserId(username);
                tx.setPayload(objectMapper.writeValueAsString(request));
                tx.setAmount((double) amount);
                tx.setStatus("PENDING");
                tx.setCreatedAt(LocalDateTime.now());
                tx.setClientReturnUrl(appReturnUrl != null && !appReturnUrl.isBlank() ? appReturnUrl : null);
                tx.setStockReserved(true);
                tx.setPriceSnapshot(objectMapper.writeValueAsString(prices));
                txRepo.save(tx);

                log.info("Created VNPay txn {} url {}", txnRef, url);
                return ResponseEntity.ok().body(java.util.Map.of("paymentUrl", url, "txnRef", txnRef));
            } catch (Exception ex) {
                // Không tạo được giao dịch -> nhả hàng đã giữ
                orderService.releaseTransaction(txnRef, "lỗi tạo giao dịch VNPay");
                if (ex instanceof IllegalStateException) {
                    log.error("VNPay configuration error: {}", ex.getMessage());
                    return ResponseEntity.status(500).body(java.util.Map.of("error", ex.getMessage()));
                }
                if (ex instanceof IllegalArgumentException) {
                    return ResponseEntity.status(400).body(java.util.Map.of("error", ex.getMessage()));
                }
                throw ex;
            }
        } catch (Exception ex) {
            log.error("Failed to create VNPay transaction", ex);
            return ResponseEntity.status(500).body(ex.getMessage());
        }
    }

    private String generateTxnRef() {
        // VNPay chỉ chấp nhận ký tự chữ/số, độ dài 8-20; dùng thời gian để tránh trùng
        String timestamp = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyMMddHHmmss"));
        String suffix = String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits()));
        String raw = (timestamp + suffix);
        if (raw.length() > 18) {
            raw = raw.substring(0, 18);
        }
        return raw;
    }

    private String extractClientIp(HttpServletRequest request) {
        if (request == null) {
            return "127.0.0.1";
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
