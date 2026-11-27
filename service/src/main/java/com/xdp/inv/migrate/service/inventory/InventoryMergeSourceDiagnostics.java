package com.xdp.inv.migrate.service.inventory;

import com.xdp.lib.utils.MessageContext;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Chỉ giải thích snapshot đã đọc batch; không truy vấn hoặc nới điều kiện chặn merge. */
final class InventoryMergeSourceDiagnostics {
    private static final Locale VI = Locale.forLanguageTag("vi");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss 'GMT+7'", VI)
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private InventoryMergeSourceDiagnostics() {
    }

    static void uncovered(Map<String, Object> row) {
        row.put("reasonCode", "SOURCE_NOT_IN_WORKSPACE");
        row.put("reasonMessage", describe(row, message("inventory_migrate.source.uncovered_detail")));
    }

    static void changed(Map<String, Object> row) {
        row.put("reasonCode", "SOURCE_CHANGED_AFTER_REBUILD");
        List<Map<String, Object>> changes = new ArrayList<>();
        if (Boolean.FALSE.equals(row.get("current_source_present"))) {
            row.put("reasonCode", "SOURCE_MISSING");
            row.put("changes", changes);
            row.put("reasonMessage", describe(row, message("inventory_migrate.source.missing")));
            return;
        }
        if (row.containsKey("current_source_status") && same(row.get("current_source_status"), 0)) {
            change(changes, "status", "status", message("inventory_migrate.source.active"),
                    message("inventory_migrate.source.inactive"));
        }
        if (row.containsKey("current_header_status") && !same(row.get("current_header_status"), 1)) {
            change(changes, "header_status", "header_status", 1, row.get("current_header_status"));
        }
        compare(row, changes, "header_date", "date");
        compare(row, changes, "header_version", "header_version");
        compare(row, changes, "quantity", "quantity");
        compare(row, changes, "unit", "unit");
        compareCode(row, changes, "inv_header_id", "header", "header_code");
        compareCode(row, changes, "item_id", "item", "item_code");
        compareCode(row, changes, "site_id", "site", "site_code");
        compareCode(row, changes, "warehouse_id", "warehouse", "warehouse_code");
        compareCode(row, changes, "location_id", "location", "location_code");
        if (!Boolean.TRUE.equals(row.get("source_identity_accepted"))) {
            compare(row, changes, "version", "version");
            if (!same(row.get("current_lot_id"), row.get("original_lot_id"))
                    && !same(row.get("current_lot_id"), row.get("lot_id"))) {
                change(changes, "lot_id", "lot", reference(row.get("original_lot_code"), row.get("original_lot_id")),
                        reference(row.get("current_lot_code"), row.get("current_lot_id")));
            }
        }
        if (row.get("price_proof_version") instanceof Number proof && proof.intValue() > 0) {
            compare(row, changes, "unit_cost", "unit_cost");
            compare(row, changes, "total_amount", "amount");
            compare(row, changes, "inventory_cost", "inventory_cost");
        }
        row.put("changes", changes);
        String explanation = changes.isEmpty() ? message("inventory_migrate.source.changed_detail")
                : message("inventory_migrate.source.differences", changes.stream()
                        .map(change -> change.get("message").toString()).collect(Collectors.joining("; ")));
        row.put("reasonMessage", describe(row, explanation));
    }

    private static void compare(Map<String, Object> row, List<Map<String, Object>> changes,
                                String field, String label) {
        if (!same(row.get(field), row.get("current_" + field))) {
            change(changes, field, label, row.get(field), row.get("current_" + field));
        }
    }

    private static void compareCode(Map<String, Object> row, List<Map<String, Object>> changes,
                                    String field, String label, String code) {
        if (!same(row.get(field), row.get("current_" + field))) {
            change(changes, field, label, row.get(code), row.get("current_" + code));
        }
    }

    private static void change(List<Map<String, Object>> changes, String field, String label,
                               Object before, Object after) {
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("field", field);
        change.put("before", before);
        change.put("after", after);
        change.put("message", message("inventory_migrate.source.difference",
                message("inventory_migrate.source.field." + label), text(before), text(after)));
        changes.add(change);
    }

    private static String describe(Map<String, Object> row, String explanation) {
        String address = text(row.get("site_code")) + "/" + text(row.get("warehouse_code"));
        if (row.get("location_code") instanceof String location && !location.isBlank()) {
            address += "/" + location;
        }
        String source = "LOT_TRANSACTION".equals(row.get("source_table")) ? "allocation" : "line";
        return message("inventory_migrate.source.detail", text(row.get("header_code")),
                text(row.get("item_code")), address, message("inventory_migrate.source." + source), explanation);
    }

    private static boolean same(Object left, Object right) {
        if (left instanceof Number && right instanceof Number) {
            return new BigDecimal(left.toString()).compareTo(new BigDecimal(right.toString())) == 0;
        }
        if (left instanceof Date first && right instanceof Date second) {
            return first.toInstant().equals(second.toInstant());
        }
        return Objects.equals(left, right);
    }

    private static String text(Object value) {
        if (value == null || value instanceof String string && string.isBlank()) {
            return message("inventory_migrate.source.empty");
        }
        if (value instanceof BigDecimal number) {
            return number.stripTrailingZeros().toPlainString();
        }
        if (value instanceof Date date) {
            return DATE.format(date.toInstant());
        }
        return value.toString();
    }

    private static Object reference(Object code, Object id) {
        return code == null && id != null ? "ID " + text(id) : code;
    }

    private static String message(String key, Object... args) {
        return MessageContext.getMessage(key, args, VI);
    }
}
