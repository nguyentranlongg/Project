package iuh.fit.se.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** Kiểm thử công thức dự báo, mức giảm giá đề xuất và chỉ số sai số (khớp ví dụ trong báo cáo). */
class ForecastFormulaTest {

    // 7 ngày bán: 2,3,4,3,5,6,5. Ngày bắt đầu 2026-12-07 là thứ Hai -> ngày thứ 6 (index 5) là thứ Bảy.
    static final int[] SALES = {2, 3, 4, 3, 5, 6, 5};
    static final LocalDate START = LocalDate.of(2026, 12, 7);

    @Test
    @DisplayName("Trung bình động có trọng số = 128/28 ≈ 4,57")
    void weightedMovingAverage() {
        assertEquals(128.0 / 28.0, SmartWarehouseService.weightedMovingAverage(SALES), 1e-9);
    }

    @Test
    @DisplayName("Hệ số thứ Bảy = 6 / 4 = 1,5")
    void weekdayFactor() {
        assertEquals(DayOfWeek.MONDAY, START.getDayOfWeek());
        assertEquals(1.5, SmartWarehouseService.weekdayFactor(SALES, START, DayOfWeek.SATURDAY), 1e-9);
    }

    @Test
    @DisplayName("Hệ số thứ bị chặn trong [0,5 ; 2]")
    void weekdayFactorIsClamped() {
        int[] spiky = {0, 0, 0, 0, 0, 70, 0}; // TB chung 10, thứ Bảy 70 -> 7 -> chặn còn 2
        assertEquals(2.0, SmartWarehouseService.weekdayFactor(spiky, START, DayOfWeek.SATURDAY), 1e-9);
        assertEquals(0.5, SmartWarehouseService.weekdayFactor(spiky, START, DayOfWeek.MONDAY), 1e-9);
    }

    @Test
    @DisplayName("Dự báo thứ Bảy = 4,57 × 1,5 ≈ 6,9 cái")
    void forecastValue() {
        LocalDate saturday = LocalDate.of(2026, 12, 19);
        assertEquals(DayOfWeek.SATURDAY, saturday.getDayOfWeek());
        assertEquals(6.9, SmartWarehouseService.forecastValue(SALES, START, saturday), 1e-9);
    }

    @Test
    @DisplayName("Không có lịch sử bán -> dự báo 0, hệ số 1")
    void noHistory() {
        int[] zeros = new int[7];
        assertEquals(0.0, SmartWarehouseService.forecastValue(zeros, START, START.plusDays(7)), 1e-9);
        assertEquals(1.0, SmartWarehouseService.weekdayFactor(zeros, START, DayOfWeek.MONDAY), 1e-9);
    }

    @Test
    @DisplayName("Mức giảm giá đề xuất cho lô cận hạn")
    void suggestedDiscount() {
        assertEquals(0, SmartWarehouseService.suggestedDiscount(0, 20, 10));   // bán hết kịp
        assertEquals(50, SmartWarehouseService.suggestedDiscount(5, 20, 4));   // còn ≤ 6 giờ
        assertEquals(20, SmartWarehouseService.suggestedDiscount(8, 20, 12));  // dư ≤ nửa lô
        assertEquals(30, SmartWarehouseService.suggestedDiscount(15, 20, 12)); // dư nhiều
    }

    @Test
    @DisplayName("MAE / WAPE / MAPE tính đúng")
    void errorStats() {
        SmartWarehouseService.ErrorStats stats = new SmartWarehouseService.ErrorStats();
        stats.add(4, 5);   // sai 1, APE 20%
        stats.add(6, 5);   // sai 1, APE 20%
        stats.add(2, 0);   // sai 2, không tính MAPE
        assertEquals(4.0 / 3, stats.mae(), 1e-9);
        assertEquals(40.0, stats.wape(), 1e-9);   // 4 / 10
        assertEquals(20.0, stats.mape(), 1e-9);
    }

    @Test
    @DisplayName("% cải thiện so với phương pháp đối chứng")
    void improvement() {
        assertEquals(25.0, SmartWarehouseService.improvement(30.0, 40.0), 1e-9);
        assertEquals(-50.0, SmartWarehouseService.improvement(60.0, 40.0), 1e-9);
        assertNull(SmartWarehouseService.improvement(null, 40.0));
    }
}
