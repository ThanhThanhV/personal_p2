package com.xdp.inv.migrate.service.inventory;

import com.xdp.lib.utils.SnowflakeId;
import com.xdp.inv.migrate.constant.MigrationConstants;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Chỉ nối khi có định danh nguồn hoặc đúng một lô đủ lượng trong bucket; không chọn lô tùy ý.
 * prepare nạp bằng chứng theo page; resolve/apply chỉ tra chỉ mục và cập nhật số dư RAM, không JDBC/save.
 */
final class InventoryLotIdentityResolver {

    private final NamedParameterJdbcTemplate jdbc;
    private final Map<Long, Map<String, Object>> stocks = new LinkedHashMap<>();
    private final Map<String, List<Map<String, Object>>> stocksByBucket = new HashMap<>();
    private final Map<String, Set<Long>> evidence = new HashMap<>();
    private final Map<Long, Long> aliases = new HashMap<>();
    private final Map<Long, Map<String, Object>> sourceMetadata = new HashMap<>();
    private final Set<Long> generated = new HashSet<>();

    InventoryLotIdentityResolver(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void prepare(Long companyId, List<Map<String, Object>> rows, Collection<Map<String, Object>> parents) {
        stocks.clear();
        stocksByBucket.clear();
        evidence.clear();
        aliases.clear();
        sourceMetadata.clear();
        generated.clear();
        for (Map<String, Object> parent : parents) {
            Map<String, Object> stock = new LinkedHashMap<>(parent);
            stocks.put(id(parent.get("id")), stock);
            addEvidence(parent, parent.get("id"));
        }
        // Dựng chỉ mục từ map cuối cùng để giữ đúng semantics ID khi caller lặp cùng parent.
        for (Map<String, Object> stock : stocks.values()) {
            stocksByBucket.computeIfAbsent(bucket(stock), ignored -> new ArrayList<>()).add(stock);
        }

        Set<Long> transactionIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        for (Map<String, Object> row : rows) {
            addId(itemIds, row.get("item_id"));
            addId(transactionIds, row.get("inv_transaction_id"));
            addId(transactionIds, row.get("transaction_ref_id"));
            addId(lotIds, row.get("lot_id"));
            addId(lotIds, row.get("transaction_lot_id"));
        }
        // Danh sách rỗng vẫn bind được PostgreSQL; không để IN () và không query theo từng dòng.
        if (transactionIds.isEmpty()) {
            transactionIds.add(-1L);
        }
        if (lotIds.isEmpty()) {
            lotIds.add(-1L);
        }
        Map<String, Object> params = Map.of("companyId", companyId,
                "transactionIds", transactionIds, "lotIds", lotIds, "itemIds", itemIds);
        List<Map<String, Object>> metadata = jdbc.queryForList("""
                /* inventory_rebuild_lot_identity_metadata */
                SELECT m.id,m.inv_header_id,m.inv_transaction_id,m.item_id,m.site_id,m.warehouse_id,m.location_id,
                       m.unit,m.code,m.manufactured_at,m.expired_date,m.receiver_date,m.lot_catalog_id,m.lot_binding_id,
                       t.lot_id referenced_lot_id
                FROM scm_inv_service.lot_master m
                LEFT JOIN scm_inv_service.inv_transaction t ON t.company_id=m.company_id
                  AND t.id=m.inv_transaction_id AND t.inv_header_id=m.inv_header_id AND t.item_id=m.item_id
                  AND t.site_id=m.site_id AND t.warehouse_id=m.warehouse_id
                  AND t.location_id IS NOT DISTINCT FROM m.location_id AND t.status<>0
                WHERE m.company_id=:companyId AND (m.inv_transaction_id IN (:transactionIds) OR m.id IN (:lotIds)
                  OR m.inv_transaction_id IN (SELECT old.inv_transaction_id FROM scm_inv_service.lot_master old
                    WHERE old.company_id=:companyId AND old.id IN (:lotIds)))
                """, params);
        for (Map<String, Object> master : metadata) {
            sourceMetadata.put(id(master.get("id")), master);
            addEvidence(master, master.get("id"));
        }
        List<Map<String, Object>> histories = jdbc.queryForList("""
                /* inventory_rebuild_lot_identity_history */
                SELECT inv_transaction_id,item_id,site_id,warehouse_id,location_id,unit,lot_id
                FROM scm_inv_service.lot_history
                WHERE company_id=:companyId AND inv_transaction_id IN (:transactionIds) AND lot_id>0
                """, params);
        for (Map<String, Object> history : histories) {
            addEvidence(history, history.get("lot_id"));
        }
        List<Map<String, Object>> priorLinks = jdbc.queryForList("""
                /* inventory_rebuild_lot_identity_links */
                SELECT h.lot_id,(link->>'originalLotId')::bigint original_lot_id,
                       link->>'resolution' resolution
                FROM scm_inv_service.migrate_lot_history h
                CROSS JOIN LATERAL jsonb_array_elements(h.old_data::jsonb->'inventoryRebuild'->'links') link
                WHERE h.company_id=:companyId AND h.item_id IN (:itemIds)
                  AND h.old_data LIKE '%"inventoryRebuild":%'
                """, params);
        for (Map<String, Object> link : priorLinks) {
            Long target = id(link.get("lot_id"));
            Long original = id(link.get("original_lot_id"));
            if (original != null && original > 0 && !original.equals(target)) {
                aliases.put(original, target);
            }
            if ("GENERATED_RECEIPT".equals(link.get("resolution"))) {
                generated.add(target);
            }
        }
    }

    /** Ưu tiên ID/bằng chứng đã lưu; fallback chỉ khi bucket có đúng một lô hợp lệ, không chọn theo thứ tự tùy ý. */
    void resolve(Map<String, Object> row) {
        Long original = positiveId(row.get("lot_id"));
        row.put("original_lot_id", row.get("lot_id"));
        Long resolved = original;
        boolean target = "target".equalsIgnoreCase(Objects.toString(row.get("lot_ref_type"), ""));
        boolean increase = "INCREASE".equals(row.get("command"));
        if (resolved == null && !target) {
            resolved = positiveId(row.get("transaction_lot_id"));
        }
        String reason = "EXPLICIT_LOT";
        if (resolved == null) {
            Set<Long> ids = evidence.getOrDefault(evidenceKey(row, row.get("inv_transaction_id")), Set.of());
            if (ids.isEmpty() && row.get("transaction_ref_id") != null) {
                ids = evidence.getOrDefault(evidenceKey(row, row.get("transaction_ref_id")), Set.of());
            }
            if (ids.size() > 1) {
                throw InventoryRebuildProblems.failure(row, "inventory_migrate_lot_identity_ambiguous",
                        Map.of("candidateLotIds", ids));
            }
            if (!ids.isEmpty()) {
                resolved = ids.iterator().next();
                reason = "SOURCE_IDENTITY";
            }
        }
        if (resolved != null && aliases.containsKey(resolved)) {
            resolved = aliases.get(resolved);
            reason = "RECOVERED_ALIAS";
        }
        Map<String, Object> oldMaster = sourceMetadata.get(resolved);
        Long receiptLot = oldMaster == null ? null : positiveId(oldMaster.get("referenced_lot_id"));
        Map<String, Object> replacement = sourceMetadata.get(receiptLot);
        if (resolved != null && !stocks.containsKey(resolved) && receiptLot != null && !receiptLot.equals(resolved)
                && replacement != null && bucket(oldMaster).equals(bucket(replacement))
                && Objects.equals(oldMaster.get("inv_transaction_id"), replacement.get("inv_transaction_id"))) {
            resolved = receiptLot;
            reason = "RECEIPT_REFERENCE";
        }
        String action = Objects.toString(row.get("header_transaction"), "");
        boolean receipt = increase && !"DOCUMENT-CANCEL".equals(row.get("header_ref_type"))
                && (action.startsWith("GR") || "INV-GR".equals(action) || "SR".equals(action) || target);
        if (resolved == null && receipt && row.get("lot_catalog_id") == null) {
            resolved = SnowflakeId.getInstance().nextId();
            generated.add(resolved);
            reason = "GENERATED_RECEIPT";
        }
        if (resolved == null || !increase && !stocks.containsKey(resolved)) {
            List<Map<String, Object>> candidates = candidates(row, resolved != null);
            if (candidates.size() == 1) {
                resolved = id(candidates.getFirst().get("id"));
                reason = "UNIQUE_STOCK";
            } else if (candidates.isEmpty() && resolved == null && increase
                    && !"DOCUMENT-CANCEL".equals(row.get("header_ref_type"))) {
                resolved = SnowflakeId.getInstance().nextId();
                generated.add(resolved);
                reason = "GENERATED_RECEIPT";
            } else if (resolved == null || !candidates.isEmpty()) {
                throw InventoryRebuildProblems.failure(row, "inventory_migrate_lot_identity_ambiguous",
                        Map.of("candidates", candidates, "requiredQuantity", number(row.get("quantity"))));
            }
        }
        if (resolved == null) {
            throw InventoryRebuildProblems.failure(row, "inventory_migrate_lot_identity_ambiguous", Map.of());
        }
        if (original != null && !original.equals(resolved)) {
            Long targetId = resolved;
            boolean alreadyClaimed = aliases.entrySet().stream()
                    .anyMatch(entry -> entry.getValue().equals(targetId) && !entry.getKey().equals(original));
            if (alreadyClaimed && !"RECEIPT_REFERENCE".equals(reason)) {
                throw InventoryRebuildProblems.failure(row, "inventory_migrate_lot_identity_ambiguous",
                        Map.of("candidateLotId", resolved, "conflictingOriginalLotId", original));
            }
            aliases.put(original, resolved);
        }
        row.put("lot_id", resolved);
        row.put("lot_resolution", reason);
        Map<String, Object> stock = stocks.get(resolved);
        if (!increase && row.get("lot_transaction_id") == null && stock != null) {
            row.put("unit_cost", stock.get("unit_cost"));
        }
        Map<String, Object> metadata = sourceMetadata.get(resolved);
        row.put("existing_lot_metadata", metadata != null);
        if (metadata != null) {
            row.put("lot_code", metadata.get("code"));
            for (String field : List.of("manufactured_at", "expired_date", "receiver_date",
                    "lot_catalog_id", "lot_binding_id")) {
                row.put(field, metadata.get(field));
            }
        }
    }

    /** Ghi nhận số dư RAM ngay sau movement để dòng sau cùng page nhìn thấy lô vừa sinh/cạn, chưa ghi DB. */
    void apply(Map<String, Object> row, Map<String, Object> parent) {
        Long lotId = id(row.get("lot_id"));
        Map<String, Object> stock = stocks.get(lotId);
        if (stock == null) {
            stock = new LinkedHashMap<>(parent);
            stocks.put(lotId, stock);
            stocksByBucket.computeIfAbsent(bucket(stock), ignored -> new ArrayList<>()).add(stock);
        }
        BigDecimal quantity = number(row.get("quantity"));
        BigDecimal before = number(stock.get("available"));
        boolean increase = "INCREASE".equals(row.get("command"));
        BigDecimal after = before.add(increase ? quantity : quantity.negate());
        if (increase && after.signum() > 0) {
            stock.put("unit_cost", before.multiply(number(stock.get("unit_cost")))
                    .add(quantity.multiply(number(row.get("unit_cost"))))
                    .divide(after, MigrationConstants.DECIMAL_CONTEXT));
        }
        stock.put("available", after);
    }

    private List<Map<String, Object>> candidates(Map<String, Object> row, boolean requireGenerated) {
        List<Map<String, Object>> result = new ArrayList<>();
        // Chỉ quét lô cùng hàng/site/kho/vị trí/đơn vị; tránh quét mọi hàng trong page ở từng dòng thiếu lotId.
        for (Map<String, Object> stock : stocksByBucket.getOrDefault(bucket(row), List.of())) {
            if (requireGenerated && !generated.contains(id(stock.get("id")))) {
                continue;
            }
            boolean increase = "INCREASE".equals(row.get("command"));
            if (!increase && number(stock.get("available")).compareTo(number(row.get("quantity"))) < 0) {
                continue;
            }
            if (row.get("lot_catalog_id") != null
                    && !Objects.equals(row.get("lot_catalog_id"), stock.get("lot_catalog_id"))) {
                continue;
            }
            result.add(stock);
        }
        return result;
    }

    private void addEvidence(Map<String, Object> row, Object lotId) {
        if (row.get("inv_transaction_id") != null && positiveId(lotId) != null) {
            evidence.computeIfAbsent(evidenceKey(row, row.get("inv_transaction_id")), ignored -> new HashSet<>())
                    .add(id(lotId));
        }
    }

    private static String evidenceKey(Map<String, Object> row, Object transaction) {
        return transaction + "|" + row.get("item_id") + "|" + row.get("site_id") + "|"
                + row.get("warehouse_id") + "|" + row.get("location_id");
    }

    private static String bucket(Map<String, Object> row) {
        return row.get("item_id") + "|" + row.get("site_id") + "|" + row.get("warehouse_id") + "|"
                + row.get("location_id") + "|" + Objects.toString(row.get("unit"), "").toUpperCase(Locale.ROOT);
    }

    private static void addId(Set<Long> values, Object raw) {
        Long value = positiveId(raw);
        if (value != null) {
            values.add(value);
        }
    }

    private static Long positiveId(Object value) {
        Long result = id(value);
        return result != null && result > 0 ? result : null;
    }

    private static Long id(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private static BigDecimal number(Object value) {
        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
    }
}
