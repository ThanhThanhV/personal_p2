package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "Một inv_transaction cùng toàn bộ lot_transaction và inv_accounting liên quan")
public record GoodsIssueReportTransaction(
        Long invTransactionId,
        String transactionCode,
        Long itemId,
        String itemCode,
        String itemName,
        Long goodsTypeId,
        String goodsTypeCode,
        String goodsTypeName,
        Long goodsGroupId,
        String goodsGroupCode,
        String goodsGroupName,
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
        BigDecimal requestedQuantity,
        BigDecimal quantity,
        BigDecimal unitCost,
        boolean mixedLotCosts,
        BigDecimal storedAmount,
        BigDecimal amount,
        boolean quantityMatched,
        boolean amountMatched,
        String description,
        List<GoodsIssueAccountEntry> debitAccounts,
        List<GoodsIssueAccountEntry> creditAccounts,
        BigDecimal debitTotal,
        BigDecimal creditTotal,
        GoodsIssueAccountingStatus accountingStatus,
        boolean accountingBalanced,
        List<GoodsIssueLotDetail> lots
) { }
