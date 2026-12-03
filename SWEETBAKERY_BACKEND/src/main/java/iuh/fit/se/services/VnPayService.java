package iuh.fit.se.services;

public interface VnPayService {
    /**
     * Create a VNPay payment URL for the given order id and amount (VND).
     * Amount should be in VND (no decimals); the implementation will convert
     * to VNPay expected unit if necessary.
     */
    String createPaymentUrl(String orderId, long amount, String clientIp, String orderInfo);

    /** Như trên nhưng dùng returnUrl riêng cho request này (web: localhost, điện thoại: IP LAN). */
    String createPaymentUrl(String orderId, long amount, String clientIp, String orderInfo, String returnUrl);

    /** Kiểm tra chữ ký vnp_SecureHash của dữ liệu VNPay gửi về (return / IPN). */
    boolean verifySignature(java.util.Map<String, String> vnpParams);

    /** Mã merchant đang cấu hình (để đối chiếu vnp_TmnCode). */
    String getTmnCode();

    /** Đang ở chế độ demo (trang thanh toán giả lập)? */
    boolean isDemoMode();

    /** Sắp xếp + ký các tham số vnp_*, trả về query string có vnp_SecureHash. */
    String buildSignedQuery(java.util.Map<String, String> params);
}
