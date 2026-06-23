package com.xdp.inv.dto.pos;

/**
 * Các hằng số dùng chung cho luồng POS integration.
 */
public final class PosEventConstants {

    private PosEventConstants() {}

    // ===================== Kafka =====================

    /** Topic duy nhất cho toàn bộ POS events */
    public static final String TOPIC = "erp.pos.do.event";

    // ===================== Event types =====================

    public static final String EVENT_CREATE = "CREATE";
    public static final String EVENT_CANCEL = "CANCEL";

    // ===================== TransType cho InvHeader =====================

    /**
     * Loại giao dịch phiếu xuất kho từ POS.
     * transaction = "GI", transType = "GI-POS"
     */
    public static final String GI_POS_TRANS_TYPE = "GI-POS";

    /** transaction field trên InvHeader */
    public static final String GI_TRANSACTION = "GI";

    /** Application identifier cho các phiếu tạo từ POS */
    public static final String POS_APPLICATION = "pos";

    // ===================== Status =====================

    public static final String INTEGRATION_STATUS_PENDING  = "PENDING";
    public static final String INTEGRATION_STATUS_SUCCESS  = "SUCCESS";
    public static final String INTEGRATION_STATUS_ERROR    = "ERROR";
    public static final String INTEGRATION_STATUS_CANCELLED = "CANCELLED";

    public static final String DO_STATE_DELETE   = "DELETE";

    public static final String GIZA_CODE  = "5018";
    public static final String MELLOW_SIX   = "5020";

    /** Danh sách 4 mã loại hàng hóa không tính kho (FG001, FG002, TPDU001, TPDV001) */
    public static final java.util.Set<String> IGNORED_GOODS_TYPE_CODES = java.util.Set.of("FG001", "FG002", "TPDU001", "TPDV001");
}
