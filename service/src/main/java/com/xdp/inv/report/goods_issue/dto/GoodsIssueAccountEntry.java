package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Một dòng hạch toán gắn trực tiếp với inv_transaction")
public record GoodsIssueAccountEntry(
        Long accountingId,
        String accountCode,
        String segmentId,
        String refType,
        BigDecimal amount,
        String description
) { }
