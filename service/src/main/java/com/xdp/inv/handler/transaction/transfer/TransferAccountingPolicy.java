package com.xdp.inv.handler.transaction.transfer;

import java.util.Objects;

/** Quy tắc xác định ranh giới hạch toán của một dòng điều chuyển. */
public final class TransferAccountingPolicy {

    private TransferAccountingPolicy() {
    }

    /**
     * Chỉ điều chuyển khác nhà máy mới làm thay đổi phạm vi kế toán và phải post GL.
     * Điều chuyển giữa kho/vị trí trong cùng nhà máy vẫn ghi nhận tồn, lô và lịch sử
     * nhưng không sinh inv_accounting.
     */
    public static boolean requiresPosting(Long sourceSiteId, Long targetSiteId) {
        return sourceSiteId != null
                && targetSiteId != null
                && !Objects.equals(sourceSiteId, targetSiteId);
    }
}
