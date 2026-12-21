package iuh.fit.se.services;

import iuh.fit.se.dtos.request.CancelOrderRequest;
import iuh.fit.se.dtos.request.OrderRequest;
import iuh.fit.se.dtos.response.OrderResponse;
import iuh.fit.se.dtos.response.QrPaymentResponse;

import iuh.fit.se.dtos.request.OrderItemRequest;

import java.util.List;
import java.util.Map;

public interface OrderService {
    OrderResponse placeOrder(OrderRequest request);

    // create order from stored VNPay transaction payload (used after successful
    // payment)
    OrderResponse placeOrderFromTransaction(String txnRef);

    List<OrderResponse> getOrdersForCurrentUser();

    OrderResponse getOrderById(String id);

    OrderResponse cancelOrder(String orderId, CancelOrderRequest request);

    QrPaymentResponse generateQrPaymentForCurrentUser(String orderId);

    /** Giữ chỗ tồn kho (xuất FEFO, ghi lô) cho giao dịch VNPay trước khi chuyển sang cổng thanh toán. Trả về đơn giá đã chốt. */
    Map<String, Double> reserveStockForTransaction(String txnRef, List<OrderItemRequest> items);

    /** Nhả hàng đã giữ chỗ của giao dịch VNPay (thanh toán thất bại / hủy / quá hạn) về đúng lô. */
    void releaseTransaction(String txnRef, String reason);
}
