package com.xdp.inv.serial.support;

import com.xdp.inv.model.Item;
import com.xdp.inv.model.InvTransaction;

/**
 * Quy tac chon nguon serial tu cau hinh Item.
 *
 * <p>Serial chi bat/tat theo Item. Khong dung feature flag cap company vi viec
 * bat/tat lien tuc co the lam dut vong doi va tao du lieu serial khong nhat quan.</p>
 *
 * <p>supplierSerialRequired la cau hinh chinh. systemSerial=false duoc giu lam
 * fallback cho du lieu cu da tao truoc khi co cau hinh supplier ro rang.</p>
 */
public final class SerialItemPolicy {

    private SerialItemPolicy() {
    }

    public static boolean requiresSerial(Item item) {
        return item != null && Boolean.TRUE.equals(item.getSerialRequired());
    }

    public static boolean usesSupplierSerial(Item item) {
        return requiresSerial(item)
                && (Boolean.TRUE.equals(item.getSupplierSerialRequired())
                || Boolean.FALSE.equals(item.getSystemSerial()));
    }

    public static boolean usesSystemSerial(Item item) {
        return requiresSerial(item) && !usesSupplierSerial(item);
    }

    /**
     * Doc snapshot cua transaction khi approve. Du lieu cu chua co snapshot chi
     * duoc suy ra tu reservation/history trong DB, khong doc cau hinh Item hien tai.
     */
    public static boolean requiresSerialForExecution(
            InvTransaction transaction,
            boolean legacyTrackedInDatabase
    ) {
        return SerialPolicySnapshot.fromTransaction(transaction)
                .map(SerialPolicySnapshot::required)
                .orElse(legacyTrackedInDatabase);
    }
}
