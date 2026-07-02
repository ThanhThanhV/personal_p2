package com.xdp.inv.dto.record;

import java.math.BigDecimal;

public record WarehouseMonthlySummaryRecord(
        Long companyId,

        String siteCode,

        String warehouseCode,

        String locationCode,

        String itemCode,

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