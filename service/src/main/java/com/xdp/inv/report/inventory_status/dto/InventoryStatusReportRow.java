package com.xdp.inv.report.inventory_status.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Trạng thái số lượng tồn của một hàng hóa tại một kho trong kỳ")
public record InventoryStatusReportRow(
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

        String unit,

        String unitName,

        BigDecimal openingStock,

        BigDecimal inboundDuringPeriod,

        BigDecimal outboundDuringPeriod,

        BigDecimal endingInventory
) {}
