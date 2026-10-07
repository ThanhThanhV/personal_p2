package com.xdp.inv.report.shift_handover.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Cột sắp xếp cho phép; tie-break theo khóa ID để các trang ổn định")
public enum ShiftHandoverReportSort {
    QUANTITY, AMOUNT, TRANSACTION_DATE, ITEM_CODE, TRANSACTION_CODE
}
