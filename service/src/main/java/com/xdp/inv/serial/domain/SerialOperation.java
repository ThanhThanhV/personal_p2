package com.xdp.inv.serial.domain;

public enum SerialOperation {
    RECEIPT,
    ISSUE,
    TRANSFER,
    ADJUSTMENT_INCREASE,
    ADJUSTMENT_DECREASE,
    INVENTORY_AUDIT,
    CUSTOMER_RETURN,
    SUPPLIER_RETURN,
    VALUATION_ONLY
}
