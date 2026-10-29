package com.xdp.inv.migrate.service.gr;

import com.xdp.inv.migrate.service.inventory.InventoryResyncErrors;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MessageContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class GrItemReplacementErrors {
    static final String PREFIX = "inventory_migrate.replace_item";

    private GrItemReplacementErrors() {
    }

    static InventoryWorkspaceValidationException failure(RequestContext context, String table,
                                                          String reason, Map<String, Object> source) {
        Map<String, Object> detail = new LinkedHashMap<>(source);
        detail.put("message", MessageContext.getMessage(PREFIX + "." + reason));
        return details(context, table, reason, List.of(detail));
    }

    static InventoryWorkspaceValidationException details(RequestContext context, String table,
                                                          String reason, List<Map<String, Object>> rows) {
        long total = rows.isEmpty() ? 1 : rows.getFirst().get("total_count") instanceof Number number
                ? number.longValue() : rows.size();
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("companyId", context.getCompanyId());
        report.put("operation", "replaceReceiptItems");
        report.put("readyToMerge", false);
        report.put("totalErrors", total);
        report.put("issues", List.of(Map.of("table", table, "rule", PREFIX + "." + reason,
                "message", MessageContext.getMessage(PREFIX + "." + reason), "totalRows", total,
                "truncated", total > rows.size(), "details", rows)));
        return InventoryResyncErrors.from(report, PREFIX);
    }
}
