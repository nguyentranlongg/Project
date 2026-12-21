package iuh.fit.se.services.impl;

import iuh.fit.se.dtos.request.CancelOrderRequest;
import iuh.fit.se.dtos.request.OrderItemRequest;
import iuh.fit.se.dtos.response.OrderDetailResponse;
import iuh.fit.se.dtos.response.OrderResponse;
import iuh.fit.se.entities.*;
import iuh.fit.se.dtos.response.QrPaymentResponse;
import iuh.fit.se.entities.enums.PastryStatus; // Đảm bảo đã import
import iuh.fit.se.entities.enums.PaymentMethod;
import iuh.fit.se.entities.enums.PaymentStatus;
import iuh.fit.se.entities.enums.TrangThaiDH;
import iuh.fit.se.repositories.*;
import iuh.fit.se.services.OrderService;
import iuh.fit.se.services.WarehouseInventoryService;
import iuh.fit.se.entities.enums.HttpCode;
import iuh.fit.se.exceptions.AppException;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class OrderServiceImpl implements OrderService {
    /** Thời gian giữ chỗ tồn kho cho giao dịch VNPay (link thanh toán sống 15 phút). */
    static final int RESERVATION_MINUTES = 20;
    OrderRepository orderRepository;
    PastryRepository pastryRepository;
    AccountCredentialRepository accountCredentialRepository;
    CartRepository cartRepository;
    iuh.fit.se.services.VnPayService vnPayService;
    iuh.fit.se.repositories.VnPayTransactionRepository vnPayTransactionRepository;
    com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    WarehouseInventoryService warehouseInventoryService;
    iuh.fit.se.services.VietQrService vietQrService;

    @Override
    @Transactional
    public iuh.fit.se.dtos.response.OrderResponse placeOrder(iuh.fit.se.dtos.request.OrderRequest request) {
        // ... (Giữ nguyên code phần đặt hàng như trước)
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) return null;
        String username = authentication.getName();
        AccountCredential account = accountCredentialRepository.findByCredential(username);
        if (account == null || account.getUser() == null) return null;

        Order order = new Order();
        order.setId(UUID.randomUUID().toString());
        order.setNgayDatHang(LocalDateTime.now());
        order.setTrangThai(TrangThaiDH.PENDING);
        order.setPaymentStatus(PaymentStatus.PENDING);
        order.setCustomer(account.getUser());
        order.setPaymentMethod(PaymentMethod.normalize(request.getPaymentMethod()));

        List<OrderDetail> details = new ArrayList<>();
        double total = 0.0;
        if (request.getItems() != null) {
            for (OrderItemRequest it : request.getItems()) {
                if (it == null || it.getPastryId() == null || it.getQty() == null || it.getQty() <= 0)
                    continue;
                Optional<Pastry> pOpt = pastryRepository.findById(it.getPastryId());
                if (!pOpt.isPresent()) continue;
                Pastry pastry = pOpt.get();

                warehouseInventoryService.consume(pastry, it.getQty(), order.getId());

                OrderDetail od = new OrderDetail();
                od.setId(UUID.randomUUID().toString());
                od.setPastry(pastry);
                od.setSoLuong(it.getQty());
                od.setUnitPrice(pastry.getSalePrice());
                od.setOrder(order);
                details.add(od);
                total += od.effectiveUnitPrice() * it.getQty();
            }
        }

        order.setTongTien(total);
        order.setOrderDetails(details);
        orderRepository.save(order);

        Cart cart = cartRepository.findByUser_Id(account.getUser().getId()).orElse(null);
        if (cart != null) {
            cart.getCartItems().clear();
            cartRepository.save(cart);
        }

        iuh.fit.se.dtos.response.OrderResponse resp = new iuh.fit.se.dtos.response.OrderResponse();
        resp.setId(order.getId());
        resp.setNgayDatHang(order.getNgayDatHang());
        resp.setTongTien(order.getTongTien());
        resp.setTrangThai(order.getTrangThai().name());
        List<OrderDetailResponse> out = new ArrayList<>();
        for (OrderDetail od : details) {
            OrderDetailResponse rdr = new OrderDetailResponse();
            rdr.setId(od.getId());
            rdr.setPastryId(od.getPastry().getId());
            rdr.setName(od.getPastry().getName());
            rdr.setQty(od.getSoLuong());
            rdr.setPrice(od.effectiveUnitPrice());
            rdr.setImage(od.getPastry().getImageUrl());
            out.add(rdr);
        }
        resp.setItems(out);
        resp.setPaymentMethod(order.getPaymentMethod());
        resp.setCustomerAddress(order.getCustomer() != null ? order.getCustomer().getAddress() : null);
        resp.setLyDoHuy(order.getLyDoHuy());
        resp.setBankAccountName(order.getBankAccountName());
        resp.setBankAccountNumber(order.getBankAccountNumber());
        resp.setBankName(order.getBankName());

        if (PaymentMethod.VNPAY.name().equalsIgnoreCase(order.getPaymentMethod())) {
            long amount = Math.round(order.getTongTien());
            try {
                String url = vnPayService.createPaymentUrl(order.getId(), amount, null, "Thanh toan don hang " + order.getId());
                resp.setPaymentUrl(url);
            } catch (Exception ex) {
                log.error("Failed to create VNPay url", ex);
            }
        }
        if (PaymentMethod.isVietQr(order.getPaymentMethod())) {
            QrPaymentResponse qr = vietQrService.generate(order);
            resp.setPaymentUrl(qr.getPaymentUrl());
        }
        return resp;
    }

    @Override
    public QrPaymentResponse generateQrPaymentForCurrentUser(String orderId) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            throw new AppException(HttpCode.UNAUTHENTICATED);
        }
        AccountCredential account = accountCredentialRepository.findByCredential(authentication.getName());
        if (account == null || account.getUser() == null) {
            throw new AppException(HttpCode.UNAUTHENTICATED);
        }
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new AppException(HttpCode.NOT_FOUND));
        if (order.getCustomer() == null || !order.getCustomer().getId().equals(account.getUser().getId())) {
            throw new AppException(HttpCode.UNAUTHORIZED);
        }
        return vietQrService.generate(order);
    }

    @Override
    @Transactional
    public OrderResponse placeOrderFromTransaction(String txnRef) {
        VnPayTransaction tx = vnPayTransactionRepository.findById(txnRef).orElse(null);
        if (tx == null) return null;
        if (orderRepository.existsById(txnRef)) {
            return mapOrderToResponse(orderRepository.findById(txnRef).get()); // VNPay gọi lại nhiều lần
        }
        iuh.fit.se.dtos.request.OrderRequest req;
        Map<String, Double> prices;
        try {
            req = objectMapper.readValue(tx.getPayload(), iuh.fit.se.dtos.request.OrderRequest.class);
            prices = tx.getPriceSnapshot() == null ? Map.of()
                    : objectMapper.readValue(tx.getPriceSnapshot(),
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Double>>() {});
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
        AccountCredential account = accountCredentialRepository.findByCredential(tx.getUserId());
        iuh.fit.se.entities.User user = (account != null) ? account.getUser() : null;

        Order order = new Order();
        order.setId(tx.getId());
        order.setNgayDatHang(LocalDateTime.now());
        order.setPaymentStatus(PaymentStatus.PAID); // VNPay đã trả tiền thành công
        order.setCustomer(user);
        order.setPaymentMethod(req.getPaymentMethod() != null ? req.getPaymentMethod() : "VNPAY");
        order.setBankAccountName(req.getBankAccountName());
        order.setBankAccountNumber(req.getBankAccountNumber());
        order.setBankName(req.getBankName());

        Map<Pastry, Integer> lines = new LinkedHashMap<>();
        if (req.getItems() != null) {
            for (OrderItemRequest it : req.getItems()) {
                if (it == null || it.getPastryId() == null || it.getQty() == null || it.getQty() <= 0) continue;
                pastryRepository.findById(it.getPastryId()).ifPresent(p -> lines.merge(p, it.getQty(), Integer::sum));
            }
        }

        // Hàng đã được giữ chỗ lúc tạo giao dịch thì không trừ kho lần nữa.
        // Nếu giữ chỗ đã hết hạn (khách thanh toán quá lâu) thì thử xuất lại; không đủ hàng -> chờ hoàn tiền.
        boolean stockOk = warehouseInventoryService.hasActiveAllocation(txnRef)
                || warehouseInventoryService.tryConsumeAll(lines, txnRef);
        if (stockOk) {
            order.setTrangThai(TrangThaiDH.PAID);
        } else {
            order.setTrangThai(TrangThaiDH.REFUND_PENDING);
            order.setLyDoHuy("Hết hàng sau khi khách đã thanh toán VNPay - cửa hàng hoàn tiền cho khách.");
            log.warn("[VNPay] Giao dịch {} đã thanh toán nhưng không đủ hàng -> REFUND_PENDING", txnRef);
        }

        List<OrderDetail> details = new ArrayList<>();
        double total = 0.0;
        for (Map.Entry<Pastry, Integer> line : lines.entrySet()) {
            Pastry pastry = line.getKey();
            OrderDetail od = new OrderDetail();
            od.setId(UUID.randomUUID().toString());
            od.setPastry(pastry);
            od.setSoLuong(line.getValue());
            od.setUnitPrice(prices.getOrDefault(pastry.getId(), pastry.getSalePrice()));
            od.setOrder(order);
            details.add(od);
            total += od.effectiveUnitPrice() * line.getValue();
        }
        order.setTongTien(total);
        order.setOrderDetails(details);
        orderRepository.save(order);

        if (user != null) {
            cartRepository.findByUser_Id(user.getId()).ifPresent(c -> {
                c.getCartItems().clear();
                cartRepository.save(c);
            });
        }

        tx.setStatus("PAID");
        vnPayTransactionRepository.save(tx);
        return mapOrderToResponse(order);
    }

    @Override
    @Transactional
    public Map<String, Double> reserveStockForTransaction(String txnRef, List<OrderItemRequest> items) {
        Map<Pastry, Integer> lines = new LinkedHashMap<>();
        for (OrderItemRequest it : items) {
            if (it == null || it.getPastryId() == null || it.getQty() == null || it.getQty() <= 0) continue;
            Pastry p = pastryRepository.findById(it.getPastryId())
                    .orElseThrow(() -> new AppException(HttpCode.NOT_FOUND));
            lines.merge(p, it.getQty(), Integer::sum);
        }
        if (lines.isEmpty()) {
            throw new AppException(HttpCode.BAD_REQUEST);
        }
        for (Map.Entry<Pastry, Integer> line : lines.entrySet()) {
            // Trừ kho ngay = giữ chỗ; thiếu hàng sẽ báo lỗi TRƯỚC khi khách sang cổng thanh toán
            warehouseInventoryService.consume(line.getKey(), line.getValue(), txnRef);
        }
        Map<String, Double> prices = new LinkedHashMap<>();
        for (Pastry p : lines.keySet()) {
            prices.put(p.getId(), p.getSalePrice());
        }
        return prices;
    }

    @Override
    @Transactional
    public void releaseTransaction(String txnRef, String reason) {
        int restored = warehouseInventoryService.release(txnRef, reason);
        if (restored > 0) {
            log.info("[VNPay] Nhả {} cái đã giữ chỗ cho giao dịch {} ({})", restored, txnRef, reason);
        }
    }

    /** Giao dịch VNPay giữ chỗ quá hạn link thanh toán (15 phút) + 5 phút dự phòng mà chưa có kết quả -> nhả hàng. */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 300000)
    @Transactional
    public void expireStaleReservations() {
        LocalDateTime limit = LocalDateTime.now().minusMinutes(RESERVATION_MINUTES);
        for (VnPayTransaction tx : vnPayTransactionRepository.findByStatusAndStockReservedTrueAndCreatedAtBefore("PENDING", limit)) {
            releaseTransaction(tx.getId(), "hết thời gian thanh toán VNPay");
            tx.setStatus("EXPIRED");
            vnPayTransactionRepository.save(tx);
        }
    }

    @Override
    public List<OrderResponse> getOrdersForCurrentUser() {
        // ... (Giữ nguyên logic cũ)
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) return Collections.emptyList();
        String username = authentication.getName();
        AccountCredential account = accountCredentialRepository.findByCredential(username);
        if (account == null || account.getUser() == null) return Collections.emptyList();

        List<Order> orders = orderRepository.findByCustomer_IdOrderByNgayDatHangDesc(account.getUser().getId());
        List<OrderResponse> out = new ArrayList<>();
        for (Order o : orders) {
            // Mapping thủ công như cũ để tránh lỗi
            OrderResponse r = mapOrderToResponse(o);
            out.add(r);
        }
        return out;
    }

    @Override
    public OrderResponse getOrderById(String id) {
        // ... (Giữ nguyên logic cũ)
        Optional<Order> opt = orderRepository.findById(id);
        if (opt.isEmpty()) return null;
        return mapOrderToResponse(opt.get());
    }

    // Hàm phụ trợ để map Order -> OrderResponse cho gọn code
    private OrderResponse mapOrderToResponse(Order o) {
        OrderResponse r = new OrderResponse();
        r.setId(o.getId());
        r.setNgayDatHang(o.getNgayDatHang());
        r.setTongTien(o.getTongTien());
        r.setPaymentMethod(o.getPaymentMethod());
        r.setTrangThai(o.getTrangThai() == null ? null : o.getTrangThai().name());
        r.setPaymentStatus(o.getPaymentStatus() == null ? null : o.getPaymentStatus().name());
        r.setCustomerAddress(o.getCustomer() != null ? o.getCustomer().getAddress() : null);
        r.setLyDoHuy(o.getLyDoHuy());
        r.setBankAccountName(o.getBankAccountName());
        r.setBankAccountNumber(o.getBankAccountNumber());
        r.setBankName(o.getBankName());
        List<OrderDetailResponse> items = new ArrayList<>();
        if (o.getOrderDetails() != null) {
            for (OrderDetail od : o.getOrderDetails()) {
                OrderDetailResponse dr = new OrderDetailResponse();
                dr.setId(od.getId());
                if (od.getPastry() != null) {
                    dr.setPastryId(od.getPastry().getId());
                    dr.setName(od.getPastry().getName());
                    dr.setPrice(od.effectiveUnitPrice());
                    dr.setImage(od.getPastry().getImageUrl());
                }
                dr.setQty(od.getSoLuong());
                items.add(dr);
            }
        }
        r.setItems(items);
        return r;
    }

    @Override
    @Transactional
    public OrderResponse cancelOrder(String orderId, CancelOrderRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) throw new AppException(HttpCode.UNAUTHORIZED);

        String username = authentication.getName();
        AccountCredential account = accountCredentialRepository.findByCredential(username);
        if (account == null || account.getUser() == null) throw new AppException(HttpCode.UNAUTHORIZED);

        Optional<Order> opt = orderRepository.findById(orderId);
        if (opt.isEmpty()) throw new AppException(HttpCode.NOT_FOUND);

        Order order = opt.get();

        if (!order.getCustomer().getId().equals(account.getUser().getId()))
            throw new AppException(HttpCode.UNAUTHORIZED);

        if (order.getTrangThai() == TrangThaiDH.PENDING) {
            order.setTrangThai(TrangThaiDH.CANCELLED);

            // Trả hàng về ĐÚNG các lô đã xuất; đơn cũ chưa có phân bổ lô thì cộng vào tồn tổng như trước
            if (warehouseInventoryService.release(order.getId(), "khách hủy đơn") < 0 && order.getOrderDetails() != null) {
                for (OrderDetail od : order.getOrderDetails()) {
                    Pastry p = od.getPastry();
                    if (p != null) {
                        // Cộng lại số lượng vào kho
                        p.setStockQuantity(p.getStockQuantity() + od.getSoLuong());

                        // Nếu bánh đang ở trạng thái Hết hàng, mở lại trạng thái Đang bán
                        if (p.getStatus() == PastryStatus.OUT_OF_STOCK) {
                            p.setStatus(PastryStatus.ACTIVE);
                        }
                        pastryRepository.save(p);
                    }
                }
            }
            // --- [END] LOGIC HOÀN TRẢ TỒN KHO ---

        } else if (order.getTrangThai() == TrangThaiDH.PAID) {
            order.setTrangThai(TrangThaiDH.REFUND_PENDING);
            // Đơn đã trả tiền nhưng cửa hàng chưa xác nhận/chuẩn bị -> bánh vẫn trong tủ, trả về đúng lô ngay;
            // phần tiền chờ admin hoàn và tải chứng từ.
            warehouseInventoryService.release(order.getId(), "khách hủy đơn đã thanh toán");
        } else {
            throw new RuntimeException("Chỉ có thể hủy đơn hàng khi đang ở trạng thái PENDING hoặc PAID");
        }

        order.setLyDoHuy(request.getLyDoHuy());
        orderRepository.save(order);

        return mapOrderToResponse(order);
    }
}