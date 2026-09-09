package com.xdp.inv.serial.domain;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants.BusinessType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;

import java.util.Optional;

/**
 * Nhom nghiep vu dung de chon Strategy/Handler serial.
 * Ten operation dung truc tiep ma transaction GR, GI va TRANSFER de caller,
 * dispatcher, handler va tai lieu cung mot ngon ngu nghiep vu.
 */
public enum SerialOperation {
    GR,
    GI,
    GI_RET,
    TRANSFER;

    public static Optional<SerialOperation> fromTransaction(String transaction) {
        if (transaction == null || transaction.isBlank()) {
            return Optional.empty();
        }
        if (BusinessType.GR.getValue().equalsIgnoreCase(transaction)) {
            return Optional.of(GR);
        }
        if (BusinessType.GI.getValue().equalsIgnoreCase(transaction)) {
            return Optional.of(GI);
        }
        if (BusinessType.TRANSFER.getValue().equalsIgnoreCase(transaction)) {
            return Optional.of(TRANSFER);
        }
        return Optional.empty();
    }

    /**
     * Xac dinh operation theo ca nhom giao dich va loai chung tu chi tiet.
     * GI_RET luu transaction=GI nen phai uu tien transType de khong vao nham GI.
     */
    public static Optional<SerialOperation> fromDocumentTypes(
            String transaction,
            String transType
    ) {
        if (TransactionType.GI_RET.getValue().equalsIgnoreCase(transType)) {
            return Optional.of(GI_RET);
        }
        return fromTransaction(transaction);
    }
}
