package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.migrate.dto.inventory.InventoryV2MergeRequest;

import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Đồng bộ snapshot đã đối soát từ bảng *_migrate vào sáu bảng tồn kho gốc. */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryV2MergeService {

    private static final String SCHEMA = "scm_inv_service";
    private static final Map<String, TablePair> TABLE_PAIRS = Map.of(
            InventoryV2RebuildService.ITEM_SITE,
            new TablePair("item_site", "item_site_migrate", "item_site_history", "item_site_history_migrate",
                    "item_site_id"),
            InventoryV2RebuildService.ITEM_WAREHOUSE,
            new TablePair("item_warehouse", "item_warehouse_migrate",
                    "item_warehouse_history", "item_warehouse_history_migrate", "item_warehouse_id"),
            InventoryV2RebuildService.LOT,
            new TablePair("lot_master", "lot_master_migrate", "lot_history", "lot_history_migrate", "lot_id"));

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final InventoryV2RebuildService inventoryV2RebuildService;

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> merge(RequestContext context, InventoryV2MergeRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new IllegalArgumentException("A valid company id is required");
        }
        if (request == null) throw new IllegalArgumentException("Request body is required");

        Long companyId = context.getCompanyId();
        boolean checkOnly = !Boolean.FALSE.equals(request.getCheck());
        boolean allowEmptySource = Boolean.TRUE.equals(request.getAllowEmptySource());
        Set<String> requestedPairs = inventoryV2RebuildService.resolvePairs(request.getPairs());
        Map<String, Object> params = Map.of("companyId", companyId);

        if (!checkOnly) {
            jdbcTemplate.queryForList("SELECT pg_advisory_xact_lock(:companyId)", params);
        }

        Map<String, Object> pairResults = new LinkedHashMap<>();
        long totalInserted = 0;
        long totalUpdated = 0;
        long totalDeleted = 0;
        for (String pairName : requestedPairs) {
            TablePair pair = TABLE_PAIRS.get(pairName);
            Map<String, Object> pairResult = mergePair(companyId, pair, checkOnly, allowEmptySource);
            pairResults.put(pairName, pairResult);
            totalInserted += number(pairResult.get("inserted"));
            totalUpdated += number(pairResult.get("updated"));
            totalDeleted += number(pairResult.get("deleted"));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("companyId", companyId);
        result.put("checkOnly", checkOnly);
        result.put("pairs", pairResults);
        result.put("totalInserted", totalInserted);
        result.put("totalUpdated", totalUpdated);
        result.put("totalDeleted", totalDeleted);
        result.put("message", checkOnly
                ? "Đã kiểm tra dữ liệu migrate; chưa thay đổi bảng gốc."
                : "Đã đồng bộ toàn phần dữ liệu migrate sang bảng gốc trong một transaction.");
        return result;
    }

    private Map<String, Object> mergePair(Long companyId, TablePair pair, boolean checkOnly,
                                          boolean allowEmptySource) {
        validateCompatibleColumns(pair.master(), pair.masterMigrate());
        validateCompatibleColumns(pair.history(), pair.historyMigrate());
        validateIdsBelongToCompany(companyId, pair.master(), pair.masterMigrate());
        validateIdsBelongToCompany(companyId, pair.history(), pair.historyMigrate());
        validateHistoryParents(companyId, pair);
        if ("lot_master".equals(pair.master())) {
            // Rebuild lượng/giá không có quyền sửa ngày lô đã dùng; chặn snapshot migrate cũ.
            Long changedDates = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM scm_inv_service.lot_master_migrate v
                    JOIN scm_inv_service.lot_master l ON l.company_id = v.company_id AND l.id = v.id
                    WHERE v.company_id = :companyId
                      AND (v.manufactured_at IS DISTINCT FROM l.manufactured_at
                           OR v.expired_date IS DISTINCT FROM l.expired_date)
                    """, Map.of("companyId", companyId), Long.class);
            if (changedDates != null && changedDates > 0) {
                throw new IllegalStateException("Ngày NSX/HSD của migrate khác lô hiện tại; rebuild lại trước khi merge");
            }
        }

        Map<String, Object> masterPlan = planTable(companyId, pair.master(), pair.masterMigrate());
        Map<String, Object> historyPlan = planTable(companyId, pair.history(), pair.historyMigrate());
        long negativeRows = countNegativeRows(companyId, pair);
        boolean emptySourceBlocked = number(masterPlan.get("v2Rows")) == 0
                && number(historyPlan.get("v2Rows")) == 0
                && (number(masterPlan.get("toDelete")) > 0 || number(historyPlan.get("toDelete")) > 0)
                && !allowEmptySource;
        if (!checkOnly && emptySourceBlocked) {
            throw new IllegalStateException("Cannot merge empty migrate pair " + pair.masterMigrate() + "/"
                    + pair.historyMigrate() + " while production contains data; set allowEmptySource=true"
                    + " only when deleting the whole company snapshot is intentional");
        }
        if (!checkOnly && negativeRows > 0) {
            throw new IllegalStateException("Cannot merge " + pair.masterMigrate() + "/" + pair.historyMigrate()
                    + ": migrate contains " + negativeRows + " negative inventory rows");
        }

        long inserted = number(masterPlan.get("toInsert")) + number(historyPlan.get("toInsert"));
        long updated = number(masterPlan.get("toUpdate")) + number(historyPlan.get("toUpdate"));
        long deleted = number(masterPlan.get("toDelete")) + number(historyPlan.get("toDelete"));

        if (!checkOnly) {
            upsert(companyId, pair.master(), pair.masterMigrate());
            upsert(companyId, pair.history(), pair.historyMigrate());
            deleteMissing(companyId, pair.history(), pair.historyMigrate());
            deleteMissing(companyId, pair.master(), pair.masterMigrate());
            verifyExactRows(companyId, pair.master(), pair.masterMigrate());
            verifyExactRows(companyId, pair.history(), pair.historyMigrate());
            log.info("Merged inventory migrate pair {} -> production companyId={} inserted={} updated={} deleted={}",
                    pair.master(), companyId, inserted, updated, deleted);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("master", masterPlan);
        result.put("history", historyPlan);
        result.put("negativeV2Rows", negativeRows);
        result.put("emptySourceBlocked", emptySourceBlocked);
        result.put("inserted", inserted);
        result.put("updated", updated);
        result.put("deleted", deleted);
        return result;
    }

    private Map<String, Object> planTable(Long companyId, String target, String source) {
        String sql = """
                SELECT
                  COUNT(*) FILTER (WHERE t.id IS NULL) AS to_insert,
                  COUNT(*) FILTER (WHERE t.id IS NOT NULL) AS to_update,
                  (SELECT COUNT(*) FROM %1$s.%2$s old
                   WHERE old.company_id=:companyId
                     AND NOT EXISTS (SELECT 1 FROM %1$s.%3$s src
                                     WHERE src.company_id=:companyId AND src.id=old.id)) AS to_delete,
                  COUNT(*) AS v2_rows
                FROM %1$s.%3$s s
                LEFT JOIN %1$s.%2$s t ON t.id=s.id AND t.company_id=:companyId
                WHERE s.company_id=:companyId
                """.formatted(SCHEMA, target, source);
        Map<String, Object> row = jdbcTemplate.queryForMap(sql, Map.of("companyId", companyId));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("source", source);
        result.put("target", target);
        result.put("v2Rows", number(row.get("v2_rows")));
        result.put("toInsert", number(row.get("to_insert")));
        result.put("toUpdate", number(row.get("to_update")));
        result.put("toDelete", number(row.get("to_delete")));
        return result;
    }

    private void upsert(Long companyId, String target, String source) {
        List<String> columns = columns(target);
        String names = String.join(",", columns);
        String updates = columns.stream().filter(column -> !"id".equals(column))
                .map(column -> column + "=EXCLUDED." + column)
                .reduce((left, right) -> left + "," + right)
                .orElseThrow();
        String sql = "INSERT INTO " + SCHEMA + "." + target + " (" + names + ") SELECT " + names
                + " FROM " + SCHEMA + "." + source + " WHERE company_id=:companyId"
                + " ON CONFLICT (id) DO UPDATE SET " + updates;
        jdbcTemplate.update(sql, Map.of("companyId", companyId));
    }

    private void deleteMissing(Long companyId, String target, String source) {
        jdbcTemplate.update("DELETE FROM " + SCHEMA + "." + target + " t"
                        + " WHERE t.company_id=:companyId AND NOT EXISTS (SELECT 1 FROM " + SCHEMA + "."
                        + source + " s WHERE s.company_id=:companyId AND s.id=t.id)",
                Map.of("companyId", companyId));
    }

    private void validateCompatibleColumns(String target, String source) {
        List<String> targetColumns = columns(target);
        List<String> sourceColumns = columns(source);
        if (targetColumns.isEmpty() || sourceColumns.isEmpty()) {
            throw new IllegalStateException("Required merge table does not exist: " + target + " or " + source);
        }
        if (!Set.copyOf(targetColumns).equals(Set.copyOf(sourceColumns))) {
            throw new IllegalStateException("Column mismatch between " + source + " and " + target
                    + "; migrate tables must have exactly the same insertable columns as production");
        }
        if (!targetColumns.contains("id") || !targetColumns.contains("company_id")) {
            throw new IllegalStateException("Merge table must contain id and company_id: " + target);
        }
    }

    private List<String> columns(String table) {
        return jdbcTemplate.queryForList("""
                SELECT column_name
                FROM information_schema.columns
                WHERE table_schema=:schema AND table_name=:table
                  AND is_generated='NEVER'
                ORDER BY ordinal_position
                """, Map.of("schema", SCHEMA, "table", table), String.class);
    }

    private void validateIdsBelongToCompany(Long companyId, String target, String source) {
        Long conflicts = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + SCHEMA + "." + source + " s"
                        + " JOIN " + SCHEMA + "." + target + " t ON t.id=s.id"
                        + " WHERE s.company_id=:companyId AND t.company_id<>:companyId",
                Map.of("companyId", companyId), Long.class);
        if (conflicts != null && conflicts > 0) {
            throw new IllegalStateException("ID collision with another company between " + source + " and " + target);
        }
    }

    private void validateHistoryParents(Long companyId, TablePair pair) {
        Long orphans = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + SCHEMA + "." + pair.historyMigrate()
                        + " h LEFT JOIN " + SCHEMA + "." + pair.masterMigrate() + " m"
                        + " ON m.company_id=h.company_id AND m.id=h." + pair.parentColumn()
                        + " WHERE h.company_id=:companyId AND m.id IS NULL",
                Map.of("companyId", companyId), Long.class);
        if (orphans != null && orphans > 0) {
            throw new IllegalStateException(pair.historyMigrate() + " contains " + orphans
                    + " rows without a migrate master");
        }
    }

    private long countNegativeRows(Long companyId, TablePair pair) {
        String masterCondition;
        String historyCondition;
        if (pair.master().equals("item_warehouse")) {
            masterCondition = "COALESCE(on_hand,0)<0 OR COALESCE(available,0)<0";
            historyCondition = "COALESCE(on_hand,0)<0 OR COALESCE(available,0)<0";
        } else {
            masterCondition = "COALESCE(available,0)<0";
            historyCondition = "COALESCE(available,0)<0";
        }
        Long count = jdbcTemplate.queryForObject("SELECT (SELECT COUNT(*) FROM " + SCHEMA + "."
                        + pair.masterMigrate() + " WHERE company_id=:companyId AND (" + masterCondition + "))"
                        + " + (SELECT COUNT(*) FROM " + SCHEMA + "." + pair.historyMigrate()
                        + " WHERE company_id=:companyId AND (" + historyCondition + "))",
                Map.of("companyId", companyId), Long.class);
        return count == null ? 0 : count;
    }

    private void verifyExactRows(Long companyId, String target, String source) {
        String selectedColumns = String.join(",", columns(target));
        Long differences = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                  (SELECT %4$s FROM %1$s.%2$s WHERE company_id=:companyId
                   EXCEPT SELECT %4$s FROM %1$s.%3$s WHERE company_id=:companyId)
                  UNION ALL
                  (SELECT %4$s FROM %1$s.%3$s WHERE company_id=:companyId
                   EXCEPT SELECT %4$s FROM %1$s.%2$s WHERE company_id=:companyId)
                ) differences
                """.formatted(SCHEMA, target, source, selectedColumns),
                Map.of("companyId", companyId), Long.class);
        if (differences != null && differences > 0) {
            throw new IllegalStateException("Post-merge row verification failed for " + target);
        }
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private record TablePair(String master, String masterMigrate, String history, String historyMigrate,
                             String parentColumn) {
    }
}
