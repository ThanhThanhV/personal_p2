package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.migrate.dto.inventory.InventoryV2MergeRequest;
import com.xdp.inv.migrate.service.revalue.InventoryWorkspaceValuation;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MessageContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Đồng bộ snapshot đã đối soát từ migrate_* sang sáu bảng tồn kho gốc.
 * Luồng: khóa company -> nạp metadata một lần -> kiểm tồn/nguồn/tiền -> fence -> upsert -> dọn -> đối soát.
 * Các vòng theo TablePair chỉ tối đa ba cặp cố định; mỗi câu SQL xử lý cả tập company, không theo từng phiếu.
 */
@Slf4j
@Service
public class InventoryV2MergeService {

    private static final String SCHEMA = "scm_inv_service";
    private static final Map<String, TablePair> TABLE_PAIRS = Map.of(
            InventoryV2RebuildService.ITEM_SITE,
            new TablePair("item_site", "migrate_item_site", "item_site_history", "migrate_item_site_history",
                    "item_site_id"),
            InventoryV2RebuildService.ITEM_WAREHOUSE,
            new TablePair("item_warehouse", "migrate_item_warehouse",
                    "item_warehouse_history", "migrate_item_warehouse_history", "item_warehouse_id"),
            InventoryV2RebuildService.LOT,
            new TablePair("lot_master", "migrate_lot_master", "lot_history", "migrate_lot_history", "lot_id"));

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final InventoryV2RebuildService inventoryV2RebuildService;
    private final InventoryWorkspaceValuation valuation;
    private final MdInventoryCatalog mdCatalog;

    @Autowired
    public InventoryV2MergeService(NamedParameterJdbcTemplate jdbcTemplate,
                                   InventoryV2RebuildService inventoryV2RebuildService,
                                   InventoryWorkspaceValuation valuation, MdInventoryCatalog mdCatalog) {
        this.mdCatalog = mdCatalog;
        this.jdbcTemplate = jdbcTemplate;
        this.inventoryV2RebuildService = inventoryV2RebuildService;
        this.valuation = valuation;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> merge(RequestContext context, InventoryV2MergeRequest request) {
        return merge(context, request, List.of());
    }

    /** Workspace của resync chỉ chứa tập hàng đã dựng; tuyệt đối không dọn master/history của hàng khác. */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> mergeApprovedItems(RequestContext context, List<Long> itemIds, boolean checkOnly) {
        return mergeApprovedItems(context, itemIds, checkOnly, false);
    }

    /** Rollback đã xác định tập hàng từ nguồn dưới khóa mới được phép dọn cặp không còn movement. */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> mergeApprovedItems(RequestContext context, List<Long> itemIds, boolean checkOnly,
                                                 boolean allowEmptySource) {
        if (itemIds == null || itemIds.isEmpty()) {
            throw new IllegalArgumentException("Cần chọn hàng hóa trước khi đồng bộ các cặp tồn GR-PO.");
        }
        InventoryV2MergeRequest request = InventoryV2MergeRequest.builder().check(checkOnly)
                .allowEmptySource(allowEmptySource)
                .pairs(List.of(InventoryV2RebuildService.ITEM_SITE, InventoryV2RebuildService.ITEM_WAREHOUSE,
                        InventoryV2RebuildService.LOT)).maxDifferenceDetails(1000).build();
        return merge(context, request, List.copyOf(itemIds));
    }

    private Map<String, Object> merge(RequestContext context, InventoryV2MergeRequest request, List<Long> itemIds) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new IllegalArgumentException("A valid company id is required");
        }
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }

        Long companyId = context.getCompanyId();
        boolean checkOnly = !Boolean.FALSE.equals(request.getCheck());
        boolean allowEmptySource = Boolean.TRUE.equals(request.getAllowEmptySource());
        Set<String> requestedPairs = inventoryV2RebuildService.resolvePairs(request.getPairs());
        request.setTargetTable("migrate");
        Map<String, Object> params = Map.of("companyId", companyId);
        if (valuation != null) {
            // Redis trước advisory SQL, cùng thứ tự với revalue/job tháng để tránh chu kỳ chờ khóa.
            valuation.lockCompany(context);
        }

        if (!checkOnly) {
            if (valuation != null) {
                valuation.lockDatabaseCompany(context);
            } else {
                jdbcTemplate.queryForList("SELECT pg_advisory_xact_lock(:companyId)", params);
            }
        }

        // Metadata chỉ sống trong request này: tránh query lặp, đồng thời không cache schema cũ giữa các lần deploy.
        Map<String, List<String>> tableColumns = loadColumns(requestedPairs);

        Map<String, Object> pairResults = new LinkedHashMap<>();
        long totalInserted = 0;
        long totalUpdated = 0;
        long totalDeleted = 0;
        for (String pairName : requestedPairs) {
            TablePair pair = TABLE_PAIRS.get(pairName);
            Map<String, Object> pairResult = planPair(context, pair, allowEmptySource, itemIds, tableColumns);
            pairResults.put(pairName, pairResult);
            totalInserted += number(pairResult.get("inserted"));
            totalUpdated += number(pairResult.get("updated"));
            totalDeleted += number(pairResult.get("deleted"));
        }

        InventoryWorkspaceValidator validator = new InventoryWorkspaceValidator(jdbcTemplate);
        boolean hasLinks = requestedPairs.contains(InventoryV2RebuildService.LOT)
                && Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM scm_inv_service.migrate_lot_history
                  WHERE company_id=:companyId AND old_data LIKE '%"inventoryRebuild":%')
                """, params, Boolean.class));
        String catalog = hasLinks ? InventoryUnitConversionSql.loadCatalog(jdbcTemplate, mdCatalog, context, false)
                : "[]";
        InventoryLotReferenceMerge references = new InventoryLotReferenceMerge(jdbcTemplate, itemIds, catalog);
        boolean hasMoneyPlan = hasLinks && Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM scm_inv_service.migrate_lot_history
                  WHERE company_id=:companyId AND old_data LIKE '%"valuationEngine"%')
                """, params, Boolean.class));
        // Bản WAC đã chốt không replay/kiểm công thức lần hai. Digest kiểm nguyên vẹn bản dựng trước ghi.
        // Workspace structural legacy chưa có kế hoạch vẫn giữ gate cũ để tương thích.
        Map<String, Object> validation = hasMoneyPlan ? new LinkedHashMap<>(Map.of(
                "companyId", companyId, "targetTable", "migrate", "readyToMerge", true,
                "totalErrors", 0L, "issues", List.of(), "message", "Dùng kết quả và kế hoạch đã chốt tại bước WAC."))
                : validator.inspect(companyId, requestedPairs,
                        request.getMaxDifferenceDetails() == null ? 20 : request.getMaxDifferenceDetails(), null,
                        rows -> mdCatalog.enrichCatalogMaps(context, rows));
        Map<String, Object> referencePlan = Map.of("referencesToUpdate", 0L);
        if (hasLinks) {
            referencePlan = references.inspect(companyId,
                    request.getMaxDifferenceDetails() == null ? 20 : request.getMaxDifferenceDetails(),
                    rows -> mdCatalog.enrichCatalogMaps(context, rows));
            List<Object> issues = new ArrayList<>((List<?>) validation.get("issues"));
            issues.addAll((List<?>) referencePlan.get("issues"));
            long total = number(validation.get("totalErrors")) + number(referencePlan.get("totalErrors"));
            if (requestedPairs.size() != TABLE_PAIRS.size()) {
                total++;
                issues.add(Map.of("rule", "inventory_migrate_merge_all_pairs_required", "totalRows", 1L));
            }
            validation.put("issues", issues);
            validation.put("totalErrors", total);
            validation.put("readyToMerge", total == 0);
        }
        boolean legacyBlocked = pairResults.values().stream().anyMatch(value -> {
            Map<?, ?> pair = (Map<?, ?>) value;
            return Boolean.TRUE.equals(pair.get("emptySourceBlocked")) || number(pair.get("negativeV2Rows")) > 0;
        });
        if (legacyBlocked) {
            validation.put("readyToMerge", false);
            validation.put("blockedPairPlans", pairResults);
        }
        if (!Boolean.TRUE.equals(validation.get("readyToMerge"))) {
            validation.put("message", MessageContext.getMessage("inventory_migrate.source.merge_blocked",
                    Locale.forLanguageTag("vi")));
        }
        // Cùng điều kiện chặn cho check/apply trước khi báo ready hoặc ghi bất kỳ bảng gốc nào.
        if (number(validation.get("totalErrors")) > 0) {
            validator.requireValid(validation);
        }
        for (Map.Entry<String, Object> entry : pairResults.entrySet()) {
            Map<?, ?> plan = (Map<?, ?>) entry.getValue();
            if (Boolean.TRUE.equals(plan.get("emptySourceBlocked"))) {
                throw new IllegalStateException("Cannot merge empty migrate pair " + entry.getKey()
                        + "; chỉ đặt allowEmptySource=true khi chủ động xóa toàn bộ snapshot công ty. " + plan);
            }
            if (number(plan.get("negativeV2Rows")) > 0) {
                throw new IllegalStateException("Cannot merge " + entry.getKey()
                        + ": negative inventory rows. Chi tiết đối soát: " + validation);
            }
        }
        validator.requireValid(validation);
        Map<String, Object> documentValuation = Map.of("applied", false, "legacyWorkspace", true);
        String checkedPlan = null;
        if (hasMoneyPlan) {
            if (valuation == null) {
                throw new IllegalStateException("Workspace có kế hoạch giá; cần cấu hình InventoryWorkspaceValuation để merge nguyên tử.");
            }
            if (checkOnly) {
                documentValuation = valuation.inspect(context, itemIds);
            }
        }
        if (!checkOnly) {
            if (hasMoneyPlan) {
                valuation.publicationFence();
                Map<String, Object> latestReferences = references.inspect(companyId,
                        request.getMaxDifferenceDetails() == null ? 20 : request.getMaxDifferenceDetails(),
                        rows -> mdCatalog.enrichCatalogMaps(context, rows));
                if (number(latestReferences.get("totalErrors")) > 0) {
                    throw new InventoryWorkspaceValidationException(latestReferences);
                }
                // Source/config/workspace phải còn đúng bản WAC dưới fence trước mọi upsert.
                checkedPlan = valuation.prepareApply(context, itemIds);
            }
            // Chỉ ghi theo bảng cố định; không SELECT/save trong vòng các row master/history.
            for (String pairName : requestedPairs) {
                TablePair pair = TABLE_PAIRS.get(pairName);
                upsert(companyId, pair.master(), pair.masterMigrate(), tableColumns.get(pair.master()));
                upsert(companyId, pair.history(), pair.historyMigrate(), tableColumns.get(pair.history()));
            }
            if (hasLinks) {
                referencePlan.put("updated", references.apply(companyId, context.getRequester()));
            }
            if (hasMoneyPlan) {
                documentValuation = valuation.apply(context, itemIds, checkedPlan);
            }

            // Chốt tiền/nối lot thành công mới xóa history cũ trước master; lỗi bất kỳ bước nào rollback cả request.
            for (String pairName : requestedPairs) {
                TablePair pair = TABLE_PAIRS.get(pairName);
                deleteMissing(companyId, pair.history(), pair.historyMigrate(), itemIds);
                deleteMissing(companyId, pair.master(), pair.masterMigrate(), itemIds);
                verifyExactRows(companyId, pair.master(), pair.masterMigrate(), itemIds, tableColumns.get(pair.master()));
                verifyExactRows(companyId, pair.history(), pair.historyMigrate(), itemIds, tableColumns.get(pair.history()));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("companyId", companyId);
        result.put("checkOnly", checkOnly);
        result.put("targetTable", "migrate");
        result.put("readyToMerge", validation.get("readyToMerge"));
        result.put("workspaceValidation", validation);
        result.put("lotReferences", referencePlan);
        result.put("documentValuation", documentValuation);
        result.put("pairs", pairResults);
        result.put("totalInserted", totalInserted);
        result.put("totalUpdated", totalUpdated);
        result.put("totalDeleted", totalDeleted);
        result.put("message", checkOnly
                ? "Đã kiểm tra dữ liệu migrate; đủ điều kiện merge, chưa thay đổi bảng gốc."
                : "Đã đồng bộ toàn phần dữ liệu migrate sang bảng gốc trong một transaction.");
        if (!hasMoneyPlan && hasLinks) {
            result.put("message", result.get("message") + " Workspace này chưa có kế hoạch đồng bộ tiền chứng từ. "
                    + "Muốn sửa giá/tổng phiếu/Nợ-Có, dựng lại /wac/recalculate-all với rebuildFromHeader=true rồi check merge.");
        }
        return result;
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    private Map<String, Object> planPair(Long companyId, TablePair pair, boolean allowEmptySource,
                                         List<Long> itemIds, Map<String, List<String>> tableColumns) {
        validateCompatibleColumns(pair.master(), pair.masterMigrate(), tableColumns);
        validateCompatibleColumns(pair.history(), pair.historyMigrate(), tableColumns);
        validateIdsBelongToCompany(companyId, pair.master(), pair.masterMigrate());
        validateIdsBelongToCompany(companyId, pair.history(), pair.historyMigrate());
        if ("lot_master".equals(pair.master())) {
            // Rebuild lượng/giá không có quyền sửa ngày lô đã dùng; chặn snapshot migrate cũ.
            Long changedDates = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM scm_inv_service.migrate_lot_master v
                    JOIN scm_inv_service.lot_master l ON l.company_id = v.company_id AND l.id = v.id
                    WHERE v.company_id = :companyId
                      AND (v.manufactured_at IS DISTINCT FROM l.manufactured_at
                           OR v.expired_date IS DISTINCT FROM l.expired_date)
                    """, Map.of("companyId", companyId), Long.class);
            if (changedDates != null && changedDates > 0) {
                List<Map<String, Object>> details = jdbcTemplate.queryForList("""
                        SELECT v.id lot_id,v.item_id,i.code item_code,v.site_id,v.warehouse_id,v.location_id,
                               l.manufactured_at original_manufactured_at,v.manufactured_at migrate_manufactured_at,
                               l.expired_date original_expired_date,v.expired_date migrate_expired_date
                        FROM scm_inv_service.migrate_lot_master v
                        JOIN scm_inv_service.lot_master l ON l.company_id=v.company_id AND l.id=v.id
                        LEFT JOIN scm_inv_service.item i ON i.company_id=v.company_id AND i.id=v.item_id
                        WHERE v.company_id=:companyId AND (v.manufactured_at IS DISTINCT FROM l.manufactured_at
                          OR v.expired_date IS DISTINCT FROM l.expired_date) ORDER BY v.id LIMIT 20
                        """, Map.of("companyId", companyId));
                throw new IllegalStateException("Ngày NSX/HSD của migrate khác lô hiện tại; rebuild lại trước khi merge. "
                        + details);
            }
        }

        Map<String, Object> masterPlan = planTable(companyId, pair.master(), pair.masterMigrate(), itemIds);
        Map<String, Object> historyPlan = planTable(companyId, pair.history(), pair.historyMigrate(), itemIds);
        long negativeRows = countNegativeRows(companyId, pair);
        boolean emptySourceBlocked = number(masterPlan.get("v2Rows")) == 0
                && number(historyPlan.get("v2Rows")) == 0
                && (number(masterPlan.get("toDelete")) > 0 || number(historyPlan.get("toDelete")) > 0)
                && !allowEmptySource;
        long inserted = number(masterPlan.get("toInsert")) + number(historyPlan.get("toInsert"));
        long updated = number(masterPlan.get("toUpdate")) + number(historyPlan.get("toUpdate"));
        long deleted = number(masterPlan.get("toDelete")) + number(historyPlan.get("toDelete"));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("master", masterPlan);
        result.put("history", historyPlan);
        result.put("negativeV2Rows", negativeRows);
        result.put("negativeMigrateRows", negativeRows);
        result.put("emptySourceBlocked", emptySourceBlocked);
        result.put("inserted", inserted);
        result.put("updated", updated);
        result.put("deleted", deleted);
        return result;
    }
    */
    private Map<String, Object> planPair(RequestContext context, TablePair pair, boolean allowEmptySource,
                                         List<Long> itemIds, Map<String, List<String>> tableColumns) {
        Long companyId = context.getCompanyId();
        validateCompatibleColumns(pair.master(), pair.masterMigrate(), tableColumns);
        validateCompatibleColumns(pair.history(), pair.historyMigrate(), tableColumns);
        validateIdsBelongToCompany(companyId, pair.master(), pair.masterMigrate());
        validateIdsBelongToCompany(companyId, pair.history(), pair.historyMigrate());
        if ("lot_master".equals(pair.master())) {
            // Rebuild lượng/giá không có quyền sửa ngày lô đã dùng; chặn snapshot migrate cũ.
            Long changedDates = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM scm_inv_service.migrate_lot_master v
                    JOIN scm_inv_service.lot_master l ON l.company_id = v.company_id AND l.id = v.id
                    WHERE v.company_id = :companyId
                      AND (v.manufactured_at IS DISTINCT FROM l.manufactured_at
                           OR v.expired_date IS DISTINCT FROM l.expired_date)
                    """, Map.of("companyId", companyId), Long.class);
            if (changedDates != null && changedDates > 0) {
                List<Map<String, Object>> details = jdbcTemplate.queryForList("""
                        SELECT v.id lot_id,v.item_id,v.site_id,v.warehouse_id,v.location_id,
                               l.manufactured_at original_manufactured_at,v.manufactured_at migrate_manufactured_at,
                               l.expired_date original_expired_date,v.expired_date migrate_expired_date
                        FROM scm_inv_service.migrate_lot_master v
                        JOIN scm_inv_service.lot_master l ON l.company_id=v.company_id AND l.id=v.id
                        WHERE v.company_id=:companyId AND (v.manufactured_at IS DISTINCT FROM l.manufactured_at
                          OR v.expired_date IS DISTINCT FROM l.expired_date) ORDER BY v.id LIMIT 20
                        """, Map.of("companyId", companyId));
                throw new IllegalStateException("Ngày NSX/HSD của migrate khác lô hiện tại; rebuild lại trước khi merge. "
                        + (details.isEmpty() ? details : mdCatalog.enrichCatalogMaps(context, details)));
            }
        }

        Map<String, Object> masterPlan = planTable(companyId, pair.master(), pair.masterMigrate(), itemIds);
        Map<String, Object> historyPlan = planTable(companyId, pair.history(), pair.historyMigrate(), itemIds);
        long negativeRows = countNegativeRows(companyId, pair);
        boolean emptySourceBlocked = number(masterPlan.get("v2Rows")) == 0
                && number(historyPlan.get("v2Rows")) == 0
                && (number(masterPlan.get("toDelete")) > 0 || number(historyPlan.get("toDelete")) > 0)
                && !allowEmptySource;
        long inserted = number(masterPlan.get("toInsert")) + number(historyPlan.get("toInsert"));
        long updated = number(masterPlan.get("toUpdate")) + number(historyPlan.get("toUpdate"));
        long deleted = number(masterPlan.get("toDelete")) + number(historyPlan.get("toDelete"));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("master", masterPlan);
        result.put("history", historyPlan);
        result.put("negativeV2Rows", negativeRows);
        result.put("negativeMigrateRows", negativeRows);
        result.put("emptySourceBlocked", emptySourceBlocked);
        result.put("inserted", inserted);
        result.put("updated", updated);
        result.put("deleted", deleted);
        return result;
    }

    private Map<String, Object> planTable(Long companyId, String target, String source, List<Long> itemIds) {
        String sql = """
                SELECT
                  COUNT(*) FILTER (WHERE t.id IS NULL) AS to_insert,
                  COUNT(*) FILTER (WHERE t.id IS NOT NULL) AS to_update,
                  (SELECT COUNT(*) FROM %1$s.%2$s old
                   WHERE old.company_id=:companyId %4$s
                     AND NOT EXISTS (SELECT 1 FROM %1$s.%3$s src
                                     WHERE src.company_id=:companyId AND src.id=old.id)) AS to_delete,
                  COUNT(*) AS v2_rows
                FROM %1$s.%3$s s
                LEFT JOIN %1$s.%2$s t ON t.id=s.id AND t.company_id=:companyId
                WHERE s.company_id=:companyId
                """.formatted(SCHEMA, target, source, itemScope(target, "old", itemIds));
        Map<String, Object> row = jdbcTemplate.queryForMap(sql, scopeParams(companyId, itemIds));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("source", source);
        result.put("target", target);
        result.put("v2Rows", number(row.get("v2_rows")));
        result.put("toInsert", number(row.get("to_insert")));
        result.put("toUpdate", number(row.get("to_update")));
        result.put("toDelete", number(row.get("to_delete")));
        return result;
    }

    /** Một INSERT SELECT cho toàn tập; ID/tenant đã kiểm trước khi dùng ON CONFLICT. */
    private void upsert(Long companyId, String target, String source, List<String> columns) {
        String names = String.join(",", columns);
        String updates = columns.stream().filter(column -> !"id".equals(column))
                .map(column -> column + "=EXCLUDED." + column)
                .collect(Collectors.joining(","));
        String sql = "INSERT INTO " + SCHEMA + "." + target + " (" + names + ") SELECT " + names
                + " FROM " + SCHEMA + "." + source + " WHERE company_id=:companyId"
                + " ON CONFLICT (id) DO UPDATE SET " + updates;
        jdbcTemplate.update(sql, Map.of("companyId", companyId));
    }

    /** Dọn snapshot đích không còn trong nguồn, không xóa lô cạn vẫn được workspace giữ và history tham chiếu. */
    private void deleteMissing(Long companyId, String target, String source, List<Long> itemIds) {
        jdbcTemplate.update("DELETE FROM " + SCHEMA + "." + target + " t"
                        + " WHERE t.company_id=:companyId" + itemScope(target, "t", itemIds)
                        + " AND NOT EXISTS (SELECT 1 FROM " + SCHEMA + "."
                        + source + " s WHERE s.company_id=:companyId AND s.id=t.id)",
                scopeParams(companyId, itemIds));
    }

    private void validateCompatibleColumns(String target, String source, Map<String, List<String>> tableColumns) {
        List<String> targetColumns = tableColumns.getOrDefault(target, List.of());
        List<String> sourceColumns = tableColumns.getOrDefault(source, List.of());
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

    /** Một query metadata cho tối đa 12 bảng, giữ thứ tự cột chuẩn để upsert và đối chiếu cùng projection. */
    private Map<String, List<String>> loadColumns(Set<String> requestedPairs) {
        List<String> tables = requestedPairs.stream().map(TABLE_PAIRS::get)
                .flatMap(pair -> List.of(pair.master(), pair.masterMigrate(),
                        pair.history(), pair.historyMigrate()).stream())
                .sorted().toList();

        Map<String, List<String>> columns = new LinkedHashMap<>();
        jdbcTemplate.query("""
                /* inventory_merge_columns_batch */
                SELECT table_name,column_name
                FROM information_schema.columns
                WHERE table_schema=:schema AND table_name IN (:tables) AND is_generated='NEVER'
                ORDER BY table_name,ordinal_position
                """, Map.of("schema", SCHEMA, "tables", tables), result -> {
                    String table = result.getString("table_name");
                    columns.computeIfAbsent(table, ignored -> new ArrayList<>()).add(result.getString("column_name"));
                });
        return columns;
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

    /** So đủ mọi cột hai chiều, bắt cả row thừa/thiếu; chỉ dùng metadata đã kiểm trong request hiện tại. */
    private void verifyExactRows(Long companyId, String target, String source, List<Long> itemIds,
                                  List<String> columns) {
        String selectedColumns = String.join(",", columns);
        Long differences = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                  (SELECT %4$s FROM %1$s.%2$s t WHERE company_id=:companyId %5$s
                   EXCEPT SELECT %4$s FROM %1$s.%3$s WHERE company_id=:companyId)
                  UNION ALL
                  (SELECT %4$s FROM %1$s.%3$s WHERE company_id=:companyId
                   EXCEPT SELECT %4$s FROM %1$s.%2$s t WHERE company_id=:companyId %5$s)
                ) differences
                """.formatted(SCHEMA, target, source, selectedColumns, itemScope(target, "t", itemIds)),
                scopeParams(companyId, itemIds), Long.class);
        if (differences != null && differences > 0) {
            throw new IllegalStateException("Post-merge row verification failed for " + target);
        }
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private Map<String, Object> scopeParams(Long companyId, List<Long> itemIds) {
        return itemIds.isEmpty() ? Map.of("companyId", companyId)
                : Map.of("companyId", companyId, "resyncItemIds", InventoryResyncScope.bindIds(itemIds));
    }

    private String itemScope(String table, String alias, List<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return "";
        }
        String predicate = alias + ".item_id = ANY(CAST(:resyncItemIds AS bigint[]))";
        for (TablePair pair : TABLE_PAIRS.values()) {
            if (table.equals(pair.history())) {
                predicate += " OR " + alias + "." + pair.parentColumn()
                        + " IN (SELECT id FROM " + SCHEMA + "." + pair.master()
                        + " WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])))"
                        + " OR " + alias + "." + pair.parentColumn()
                        + " IN (SELECT id FROM " + SCHEMA + "." + pair.masterMigrate()
                        + " WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[])))";
            }
        }
        return " AND (" + predicate + ")";
    }

    private record TablePair(String master, String masterMigrate, String history, String historyMigrate,
                             String parentColumn) {
    }
}
