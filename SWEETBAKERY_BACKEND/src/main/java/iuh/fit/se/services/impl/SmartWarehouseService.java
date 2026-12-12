package iuh.fit.se.services.impl;

import iuh.fit.se.entities.AccountCredential;
import iuh.fit.se.entities.Pastry;
import iuh.fit.se.entities.PastryBatch;
import iuh.fit.se.entities.StockAdjustment;
import iuh.fit.se.entities.WarehouseNotification;
import iuh.fit.se.entities.enums.HttpCode;
import iuh.fit.se.entities.enums.PastryStatus;
import iuh.fit.se.entities.enums.TrangThaiDH;
import iuh.fit.se.entities.enums.WarehouseAlertType;
import iuh.fit.se.exceptions.AppException;
import iuh.fit.se.repositories.AccountCredentialRepository;
import iuh.fit.se.repositories.PastryBatchRepository;
import iuh.fit.se.repositories.PastryRepository;
import iuh.fit.se.repositories.StockAdjustmentRepository;
import iuh.fit.se.repositories.WarehouseNotificationRepository;
import jakarta.persistence.EntityManager;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Nghiệp vụ "kho thông minh":
 * 1. Dự báo nhu cầu & đề xuất số lượng sản xuất (trung bình động có trọng số + hệ số theo thứ trong tuần).
 * 2. Phân tích lô cận hạn theo FEFO, ước tính phần không bán kịp và đề xuất xử lý / hủy lô.
 * 3. Báo cáo Xuất – Nhập – Tồn theo kỳ và Thẻ kho từng sản phẩm.
 */
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class SmartWarehouseService {
    EntityManager entityManager;
    PastryRepository pastryRepository;
    PastryBatchRepository pastryBatchRepository;
    StockAdjustmentRepository stockAdjustmentRepository;
    WarehouseNotificationRepository warehouseNotificationRepository;
    AccountCredentialRepository accountCredentialRepository;

    /** Số ngày tồn kho tối đa muốn giữ (bánh tươi không nên làm dư quá 2 ngày bán). */
    static final int MAX_COVER_DAYS = 2;
    /** Hệ số an toàn cộng thêm vào dự báo. */
    static final double SAFETY_FACTOR = 1.2;
    static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("dd/MM HH:mm");

    // ======================== DTO ========================

    public record ForecastItem(String pastryId, String pastryName, String categoryName, String imageUrl,
                               double price, int shelfLifeDays,
                               int soldLast7, int soldPrev7, Double trendPercent,
                               double avgDaily, double weekdayFactor, double forecastTomorrow,
                               int usableStock, int coverDays, int targetStock, int suggestedQuantity,
                               String level, String advice, boolean pendingRequest) {}

    public record ForecastResponse(int windowDays, String method, LocalDate forecastDate, String forecastWeekday,
                                   int totalSuggested, int needProductionCount, int overstockCount,
                                   List<ForecastItem> items) {}

    public record NearExpiryItem(String batchId, String pastryId, String pastryName, String imageUrl,
                                 LocalDateTime producedAt, LocalDateTime expiryDate, double hoursLeft,
                                 int quantityRemaining, double expectedSales, int estimatedUnsold,
                                 double price, double costPrice, double revenueAtRisk, double costAtRisk,
                                 String severity, String suggestion) {}

    public record NearExpiryResponse(int hours, int batchCount, int totalQuantity, int totalUnsold,
                                     double totalCostAtRisk, double totalRevenueAtRisk, List<NearExpiryItem> items) {}

    public record ReportRow(String pastryId, String pastryName, String categoryName, double costPrice,
                            int opening, int received, int sold, int disposed, int adjusted, int closing,
                            double disposedValue, double closingValue) {}

    public record StockReport(LocalDate from, LocalDate to, int opening, int received, int sold, int disposed,
                              int adjusted, int closing, double disposedValue, double closingValue,
                              List<ReportRow> rows) {}

    public record CardLine(LocalDateTime time, String type, String reference, String note,
                           int quantityIn, int quantityOut, int balance) {}

    public record StockCard(String pastryId, String pastryName, LocalDate from, LocalDate to,
                            int opening, int totalIn, int totalOut, int closing, List<CardLine> lines) {}

    record Movement(String pastryId, LocalDateTime time, String type, int quantity, String reference, String note) {}

    // ======================== 1. DỰ BÁO NHU CẦU ========================

    @Transactional(readOnly = true)
    public ForecastResponse forecast(int windowDays) {
        int n = Math.max(7, Math.min(windowDays, 60));
        LocalDate today = LocalDate.now();
        LocalDate tomorrow = today.plusDays(1);
        LocalDate start = today.minusDays(n); // n ngày đầy đủ gần nhất, không tính hôm nay (chưa hết ngày)

        Map<String, int[]> daily = dailySales(start, today, n);
        Map<String, Integer> usable = usableStockOn(tomorrow.atStartOfDay());
        Map<String, Boolean> pending = pendingProductionRequests();

        List<ForecastItem> items = new ArrayList<>();
        for (Pastry p : pastryRepository.findAll()) {
            if (p.getStatus() == PastryStatus.DISCONTINUED) {
                continue;
            }
            int[] sales = daily.getOrDefault(p.getId(), new int[n]);
            items.add(buildForecast(p, sales, start, tomorrow, usable.getOrDefault(p.getId(), 0),
                    pending.getOrDefault(p.getId(), false)));
        }
        items.sort(Comparator.comparingInt(ForecastItem::suggestedQuantity).reversed()
                .thenComparing(Comparator.comparingDouble(ForecastItem::forecastTomorrow).reversed()));

        int totalSuggested = items.stream().mapToInt(ForecastItem::suggestedQuantity).sum();
        int need = (int) items.stream().filter(i -> i.suggestedQuantity() > 0).count();
        int over = (int) items.stream().filter(i -> "OVERSTOCK".equals(i.level())).count();
        return new ForecastResponse(n,
                "Trung bình động có trọng số " + n + " ngày × hệ số theo thứ trong tuần",
                tomorrow, weekdayVi(tomorrow.getDayOfWeek()), totalSuggested, need, over, items);
    }

    private ForecastItem buildForecast(Pastry p, int[] sales, LocalDate start, LocalDate target,
                                       int usableStock, boolean pendingRequest) {
        int n = sales.length;
        // Trung bình động có trọng số: ngày càng gần hôm nay trọng số càng lớn (1..n)
        double weighted = 0, weightSum = 0, total = 0;
        for (int i = 0; i < n; i++) {
            weighted += sales[i] * (i + 1);
            weightSum += i + 1;
            total += sales[i];
        }
        double wma = weightSum == 0 ? 0 : weighted / weightSum;
        double mean = total / n;

        // Hệ số theo thứ: trung bình các ngày cùng thứ với ngày dự báo / trung bình chung (giới hạn 0.5 – 2)
        double sameDay = 0;
        int sameCount = 0;
        for (int i = 0; i < n; i++) {
            if (start.plusDays(i).getDayOfWeek() == target.getDayOfWeek()) {
                sameDay += sales[i];
                sameCount++;
            }
        }
        double factor = 1.0;
        if (mean > 0 && sameCount > 0) {
            factor = Math.max(0.5, Math.min(2.0, (sameDay / sameCount) / mean));
        }
        double forecast = round1(wma * factor);

        int last7 = 0, prev7 = 0;
        for (int i = 0; i < n; i++) {
            if (i >= n - 7) last7 += sales[i];
            else if (i >= n - 14) prev7 += sales[i];
        }
        Double trend = prev7 == 0 ? null : round1((last7 - prev7) * 100.0 / prev7);

        int shelf = p.getShelfLifeDays() == null || p.getShelfLifeDays() <= 0 ? 2 : p.getShelfLifeDays();
        int cover = Math.min(shelf, MAX_COVER_DAYS);
        int targetStock = (int) Math.ceil(forecast * cover * SAFETY_FACTOR);
        int suggested = Math.max(0, targetStock - usableStock);

        String level;
        String advice;
        if (forecast == 0 && usableStock == 0) {
            level = "NO_DATA";
            advice = "Chưa có lượng bán gần đây – sản xuất theo kế hoạch thủ công.";
        } else if (suggested > 0) {
            level = "PRODUCE";
            advice = "Nên làm thêm " + suggested + " cái để đủ bán " + cover + " ngày (dự báo "
                    + forecast + "/ngày, đang còn " + usableStock + ").";
        } else if (forecast > 0 && usableStock > Math.ceil(forecast * shelf)) {
            level = "OVERSTOCK";
            advice = "Tồn " + usableStock + " vượt lượng bán được trong " + shelf
                    + " ngày hạn dùng – tạm ngưng sản xuất, cân nhắc khuyến mãi.";
        } else {
            level = "OK";
            advice = "Tồn kho đủ cho nhu cầu dự báo.";
        }

        return new ForecastItem(p.getId(), p.getName(),
                p.getCategory() != null ? p.getCategory().getName() : null, p.getImageUrl(),
                p.getPrice() == null ? 0 : p.getPrice(), shelf, last7, prev7, trend,
                round1(mean), round2(factor), forecast, usableStock, cover, targetStock, suggested,
                level, advice, pendingRequest);
    }

    @Transactional
    public void requestProduction(String pastryId, int quantity) {
        Pastry pastry = pastryRepository.findById(pastryId).orElseThrow(() -> new AppException(HttpCode.NOT_FOUND));
        if (warehouseNotificationRepository.existsByPastryIdAndTypeAndAcknowledgedIsFalse(
                pastryId, WarehouseAlertType.PRODUCTION_REQUEST)) {
            throw new RuntimeException("Bánh này đã có yêu cầu sản xuất đang chờ bếp xử lý.");
        }
        WarehouseNotification n = new WarehouseNotification();
        n.setType(WarehouseAlertType.PRODUCTION_REQUEST);
        n.setPastryId(pastry.getId());
        n.setPastryName(pastry.getName());
        n.setMessage("Đề xuất sản xuất (dự báo): làm thêm " + quantity + " " + pastry.getName()
                + " (tồn hiện tại: " + pastry.getStockQuantity() + ").");
        n.setAcknowledged(false);
        n.setCreatedAt(LocalDateTime.now());
        warehouseNotificationRepository.save(n);
    }

    // ======================== 2. LÔ CẬN HẠN ========================

    @Transactional(readOnly = true)
    public NearExpiryResponse nearExpiry(int hours) {
        int h = Math.max(1, Math.min(hours, 72));
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime limit = now.plusHours(h);

        Map<String, Double> dailyForecast = new HashMap<>();
        for (ForecastItem f : forecast(14).items()) {
            dailyForecast.put(f.pastryId(), f.forecastTomorrow());
        }
        Map<String, Double> cost = costPrices();

        // Gom các lô còn hạn theo bánh, xét theo FEFO: lô hết hạn sớm được bán trước
        Map<String, List<PastryBatch>> byPastry = new HashMap<>();
        for (PastryBatch b : pastryBatchRepository.findByQuantityRemainingGreaterThan(0)) {
            if (b.getPastry() == null || b.getExpiryDate() == null || b.getExpiryDate().isBefore(now)) {
                continue;
            }
            byPastry.computeIfAbsent(b.getPastry().getId(), k -> new ArrayList<>()).add(b);
        }

        List<NearExpiryItem> items = new ArrayList<>();
        for (List<PastryBatch> batches : byPastry.values()) {
            batches.sort(Comparator.comparing(PastryBatch::getExpiryDate));
            int before = 0;
            for (PastryBatch b : batches) {
                int remaining = b.getQuantityRemaining();
                if (!b.getExpiryDate().isAfter(limit)) {
                    Pastry p = b.getPastry();
                    double hoursLeft = Duration.between(now, b.getExpiryDate()).toMinutes() / 60.0;
                    double perHour = dailyForecast.getOrDefault(p.getId(), 0.0) / 24.0;
                    double expected = perHour * hoursLeft;
                    // Phần bán được của lô này = lượng bán dự kiến trừ đi phần dành cho các lô hết hạn trước nó
                    int sellable = (int) Math.max(0, Math.min(remaining, Math.floor(expected - before)));
                    int unsold = remaining - sellable;
                    double price = p.getPrice() == null ? 0 : p.getPrice();
                    double costPrice = cost.getOrDefault(p.getId(), 0.0);

                    String severity;
                    String suggestion;
                    if (unsold == 0) {
                        severity = "LOW";
                        suggestion = "Dự kiến bán hết trước hạn – giữ nguyên giá, ưu tiên bày phía trước.";
                    } else if (hoursLeft <= 6) {
                        severity = "HIGH";
                        suggestion = "Còn dưới 6 giờ: giảm giá 50% ngay hoặc chuẩn bị hủy " + unsold + " cái.";
                    } else if (unsold <= remaining / 2.0) {
                        severity = "MEDIUM";
                        suggestion = "Có thể dư " + unsold + " cái: giảm giá 20% hoặc tặng kèm đơn hàng.";
                    } else {
                        severity = "HIGH";
                        suggestion = "Dư nhiều (" + unsold + "/" + remaining + "): giảm giá 30–50%, cân nhắc giảm sản xuất mẻ sau.";
                    }
                    items.add(new NearExpiryItem(b.getId(), p.getId(), p.getName(), p.getImageUrl(),
                            b.getProducedAt(), b.getExpiryDate(), round1(hoursLeft), remaining, round1(expected),
                            unsold, price, costPrice, unsold * price, unsold * costPrice, severity, suggestion));
                }
                before += remaining;
            }
        }
        items.sort(Comparator.comparing(NearExpiryItem::expiryDate));
        return new NearExpiryResponse(h, items.size(),
                items.stream().mapToInt(NearExpiryItem::quantityRemaining).sum(),
                items.stream().mapToInt(NearExpiryItem::estimatedUnsold).sum(),
                items.stream().mapToDouble(NearExpiryItem::costAtRisk).sum(),
                items.stream().mapToDouble(NearExpiryItem::revenueAtRisk).sum(),
                items);
    }

    /** Hủy toàn bộ phần còn lại của một lô (cận hạn / hỏng) và ghi nhận hao hụt. */
    @Transactional
    public int disposeBatch(String batchId, String reason) {
        PastryBatch batch = pastryBatchRepository.findById(batchId)
                .orElseThrow(() -> new AppException(HttpCode.NOT_FOUND));
        int qty = batch.getQuantityRemaining();
        if (qty <= 0) {
            throw new RuntimeException("Lô này đã hết hàng, không còn gì để hủy.");
        }
        Pastry pastry = batch.getPastry();
        batch.setQuantityRemaining(0);
        pastryBatchRepository.save(batch);

        int oldStock = pastry.getStockQuantity();
        int newStock = Math.max(0, oldStock - qty);
        pastry.setStockQuantity(newStock);
        if (newStock <= 0 && pastry.getStatus() != PastryStatus.DISCONTINUED) {
            pastry.setStatus(PastryStatus.OUT_OF_STOCK);
        }
        pastryRepository.save(pastry);

        StockAdjustment adj = new StockAdjustment();
        adj.setProduct(pastry);
        adj.setOldQuantity(oldStock);
        adj.setNewQuantity(newStock);
        String note = reason == null || reason.isBlank() ? "cận hạn, không bán kịp" : reason.trim();
        adj.setReason(WarehouseInventoryServiceImpl.DISPOSAL_PREFIX + " Hủy lô HSD "
                + batch.getExpiryDate().format(DT) + ": " + note);
        adj.setAdjustedBy(currentUserOrNull());
        adj.setAdjustedAt(LocalDateTime.now());
        stockAdjustmentRepository.save(adj);
        return qty;
    }

    // ======================== 3. XUẤT – NHẬP – TỒN & THẺ KHO ========================

    @Transactional(readOnly = true)
    public StockReport stockReport(LocalDate from, LocalDate to) {
        LocalDateTime fromTime = from.atStartOfDay();
        LocalDateTime toTime = to.plusDays(1).atStartOfDay();
        List<Movement> movements = movementsSince(null, fromTime);
        Map<String, Double> cost = costPrices();

        List<ReportRow> rows = new ArrayList<>();
        for (Pastry p : pastryRepository.findAll()) {
            int received = 0, sold = 0, disposed = 0, adjusted = 0, after = 0;
            for (Movement m : movements) {
                if (!m.pastryId().equals(p.getId())) continue;
                if (!m.time().isBefore(toTime)) {
                    after += m.quantity();
                    continue;
                }
                switch (m.type()) {
                    case "NHAP" -> received += m.quantity();
                    case "BAN" -> sold += -m.quantity();
                    case "HUY" -> disposed += -m.quantity();
                    default -> adjusted += m.quantity();
                }
            }
            // Neo theo tồn thực tế hiện tại rồi tính ngược về đầu kỳ
            int closing = p.getStockQuantity() - after;
            int opening = closing - received + sold + disposed - adjusted;
            if (opening == 0 && received == 0 && sold == 0 && disposed == 0 && adjusted == 0 && closing == 0) {
                continue;
            }
            double c = cost.getOrDefault(p.getId(), 0.0);
            rows.add(new ReportRow(p.getId(), p.getName(), p.getCategory() != null ? p.getCategory().getName() : null,
                    c, opening, received, sold, disposed, adjusted, closing, disposed * c, closing * c));
        }
        rows.sort(Comparator.comparing(ReportRow::pastryName, Comparator.nullsLast(String::compareTo)));
        return new StockReport(from, to,
                rows.stream().mapToInt(ReportRow::opening).sum(),
                rows.stream().mapToInt(ReportRow::received).sum(),
                rows.stream().mapToInt(ReportRow::sold).sum(),
                rows.stream().mapToInt(ReportRow::disposed).sum(),
                rows.stream().mapToInt(ReportRow::adjusted).sum(),
                rows.stream().mapToInt(ReportRow::closing).sum(),
                rows.stream().mapToDouble(ReportRow::disposedValue).sum(),
                rows.stream().mapToDouble(ReportRow::closingValue).sum(),
                rows);
    }

    @Transactional(readOnly = true)
    public StockCard stockCard(String pastryId, LocalDate from, LocalDate to) {
        Pastry p = pastryRepository.findById(pastryId).orElseThrow(() -> new AppException(HttpCode.NOT_FOUND));
        LocalDateTime fromTime = from.atStartOfDay();
        LocalDateTime toTime = to.plusDays(1).atStartOfDay();
        List<Movement> movements = movementsSince(pastryId, fromTime);
        movements.sort(Comparator.comparing(Movement::time));

        int inPeriod = 0, after = 0;
        for (Movement m : movements) {
            if (m.time().isBefore(toTime)) inPeriod += m.quantity();
            else after += m.quantity();
        }
        int closing = p.getStockQuantity() - after;
        int balance = closing - inPeriod;
        int opening = balance;

        List<CardLine> lines = new ArrayList<>();
        int totalIn = 0, totalOut = 0;
        for (Movement m : movements) {
            if (!m.time().isBefore(toTime)) break;
            balance += m.quantity();
            int qIn = Math.max(0, m.quantity());
            int qOut = Math.max(0, -m.quantity());
            totalIn += qIn;
            totalOut += qOut;
            lines.add(new CardLine(m.time(), typeVi(m.type()), m.reference(), m.note(), qIn, qOut, balance));
        }
        return new StockCard(p.getId(), p.getName(), from, to, opening, totalIn, totalOut, closing, lines);
    }

    // ======================== Helpers ========================

    /** Mảng lượng bán theo ngày (index 0 = ngày start) của từng bánh, bỏ qua đơn đã hủy. */
    private Map<String, int[]> dailySales(LocalDate start, LocalDate endExclusive, int n) {
        List<Object[]> rows = entityManager.createQuery(
                        "select od.pastry.id, o.ngayDatHang, od.soLuong from OrderDetail od join od.order o "
                                + "where o.ngayDatHang >= :from and o.ngayDatHang < :to and o.trangThai <> :cancel",
                        Object[].class)
                .setParameter("from", start.atStartOfDay())
                .setParameter("to", endExclusive.atStartOfDay())
                .setParameter("cancel", TrangThaiDH.CANCELLED)
                .getResultList();
        Map<String, int[]> result = new HashMap<>();
        for (Object[] r : rows) {
            if (r[0] == null || r[1] == null) continue;
            int idx = (int) (((LocalDateTime) r[1]).toLocalDate().toEpochDay() - start.toEpochDay());
            if (idx < 0 || idx >= n) continue;
            result.computeIfAbsent((String) r[0], k -> new int[n])[idx] += ((Number) r[2]).intValue();
        }
        return result;
    }

    /** Tồn còn dùng được tại thời điểm `at` (chỉ tính lô chưa hết hạn). */
    private Map<String, Integer> usableStockOn(LocalDateTime at) {
        Map<String, Integer> result = new HashMap<>();
        Map<String, Boolean> hasBatch = new HashMap<>();
        for (PastryBatch b : pastryBatchRepository.findByQuantityRemainingGreaterThan(0)) {
            if (b.getPastry() == null) continue;
            hasBatch.put(b.getPastry().getId(), true);
            if (b.getExpiryDate() == null || b.getExpiryDate().isAfter(at)) {
                result.merge(b.getPastry().getId(), b.getQuantityRemaining(), Integer::sum);
            }
        }
        // Bánh nhập trước khi có quản lý lô: dùng tồn kho tổng
        for (Pastry p : pastryRepository.findAll()) {
            if (!hasBatch.containsKey(p.getId())) {
                result.put(p.getId(), Math.max(0, p.getStockQuantity()));
            } else {
                result.put(p.getId(), Math.min(result.getOrDefault(p.getId(), 0), Math.max(0, p.getStockQuantity())));
            }
        }
        return result;
    }

    private Map<String, Boolean> pendingProductionRequests() {
        Map<String, Boolean> result = new HashMap<>();
        for (WarehouseNotification n : warehouseNotificationRepository.findAll()) {
            if (!n.isAcknowledged() && n.getType() == WarehouseAlertType.PRODUCTION_REQUEST && n.getPastryId() != null) {
                result.put(n.getPastryId(), true);
            }
        }
        return result;
    }

    /** Giá vốn bình quân từ các phiếu nhập (bếp nội bộ). */
    private Map<String, Double> costPrices() {
        Map<String, Double> result = new HashMap<>();
        for (Object[] r : entityManager.createQuery(
                "select d.product.id, sum(d.importPrice * d.quantity), sum(d.quantity) "
                        + "from InventoryReceiptDetail d group by d.product.id", Object[].class).getResultList()) {
            double qty = r[2] == null ? 0 : ((Number) r[2]).doubleValue();
            if (qty > 0 && r[1] != null) {
                result.put((String) r[0], round1(((Number) r[1]).doubleValue() / qty));
            }
        }
        return result;
    }

    /** Mọi biến động kho kể từ `from`: nhập (+), bán (−), hủy (−), điều chỉnh (±). */
    private List<Movement> movementsSince(String pastryId, LocalDateTime from) {
        List<Movement> list = new ArrayList<>();
        String filterReceipt = pastryId == null ? "" : " and d.product.id = :pid";
        var q1 = entityManager.createQuery("select d.product.id, r.importDate, d.quantity, r.receiptCode "
                + "from InventoryReceiptDetail d join d.receipt r where r.importDate >= :from" + filterReceipt, Object[].class)
                .setParameter("from", from);
        if (pastryId != null) q1.setParameter("pid", pastryId);
        for (Object[] r : q1.getResultList()) {
            if (r[1] == null) continue;
            list.add(new Movement((String) r[0], (LocalDateTime) r[1], "NHAP", ((Number) r[2]).intValue(),
                    (String) r[3], "Nhập bánh ra lò"));
        }

        String filterOrder = pastryId == null ? "" : " and od.pastry.id = :pid";
        var q2 = entityManager.createQuery("select od.pastry.id, o.ngayDatHang, od.soLuong, o.id "
                + "from OrderDetail od join od.order o where o.ngayDatHang >= :from and o.trangThai <> :cancel"
                + filterOrder, Object[].class)
                .setParameter("from", from)
                .setParameter("cancel", TrangThaiDH.CANCELLED);
        if (pastryId != null) q2.setParameter("pid", pastryId);
        for (Object[] r : q2.getResultList()) {
            if (r[0] == null || r[1] == null) continue;
            String orderId = (String) r[3];
            list.add(new Movement((String) r[0], (LocalDateTime) r[1], "BAN", -((Number) r[2]).intValue(),
                    "#" + (orderId.length() > 8 ? orderId.substring(0, 8).toUpperCase() : orderId), "Xuất bán theo đơn"));
        }

        String filterAdj = pastryId == null ? "" : " and a.product.id = :pid";
        var q3 = entityManager.createQuery("select a.product.id, a.adjustedAt, a.oldQuantity, a.newQuantity, a.reason "
                + "from StockAdjustment a where a.adjustedAt >= :from" + filterAdj, Object[].class)
                .setParameter("from", from);
        if (pastryId != null) q3.setParameter("pid", pastryId);
        for (Object[] r : q3.getResultList()) {
            if (r[1] == null) continue;
            int delta = ((Number) r[3]).intValue() - ((Number) r[2]).intValue();
            String reason = r[4] == null ? "" : (String) r[4];
            boolean disposal = reason.startsWith(WarehouseInventoryServiceImpl.DISPOSAL_PREFIX);
            list.add(new Movement((String) r[0], (LocalDateTime) r[1], disposal ? "HUY" : "DIEU_CHINH", delta,
                    disposal ? "Phiếu hủy" : "Phiếu điều chỉnh",
                    disposal ? reason.substring(WarehouseInventoryServiceImpl.DISPOSAL_PREFIX.length()).trim() : reason));
        }
        return list;
    }

    private String typeVi(String type) {
        return switch (type) {
            case "NHAP" -> "Nhập kho";
            case "BAN" -> "Xuất bán";
            case "HUY" -> "Hủy hàng";
            default -> "Điều chỉnh";
        };
    }

    private String weekdayVi(DayOfWeek d) {
        return switch (d) {
            case MONDAY -> "Thứ Hai";
            case TUESDAY -> "Thứ Ba";
            case WEDNESDAY -> "Thứ Tư";
            case THURSDAY -> "Thứ Năm";
            case FRIDAY -> "Thứ Sáu";
            case SATURDAY -> "Thứ Bảy";
            case SUNDAY -> "Chủ Nhật";
        };
    }

    private iuh.fit.se.entities.User currentUserOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return null;
        AccountCredential acc = accountCredentialRepository.findByCredential(auth.getName());
        return acc == null ? null : acc.getUser();
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
