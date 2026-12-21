package iuh.fit.se.controllers.admin;

import iuh.fit.se.dtos.response.ApiResponse;
import iuh.fit.se.entities.enums.HttpCode;
import iuh.fit.se.services.impl.SmartWarehouseService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

/** API "Kho thông minh": dự báo – đề xuất sản xuất, lô cận hạn, báo cáo xuất nhập tồn & thẻ kho. */
@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("admin/api/v1/smart-warehouse")
public class SmartWarehouseController {
    SmartWarehouseService smartWarehouseService;

    @GetMapping("/forecast")
    ApiResponse<SmartWarehouseService.ForecastResponse> forecast(@RequestParam(defaultValue = "14") int days) {
        return ok(smartWarehouseService.forecast(days));
    }

    @PostMapping("/forecast/{pastryId}/request-production")
    ApiResponse<Boolean> requestProduction(@PathVariable String pastryId, @RequestBody Map<String, Integer> body) {
        int qty = body == null || body.get("quantity") == null ? 0 : body.get("quantity");
        smartWarehouseService.requestProduction(pastryId, qty);
        return ApiResponse.<Boolean>builder().code(HttpCode.OK.getCODE())
                .message("Đã gửi yêu cầu sản xuất " + qty + " cái tới bếp.").data(true).build();
    }

    /** Đánh giá sai số dự báo bằng backtest: MAE / WAPE / MAPE, so với dự báo ngây thơ và TB 7 ngày. */
    @GetMapping("/forecast-accuracy")
    ApiResponse<SmartWarehouseService.ForecastAccuracy> forecastAccuracy(
            @RequestParam(defaultValue = "14") int windowDays,
            @RequestParam(defaultValue = "14") int testDays) {
        return ok(smartWarehouseService.forecastAccuracy(windowDays, testDays));
    }

    @PostMapping("/batches/{batchId}/discount")
    ApiResponse<Boolean> applyDiscount(@PathVariable String batchId, @RequestBody Map<String, Integer> body) {
        int percent = body == null || body.get("percent") == null ? 0 : body.get("percent");
        var pastry = smartWarehouseService.applyBatchDiscount(batchId, percent);
        return ApiResponse.<Boolean>builder().code(HttpCode.OK.getCODE())
                .message("Đã giảm " + percent + "% cho " + pastry.getName() + " đến khi lô hết hàng/hết hạn.")
                .data(true).build();
    }

    @DeleteMapping("/pastries/{pastryId}/discount")
    ApiResponse<Boolean> removeDiscount(@PathVariable String pastryId) {
        smartWarehouseService.removeDiscount(pastryId);
        return ApiResponse.<Boolean>builder().code(HttpCode.OK.getCODE())
                .message("Đã bỏ giảm giá, bánh trở về giá gốc.").data(true).build();
    }

    @PostMapping("/near-expiry/apply-discounts")
    ApiResponse<Integer> applySuggestedDiscounts(@RequestParam(defaultValue = "24") int hours) {
        int count = smartWarehouseService.applySuggestedDiscounts(hours);
        return ApiResponse.<Integer>builder().code(HttpCode.OK.getCODE())
                .message(count == 0 ? "Không có lô nào cần giảm giá." : "Đã tự áp giảm giá đề xuất cho " + count + " sản phẩm.")
                .data(count).build();
    }

    @GetMapping("/near-expiry")
    ApiResponse<SmartWarehouseService.NearExpiryResponse> nearExpiry(@RequestParam(defaultValue = "24") int hours) {
        return ok(smartWarehouseService.nearExpiry(hours));
    }

    @PostMapping("/batches/{batchId}/dispose")
    ApiResponse<Integer> dispose(@PathVariable String batchId, @RequestBody(required = false) Map<String, String> body) {
        int qty = smartWarehouseService.disposeBatch(batchId, body == null ? null : body.get("reason"));
        return ApiResponse.<Integer>builder().code(HttpCode.OK.getCODE())
                .message("Đã hủy " + qty + " cái và ghi nhận hao hụt.").data(qty).build();
    }

    @GetMapping("/stock-report")
    ApiResponse<SmartWarehouseService.StockReport> stockReport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (to.isBefore(from)) throw new RuntimeException("Ngày kết thúc phải sau ngày bắt đầu.");
        return ok(smartWarehouseService.stockReport(from, to));
    }

    @GetMapping("/stock-card/{pastryId}")
    ApiResponse<SmartWarehouseService.StockCard> stockCard(
            @PathVariable String pastryId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ok(smartWarehouseService.stockCard(pastryId, from, to));
    }

    private <T> ApiResponse<T> ok(T data) {
        return ApiResponse.<T>builder().code(HttpCode.OK.getCODE()).message(HttpCode.OK.getMESSAGE()).data(data).build();
    }
}
