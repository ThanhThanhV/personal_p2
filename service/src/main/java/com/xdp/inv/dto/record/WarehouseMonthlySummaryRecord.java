package com.xdp.inv.dto.record;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

public record WarehouseMonthlySummaryRecord(
        Long companyId,
        Long siteId,
        Long warehouseId,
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