package com.xdp.inv.migrate.service.inventory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.sql.Timestamp;

/** Dấu vết trong old_data của history tái dựng; merge kiểm nguồn rồi mới áp lotId cùng transaction. */
final class InventoryLotRebuildLinks {

    private static final ObjectMapper JSON = new ObjectMapper();

    private InventoryLotRebuildLinks() {
    }

    static List<Map<String, Object>> from(Map<String, Object> row) {
        List<Map<String, Object>> result = new ArrayList<>();
        boolean allocation = row.get("lot_transaction_id") != null;
        result.add(link(row, allocation ? "LOT_TRANSACTION" : "INV_TRANSACTION", false));
        if (allocation && Boolean.TRUE.equals(row.get("transaction_present"))
                && !"target".equalsIgnoreCase(Objects.toString(row.get("lot_ref_type"), ""))) {
            result.add(link(row, "INV_TRANSACTION", true));
        }
        return result;
    }

    private static Map<String, Object> link(Map<String, Object> row, String table, boolean parent) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sourceTable", table);
        result.put("sourceId", "LOT_TRANSACTION".equals(table)
                ? row.get("lot_transaction_id") : row.get("inv_transaction_id"));
        result.put("originalLotId", parent ? row.get("transaction_lot_id") : row.get("original_lot_id"));
        result.put("resolvedLotId", row.get("lot_id"));
        result.put("resolution", row.get("lot_resolution"));
        result.put("headerId", row.get("inv_header_id"));
        Object date = row.get("trans_date");
        result.put("headerDate", date instanceof Timestamp time
                ? time.toInstant().toString() : Objects.toString(date, null));
        result.put("headerVersion", row.get("header_version"));
        result.put("itemId", row.get("item_id"));
        result.put("siteId", parent ? row.get("transaction_site_id") : row.get("site_id"));
        result.put("warehouseId", parent ? row.get("transaction_warehouse_id") : row.get("warehouse_id"));
        result.put("locationId", parent ? row.get("transaction_location_id") : row.get("location_id"));
        result.put("quantity", parent ? row.get("transaction_quantity") : row.get("source_quantity"));
        result.put("unit", parent ? row.get("transaction_unit") : row.get("source_unit"));
        result.put("version", parent ? row.get("transaction_version") : row.get("source_version"));
        result.put("priceProofVersion", 1);
        result.put("unitCost", parent ? row.get("transaction_unit_cost") : row.get("source_unit_cost"));
        result.put("inventoryCost", "LOT_TRANSACTION".equals(table) ? row.get("source_inventory_cost") : null);
        result.put("totalAmount", "INV_TRANSACTION".equals(table) ? row.get("transaction_total_amount") : null);
        return result;
    }

    static String encode(List<Map<String, Object>> links) {
        try {
            return JSON.writeValueAsString(Map.of("inventoryRebuild", Map.of("version", 1, "links", links)));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize inventory rebuild provenance", exception);
        }
    }
}
