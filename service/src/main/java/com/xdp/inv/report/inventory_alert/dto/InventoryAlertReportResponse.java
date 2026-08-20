package com.xdp.inv.report.inventory_alert.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "Kết quả phân trang báo cáo báo động tồn kho vật tư")
public record InventoryAlertReportResponse(
        LocalDate fromDate,
        LocalDate toDate,
        @Schema(description = "Thời điểm cuối lấy dữ liệu phát sinh") Instant dataAsOf,
        @Schema(description = "Tổng số lượng của các dòng cảnh báo") BigDecimal totalQuantity,
        @Schema(description = "Tổng giá trị của các dòng cảnh báo") BigDecimal totalAmount,
        List<InventoryAlertReportRow> content,
        long totalElements,
        int page,
        int size,
        int totalPages
) {
}
