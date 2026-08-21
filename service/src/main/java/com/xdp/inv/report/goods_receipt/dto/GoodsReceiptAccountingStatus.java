package com.xdp.inv.report.goods_receipt.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Trạng thái cặp Nợ/Có cơ sở của giao dịch")
public enum GoodsReceiptAccountingStatus {
    BALANCED,
    MULTIPLE_ACCOUNTS,
    UNBALANCED,
    MISSING,
    NOT_APPLICABLE
}
