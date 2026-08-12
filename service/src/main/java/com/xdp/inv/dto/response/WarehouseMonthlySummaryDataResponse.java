package com.xdp.inv.dto.response;

import com.xdp.inv.model.WarehouseMonthlySummary;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Schema(description = "Dòng tổng hợp nhập-xuất-tồn đã chốt của một bucket trong một tháng")
public record WarehouseMonthlySummaryDataResponse(
        Long id,
        Long companyId,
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
        BigDecimal averageCost,
        Boolean closed,
        Instant closedDate
) {
    public static WarehouseMonthlySummaryDataResponse from(WarehouseMonthlySummary value) {
        return new WarehouseMonthlySummaryDataResponse(
                value.getId(), value.getCompanyId(), value.getMonthDate(), value.getSiteId(),
                value.getWarehouseId(), value.getLocationType(), value.getLocationId(), value.getItemId(),
                value.getUnit(), value.getOpeningQty(), value.getOpeningAmount(), value.getImportQty(),
                value.getImportAmount(), value.getExportQty(), value.getExportAmount(), value.getClosingQty(),
                value.getClosingAmount(), value.getAverageCost(), value.getClosed(), value.getClosedDate());
    }
}
