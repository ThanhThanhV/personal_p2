package com.xdp.inv.serial.domain;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants.BusinessType;

import java.util.Optional;

/**
 * Nhom nghiep vu dung de chon Strategy/Handler serial.
 * Ten operation dung truc tiep ma transaction GR, GI va TRANSFER de caller,
 * dispatcher, handler va tai lieu cung mot ngon ngu nghiep vu.
 */
public enum SerialOperation {
    GR,
    GI,
    TRANSFER,
    ADJUSTMENT_INCREASE,
    ADJUSTMENT_DECREASE,
    INVENTORY_AUDIT,
    CUSTOMER_RETURN,
    SUPPLIER_RETURN,
    VALUATION_ONLY;

    public static Optional<SerialOperation> fromTransactionType(String transactionType) {
        if (transactionType == null || transactionType.isBlank()) {
            return Optional.empty();
        }
        if (BusinessType.GR.getValue().equalsIgnoreCase(transactionType)) {
            return Optional.of(GR);
        }
        if (BusinessType.GI.getValue().equalsIgnoreCase(transactionType)) {
            return Optional.of(GI);
        }
        if (BusinessType.TRANSFER.getValue().equalsIgnoreCase(transactionType)) {
            return Optional.of(TRANSFER);
        }
        return Optional.empty();
    }
}
