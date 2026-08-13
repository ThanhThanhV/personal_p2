package com.xdp.inv.report.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Cột sắp xếp được hỗ trợ bởi báo cáo nhập-xuất-tồn")
public enum InventoryBalanceSort {
    SITE,
    WAREHOUSE,
    LOCATION,
    ITEM_CODE,
    ITEM_NAME,
    OPENING_QTY,
    IMPORT_QTY,
    EXPORT_QTY,
    CLOSING_QTY,
    OPENING_AMOUNT,
    IMPORT_AMOUNT,
    EXPORT_AMOUNT,
    CLOSING_AMOUNT
}
