package com.xdp.scm_inv.sdk.dto.pos;

/**
 * Enum định danh từng luồng tích hợp POS.
 * Dùng để phân loại khi cập nhật trạng thái trên DoHeader.
 */
public enum DoField {
    WAREHOUSE,
    INVOICE,
    PAYMENT,
    BOM
}
