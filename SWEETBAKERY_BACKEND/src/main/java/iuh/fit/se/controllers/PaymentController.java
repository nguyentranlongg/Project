package iuh.fit.se.controllers;

import iuh.fit.se.dtos.response.OrderResponse;
import iuh.fit.se.entities.VnPayTransaction;
import iuh.fit.se.repositories.VnPayTransactionRepository;
import iuh.fit.se.services.OrderService;
import iuh.fit.se.services.VnPayService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/payments/vnpay")
public class PaymentController {
    private final VnPayTransactionRepository txRepo;
    private final OrderService orderService;
    private final VnPayService vnPayService;
    private final TemplateEngine templateEngine;

    @Value("${app.frontend.url:http://localhost:5173}")
    private String frontendUrl;

    /** Chỉ bật khi test nội bộ: giả lập thanh toán thành công mà không qua VNPay. */
    @Value("${vnpay.simulate-enabled:false}")
    private boolean simulateEnabled;

    public PaymentController(VnPayTransactionRepository txRepo, OrderService orderService, VnPayService vnPayService,
                             TemplateEngine templateEngine) {
        this.txRepo = txRepo;
        this.orderService = orderService;
        this.vnPayService = vnPayService;
        this.templateEngine = templateEngine;
    }

    /**
     * Trang thanh toán GIẢ LẬP (chỉ khi VNPAY_DEMO_MODE=true).
     * Nhận đúng URL đã ký như cổng VNPay thật, rồi trả về /return với dữ liệu đã ký – nên luồng kiểm tra
     * chữ ký / số tiền / tạo đơn chạy y hệt khi dùng VNPay thật.
     */
    @GetMapping("/demo")
    public ResponseEntity<String> demoGateway(@RequestParam Map<String, String> params) {
        if (!vnPayService.isDemoMode()) return ResponseEntity.notFound().build();
        if (!vnPayService.verifySignature(params) || params.get("vnp_ReturnUrl") == null) {
            return ResponseEntity.badRequest().contentType(MediaType.TEXT_HTML)
                    .body("<h3 style='font-family:sans-serif'>Liên kết thanh toán không hợp lệ hoặc đã bị sửa.</h3>");
        }
        String returnUrl = params.get("vnp_ReturnUrl");
        long amount = Long.parseLong(params.getOrDefault("vnp_Amount", "0")) / 100;

        Context ctx = new Context();
        ctx.setVariable("amount", String.format("%,d ₫", amount).replace(',', '.'));
        ctx.setVariable("txnRef", params.get("vnp_TxnRef"));
        ctx.setVariable("orderInfo", params.get("vnp_OrderInfo"));
        ctx.setVariable("successUrl", demoResult(returnUrl, params, "00", "00"));
        ctx.setVariable("failUrl", demoResult(returnUrl, params, "51", "02"));
        ctx.setVariable("cancelUrl", demoResult(returnUrl, params, "24", "02"));
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(templateEngine.process("vnpay/demo", ctx));
    }

    /** Tạo URL trả về giống VNPay: các tham số kết quả + chữ ký. */
    private String demoResult(String returnUrl, Map<String, String> req, String responseCode, String txnStatus) {
        Map<String, String> r = new java.util.HashMap<>();
        r.put("vnp_Amount", req.get("vnp_Amount"));
        r.put("vnp_BankCode", "NCB");
        r.put("vnp_CardType", "ATM");
        r.put("vnp_OrderInfo", req.get("vnp_OrderInfo"));
        r.put("vnp_PayDate", java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss")));
        r.put("vnp_ResponseCode", responseCode);
        r.put("vnp_TmnCode", req.get("vnp_TmnCode"));
        r.put("vnp_TransactionNo", "00".equals(responseCode) ? String.valueOf(10_000_000 + new java.security.SecureRandom().nextInt(89_999_999)) : "0");
        r.put("vnp_TransactionStatus", txnStatus);
        r.put("vnp_TxnRef", req.get("vnp_TxnRef"));
        return returnUrl + "?" + vnPayService.buildSignedQuery(r);
    }

    /**
     * VNPay chuyển trình duyệt của khách về đây sau khi thanh toán.
     * Chỉ tạo đơn khi: chữ ký hợp lệ + đúng merchant + đúng số tiền + VNPay báo thành công.
     */
    @GetMapping("/return")
    @Transactional
    public ResponseEntity<?> vnpayReturn(@RequestParam Map<String, String> params) {
        String txnRef = params.get("vnp_TxnRef");
        VnPayTransaction tx = txnRef == null ? null : txRepo.findById(txnRef).orElse(null);

        String result;
        if (!vnPayService.verifySignature(params)) {
            log.warn("[VNPay] Sai chữ ký ở return, txnRef={} -> bỏ qua", txnRef);
            result = "invalid";
        } else if (tx == null) {
            log.warn("[VNPay] Không tìm thấy giao dịch {}", txnRef);
            result = "invalid";
        } else if (!String.valueOf(vnPayService.getTmnCode()).equals(params.get("vnp_TmnCode"))
                || !amountMatches(tx, params.get("vnp_Amount"))) {
            log.warn("[VNPay] Sai merchant hoặc số tiền, txnRef={} amount={}", txnRef, params.get("vnp_Amount"));
            result = "invalid";
        } else if ("00".equals(params.get("vnp_ResponseCode"))
                && (params.get("vnp_TransactionStatus") == null || "00".equals(params.get("vnp_TransactionStatus")))) {
            if (!"PAID".equalsIgnoreCase(tx.getStatus())) {
                orderService.placeOrderFromTransaction(txnRef);
                tx.setStatus("PAID");
                txRepo.save(tx);
                log.info("[VNPay] Thanh toán thành công, tạo đơn {}", txnRef);
            }
            result = "success";
        } else {
            if (!"PAID".equalsIgnoreCase(tx.getStatus())) {
                // Thanh toán thất bại / khách hủy -> nhả hàng đã giữ chỗ về đúng lô
                orderService.releaseTransaction(txnRef, "thanh toán VNPay không thành công");
                tx.setStatus("FAILED");
                txRepo.save(tx);
            }
            log.info("[VNPay] Thanh toán không thành công txnRef={} code={}", txnRef, params.get("vnp_ResponseCode"));
            result = "failed";
        }

        URI target;
        if (tx != null && tx.getClientReturnUrl() != null) {
            // App mobile: quay về app bằng deep link
            target = UriComponentsBuilder.fromUriString(tx.getClientReturnUrl())
                    .queryParam("status", result)
                    .queryParam("orderId", txnRef)
                    .queryParam("code", params.getOrDefault("vnp_ResponseCode", ""))
                    .build().toUri();
        } else {
            target = URI.create("success".equals(result)
                    ? frontendUrl + "/orders?fromPayment=1"
                    : frontendUrl + "/orders?status=failed");
        }
        return ResponseEntity.status(302).location(target).build();
    }

    private static boolean amountMatches(VnPayTransaction tx, String vnpAmount) {
        try {
            long expected = Math.round(tx.getAmount() * 100);
            return vnpAmount != null && Long.parseLong(vnpAmount) == expected;
        } catch (Exception e) {
            return false;
        }
    }

    /** Giả lập kết quả thanh toán – TẮT mặc định (bật bằng vnpay.simulate-enabled=true khi test). */
    @PostMapping("/simulate")
    public ResponseEntity<?> simulateReturn(@RequestBody Map<String, Object> body) {
        if (!simulateEnabled) return ResponseEntity.notFound().build();
        try {
            String txnRef = (String) body.get("txnRef");
            boolean ok = body.get("success") == null || Boolean.parseBoolean(body.get("success").toString());
            if (txnRef == null)
                return ResponseEntity.badRequest().body("txnRef required");
            VnPayTransaction tx = txRepo.findById(txnRef).orElse(null);
            if (tx == null)
                return ResponseEntity.status(404).body("Transaction not found: " + txnRef);
            if (ok) {
                OrderResponse resp = orderService.placeOrderFromTransaction(txnRef);
                tx.setStatus("PAID");
                txRepo.save(tx);
                return ResponseEntity.ok(resp);
            }
            tx.setStatus("FAILED");
            txRepo.save(tx);
            return ResponseEntity.status(400).body("Simulated failure");
        } catch (Exception ex) {
            return ResponseEntity.status(500).body(ex.getMessage());
        }
    }
}
