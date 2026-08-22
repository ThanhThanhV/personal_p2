package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Một lot_transaction của giao dịch xuất, join lot_master qua lot_id")
public record GoodsIssueLotDetail(
        Long lotTransactionId,
        Long lotId,
        String lotCode,
        Long siteId,
        String siteCode,
        String siteName,
        Long warehouseId,
        String warehouseCode,
        String warehouseName,
        Long locationId,
        String locationCode,
        String locationName,
        String unit,
        BigDecimal quantity,
        BigDecimal unitCost,
        BigDecimal amount
) { }
