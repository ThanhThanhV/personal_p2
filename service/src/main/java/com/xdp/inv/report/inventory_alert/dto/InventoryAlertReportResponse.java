package com.xdp.inv.report.inventory_alert.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.ArraySchema;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "Kết quả phân trang báo cáo báo động tồn kho vật tư")
public record InventoryAlertReportResponse(
        @Schema(description = "Ngày bắt đầu bộ lọc", example = "2026-08-01") LocalDate fromDate,
        @Schema(description = "Ngày chốt tồn, bao gồm toàn bộ ngày", example = "2026-08-20") LocalDate toDate,
        @Schema(description = "Thời điểm cuối lấy dữ liệu phát sinh") Instant dataAsOf,
        @Schema(description = "Tổng số lượng của các dòng cảnh báo") BigDecimal totalQuantity,
        @Schema(description = "Tổng giá trị của các dòng cảnh báo") BigDecimal totalAmount,
        @ArraySchema(schema = @Schema(implementation = InventoryAlertReportRow.class),
                arraySchema = @Schema(description = "Các dòng cảnh báo của trang hiện tại"))
        List<InventoryAlertReportRow> content,
        @Schema(description = "Tổng số dòng sau khi lọc") long totalElements,
        @Schema(description = "Trang hiện tại, bắt đầu từ 0") int page,
        @Schema(description = "Kích thước trang") int size,
        @Schema(description = "Tổng số trang") int totalPages
) {
}
