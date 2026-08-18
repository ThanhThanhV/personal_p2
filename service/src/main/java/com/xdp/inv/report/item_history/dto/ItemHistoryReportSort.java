package com.xdp.inv.report.item_history.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Cột sắp xếp của báo cáo lịch sử hàng hóa V2")
public enum ItemHistoryReportSort {
    TRANSACTION_DATE,
    QUANTITY,
    AMOUNT,
    ITEM_CODE,
    TRANSACTION_CODE
}
