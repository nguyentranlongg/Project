package iuh.fit.se.services.impl;

import iuh.fit.se.services.VnPayService;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Service
public class VnPayServiceImpl implements VnPayService {
    @Value("${vnpay.url:https://sandbox.vnpayment.vn/paymentv2/vpcpay.html}")
    private String vnpayUrl;

    @Value("${vnpay.tmnCode:}")
    private String tmnCode;

    @Value("${vnpay.hashSecret:}")
    private String hashSecret;

    @Value("${vnpay.returnUrl:http://localhost:8082/payments/vnpay/return}")
    private String returnUrl;

    /** Chế độ demo: không gọi VNPay thật, dùng trang thanh toán giả lập của backend. */
    @Value("${vnpay.demo-mode:false}")
    private boolean demoMode;

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final String DEMO_TMN_CODE = "DEMO0001";

    /** Khoá ký dùng cho demo khi chưa có Hash Secret thật (sinh ngẫu nhiên mỗi lần chạy). */
    private String demoSecret;

    @PostConstruct
    void init() {
        if (demoMode) {
            byte[] b = new byte[32];
            new SecureRandom().nextBytes(b);
            demoSecret = HexFormat.of().formatHex(b);
            log.warn("[VNPay] ĐANG BẬT CHẾ ĐỘ DEMO – thanh toán là giả lập, KHÔNG dùng cho môi trường thật (VNPAY_DEMO_MODE=true)");
        }
    }

    private static boolean configured(String v) {
        return v != null && !v.isBlank() && !v.startsWith("YOUR_");
    }

    private String effectiveTmnCode() {
        return demoMode && !configured(tmnCode) ? DEMO_TMN_CODE : tmnCode;
    }

    private String effectiveSecret() {
        return demoMode && !configured(hashSecret) ? demoSecret : hashSecret;
    }

    @Override
    public boolean isDemoMode() {
        return demoMode;
    }

    @Override
    public String getTmnCode() {
        return effectiveTmnCode();
    }

    @Override
    public String createPaymentUrl(String orderId, long amount, String clientIp, String orderInfo) {
        return createPaymentUrl(orderId, amount, clientIp, orderInfo, returnUrl);
    }

    @Override
    public String createPaymentUrl(String orderId, long amount, String clientIp, String orderInfo, String customReturnUrl) {
        if (!demoMode) {
            if (!configured(tmnCode)) {
                throw new IllegalStateException("Chưa cấu hình VNPay: điền VNPAY_TMN_CODE trong file .env của backend (hoặc bật VNPAY_DEMO_MODE=true)");
            }
            if (!configured(hashSecret)) {
                throw new IllegalStateException("Chưa cấu hình VNPay: điền VNPAY_HASH_SECRET trong file .env của backend (hoặc bật VNPAY_DEMO_MODE=true)");
            }
        }
        String ret = customReturnUrl != null && !customReturnUrl.isBlank() ? customReturnUrl : returnUrl;

        Map<String, String> params = new HashMap<>();
        params.put("vnp_Version", "2.1.0");
        params.put("vnp_Command", "pay");
        params.put("vnp_TmnCode", effectiveTmnCode());
        // VNPay expects amount in smallest currency unit (multiply by 100)
        params.put("vnp_Amount", String.valueOf(amount * 100));
        params.put("vnp_CurrCode", "VND");
        params.put("vnp_OrderType", "other");
        params.put("vnp_TxnRef", orderId);
        params.put("vnp_OrderInfo", orderInfo != null ? orderInfo : ("Payment for order " + orderId));
        params.put("vnp_Locale", "vn");
        params.put("vnp_ReturnUrl", ret);
        LocalDateTime now = LocalDateTime.now();
        params.put("vnp_CreateDate", now.format(DATE_FORMAT));
        params.put("vnp_ExpireDate", now.plusMinutes(15).format(DATE_FORMAT));
        params.put("vnp_IpAddr", clientIp != null && !clientIp.isBlank() ? clientIp : "127.0.0.1");

        // Demo: gửi tới trang giả lập của chính backend (cùng host với returnUrl)
        String gateway = demoMode ? ret.replace("/payments/vnpay/return", "/payments/vnpay/demo") : vnpayUrl;
        String fullUrl = gateway + "?" + buildSignedQuery(params);
        log.debug("VNPay fullUrl={}", fullUrl);
        return fullUrl;
    }

    @Override
    public String buildSignedQuery(Map<String, String> params) {
        try {
            List<String> fieldNames = new ArrayList<>(params.keySet());
            Collections.sort(fieldNames);
            StringBuilder hashData = new StringBuilder();
            StringBuilder query = new StringBuilder();
            for (String fieldName : fieldNames) {
                String fieldValue = params.get(fieldName);
                if (fieldValue == null || fieldValue.isEmpty()) continue;
                String encodedValue = URLEncoder.encode(fieldValue, StandardCharsets.US_ASCII);
                if (hashData.length() > 0) {
                    hashData.append('&');
                    query.append('&');
                }
                // hashData: key = plain, value = encoded (giống demo của VNPay)
                hashData.append(fieldName).append('=').append(encodedValue);
                query.append(URLEncoder.encode(fieldName, StandardCharsets.US_ASCII)).append('=').append(encodedValue);
            }
            String secureHash = hmacSHA512(effectiveSecret(), hashData.toString());
            query.append("&vnp_SecureHash=").append(secureHash);
            return query.toString();
        } catch (Exception ex) {
            throw new RuntimeException("Failed to sign VNPay params", ex);
        }
    }

    @Override
    public boolean verifySignature(Map<String, String> vnpParams) {
        String secret = effectiveSecret();
        if (vnpParams == null || secret == null || secret.isEmpty()) return false;
        String received = vnpParams.get("vnp_SecureHash");
        if (received == null || received.isEmpty()) return false;
        try {
            // Cùng quy tắc như lúc tạo URL: sắp xếp theo tên, bỏ 2 trường hash, giá trị URL-encode (US_ASCII)
            List<String> names = new ArrayList<>();
            for (String k : vnpParams.keySet()) {
                if (k.startsWith("vnp_") && !k.equals("vnp_SecureHash") && !k.equals("vnp_SecureHashType")) names.add(k);
            }
            Collections.sort(names);
            StringBuilder hashData = new StringBuilder();
            for (String k : names) {
                String v = vnpParams.get(k);
                if (v == null || v.isEmpty()) continue;
                if (hashData.length() > 0) hashData.append('&');
                hashData.append(k).append('=').append(URLEncoder.encode(v, StandardCharsets.US_ASCII));
            }
            String computed = hmacSHA512(secret, hashData.toString());
            return java.security.MessageDigest.isEqual(
                    computed.toLowerCase().getBytes(StandardCharsets.US_ASCII),
                    received.toLowerCase().getBytes(StandardCharsets.US_ASCII));
        } catch (Exception e) {
            return false;
        }
    }

    private static String hmacSHA512(String key, String data) throws Exception {
        if (key == null || key.isEmpty())
            return "";
        Mac hmac = Mac.getInstance("HmacSHA512");
        SecretKeySpec secretKey = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA512");
        hmac.init(secretKey);
        byte[] bytes = hmac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(2 * bytes.length);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
