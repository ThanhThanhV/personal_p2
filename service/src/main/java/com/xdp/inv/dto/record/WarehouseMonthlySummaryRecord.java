package com.xdp.inv.dto.record;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "Kết quả nhập-xuất-tồn của một hàng hóa tại đúng một kho hoặc vị trí")
public record WarehouseMonthlySummaryRecord(
        @Schema(description = "ID công ty") Long companyId,
        @Schema(description = "Kỳ tổng hợp, luôn là ngày đầu tháng của fromDate", example = "2026-08-01") LocalDate monthDate,
        @Schema(description = "Ngày bắt đầu kỳ thực tế", example = "2026-08-01") LocalDate fromDate,
        @Schema(description = "Ngày kết thúc kỳ thực tế", example = "2026-08-31") LocalDate toDate,
        @Schema(description = "ID nhà máy/chi nhánh") Long siteId,
        @Schema(description = "ID kho") Long warehouseId,
        @Schema(description = "Loại bucket tồn: warehouse hoặc loại vị trí") String locationType,
        @Schema(description = "ID vị trí; null là tồn trực tiếp tại kho") Long locationId,
        @Schema(description = "ID hàng hóa") Long itemId,
        @Schema(description = "Đơn vị cơ sở dùng để tổng hợp") String unit,

        @Schema(description = "Số lượng đầu kỳ") BigDecimal openingQty,
        @Schema(description = "Giá trị tồn đầu kỳ") BigDecimal openingAmount,
        @Schema(description = "Tổng số lượng tăng trong kỳ") BigDecimal importQty,
        @Schema(description = "Tổng giá trị tăng trong kỳ") BigDecimal importAmount,
        @Schema(description = "Tổng số lượng giảm trong kỳ") BigDecimal exportQty,
        @Schema(description = "Tổng giá trị giảm trong kỳ") BigDecimal exportAmount,
        @Schema(description = "Số lượng cuối kỳ") BigDecimal closingQty,
        @Schema(description = "Giá trị tồn cuối kỳ") BigDecimal closingAmount,
        @Schema(description = "Giá bình quân của tồn cuối kỳ = closingAmount / closingQty") BigDecimal averageCost
) {
}
