package com.xdp.inv.serial.query;

import com.xdp.inv.serial.domain.SerialLifecycleStatus;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;

/** Quy tac duy nhat de tong hop trang thai vong doi cho API danh sach va chi tiet. */
final class SerialLifecycleResolver {

    private SerialLifecycleResolver() {
    }

    /**
     * Tong hop trang thai ma khong ghi them cot dan xuat vao database.
     *
     * <p>Khong co inventory khong dong nghia da xuat kho. Supplier PRE_REGISTERED
     * va GR DRAFT cung chua co inventory, vi vay phai doi chieu state, source
     * transaction va giao dich ACTIVE cuoi.</p>
     */
    static SerialLifecycleStatus resolve(
            String masterState,
            Long sourceTransactionId,
            boolean inStock,
            boolean reserved,
            String latestActiveTransaction
    ) {
        if (SerialState.REPLACED.getValue().equals(masterState)) {
            return inStock ? SerialLifecycleStatus.INCONSISTENT
                    : SerialLifecycleStatus.REPLACED;
        }
        if (SerialState.CANCELLED.getValue().equals(masterState)) {
            return inStock ? SerialLifecycleStatus.INCONSISTENT
                    : SerialLifecycleStatus.CANCELLED;
        }
        if (SerialState.DRAFT.getValue().equals(masterState)) {
            if (inStock) {
                return SerialLifecycleStatus.INCONSISTENT;
            }
            return sourceTransactionId == null
                    ? SerialLifecycleStatus.PRE_REGISTERED
                    : SerialLifecycleStatus.PENDING_RECEIPT;
        }
        if (!SerialState.ACTIVE.getValue().equals(masterState)) {
            return SerialLifecycleStatus.INCONSISTENT;
        }
        if (inStock) {
            return reserved ? SerialLifecycleStatus.RESERVED
                    : SerialLifecycleStatus.IN_STOCK;
        }
        return isOutbound(latestActiveTransaction)
                ? SerialLifecycleStatus.OUT_OF_STOCK
                : SerialLifecycleStatus.INCONSISTENT;
    }

    private static boolean isOutbound(String transaction) {
        return TransactionType.GI.getValue().equals(transaction)
                || TransactionType.ADJ_OUT.getValue().equals(transaction);
    }
}
