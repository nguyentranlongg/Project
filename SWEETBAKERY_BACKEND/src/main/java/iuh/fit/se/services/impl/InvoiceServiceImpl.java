package iuh.fit.se.services.impl;

import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import iuh.fit.se.entities.AccountCredential;
import iuh.fit.se.entities.Order;
import iuh.fit.se.entities.OrderDetail;
import iuh.fit.se.entities.User;
import iuh.fit.se.entities.enums.HttpCode;
import iuh.fit.se.entities.enums.PaymentMethod;
import iuh.fit.se.entities.enums.PaymentStatus;
import iuh.fit.se.entities.enums.TrangThaiDH;
import iuh.fit.se.exceptions.AppException;
import iuh.fit.se.repositories.AccountCredentialRepository;
import iuh.fit.se.repositories.OrderRepository;
import iuh.fit.se.services.InvoiceService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class InvoiceServiceImpl implements InvoiceService {

    private static final String FONT_FAMILY = "Be Vietnam Pro";
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final OrderRepository orderRepository;
    private final AccountCredentialRepository accountCredentialRepository;
    private final TemplateEngine templateEngine;

    @Value("${invoice.store-name:Sweet Bakery}")
    private String storeName;

    @Value("${invoice.store-address:}")
    private String storeAddress;

    @Value("${invoice.store-contact:}")
    private String storeContact;

    @Override
    @Transactional(readOnly = true)
    public byte[] generateInvoiceForCurrentCustomer(String orderId) {
        Order order = findPaidOrder(orderId);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null) throw new AppException(HttpCode.UNAUTHENTICATED);
        AccountCredential account = accountCredentialRepository.findByCredential(auth.getName());
        if (account == null || account.getUser() == null) throw new AppException(HttpCode.UNAUTHENTICATED);

        // Khách chỉ được xuất hoá đơn đơn hàng của chính mình
        if (order.getCustomer() == null || !Objects.equals(order.getCustomer().getId(), account.getUser().getId())) {
            throw new AppException(HttpCode.UNAUTHORIZED);
        }
        return render(order);
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] generateInvoiceForStaff(String orderId) {
        return render(findPaidOrder(orderId));
    }

    private Order findPaidOrder(String orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new AppException(HttpCode.ORDER_NOT_FOUND));
        if (!isPaid(order)) throw new AppException(HttpCode.ORDER_NOT_PAID);
        return order;
    }

    /** Đơn được coi là đã thanh toán khi payment_status = PAID, hoặc trạng thái PAID / COMPLETED. */
    static boolean isPaid(Order order) {
        return order.getPaymentStatus() == PaymentStatus.PAID
                || order.getTrangThai() == TrangThaiDH.PAID
                || order.getTrangThai() == TrangThaiDH.COMPLETED;
    }

    private byte[] render(Order order) {
        Context ctx = new Context(new Locale("vi", "VN"));
        ctx.setVariables(buildModel(order));
        String html = templateEngine.process("invoice/invoice", ctx);

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.useFont(() -> fontStream("fonts/BeVietnamPro-Regular.ttf"), FONT_FAMILY, 400,
                    BaseRendererBuilder.FontStyle.NORMAL, true);
            builder.useFont(() -> fontStream("fonts/BeVietnamPro-Bold.ttf"), FONT_FAMILY, 700,
                    BaseRendererBuilder.FontStyle.NORMAL, true);
            builder.withHtmlContent(html, null);
            builder.toStream(out);
            builder.run();
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Không tạo được hoá đơn PDF", e);
        }
    }

    private static java.io.InputStream fontStream(String path) {
        try {
            return new ClassPathResource(path).getInputStream();
        } catch (IOException e) {
            throw new UncheckedIOException("Thiếu font " + path, e);
        }
    }

    private Map<String, Object> buildModel(Order order) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("storeName", storeName);
        m.put("storeAddress", blankToNull(storeAddress));
        m.put("storeContact", blankToNull(storeContact));

        m.put("invoiceNo", "HD-" + order.getId().toUpperCase(Locale.ROOT));
        m.put("orderDate", order.getNgayDatHang() == null ? "" : order.getNgayDatHang().format(DATE_FMT));
        m.put("issuedAt", LocalDateTime.now().format(DATE_FMT));

        User c = order.getCustomer();
        m.put("customerName", c == null ? "Khách lẻ" : fullName(c, "Khách lẻ"));
        m.put("customerPhone", c == null ? null : blankToNull(c.getPhoneNumber()));
        m.put("customerEmail", c == null ? null : blankToNull(c.getEmail()));
        m.put("customerAddress", c == null ? null : blankToNull(c.getAddress()));

        m.put("paymentMethod", paymentLabel(order.getPaymentMethod()));
        User staff = order.getProcessedByEmployee();
        m.put("staffName", staff == null ? null : fullName(staff, null));

        List<Map<String, Object>> items = new ArrayList<>();
        double subtotal = 0;
        if (order.getOrderDetails() != null) {
            for (OrderDetail d : order.getOrderDetails()) {
                double price = d.getPastry() != null && d.getPastry().getPrice() != null ? d.getPastry().getPrice() : 0;
                double line = price * d.getSoLuong();
                subtotal += line;
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("name", d.getPastry() != null ? d.getPastry().getName() : "(Sản phẩm đã xoá)");
                it.put("quantity", d.getSoLuong());
                it.put("unitPrice", money(price));
                it.put("lineTotal", money(line));
                items.add(it);
            }
        }
        m.put("items", items);
        m.put("subtotal", money(subtotal));

        // Tổng tiền thực thu lấy từ đơn hàng; nếu khác tạm tính (giá bánh đã đổi, giảm giá, phí ship...) thì ghi rõ phần chênh lệch
        double total = order.getTongTien();
        double diff = total - subtotal;
        if (Math.abs(diff) >= 1) {
            m.put("adjustmentLabel", diff < 0 ? "Giảm giá / điều chỉnh" : "Phụ phí / điều chỉnh");
            m.put("adjustment", (diff < 0 ? "-" : "+") + money(Math.abs(diff)));
        } else {
            m.put("adjustment", null);
        }
        m.put("total", money(total));
        return m;
    }

    private static String paymentLabel(String raw) {
        String method = PaymentMethod.normalize(raw);
        return switch (method) {
            case "CASH" -> "Tiền mặt";
            case "VNPAY" -> "VNPay";
            case "VIETQR" -> "Chuyển khoản (VietQR)";
            default -> method;
        };
    }

    private static String fullName(User u, String fallback) {
        String name = ((u.getLastName() == null ? "" : u.getLastName()) + " "
                + (u.getFirstName() == null ? "" : u.getFirstName())).trim();
        return name.isEmpty() ? fallback : name;
    }

    private static String money(double v) {
        NumberFormat nf = NumberFormat.getIntegerInstance(new Locale("vi", "VN"));
        return nf.format(Math.round(v)) + " ₫";
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
