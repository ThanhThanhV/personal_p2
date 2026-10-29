package com.xdp.inv.migrate.service.inventory;

import com.xdp.lib.utils.MessageContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class InventoryRebuildProblems {

    private InventoryRebuildProblems() {
    }

    static InventoryWorkspaceValidationException failure(Map<String, Object> row, String reason,
                                                         Map<String, Object> measurements) {
        Map<String, Object> detail = new LinkedHashMap<>();
        for (String field : List.of("inv_header_id", "header_code", "inv_transaction_id", "lot_transaction_id",
                "item_id", "item_code", "item_name", "site_id", "site_code", "warehouse_id", "warehouse_code",
                "location_id", "location_code", "lot_id", "lot_code", "quantity", "unit",
                "trans_date", "command")) {
            detail.put(field, row.get(field));
        }
        detail.put("reason", reason);
        detail.put("reasonMessage", MessageContext.getMessage(reason));
        detail.putAll(measurements);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("companyId", row.get("company_id"));
        report.put("targetTable", "migrate");
        report.put("readyToMerge", false);
        report.put("totalErrors", 1L);
        report.put("issues", List.of(Map.of("rule", reason, "totalRows", 1L, "truncated", false,
                "details", List.of(detail))));
        return new InventoryWorkspaceValidationException(report);
    }
}
