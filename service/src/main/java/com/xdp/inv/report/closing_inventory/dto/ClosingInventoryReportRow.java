package com.xdp.inv.report.closing_inventory.dto;

import java.math.BigDecimal;

public record ClosingInventoryReportRow(
        Long siteId,

        String siteCode,

        String siteName,

        Long warehouseId,

        String warehouseCode,

        String warehouseName,

        String warehouseType,

        Long itemId,

        String itemCode,

        String itemName,

        Long goodsTypeId,

        String goodsTypeCode,

        String goodsTypeName,

        Long goodsGroupId,

        String goodsGroupCode,

        String goodsGroupName,

        String pricingMethod,

        String unit,

        String unitName,

        BigDecimal closingQty,

        BigDecimal closingAmount,

        BigDecimal averageCost,

        BigDecimal rawWarehouseAmount,

        BigDecimal valuationAdjustment
) {}
