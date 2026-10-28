package com.xdp.inv.service;

import com.xdp.lib.utils.Constants;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ReceiptExpiryRules;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Cổng dùng bộ quy tắc HSD chung của GR kho và GR mua hàng.
 * Không truy cập DB; caller giữ transaction, khóa Item và ghi snapshot cuối batch.
 */
public final class ReceiptExpiryPolicy {

    public static final String KEY = ReceiptExpiryRules.KEY;
    public static final String ITEM_POLICY = ReceiptExpiryRules.ITEM_POLICY;
    public static final String LEGACY_PRESERVED = ReceiptExpiryRules.LEGACY_PRESERVED;
    public static final String CUTOVER_MIGRATION_ID = ReceiptExpiryRules.CUTOVER_MIGRATION_ID;

    private ReceiptExpiryPolicy() {
    }

    public static Map<?, ?> snapshot(InvTransactionDTO line) {
        return ReceiptExpiryRules.snapshot(line);
    }

    public static void capture(InvTransactionDTO line, InvTransactionDTO stored, ItemDTO item, Instant transDate) {
        // Lưu trực tiếp tại kho yêu cầu đủ ngày theo cấu hình Item.
        ReceiptExpiryRules.capture(line, stored, item, transDate);
    }

    public static void capture(InvTransactionDTO line, InvTransactionDTO stored, ItemDTO item,
                               Instant transDate, boolean allowIncomplete) {
        // GR-PO thủ công được nhận nháp thiếu ngày; dữ liệu đã nhập vẫn phải hợp lệ.
        ReceiptExpiryRules.capture(line, stored, item, transDate, allowIncomplete);
    }

    public static void validateStored(InvTransactionDTO line, Instant transDate) {
        ReceiptExpiryRules.validateStored(line, transDate);
    }

    /**
     * Item server chỉ được truyền cho phiếu đã lưu đang PENDING, không dùng cho sync/nháp mới.
     * Phiếu cũ chưa có policy giữ nguyên ngày/data, không áp lại cấu hình HSD của Item hiện tại.
     * Policy đã tồn tại phải hợp lệ/frozen và là căn cứ duyệt, dù Item hiện tại đã đổi cấu hình.
     */
    public static void validateStoredForApproval(InvTransactionDTO line, Instant transDate, ItemDTO legacyItem) {
        boolean missing = line.getData() == null || !line.getData().containsKey(KEY);
        if (missing && legacyItem != null && legacyItem.getId() != null && legacyItem.getId() > 0
                && Objects.equals(line.getItemId(), legacyItem.getId())
                && Objects.equals(legacyItem.getStatus(), Constants.ENTITY_ACTIVE)) {
            return;
        }
        ReceiptExpiryRules.validateStored(line, transDate);
    }

    public static void validateDates(InvTransactionDTO line, Instant transDate, Instant now) {
        ReceiptExpiryRules.validateDates(line, transDate, now);
    }

    public static void freeze(InvTransactionDTO line) {
        ReceiptExpiryRules.freeze(line);
    }
}
