package com.xdp.inv.migrate.service.inventory;

import com.xdp.lib.utils.MessageContext;

import java.util.LinkedHashMap;
import java.util.Map;

/** Giữ report có cấu trúc để UI tìm đúng phiếu/hàng/kho, không trả stack trace hoặc SQL. */
public final class InventoryWorkspaceValidationException extends IllegalStateException {

    public static final String CODE = "inventory_migrate_validation_failed";
    private final Map<String, Object> report;

    public InventoryWorkspaceValidationException(Map<String, Object> report) {
        this(report, MessageContext.getMessage(CODE, new Object[]{report.get("totalErrors")}));
    }

    public InventoryWorkspaceValidationException(Map<String, Object> report, String message) {
        super(message);
        this.report = new LinkedHashMap<>(report);
    }

    public Map<String, Object> getReport() {
        return report;
    }
}
