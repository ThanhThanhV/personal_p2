package com.xdp.inv.dto.response;

import com.xdp.inv.dto.report.projection.WarehouseMonthlyAggregateProjection;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;

@Schema(description = "Tổng nhập-xuất-tồn của một tháng theo bộ lọc ID")
public record WarehouseMonthlyAggregateResponse(
        LocalDate monthDate,
        BigDecimal openingQty,
        BigDecimal openingAmount,
        BigDecimal importQty,
        BigDecimal importAmount,
        BigDecimal exportQty,
        BigDecimal exportAmount,
        BigDecimal closingQty,
        BigDecimal closingAmount
) {
    public static WarehouseMonthlyAggregateResponse from(WarehouseMonthlyAggregateProjection value) {
        return new WarehouseMonthlyAggregateResponse(
                value.getMonthDate(), value.getOpeningQty(), value.getOpeningAmount(),
                value.getImportQty(), value.getImportAmount(), value.getExportQty(),
                value.getExportAmount(), value.getClosingQty(), value.getClosingAmount());
    }
}
