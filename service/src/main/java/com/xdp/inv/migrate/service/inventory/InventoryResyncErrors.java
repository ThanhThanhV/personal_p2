package com.xdp.inv.migrate.service.inventory;

import com.xdp.lib.utils.MessageContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Giữ report đầy đủ, đồng thời đưa lỗi đầu tiên có phiếu/hàng/ngày/số dư lên message cho màn hình hiện hữu. */
public final class InventoryResyncErrors {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'GMT+7'")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private InventoryResyncErrors() {
    }

    public static InventoryWorkspaceValidationException from(Map<String, Object> original) {
        return from(original, "gr_po.resync");
    }

    public static InventoryWorkspaceValidationException from(Map<String, Object> original, String prefix) {
        Map<String, Object> report = new LinkedHashMap<>(original);
        Map<?, ?> issue = firstMap(report.get("issues"));
        Map<?, ?> detail = firstMap(issue.get("details"));
        String table = text(first(issue.get("table"), detail.get("table")));
        if (prefix.equals("inventory_migrate.replace_item") && detail.get("source_table") != null) {
            table = text(detail.get("source_table"));
        }
        if ("-".equals(table)) {
            table = text(issue.get("rule")).contains("lot") ? "lot_history / lot_master" : "inventory history";
        } else if (table.endsWith("_migrate")) {
            table += " → " + table.substring(0, table.length() - "_migrate".length());
        }
        if (detail.get("site_code") != null || detail.get("warehouse_code") != null) {
            table += " (" + MessageContext.getMessage(prefix + ".scope", new Object[]{
                    text(detail.get("site_code")), text(detail.get("warehouse_code")),
                    text(detail.get("location_code"))}) + ")";
        }
        String item = text(first(detail.get("item_code"), detail.get("itemCode")));
        Object name = first(detail.get("item_name"), detail.get("itemName"));
        if (name != null) {
            item += " - " + text(name);
        }
        if (prefix.equals("inventory_migrate.replace_item") && detail.get("newItemCode") != null) {
            item += " → " + text(detail.get("newItemCode")) + " - " + text(detail.get("newItemName"));
        }
        String explanation = text(first(detail.get("message"), detail.get("cause"),
                detail.get("reasonMessage"), issue.get("message"), issue.get("rule")));
        if (prefix.startsWith("inventory_migrate.") && Set.of("MASTER_BALANCE", "HISTORY_BALANCE",
                "HISTORY_PARENT", "MASTER_LAST_HISTORY", "WAREHOUSE_LOT_BALANCE", "SITE_WAREHOUSE_BALANCE")
                .contains(String.valueOf(issue.get("rule")))) {
            explanation = MessageContext.getMessage(prefix + ".reconciliation", new Object[]{
                    text(first(detail.get("master_balance"), detail.get("site_available"),
                            detail.get("warehouse_on_hand"), detail.get("available"))),
                    text(detail.containsKey("lots_on_hand") ? detail.get("lots_on_hand")
                            : first(detail.get("history_balance"), detail.get("warehouse_on_hand"),
                            detail.get("expected_available")))});
        }
        if (detail.containsKey("balance_before") || detail.containsKey("balance_after")) {
            explanation = MessageContext.getMessage(prefix + ".balance", new Object[]{
                    text(detail.get("balance_before")), text(detail.get("quantity")),
                    text(detail.get("balance_after")), text(detail.get("unit"))});
        }
        String message = MessageContext.getMessage(prefix + ".failed", new Object[]{table,
                text(first(detail.get("header_code"), detail.get("headerCode"), detail.get("code"))),
                item, text(first(detail.get("trans_date"), detail.get("movement_date"))), explanation,
                text(first(detail.get("lot_code"), detail.get("lotCode")))});
        report.put("message", message);
        return new InventoryWorkspaceValidationException(report, message);
    }

    private static Map<?, ?> firstMap(Object value) {
        if (value instanceof List<?> rows && !rows.isEmpty() && rows.getFirst() instanceof Map<?, ?> map) {
            return map;
        }
        return Map.of();
    }

    private static Object first(Object... candidates) {
        for (Object value : candidates) {
            if (value != null && !value.toString().isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String text(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal.stripTrailingZeros().toPlainString();
        }
        if (value instanceof Date date) {
            return DATE.format(date.toInstant());
        }
        if (value instanceof Instant instant) {
            return DATE.format(instant);
        }
        return value == null ? "-" : value.toString();
    }
}
