package com.xdp.inv.serial.domain;

/** Trang thai tong hop de van hanh theo doi mot serial trong suot vong doi. */
public enum SerialLifecycleStatus {
    PRE_REGISTERED,
    PENDING_RECEIPT,
    IN_STOCK,
    RESERVED,
    OUT_OF_STOCK,
    CANCELLED,
    INCONSISTENT
}
