package com.xdp.inv.serial.support;

import com.xdp.inv.model.InvTransaction;
import com.xdp.md.sdk.dto.ItemDTO;

/**
 * Quy tac chon nguon serial tu cau hinh Item.
 *
 * <p>Serial chi bat/tat theo Item. Khong dung feature flag cap company vi viec
 * bat/tat lien tuc co the lam dut vong doi va tao du lieu serial khong nhat quan.</p>
 *
 * <p>serialRequired bat/tat quan ly serial. serialSupplierRequired chon nguon
 * serial vat ly; false nghia la he thong tu sinh.</p>
 */
public final class SerialItemPolicy {

    private SerialItemPolicy() {
    }

    public static boolean requiresSerial(ItemDTO item) {
        return item != null && Boolean.TRUE.equals(item.getSerialRequired());
    }

    public static boolean usesSupplierSerial(ItemDTO item) {
        return requiresSerial(item)
                && Boolean.TRUE.equals(item.getSerialSupplierRequired());
    }

    public static boolean usesSystemSerial(ItemDTO item) {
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
