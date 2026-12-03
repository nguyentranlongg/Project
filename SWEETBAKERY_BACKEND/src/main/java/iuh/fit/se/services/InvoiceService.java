package iuh.fit.se.services;

public interface InvoiceService {
    /** Hoá đơn PDF của đơn hàng thuộc khách đang đăng nhập. */
    byte[] generateInvoiceForCurrentCustomer(String orderId);

    /** Hoá đơn PDF cho nhân viên (không kiểm tra chủ đơn, quyền đã kiểm ở SecurityConfig). */
    byte[] generateInvoiceForStaff(String orderId);
}
