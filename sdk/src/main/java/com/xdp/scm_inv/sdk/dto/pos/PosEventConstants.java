package com.xdp.scm_inv.sdk.dto.pos;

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
    public static final String EVENT_UPDATE = "UPDATE";
    public static final String EVENT_CANCEL = "CANCEL";
    public static final String SYNC_INVOICE = "SYNC_INVOICE";

    // ===================== TransType cho InvHeader =====================

    /**
     * Loại giao dịch phiếu xuất kho từ POS.
     * transaction = "GI", transType = "GI-POS"
     */
    public static final String GI_POS_TRANS_TYPE = "GI-POS";
    public static final String GI_POS_TRANS_CODE = "IN004";

    /** transaction field trên InvHeader */
    public static final String GI_TRANSACTION = "GI";

    /** Application identifier cho các phiếu tạo từ POS */
    public static final String POS_APPLICATION = "pos";

    // ===================== Status =====================

    public static final String STATE_PENDING   = "PENDING";
    public static final String STATE_APPROVED  = "APPROVED";
    public static final String INTEGRATION_STATUS_PENDING   = "PENDING";
    public static final String INTEGRATION_STATUS_SUCCESS   = "SUCCESS";
    public static final String INTEGRATION_STATUS_ERROR     = "ERROR";
    public static final String INTEGRATION_STATUS_CANCELLED = "CANCELLED";

    public static final String DO_STATE_DELETE = "DELETE";

    public static final String GIZA_CODE  = "5018";
    public static final String MELLOW_SIX = "5020";

    /** Danh sách 4 mã loại hàng hóa không tính kho (FG001, FG002, TPDU001, TPDV001) */
    public static final java.util.Set<String> IGNORED_GOODS_TYPE_CODES = java.util.Set.of("FG001", "FG002", "TPDU001", "TPDV001");

    // ===================== BOM flow — TransType / TransCode =====================

    /** Mã loại hàng hóa "Thành phẩm" — xác định item cần xử lý qua luồng BOM */
    public static final java.util.Set<String> FB_GOODS_TYPE_CODE = java.util.Set.of("FG001", "FG002", "TPDU001");

    /** B1: Phiếu xuất NVL cho BOM */
    public static final String GI_BOM_NVL_TRANS_TYPE = "GI-BOM-NVL";

    /** B2: Phiếu nhập kho thành phẩm BOM */
    public static final String GR_BOM_FG_TRANS_TYPE  = "GR-BOM-FG";
    public static final String GR_BOM_FG_TRANS_CODE  = "INV-03";
    public static final String GR_TRANSACTION        = "GR";

    /** B3: Phiếu xuất kho thành phẩm BOM */
    public static final String GI_BOM_FG_TRANS_TYPE  = "GI-BOM-FG";
    public static final String GI_BOM_FG_TRANS_CODE  = "IN005"; // transCode riêng cho B3, cấu hình Nợ 632

    // ===================== Cross-service status update =====================
    /**
     * Topic Kafka để các service khác (invoice, payment, bom) gửi kết quả xử lý
     * về scm-inv-service nhằm cập nhật trạng thái trên DoHeader.
     */
    public static final String STATUS_UPDATE_TOPIC = "erp.pos.status.update";

    /** Event type dùng trong EventRequest.event để route đúng handler */
    public static final String STATUS_UPDATE_EVENT = "PosStatusUpdate";
}
