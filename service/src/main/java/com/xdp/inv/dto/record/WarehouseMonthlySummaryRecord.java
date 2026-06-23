package com.xdp.inv.dto.record;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

public record WarehouseMonthlySummaryRecord(
        Long companyId,

        @Deprecated
        Long siteId,

        String siteCode,

        @Deprecated
        Long warehouseId,

        String warehouseCode,

        @Deprecated
        Long locationId,

        String locationCode,

        @Deprecated
        Long itemId,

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