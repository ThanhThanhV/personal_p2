package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "Một dòng báo cáo nhập-xuất-tồn theo các chiều người dùng lựa chọn")
public record WarehouseMonthlyReportRow(
        LocalDate monthDate,
        Long siteId,
        Long warehouseId,
        String locationType,
        Long locationId,
        Long itemId,
        String unit,
        BigDecimal openingQty,
        BigDecimal openingAmount,
        BigDecimal importQty,
        BigDecimal importAmount,
        BigDecimal exportQty,
        BigDecimal exportAmount,
        BigDecimal closingQty,
        BigDecimal closingAmount,
        BigDecimal averageCost
) {
}
