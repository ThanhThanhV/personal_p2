package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.service.inventory.InventoryResyncScope;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.StreamSupport;

import static com.xdp.inv.migrate.service.revalue.RevalueRows.JSON;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.error;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.id;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.number;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.object;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.text;

/** Kế hoạch tiền bất biến do WAC tính; merge đọc/chuyển kế hoạch, không chạy calculator lần hai. */
final class InventoryWacPublicationPlan {
    static final String KEY = "inventoryWacPublicationPlan";
    private static final List<String> TABLES = List.of("item", "item_exchange", "config", "inv_header",
            "inv_transaction", "lot_transaction", "inv_accounting", "item_site", "item_site_history",
            "item_warehouse", "item_warehouse_history", "lot_master", "lot_history", "warehouse_monthly_summary");
    private static final Set<String> SOURCE_TABLES = Set.of("inv_transaction", "lot_transaction", "inv_header",
            "inv_accounting", "warehouse_monthly_summary");

    private InventoryWacPublicationPlan() {
    }

    static ObjectNode create(long companyId, Collection<Long> items, List<RevalueRows.Change> changes,
                             RevalueRows snapshot, Map<String, Object> summary) {
        ObjectNode plan = JSON.createObjectNode().put("format", 1).put("companyId", companyId)
                .put("state", "PREPARED").put("snapshotDigest", fingerprint(snapshot, Map.of()));
        plan.set("items", JSON.valueToTree(items.stream().sorted().toList()));
        plan.set("changes", JSON.valueToTree(changes.stream().map(change -> Map.of(
                "table", change.table(), "id", change.id(), "version", change.version(),
                "before", change.before(), "fields", change.fields())).toList()));
        plan.set("summary", JSON.valueToTree(summary));
        Map<RevalueRows.Key, Set<Long>> targets = new LinkedHashMap<>();
        for (ObjectNode history : snapshot.all("lot_history")) {
            for (JsonNode link : object(history.get("old_data")).path("inventoryRebuild").path("links")) {
                String table = "INV_TRANSACTION".equals(link.path("sourceTable").asText())
                        ? "inv_transaction" : "lot_transaction";
                RevalueRows.Key key = new RevalueRows.Key(table, link.path("sourceId").asLong());
                targets.computeIfAbsent(key, ignored -> new HashSet<>())
                        .add(link.path("resolvedLotId").asLong());
            }
        }
        List<ObjectNode> patches = new ArrayList<>();
        for (Map.Entry<RevalueRows.Key, Set<Long>> entry : targets.entrySet()) {
            if (entry.getValue().size() != 1) {
                continue;
            }
            ObjectNode source = snapshot.find(entry.getKey().table(), entry.getKey().id());
            long target = entry.getValue().iterator().next();
            if (source != null && target > 0 && number(source, "lot_id") != target) {
                ObjectNode patch = JSON.createObjectNode().put("table", entry.getKey().table())
                        .put("id", entry.getKey().id()).put("lotId", target);
                patch.set("before", source.deepCopy());
                patches.add(patch);
            }
        }
        plan.set("references", JSON.valueToTree(patches));
        plan.put("planDigest", digest(immutable(plan).toString()));
        if (plan.toString().length() > 32_000_000) {
            throw error("WAC_PLAN_SIZE_LIMIT", "migrate_lot_history", null,
                    "Kế hoạch WAC vượt 32 triệu ký tự; chưa lưu kết quả dở. Cần xử lý phạm vi dữ liệu trước khi chạy lại.");
        }
        return plan;
    }

    static ObjectNode load(NamedParameterJdbcTemplate jdbc, long companyId, Collection<Long> items) {
        List<String> stored = jdbc.queryForList("""
                SELECT old_data::jsonb->'inventoryWacPublicationPlan' plan
                FROM scm_inv_service.migrate_lot_history
                WHERE company_id=:companyId AND item_id=ANY(CAST(:itemIds AS bigint[]))
                  AND old_data LIKE '%"inventoryWacPublicationPlan"%'
                LIMIT 2
                """, params(companyId, items), String.class);
        if (stored.size() != 1) {
            throw error("WAC_PLAN_MISSING", "migrate_lot_history", null,
                    "Bản WAC này chưa có duy nhất kế hoạch tiền đã tính và chốt. Chạy lại WAC toàn bộ bằng phiên bản mới; "
                            + "merge chỉ chuyển kết quả đã chốt, không tự tính lại.");
        }
        ObjectNode plan = object(JSON.getNodeFactory().textNode(stored.getFirst()));
        if (plan.path("format").asInt() != 1 || plan.path("companyId").asLong() != companyId
                || !text(plan, "planDigest").equals(digest(immutable(plan).toString()))
                || !Set.of("PREPARED", "APPLIED").contains(text(plan, "state"))
                || !plan.path("items").equals(JSON.valueToTree(items.stream().sorted().toList()))) {
            throw error("WAC_PLAN_INVALID", "migrate_lot_history", null,
                    "Kế hoạch WAC thiếu, sai phạm vi hoặc bị thay đổi. Chưa merge; vui lòng chạy lại WAC toàn bộ.");
        }
        return plan;
    }

    static RevalueRows validate(NamedParameterJdbcTemplate jdbc, long companyId, Collection<Long> items,
                               ObjectNode plan, boolean allowReferencePatch) {
        InventoryRevalueRepository repository = InventoryRevalueRepository.recovery(jdbc, null);
        boolean applied = "APPLIED".equals(text(plan, "state"));
        RevalueRows snapshot = applied && plan.path("appliedProofFormat").asInt() == 1
                ? repository.publishedWorkspaceProof(companyId, items)
                : repository.workspaceSnapshot(companyId, items, true);
        Map<RevalueRows.Key, ObjectNode> overrides = new LinkedHashMap<>();
        if (allowReferencePatch && "PREPARED".equals(text(plan, "state"))) {
            for (JsonNode entry : plan.path("references")) {
                String table = entry.path("table").asText();
                ObjectNode current = snapshot.find(table, entry.path("id").asLong());
                ObjectNode before = (ObjectNode) entry.path("before");
                if (current != null && number(current, "version") == number(before, "version") + 1
                        && number(current, "lot_id") == entry.path("lotId").asLong()) {
                    ObjectNode comparable = current.deepCopy();
                    for (String field : List.of("lot_id", "version", "modified_date", "update_by")) {
                        if (before.has(field)) {
                            comparable.set(field, before.get(field));
                        } else {
                            comparable.remove(field);
                        }
                    }
                    if (canonical(comparable).equals(canonical(before))) {
                        overrides.put(new RevalueRows.Key(table, id(current)), before);
                    }
                }
            }
        }
        String expected = text(plan, applied ? "appliedDigest" : "snapshotDigest");
        if (!expected.equals(fingerprint(snapshot, overrides))) {
            throw error("WAC_PLAN_STALE", "migrate", null,
                    "Nguồn hoặc bản WAC đã thay đổi sau khi WAC chốt kết quả. Chưa merge; chạy lại WAC toàn bộ rồi merge. "
                            + "Merge không tính lại tồn, giá, kế toán hoặc checkpoint tháng.");
        }
        return snapshot;
    }

    static List<RevalueRows.Change> changes(ObjectNode plan, RevalueRows snapshot) {
        if ("APPLIED".equals(text(plan, "state"))) {
            return List.of();
        }
        List<RevalueRows.Change> changes = new ArrayList<>();
        for (JsonNode entry : plan.path("changes")) {
            String table = entry.path("table").asText();
            if (!SOURCE_TABLES.contains(table)) {
                throw error("WAC_PLAN_INVALID", "migrate", null, "Kế hoạch WAC chứa bảng không được phép ghi.");
            }
            ObjectNode before = (ObjectNode) entry.path("before");
            long rowId = entry.path("id").asLong();
            ObjectNode current = before.isEmpty() ? null : snapshot.find(table, rowId);
            changes.add(new RevalueRows.Change(table, rowId,
                    current == null ? entry.path("version").asLong() : number(current, "version"),
                    current == null ? before : current.deepCopy(), (ObjectNode) entry.path("fields")));
        }
        return changes;
    }

    static void save(NamedParameterJdbcTemplate jdbc, long companyId, Collection<Long> items, ObjectNode plan,
                     boolean production) {
        Map<String, Object> params = new LinkedHashMap<>(params(companyId, items));
        params.put("plan", plan.toString());
        String statement = """
                WITH anchor AS (SELECT MIN(id) id FROM scm_inv_service.migrate_lot_history
                  WHERE company_id=:companyId AND item_id=ANY(CAST(:itemIds AS bigint[]))), updated AS (
                  UPDATE scm_inv_service.migrate_lot_history h
                  SET old_data=jsonb_set(COALESCE(NULLIF(h.old_data,''),'{}')::jsonb,
                    '{inventoryWacPublicationPlan}',CAST(:plan AS jsonb),true)::text
                  FROM anchor a WHERE h.company_id=:companyId AND h.id=a.id RETURNING h.id,h.old_data
                )
                """;
        if (production) {
            jdbc.update(statement + "UPDATE scm_inv_service.lot_history h SET old_data=u.old_data FROM updated u"
                    + " WHERE h.company_id=:companyId AND h.id=u.id", params);
        } else {
            Long updated = jdbc.queryForObject(statement + "SELECT COUNT(*) FROM updated", params, Long.class);
            if (updated == null || updated != 1) {
                throw error("WAC_PLAN_MISSING", "migrate_lot_history", null, "Không tìm thấy history để chốt kế hoạch WAC.");
            }
        }
    }

    static String fingerprint(RevalueRows snapshot, Map<RevalueRows.Key, ObjectNode> overrides) {
        return fingerprint(snapshot, overrides, TABLES);
    }

    static String sourceFingerprint(RevalueRows snapshot) {
        return fingerprint(snapshot, Map.of(), List.of("item", "item_exchange", "config", "inv_header",
                "inv_transaction", "lot_transaction", "inv_accounting", "warehouse_monthly_summary"));
    }

    private static String fingerprint(RevalueRows snapshot, Map<RevalueRows.Key, ObjectNode> overrides,
                                      List<String> tables) {
        StringBuilder proof = new StringBuilder();
        for (String table : tables) {
            proof.append(table);
            for (ObjectNode original : snapshot.all(table).stream().sorted(Comparator.comparingLong(RevalueRows::id)).toList()) {
                ObjectNode row = overrides.getOrDefault(new RevalueRows.Key(table, id(original)), original).deepCopy();
                if (row.has("old_data")) {
                    ObjectNode old = object(row.get("old_data"));
                    old.remove(KEY);
                    row.set("old_data", old);
                }
                proof.append(canonical(row));
            }
        }
        return digest(proof.toString());
    }

    private static ObjectNode immutable(ObjectNode plan) {
        ObjectNode copy = plan.deepCopy();
        copy.remove(List.of("planDigest", "state", "appliedDigest", "appliedProofFormat"));
        // JSONB sắp khóa khi lưu; canonical hóa để digest không phụ thuộc thứ tự key của Jackson.
        return (ObjectNode) canonical(copy);
    }

    private static JsonNode canonical(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = JSON.createObjectNode();
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            names.stream().sorted().forEach(name -> sorted.set(name, canonical(node.get(name))));
            return sorted;
        }
        if (node.isArray()) {
            return JSON.getNodeFactory().arrayNode().addAll(StreamSupport.stream(node.spliterator(), false)
                    .map(InventoryWacPublicationPlan::canonical).toList());
        }
        if (node.isNumber()) {
            return JSON.getNodeFactory().textNode(node.decimalValue().stripTrailingZeros().toPlainString());
        }
        if (node.isTextual()) {
            String value = node.asText();
            if (value.length() >= 20 && value.charAt(4) == '-' && value.charAt(7) == '-'
                    && (value.charAt(10) == 'T' || value.charAt(10) == ' ')) {
                try {
                    return JSON.getNodeFactory().textNode(OffsetDateTime.parse(value.replace(' ', 'T')).toInstant().toString());
                } catch (DateTimeParseException ignored) {
                    // Không là timestamp có offset: giữ nguyên văn bản, không suy đoán timezone.
                }
            }
        }
        return node;
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static Map<String, Object> params(long companyId, Collection<Long> items) {
        return Map.of("companyId", companyId, "itemIds", InventoryResyncScope.bindIds(items));
    }
}
