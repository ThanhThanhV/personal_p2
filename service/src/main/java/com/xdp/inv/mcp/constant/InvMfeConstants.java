package com.xdp.inv.mcp.constant;

import java.util.Set;
import java.util.Map;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;

/**
 * Contract link ngắn dùng chung với MCP Center; remote URL/module do MFE Registry quản lý.
 */
public final class InvMfeConstants {
    public static final String PREFIX = "mcpcenter";
    public static final String OPEN_URI = "mfe://open?registryKey=";
    public static final String DEFAULT_OPEN_MODE = "dialog";
    public static final Set<String> OPEN_MODES = Set.of("dialog", "rhs", "inline");
    public static final String GR_DETAIL = "gr-detail";
    public static final String GI_DETAIL = "gi-detail";
    public static final String ADJUST_DETAIL = "adjust-detail";
    public static final String TRANSFER_DETAIL = "transfer-detail";
    public static final Map<String, String> TRANSACTION_LINKS = Map.of(
            TransactionType.GR.getValue(), GR_DETAIL,
            TransactionType.GI.getValue(), GI_DETAIL,
            TransactionType.ADJ_IN.getValue(), ADJUST_DETAIL,
            TransactionType.ADJ_OUT.getValue(), ADJUST_DETAIL,
            TransactionType.TRANSFER.getValue(), TRANSFER_DETAIL);

    private InvMfeConstants() {
    }
}
