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
    iuh.fit.se.services.WarehouseInventoryService warehouseInventoryService;

    /** Số ngày tồn kho tối đa muốn giữ (bánh tươi không nên làm dư quá 2 ngày bán). */
    static final int MAX_COVER_DAYS = 2;
    /** Hệ số an toàn cộng thêm vào dự báo. */
    static final double SAFETY_FACTOR = 1.2;
    static final java.util.Locale VI = java.util.Locale.forLanguageTag("vi-VN");
    static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("dd/MM HH:mm");
    /** Đơn không tính là đã bán: đã hủy, hoặc đang chờ hoàn tiền (hàng đã trả về kho / chưa từng xuất). */
    static final List<TrangThaiDH> NOT_SOLD = List.of(TrangThaiDH.CANCELLED, TrangThaiDH.REFUND_PENDING);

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
                                 String severity, String suggestion,
                                 int suggestedDiscount, Integer activeDiscount, boolean discountOnThisBatch) {}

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

        // Lấy tối thiểu 14 ngày để cột "7 ngày gần nhất / so với 7 ngày trước" luôn đủ dữ liệu,
        // còn dự báo chỉ dùng n ngày cuối theo lựa chọn của người dùng.
        int fetch = Math.max(n, 14);
        Map<String, int[]> daily = dailySales(today.minusDays(fetch), today, fetch);
        Map<String, Integer> usable = usableStockOn(tomorrow.atStartOfDay());
        Map<String, Boolean> pending = pendingProductionRequests();

        List<ForecastItem> items = new ArrayList<>();
        for (Pastry p : pastryRepository.findAll()) {
            if (p.getStatus() == PastryStatus.DISCONTINUED) {
                continue;
            }
            int[] all = daily.getOrDefault(p.getId(), new int[fetch]);
            int[] sales = java.util.Arrays.copyOfRange(all, fetch - n, fetch);
            items.add(buildForecast(p, sales, all, start, tomorrow, usable.getOrDefault(p.getId(), 0),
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

    private ForecastItem buildForecast(Pastry p, int[] sales, int[] last14, LocalDate start, LocalDate target,
                                       int usableStock, boolean pendingRequest) {
        int n = sales.length;
        double mean = mean(sales);
        double factor = weekdayFactor(sales, start, target.getDayOfWeek());
        double forecast = forecastValue(sales, start, target);

        // Luôn so 7 ngày gần nhất với 7 ngày liền trước (độc lập với cửa sổ dự báo n)
        int m = last14.length;
        int last7 = 0, prev7 = 0;
        for (int i = 0; i < m; i++) {
            if (i >= m - 7) last7 += last14[i];
            else if (i >= m - 14) prev7 += last14[i];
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

    // ---------- Công thức dự báo (hàm thuần, dùng chung cho dự báo thật và backtest) ----------

    static double mean(int[] sales) {
        if (sales.length == 0) return 0;
        double total = 0;
        for (int v : sales) total += v;
        return total / sales.length;
    }

    /** Trung bình động có trọng số: ngày thứ i (1 = xa nhất ... n = hôm qua) có trọng số i. */
    static double weightedMovingAverage(int[] sales) {
        double weighted = 0, weightSum = 0;
        for (int i = 0; i < sales.length; i++) {
            weighted += sales[i] * (i + 1);
            weightSum += i + 1;
        }
        return weightSum == 0 ? 0 : weighted / weightSum;
    }

    /** Hệ số thứ = TB các ngày cùng thứ với ngày dự báo / TB chung, giới hạn trong [0,5 ; 2]. */
    static double weekdayFactor(int[] sales, LocalDate start, DayOfWeek targetDay) {
        double mean = mean(sales);
        double sameDay = 0;
        int sameCount = 0;
        for (int i = 0; i < sales.length; i++) {
            if (start.plusDays(i).getDayOfWeek() == targetDay) {
                sameDay += sales[i];
                sameCount++;
            }
        }
        if (mean <= 0 || sameCount == 0) return 1.0;
        return Math.max(0.5, Math.min(2.0, (sameDay / sameCount) / mean));
    }

    /** Dự báo cho ngày target từ chuỗi bán liên tiếp bắt đầu ở start = WMA × hệ số thứ. */
    static double forecastValue(int[] sales, LocalDate start, LocalDate target) {
        return round1(weightedMovingAverage(sales) * weekdayFactor(sales, start, target.getDayOfWeek()));
    }

    // ---------- Đánh giá sai số dự báo (backtest) ----------

    public record AccuracyItem(String pastryId, String pastryName, int actualTotal,
                               double maeModel, double maeNaive, double maeMa7,
                               Double wapeModel, Double wapeNaive) {}

    public record ForecastAccuracy(int windowDays, int testDays, LocalDate fromDate, LocalDate toDate,
                                   int pastryCount, int points, int actualTotal,
                                   double maeModel, double maeNaive, double maeMa7,
                                   Double wapeModel, Double wapeNaive, Double wapeMa7,
                                   Double mapeModel, Double mapeNaive, Double mapeMa7,
                                   Double improvementVsNaive, Double improvementVsMa7,
                                   String method, String conclusion, List<AccuracyItem> items) {}

    /** Bộ cộng dồn sai số cho một phương pháp. */
    static final class ErrorStats {
        double absSum, actualSum, apeSum;
        int count, apeCount;

        void add(double forecast, int actual) {
            double err = Math.abs(forecast - actual);
            absSum += err;
            actualSum += actual;
            count++;
            if (actual > 0) {
                apeSum += err / actual;
                apeCount++;
            }
        }

        double mae() { return count == 0 ? 0 : absSum / count; }
        Double wape() { return actualSum == 0 ? null : absSum / actualSum * 100; }
        Double mape() { return apeCount == 0 ? null : apeSum / apeCount * 100; }
    }

    /**
     * Backtest "walk-forward": với mỗi ngày D trong testDays ngày gần nhất, chỉ dùng windowDays ngày TRƯỚC D
     * để dự báo D (giống hệt cách hệ thống dự báo ngày mai), rồi so với số bán thực tế của D.
     * So sánh với 2 cách đơn giản: ngây thơ (bán bằng hôm qua) và trung bình 7 ngày.
     * MAE = sai trung bình (cái/ngày/sản phẩm); WAPE = tổng sai / tổng bán thực tế; MAPE = sai % TB (ngày có bán).
     */
    @Transactional(readOnly = true)
    public ForecastAccuracy forecastAccuracy(int windowDays, int testDays) {
        int n = Math.max(7, Math.min(windowDays, 60));
        int t = Math.max(7, Math.min(testDays, 60));
        int total = n + t;
        LocalDate today = LocalDate.now();
        LocalDate start = today.minusDays(total);
        Map<String, int[]> daily = dailySales(start, today, total);

        ErrorStats model = new ErrorStats(), naive = new ErrorStats(), ma7 = new ErrorStats();
        List<AccuracyItem> items = new ArrayList<>();
        for (Pastry p : pastryRepository.findAll()) {
            int[] sales = daily.get(p.getId());
            if (sales == null) continue; // không bán cái nào trong cả giai đoạn -> không có gì để đánh giá
            ErrorStats m = new ErrorStats(), nv = new ErrorStats(), a7 = new ErrorStats();
            int actualTotal = 0;
            for (int d = n; d < total; d++) {
                int[] history = java.util.Arrays.copyOfRange(sales, d - n, d);
                LocalDate target = start.plusDays(d);
                int actual = sales[d];
                double fModel = forecastValue(history, start.plusDays(d - n), target);
                double fNaive = sales[d - 1];
                double fMa7 = mean(java.util.Arrays.copyOfRange(history, n - 7, n));
                m.add(fModel, actual);
                nv.add(fNaive, actual);
                a7.add(fMa7, actual);
                model.add(fModel, actual);
                naive.add(fNaive, actual);
                ma7.add(fMa7, actual);
                actualTotal += actual;
            }
            items.add(new AccuracyItem(p.getId(), p.getName(), actualTotal,
                    round2(m.mae()), round2(nv.mae()), round2(a7.mae()),
                    m.wape() == null ? null : round1(m.wape()), nv.wape() == null ? null : round1(nv.wape())));
        }
        items.sort(Comparator.comparingInt(AccuracyItem::actualTotal).reversed());

        Double impNaive = improvement(model.wape(), naive.wape());
        Double impMa7 = improvement(model.wape(), ma7.wape());
        String conclusion;
        if (model.count == 0 || model.actualSum == 0) {
            conclusion = "Chưa đủ dữ liệu bán trong " + total + " ngày gần nhất để đánh giá.";
        } else {
            conclusion = String.format(VI,
                    "Trong %d ngày kiểm tra, dự báo của hệ thống lệch trung bình %.2f cái/ngày/sản phẩm (WAPE %.1f%%). "
                            + "So với dự báo ngây thơ (bán bằng hôm qua): %s; so với trung bình 7 ngày: %s.",
                    t, model.mae(), model.wape(), describe(impNaive), describe(impMa7));
        }
        return new ForecastAccuracy(n, t, start.plusDays(n), today.minusDays(1), items.size(), model.count,
                (int) model.actualSum,
                round2(model.mae()), round2(naive.mae()), round2(ma7.mae()),
                model.wape() == null ? null : round1(model.wape()),
                naive.wape() == null ? null : round1(naive.wape()),
                ma7.wape() == null ? null : round1(ma7.wape()),
                model.mape() == null ? null : round1(model.mape()),
                naive.mape() == null ? null : round1(naive.mape()),
                ma7.mape() == null ? null : round1(ma7.mape()),
                impNaive, impMa7,
                "Walk-forward: dự báo từng ngày chỉ bằng " + n + " ngày trước đó, so với thực tế",
                conclusion, items);
    }

    /** % giảm sai số (WAPE) của mô hình so với phương pháp đối chứng; dương = tốt hơn. */
    static Double improvement(Double modelWape, Double baselineWape) {
        if (modelWape == null || baselineWape == null || baselineWape == 0) return null;
        return round1((baselineWape - modelWape) / baselineWape * 100);
    }

    private static String describe(Double improvement) {
        if (improvement == null) return "chưa so sánh được";
        return improvement >= 0
                ? String.format(VI, "sai số thấp hơn %.1f%%", improvement)
                : String.format(VI, "sai số cao hơn %.1f%%", -improvement);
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
                    int discount = suggestedDiscount(unsold, remaining, hoursLeft);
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
                        suggestion = "Dư nhiều (" + unsold + "/" + remaining + "): giảm giá 30%, cân nhắc giảm sản xuất mẻ sau.";
                    }
                    items.add(new NearExpiryItem(b.getId(), p.getId(), p.getName(), p.getImageUrl(),
                            b.getProducedAt(), b.getExpiryDate(), round1(hoursLeft), remaining, round1(expected),
                            unsold, price, costPrice, unsold * price, unsold * costPrice, severity, suggestion,
                            discount, p.isDiscountActive() ? p.getDiscountPercent() : null,
                            p.isDiscountActive() && b.getId().equals(p.getDiscountBatchId())));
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

    /** Mức giảm đề xuất: bán hết thì 0; còn ≤ 6 giờ 50%; dư ≤ nửa lô 20%; dư nhiều 30%. */
    static int suggestedDiscount(int unsold, int remaining, double hoursLeft) {
        if (unsold <= 0) return 0;
        if (hoursLeft <= 6) return 50;
        if (unsold <= remaining / 2.0) return 20;
        return 30;
    }

    // ======================== GIẢM GIÁ LÔ CẬN HẠN ========================

    /**
     * Áp giảm giá cho bánh của lô cận hạn. Vì xuất theo FEFO, lô này được bán trước nên phần bán giảm giá
     * chính là hàng của lô này; giảm giá tự hết khi lô bán hết, bị hủy hoặc tới hạn sử dụng.
     */
    @Transactional
    public Pastry applyBatchDiscount(String batchId, int percent) {
        if (percent < 5 || percent > 90) {
            throw new RuntimeException("Mức giảm phải từ 5% đến 90%.");
        }
        PastryBatch batch = pastryBatchRepository.findById(batchId)
                .orElseThrow(() -> new AppException(HttpCode.NOT_FOUND));
        if (batch.getQuantityRemaining() <= 0 || batch.getExpiryDate() == null
                || !batch.getExpiryDate().isAfter(LocalDateTime.now())) {
            throw new RuntimeException("Lô này đã hết hàng hoặc đã hết hạn, không thể giảm giá.");
        }
        Pastry pastry = batch.getPastry();
        pastry.setDiscountPercent(percent);
        pastry.setDiscountUntil(batch.getExpiryDate());
        pastry.setDiscountBatchId(batch.getId());
        return pastryRepository.save(pastry);
    }

    @Transactional
    public void removeDiscount(String pastryId) {
        Pastry pastry = pastryRepository.findById(pastryId).orElseThrow(() -> new AppException(HttpCode.NOT_FOUND));
        pastry.clearDiscount();
        pastryRepository.save(pastry);
    }

    /** Tự áp mức giảm đề xuất cho mọi lô cận hạn có nguy cơ dư (mỗi bánh lấy lô hết hạn sớm nhất). */
    @Transactional
    public int applySuggestedDiscounts(int hours) {
        Map<String, NearExpiryItem> firstPerPastry = new java.util.LinkedHashMap<>();
        for (NearExpiryItem item : nearExpiry(hours).items()) { // đã sắp theo hạn tăng dần
            if (item.suggestedDiscount() > 0) {
                firstPerPastry.putIfAbsent(item.pastryId(), item);
            }
        }
        for (NearExpiryItem item : firstPerPastry.values()) {
            applyBatchDiscount(item.batchId(), item.suggestedDiscount());
        }
        return firstPerPastry.size();
    }

    /** Hủy toàn bộ phần còn lại của một lô (cận hạn / hỏng) và ghi nhận hao hụt. */
    @Transactional
    public int disposeBatch(String batchId, String reason) {
        PastryBatch batch = pastryBatchRepository.findById(batchId)
                .orElseThrow(() -> new AppException(HttpCode.NOT_FOUND));
        Pastry pastry = batch.getPastry();
        warehouseInventoryService.lock(pastry); // chặn đơn hàng đang trừ cùng lô
        entityManager.refresh(batch);
        int qty = batch.getQuantityRemaining();
        if (qty <= 0) {
            throw new RuntimeException("Lô này đã hết hàng, không còn gì để hủy.");
        }
        batch.setQuantityRemaining(0);
        pastryBatchRepository.save(batch);
        if (batch.getId().equals(pastry.getDiscountBatchId())) {
            pastry.clearDiscount();
        }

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
                                + "where o.ngayDatHang >= :from and o.ngayDatHang < :to and o.trangThai not in :excluded",
                        Object[].class)
                .setParameter("from", start.atStartOfDay())
                .setParameter("to", endExclusive.atStartOfDay())
                .setParameter("excluded", NOT_SOLD)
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
                + "from OrderDetail od join od.order o where o.ngayDatHang >= :from and o.trangThai not in :excluded"
                + filterOrder, Object[].class)
                .setParameter("from", from)
                .setParameter("excluded", NOT_SOLD);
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
