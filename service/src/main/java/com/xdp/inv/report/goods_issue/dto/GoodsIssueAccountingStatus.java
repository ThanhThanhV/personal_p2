package com.xdp.inv.report.goods_issue.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(
    description = "Trạng thái đối soát Nợ/Có của một inv_transaction",
    allowableValues = {
    "BALANCED",
    "MULTIPLE_ACCOUNTS",
    "UNBALANCED",
    "MISSING",
    "NOT_APPLICABLE"
    })
public enum GoodsIssueAccountingStatus {
    BALANCED,
    MULTIPLE_ACCOUNTS,
    UNBALANCED,
    MISSING,
    NOT_APPLICABLE
}
