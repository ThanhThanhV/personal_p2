package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;

import static com.xdp.inv.migrate.service.revalue.InventoryRevalueCalculator.ZONE;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.number;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.text;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.time;

/** Cùng một chiều movement/bucket/ngày nghiệp vụ cho calculator, history và projection báo cáo. */
final class RevalueMovementPolicy {

    private RevalueMovementPolicy() {
    }

    static boolean transfer(ObjectNode header) {
        return text(header, "transaction").toUpperCase(Locale.ROOT).startsWith("TRANSFER");
    }

    static boolean adjust(ObjectNode header) {
        return text(header, "transaction").startsWith("ADJ") || text(header, "trans_type").startsWith("ADJ");
    }

    static boolean cancel(ObjectNode header) {
        return "DOCUMENT-CANCEL".equalsIgnoreCase(text(header, "ref_type"));
    }

    static boolean isReturn(ObjectNode header) {
        return "GI-RET".equalsIgnoreCase(text(header, "transaction")) || "GI-RET".equalsIgnoreCase(text(header, "trans_type"));
    }

    static boolean increase(ObjectNode header) {
        String type = text(header, "transaction").toUpperCase(Locale.ROOT);
        String subtype = text(header, "trans_type").toUpperCase(Locale.ROOT);
        boolean normal = type.startsWith("GR") || type.startsWith("ADJ-IN") || subtype.startsWith("ADJ-IN")
                || Set.of("INV-GR", "SR").contains(type) || Set.of("INV-GR", "SR").contains(subtype);
        return normal != cancel(header);
    }

    static int priority(ObjectNode header) {
        return transfer(header) ? 1 : increase(header) ? 0 : 2;
    }

    static LocalDate date(ObjectNode header) {
        return time(header, "trans_date").atZone(ZONE).toLocalDate();
    }

    static String warehouseKey(ObjectNode row) {
        return number(row, "item_id") + ":" + number(row, "site_id") + ":" + number(row, "warehouse_id")
                + ":" + number(row, "location_id");
    }

}
