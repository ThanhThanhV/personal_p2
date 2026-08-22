package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Schema(description = "Một phiếu xuất và toàn bộ inv_transaction thuộc phiếu")
public record GoodsIssueReportHeader(
        Long headerId,
        String transaction,
        String transactionType,
        String documentCode,
        String documentNumber,
        String glDocumentNumber,
        Instant documentDate,
        String description,
        Boolean cancellationDocument,
        String canceledDocumentCode,
        Boolean canceled,
        long transactionCount,
        BigDecimal totalQuantity,
        boolean mixedUnits,
        BigDecimal totalAmount,
        List<GoodsIssueReportTransaction> transactions
) { }
