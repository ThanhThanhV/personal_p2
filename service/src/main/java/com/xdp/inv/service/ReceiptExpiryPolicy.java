package com.xdp.inv.service;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ReceiptExpiryRules;

import java.time.Instant;
import java.util.Map;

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

    /** Chỉ luồng GrSyncHandler nhận GR-PO tính theo ngày chứng từ của nguồn PO. */
    public static void captureFromPurchaseReceipt(InvTransactionDTO line, InvTransactionDTO stored, ItemDTO item,
                                                  Instant transDate, Instant documentDate, boolean allowIncomplete) {
        ReceiptExpiryRules.capture(line, stored, item, transDate, documentDate, allowIncomplete);
    }

    /** Xác minh snapshot nguồn tại biên GrSyncHandler, không chọn ngày tính cho giao dịch Kho. */
    public static void validatePurchaseReceipt(InvTransactionDTO line, Instant transDate, Instant documentDate) {
        ReceiptExpiryRules.validateStored(line, transDate, documentDate);
    }

    public static void validateDates(InvTransactionDTO line, Instant transDate, Instant now) {
        ReceiptExpiryRules.validateDates(line, transDate, now);
    }

    public static void freeze(InvTransactionDTO line) {
        ReceiptExpiryRules.freeze(line);
    }
}
