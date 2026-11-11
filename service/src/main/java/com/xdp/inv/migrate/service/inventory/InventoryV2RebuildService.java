package com.xdp.inv.migrate.service.inventory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.constant.MigrationConstants;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;
import org.springframework.beans.factory.annotation.Autowired;

import com.xdp.inv.migrate.dto.wac.ItemSiteTarget;
import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;

import com.xdp.lib.utils.SnowflakeId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.temporal.TemporalAccessor;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/** Dựng và đối soát tồn trong sáu bảng migrate_*; các bảng không hậu tố là nguồn chuẩn. */
@Slf4j
@Service
@RequiredArgsConstructor(onConstructor_ = @Autowired)
public class InventoryV2RebuildService {

    private static final ObjectMapper WORKSPACE_JSON = new ObjectMapper();
    public static final String ITEM_SITE = MigrationConstants.InventoryEntityType.ITEM_SITE;
    public static final String ITEM_WAREHOUSE = MigrationConstants.InventoryEntityType.ITEM_WAREHOUSE;
    public static final String LOT = MigrationConstants.InventoryEntityType.LOT;
    private static final Set<String> SUPPORTED = Set.of(ITEM_SITE, ITEM_WAREHOUSE, LOT);
    private static final java.math.MathContext UNIT_MATH = MigrationConstants.DECIMAL_CONTEXT;
    private static final List<String> QUANTITY_COLUMNS = List.of(
            "quantity", "available", "on_hand", "allocated", "allocated_so", "allocated_gi",
            "quantity_po", "quantity_pp");
    private static final List<String> COST_COLUMNS = List.of(
            "unit_cost", "last_cost", "average_cost", "standard_cost");
    private static final Map<String, String> MIGRATE_SOURCE_TABLES = Map.of(
            "migrate_item_site", "item_site",
            "migrate_item_site_history", "item_site_history",
            "migrate_item_warehouse", "item_warehouse",
            "migrate_item_warehouse_history", "item_warehouse_history",
            "migrate_lot_master", "lot_master",
            "migrate_lot_history", "lot_history");

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final MdInventoryCatalog mdCatalog;
    private final AtomicLong lastHistoryModifiedMillis = new AtomicLong();

    private java.sql.Timestamp nextHistoryModifiedDate() {
        long currentMillis = System.currentTimeMillis();
        long nextMillis = lastHistoryModifiedMillis.updateAndGet(
                previous -> Math.max(currentMillis, previous + 1));
        return new java.sql.Timestamp(nextMillis);
    }

    public String loadCatalog(RequestContext context) {
        return InventoryUnitConversionSql.loadCatalog(jdbcTemplate, mdCatalog, context);
    }

    public Set<String> resolvePairs(List<String> requested) {
        if (requested == null || requested.isEmpty()) return new LinkedHashSet<>(SUPPORTED);
        Set<String> result = new LinkedHashSet<>();
        for (String value : requested) {
            String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
            if (!SUPPORTED.contains(normalized)) {
                throw new IllegalArgumentException("Unsupported rebuild pair '" + value
                        + "'. Supported values: ITEM_SITE, ITEM_WAREHOUSE, LOT");
            }
            result.add(normalized);
        }
        return result;
    }

    public void ensureTable(String table) {
        String normalized = table == null ? "" : table.trim().toLowerCase(Locale.ROOT)
                .replace("scm_inv_service.", "");
        String source = MIGRATE_SOURCE_TABLES.get(normalized);
        if (source == null) {
            throw new IllegalArgumentException("Unsupported migrate table: " + table);
        }
        jdbcTemplate.update("CREATE TABLE IF NOT EXISTS scm_inv_service." + normalized
                + " (LIKE scm_inv_service." + source + " INCLUDING ALL)", Collections.emptyMap());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void prepareWorkspace() {
        if (workspaceTablesExist()) {
            return;
        }
        // DDL commit riêng trước transaction dữ liệu: lỗi chứng từ vẫn để lại đủ sáu cấu trúc rỗng.
        jdbcTemplate.queryForList("SELECT pg_advisory_xact_lock(hashtext('scm_inventory_migrate_schema'))", Map.of());
        ensureWorkspaceTables();
    }

    private boolean workspaceTablesExist() {
        List<String> tables = List.copyOf(MIGRATE_SOURCE_TABLES.keySet());
        Long existing = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM unnest(ARRAY[:tables]::text[]) t(name)
                WHERE to_regclass('scm_inv_service.' || t.name) IS NOT NULL
                """, Map.of("tables", tables), Long.class);
        return existing != null && existing == tables.size();
    }

    private void ensureWorkspaceTables() {
        if (workspaceTablesExist()) {
            return;
        }
        for (String table : MIGRATE_SOURCE_TABLES.keySet()) {
            ensureTable(table);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rebuild(Long companyId, String requester,
                                       WacRecalculateRequest request, Set<String> pairs) {
        return rebuild(companyId, requester, request, pairs, false);
    }

    /** Chỉ caller resync nội bộ được dựng toàn lịch sử của tập hàng đã khóa; API WAC vẫn giữ gate toàn công ty. */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rebuildApprovedItems(Long companyId, String requester, List<Long> itemIds) {
        if (itemIds == null || itemIds.isEmpty() || itemIds.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Cần xác định đầy đủ hàng hóa trước khi phục hồi tồn GR-PO.");
        }
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .itemIds(List.copyOf(new LinkedHashSet<>(itemIds))).rebuildFromHeader(true).check(false)
                .maxDifferenceDetails(1000).build();
        return rebuild(companyId, requester, request, SUPPORTED, true);
    }

    private Map<String, Object> rebuild(Long companyId, String requester,
                                        WacRecalculateRequest request, Set<String> pairs, boolean itemScoped) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (companyId == null || companyId <= 0 || request == null) {
            throw new IllegalArgumentException("Cần chọn công ty hợp lệ và truyền yêu cầu dựng tồn kho.");
        }
        request.normalizeTargetTable();
        if (Boolean.TRUE.equals(request.getUseProd())) {
            result.put("skipped", true);
            return result;
        }
        if (!Boolean.TRUE.equals(request.getCheck())) {
            jdbcTemplate.queryForList("SELECT pg_advisory_xact_lock(:companyId)", Map.of("companyId", companyId));
        }
        String catalog = loadCatalog(RequestContext.of(companyId, requester));
        validateTransactionUnits(companyId, request, catalog);
        result.put("recoveredUnitConversions", jdbcTemplate.queryForList(InventoryUnitConversionSql.withCatalogEvidence("""
                SELECT COUNT(*) OVER() total_count,r.item_id,i.code item_code,r.from_unit,r.to_unit,r.rate,
                       r.evidence_count,r.evidence_sources
                FROM inventory_unit_recovered r
                JOIN inventory_rebuild_exchange e ON e.company_id=r.company_id AND e.item_id=r.item_id AND e.id=0
                  AND e.from_unit=r.from_unit AND e.to_unit=r.to_unit
                LEFT JOIN md_items i ON i.company_id=r.company_id AND i.id=r.item_id
                ORDER BY r.item_id,r.from_unit LIMIT :detailLimit
                """), Map.of("companyId", companyId, "detailLimit", detailLimit(request), "mdItems", catalog)));
        if (pairs.contains(ITEM_WAREHOUSE) || pairs.contains(LOT)) {
            validateTransferAllocations(companyId, request, catalog);
        }
        if (Boolean.TRUE.equals(request.getCheck())) {
            result.putAll(checkPhysicalPairs(companyId, requester, request, pairs));
            Set<String> physical = new LinkedHashSet<>(pairs);
            physical.remove(ITEM_SITE);
            result.put("workspaceValidation", new InventoryWorkspaceValidator(jdbcTemplate)
                    .inspect(companyId, physical, detailLimit(request), request.getDifferenceTolerance(),
                            rows -> mdCatalog.enrichCatalogMaps(RequestContext.of(companyId, requester), rows)));
            return result;
        }
        if (Boolean.TRUE.equals(request.getRebuildFromHeader())) {
            return rebuildFromDocuments(companyId, requester, request, result, itemScoped, catalog);
        }
        long started = System.nanoTime();
        List<InventoryWorkspaceValidationException> timelineErrors = new ArrayList<>();
        InventoryDocumentRebuilder documents = new InventoryDocumentRebuilder(jdbcTemplate, this::batchUpsert, false, catalog);
        if (pairs.contains(ITEM_SITE)) {
            long pairStarted = System.nanoTime();
            assertTables("migrate_item_site", "migrate_item_site_history");
            if (shouldRebuild(request)
                    || targetHistoryIsEmpty(companyId, request, "migrate_item_site_history")) {
                result.put("itemSite", rebuildItemSitePair(companyId, requester, request, catalog));
            } else {
                result.put("itemSite", Map.of("reusedExistingV2", true));
            }
            validateCommands("migrate_item_site_history", companyId);
            validateTransferConservation("migrate_item_site_history", companyId);
            log.info("WAC migrate rebuild pair ITEM_SITE completed companyId={} elapsedMs={}",
                    companyId, (System.nanoTime() - pairStarted) / 1_000_000L);
        }
        if (pairs.contains(ITEM_WAREHOUSE)) {
            long pairStarted = System.nanoTime();
            assertTables("migrate_item_warehouse", "migrate_item_warehouse_history");
            if (shouldRebuild(request)
                    || targetHistoryIsEmpty(companyId, request, "migrate_item_warehouse_history")) {
                result.put("itemWarehouse", rebuildPair(companyId, requester, request,
                        "item_warehouse", "migrate_item_warehouse",
                        "item_warehouse_history", "migrate_item_warehouse_history", "item_warehouse_id", catalog));
            } else {
                result.put("itemWarehouse", Map.of("reusedExistingV2", true));
            }
            restoreDocuments(companyId, requester, request, true, documents, result, "itemWarehouse");
            try {
                replayWarehouse(companyId, requester, request);
                documents.finishWarehouses(companyId, requester);
            } catch (InventoryWorkspaceValidationException exception) {
                timelineErrors.add(exception);
            }
            log.info("WAC migrate rebuild pair ITEM_WAREHOUSE completed companyId={} elapsedMs={}",
                    companyId, (System.nanoTime() - pairStarted) / 1_000_000L);
        }
        if (pairs.contains(LOT)) {
            long pairStarted = System.nanoTime();
            assertTables("migrate_lot_master", "migrate_lot_history");
            if (shouldRebuild(request)
                    || targetHistoryIsEmpty(companyId, request, "migrate_lot_history")) {
                result.put("lot", rebuildPair(companyId, requester, request,
                        "lot_master", "migrate_lot_master", "lot_history", "migrate_lot_history", "lot_id", catalog));
            } else {
                result.put("lot", Map.of("reusedExistingV2", true));
            }
            restoreDocuments(companyId, requester, request, false, documents, result, "lot");
            try {
                replayLots(companyId, requester, request);
            } catch (InventoryWorkspaceValidationException exception) {
                timelineErrors.add(exception);
            }
            log.info("WAC migrate rebuild pair LOT completed companyId={} elapsedMs={}",
                    companyId, (System.nanoTime() - pairStarted) / 1_000_000L);
        }
        if (!timelineErrors.isEmpty()) {
            // Hai phép preview chưa ghi số dư âm. Gom đủ lỗi kho/lô rồi rollback toàn bộ workspace.
            List<Object> issues = new ArrayList<>();
            long total = 0;
            for (InventoryWorkspaceValidationException exception : timelineErrors) {
                issues.addAll((List<?>) exception.getReport().get("issues"));
                total += ((Number) exception.getReport().get("totalErrors")).longValue();
            }
            throw new InventoryWorkspaceValidationException(Map.of("companyId", companyId,
                    "targetTable", "migrate", "readyToMerge", false, "totalErrors", total, "issues", issues));
        }
        InventoryWorkspaceValidator validator = new InventoryWorkspaceValidator(jdbcTemplate);
        Map<String, Object> validation = validator.inspect(companyId, pairs,
                detailLimit(request), request.getDifferenceTolerance(),
                rows -> mdCatalog.enrichCatalogMaps(RequestContext.of(companyId, requester), rows));
        validator.requireValid(validation);
        result.put("workspaceValidation", validation);
        result.put("elapsedMs", (System.nanoTime() - started) / 1_000_000L);
        return result;
    }

    private Map<String, Object> rebuildFromDocuments(Long companyId, String requester,
            WacRecalculateRequest request, Map<String, Object> result, boolean itemScoped, String catalog) {
        if (request.getMonths() != null && !request.getMonths().isEmpty()
                || !itemScoped && request.getItemIds() != null && !request.getItemIds().isEmpty()
                || request.getSiteIds() != null && !request.getSiteIds().isEmpty()
                || request.getTargets() != null && !request.getTargets().isEmpty()) {
            throw InventoryRebuildProblems.failure(Map.of("company_id", companyId),
                    "inventory_migrate_header_full_scope_required", Map.of());
        }
        long started = System.nanoTime();
        ensureWorkspaceTables();
        for (String table : List.of("migrate_item_site_history", "migrate_item_warehouse_history",
                "migrate_lot_history", "migrate_item_site", "migrate_item_warehouse", "migrate_lot_master")) {
            jdbcTemplate.update("DELETE FROM scm_inv_service." + table + " WHERE company_id=:companyId",
                    Map.of("companyId", companyId));
        }
        InventoryDocumentRebuilder documents = new InventoryDocumentRebuilder(jdbcTemplate, this::bulkUpsert, true, catalog);
        List<InventoryWorkspaceValidationException> problems = new ArrayList<>();
        Map<String, Object> scope = new HashMap<>();
        String filter = buildFilter(request, scope, "m.item_id", "m.site_id");
        Map<Boolean, Map<String, Object>> restored = documents.restoreBoth(
                companyId, requester, request, filter, scope);
        for (Boolean warehouse : List.of(true, false)) {
            Map<String, Object> count = new LinkedHashMap<>(restored.get(warehouse));
            count.put("masters", count.get("restoredMasters"));
            count.put("histories", count.get("restoredHistories"));
            result.put(warehouse ? "itemWarehouse" : "lot", count);
        }
        try {
            replayWarehouse(companyId, requester, request);
            documents.finishWarehouses(companyId, requester);
        } catch (InventoryWorkspaceValidationException exception) {
            problems.add(exception);
        }
        try {
            replayLots(companyId, requester, request);
        } catch (InventoryWorkspaceValidationException exception) {
            problems.add(exception);
        }
        if (!problems.isEmpty()) {
            List<Object> issues = new ArrayList<>();
            long total = 0;
            for (InventoryWorkspaceValidationException exception : problems) {
                issues.addAll((List<?>) exception.getReport().get("issues"));
                total += ((Number) exception.getReport().get("totalErrors")).longValue();
            }
            throw new InventoryWorkspaceValidationException(Map.of("companyId", companyId, "targetTable", "migrate",
                    "readyToMerge", false, "totalErrors", total, "issues", issues));
        }
        InventoryWorkspaceValidator validator = new InventoryWorkspaceValidator(jdbcTemplate);
        Map<String, Object> validation = validator.inspect(companyId, Set.of(ITEM_WAREHOUSE, LOT),
                detailLimit(request), request.getDifferenceTolerance(),
                rows -> mdCatalog.enrichCatalogMaps(RequestContext.of(companyId, requester), rows));
        validator.requireValid(validation);
        result.put("workspaceValidation", validation);
        result.put("headerBasedClean", true);
        result.put("createdTables", MIGRATE_SOURCE_TABLES.keySet());
        result.put("elapsedMs", (System.nanoTime() - started) / 1_000_000L);
        return result;
    }

    private void restoreDocuments(Long companyId, String requester, WacRecalculateRequest request,
                                  boolean warehouse, InventoryDocumentRebuilder documents,
                                  Map<String, Object> result, String key) {
        if (!Boolean.TRUE.equals(request.getRebuildFromHeader())) {
            return;
        }
        Map<String, Object> params = new HashMap<>();
        String filter = buildFilter(request, params, "m.item_id", "m.site_id");
        Map<String, Object> restored = documents.restore(companyId, requester, request, warehouse, filter, params);
        Map<String, Object> counts = new LinkedHashMap<>();
        Object copied = result.get(key);
        if (copied instanceof Map<?, ?> original) {
            original.forEach((name, value) -> counts.put(name.toString(), value));
        }
        counts.putAll(restored);
        counts.put("masters", ((Number) counts.getOrDefault("masters", 0L)).longValue()
                + ((Number) restored.get("restoredMasters")).longValue());
        counts.put("histories", ((Number) counts.getOrDefault("histories", 0L)).longValue()
                + ((Number) restored.get("restoredHistories")).longValue());
        result.put(key, counts);
    }

    private Map<String, Object> rebuildItemSitePair(Long companyId, String requester,
                                                     WacRecalculateRequest request, String catalog) {
        if (!isCompanyPricing(companyId)) {
            return rebuildPair(companyId, requester, request, "item_site", "migrate_item_site",
                    "item_site_history", "migrate_item_site_history", "item_site_id", catalog);
        }
        List<ItemSiteTarget> originalTargets = request.getTargets();
        List<Long> originalSiteIds = request.getSiteIds();
        List<Long> originalItemIds = request.getItemIds();
        LinkedHashSet<Long> itemIds = new LinkedHashSet<>();
        if (originalItemIds != null) itemIds.addAll(originalItemIds);
        if (originalTargets != null) {
            originalTargets.stream().filter(Objects::nonNull).map(ItemSiteTarget::getItemId)
                    .filter(Objects::nonNull).forEach(itemIds::add);
        }
        request.setTargets(Collections.emptyList());
        request.setSiteIds(Collections.emptyList());
        request.setItemIds(new ArrayList<>(itemIds));
        try {
            return rebuildPair(companyId, requester, request, "item_site", "migrate_item_site",
                    "item_site_history", "migrate_item_site_history", "item_site_id", catalog);
        } finally {
            request.setTargets(originalTargets);
            request.setSiteIds(originalSiteIds);
            request.setItemIds(originalItemIds);
        }
    }

    private boolean isCompanyPricing(Long companyId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT UPPER(COALESCE(config::jsonb ->> 'type','COMPANY')) pricing_scope
                FROM scm_inv_service.config
                WHERE company_id=:companyId AND type='item_site' AND status=1
                ORDER BY create_date DESC,id DESC LIMIT 1
                """, Map.of("companyId", companyId));
        return rows.isEmpty() || !"SITE".equalsIgnoreCase(Objects.toString(rows.get(0).get("pricing_scope"), ""));
    }

    private Map<String, Object> checkPhysicalPairs(Long companyId, String requester,
                                                   WacRecalculateRequest request,
                                                   Set<String> pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("tolerance", request.getDifferenceTolerance() == null
                ? new java.math.BigDecimal("0.000001") : request.getDifferenceTolerance().abs());
        params.put("detailLimit", detailLimit(request));
        String checkTimeline = timelineExpression(
                Boolean.TRUE.equals(request.getRebuildFromHeader()), "h", "ih");
        if (pairs.contains(ITEM_WAREHOUSE)) {
            assertTables("migrate_item_warehouse", "migrate_item_warehouse_history");
            Integer negative = countNegativeMovements("item_warehouse_history", "item_warehouse_id",
                    companyId, request);
            Integer mismatch = jdbcTemplate.queryForObject("""
                    WITH latest AS (
                      SELECT DISTINCT ON (h.item_warehouse_id) h.item_warehouse_id,h.on_hand,h.available
                      FROM scm_inv_service.migrate_item_warehouse_history h
                      LEFT JOIN scm_inv_service.inv_header ih
                        ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                      WHERE h.company_id=:companyId AND h.status=1
                        AND (h.inv_header_id IS NULL OR ih.status=1)
                      ORDER BY h.item_warehouse_id,%s DESC,
                               CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END DESC,h.create_date DESC,h.id DESC)
                    SELECT COUNT(*) FROM scm_inv_service.migrate_item_warehouse w JOIN latest l ON l.item_warehouse_id=w.id
                    WHERE w.company_id=:companyId AND
                      (ABS(COALESCE(w.on_hand,0)-COALESCE(l.on_hand,0))>:tolerance OR
                       ABS(COALESCE(w.available,0)-COALESCE(l.available,0))>:tolerance)
                    """.formatted(checkTimeline), params, Integer.class);
            result.put("itemWarehouseNegativeMovements", negative);
            result.put("itemWarehouseSourceStoredNegativeRows", jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM scm_inv_service.item_warehouse_history
                    WHERE company_id=:companyId AND status=1
                      AND (COALESCE(on_hand,0)<0 OR COALESCE(available,0)<0)
                    """, params, Integer.class));
            result.put("itemWarehouseV2StoredNegativeRows", jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM scm_inv_service.migrate_item_warehouse_history
                    WHERE company_id=:companyId AND status=1
                      AND (COALESCE(on_hand,0)<0 OR COALESCE(available,0)<0)
                    """, params, Integer.class));
            result.put("itemWarehouseStoredNegativeDetails", jdbcTemplate.queryForList("""
                    SELECT h.id history_id,h.item_warehouse_id,h.inv_header_id,h.inv_transaction_id,
                           h.command,h.quantity,h.on_hand,h.available,
                           COALESCE(h.trans_date,ih.trans_date,h.create_date) movement_date,
                           ih.code header_code,ih.transaction header_transaction,ih.trans_type header_trans_type
                    FROM scm_inv_service.item_warehouse_history h
                    LEFT JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (COALESCE(h.on_hand,0)<0 OR COALESCE(h.available,0)<0)
                    ORDER BY COALESCE(h.trans_date,ih.trans_date,h.create_date),h.id
                    LIMIT :detailLimit
                    """, params));
            result.put("itemWarehouseNegativeDetails", findNegativeMovements(
                    "item_warehouse_history", "item_warehouse_id", companyId, detailLimit(request), request, requester));
            result.put("itemWarehouseMasterDifferences", mismatch);
            result.put("itemWarehouseMasterDifferenceDetails", jdbcTemplate.queryForList("""
                    WITH latest AS (
                      SELECT DISTINCT ON (h.item_warehouse_id) h.id history_id,h.item_warehouse_id,
                             h.inv_header_id,h.inv_transaction_id,h.on_hand,h.available,h.trans_date,h.create_date
                      FROM scm_inv_service.migrate_item_warehouse_history h
                      LEFT JOIN scm_inv_service.inv_header ih
                        ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                      WHERE h.company_id=:companyId AND h.status=1
                        AND (h.inv_header_id IS NULL OR ih.status=1)
                      ORDER BY h.item_warehouse_id,%s DESC,
                               CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END DESC,h.create_date DESC,h.id DESC)
                    SELECT w.id item_warehouse_id,w.item_id,w.site_id,w.warehouse_id,w.location_id,
                           l.history_id,l.inv_header_id,l.inv_transaction_id,
                           w.on_hand master_on_hand,l.on_hand history_on_hand,
                           w.available master_available,l.available history_available,
                           COALESCE(l.trans_date,l.create_date) movement_date
                    FROM scm_inv_service.migrate_item_warehouse w JOIN latest l ON l.item_warehouse_id=w.id
                    WHERE w.company_id=:companyId AND
                      (ABS(COALESCE(w.on_hand,0)-COALESCE(l.on_hand,0))>:tolerance OR
                       ABS(COALESCE(w.available,0)-COALESCE(l.available,0))>:tolerance)
                    ORDER BY w.item_id,w.site_id,w.warehouse_id,w.location_id NULLS FIRST
                    LIMIT :detailLimit
                    """.formatted(checkTimeline), params));
        }
        if (pairs.contains(LOT)) {
            assertTables("migrate_lot_master", "migrate_lot_history");
            Integer negative = countNegativeMovements("lot_history", "lot_id", companyId, request);
            Integer mismatch = jdbcTemplate.queryForObject("""
                    WITH latest AS (
                      SELECT DISTINCT ON (h.lot_id) h.lot_id,h.available
                      FROM scm_inv_service.migrate_lot_history h
                      LEFT JOIN scm_inv_service.inv_header ih
                        ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                      WHERE h.company_id=:companyId AND h.status=1
                        AND (h.inv_header_id IS NULL OR ih.status=1)
                      ORDER BY h.lot_id,%s DESC,
                               CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END DESC,h.create_date DESC,h.id DESC)
                    SELECT COUNT(*) FROM scm_inv_service.migrate_lot_master l JOIN latest x ON x.lot_id=l.id
                    WHERE l.company_id=:companyId AND
                      (ABS(COALESCE(l.available,0)-COALESCE(x.available,0))>:tolerance OR
                       ABS(COALESCE(l.total_amount,0)-COALESCE(l.unit_cost,0)*COALESCE(l.available,0))>:tolerance)
                    """.formatted(checkTimeline), params, Integer.class);
            result.put("lotNegativeMovements", negative);
            result.put("lotSourceStoredNegativeRows", jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM scm_inv_service.lot_history
                    WHERE company_id=:companyId AND status=1 AND COALESCE(available,0)<0
                    """, params, Integer.class));
            result.put("lotV2StoredNegativeRows", jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM scm_inv_service.migrate_lot_history
                    WHERE company_id=:companyId AND status=1 AND COALESCE(available,0)<0
                    """, params, Integer.class));
            result.put("lotStoredNegativeDetails", jdbcTemplate.queryForList("""
                    SELECT h.id history_id,h.lot_id,h.inv_header_id,h.inv_transaction_id,
                           h.command,h.quantity,h.available,
                           COALESCE(h.trans_date,ih.trans_date,h.create_date) movement_date,
                           ih.code header_code,ih.transaction header_transaction,ih.trans_type header_trans_type
                    FROM scm_inv_service.lot_history h
                    LEFT JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1 AND COALESCE(h.available,0)<0
                    ORDER BY COALESCE(h.trans_date,ih.trans_date,h.create_date),h.id
                    LIMIT :detailLimit
                    """, params));
            result.put("lotNegativeDetails", findNegativeMovements(
                    "lot_history", "lot_id", companyId, detailLimit(request), request, requester));
            result.put("lotMasterDifferences", mismatch);
            result.put("lotMasterDifferenceDetails", jdbcTemplate.queryForList("""
                    WITH latest AS (
                      SELECT DISTINCT ON (h.lot_id) h.id history_id,h.lot_id,h.inv_header_id,
                             h.inv_transaction_id,h.available,h.unit_cost,h.trans_date,h.create_date
                      FROM scm_inv_service.migrate_lot_history h
                      LEFT JOIN scm_inv_service.inv_header ih
                        ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                      WHERE h.company_id=:companyId AND h.status=1
                        AND (h.inv_header_id IS NULL OR ih.status=1)
                      ORDER BY h.lot_id,%s DESC,
                               CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END DESC,h.create_date DESC,h.id DESC)
                    SELECT l.id lot_id,l.item_id,l.site_id,l.warehouse_id,l.location_id,
                           x.history_id,x.inv_header_id,x.inv_transaction_id,
                           l.available master_available,x.available history_available,
                           l.unit_cost master_unit_cost,x.unit_cost history_unit_cost,
                           l.total_amount master_total_amount,
                           COALESCE(l.unit_cost,0)*COALESCE(l.available,0) calculated_total_amount,
                           COALESCE(x.trans_date,x.create_date) movement_date
                    FROM scm_inv_service.migrate_lot_master l JOIN latest x ON x.lot_id=l.id
                    WHERE l.company_id=:companyId AND
                      (ABS(COALESCE(l.available,0)-COALESCE(x.available,0))>:tolerance OR
                       ABS(COALESCE(l.total_amount,0)-COALESCE(l.unit_cost,0)*COALESCE(l.available,0))>:tolerance)
                    ORDER BY l.item_id,l.site_id,l.warehouse_id,l.location_id NULLS FIRST,l.id
                    LIMIT :detailLimit
                    """.formatted(checkTimeline), params));
        }
        result.put("checkOnly", true);
        return result;
    }

    private Map<String, Object> rebuildPair(Long companyId, String requester,
                                             WacRecalculateRequest request,
                                             String sourceMaster, String targetMaster,
                                             String sourceHistory, String targetHistory,
                                             String historyParentColumn, String catalog) {
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        List<String> months = validateMonths(request.getMonths());
        if (!months.isEmpty()) params.put("months", months);
        String filter = buildFilter(request, params, "item_id", "site_id");
        boolean fromHeader = Boolean.TRUE.equals(request.getRebuildFromHeader());
        // item_site_history không có cột trans_date; item_warehouse_history và lot_history có.
        // Không dùng một biểu thức timeline chung có h.trans_date cho ITEM_SITE vì batch theo tháng
        // sẽ dừng trước khi copy history, sau đó bước đồng bộ GI không thể tìm WAC theo header.
        boolean historyHasTransDate = !"item_site_history".equals(sourceHistory);
        String historyTimeline = timelineExpression(fromHeader, "h", "ih", historyHasTransDate);
        String targetHistoryTimeline = standaloneTimelineExpression(
                fromHeader, "h", historyHasTransDate);

        if (months.isEmpty()) {
            jdbcTemplate.update("DELETE FROM scm_inv_service." + targetHistory
                    + " WHERE company_id = :companyId" + filter, params);
            jdbcTemplate.update("DELETE FROM scm_inv_service." + targetMaster
                    + " WHERE company_id = :companyId" + filter, params);
        } else {
            jdbcTemplate.update("DELETE FROM scm_inv_service." + targetHistory + " h"
                    + " WHERE h.company_id=:companyId" + buildFilter(request, params, "h.item_id", "h.site_id")
                    + " AND TO_CHAR(" + targetHistoryTimeline + ",'YYYY-MM') IN (:months)", params);
        }

        Map<Long, Long> idMap = new HashMap<>();
        long masterCount = 0;
        long afterId = Long.MIN_VALUE;
        while (true) {
            Map<String, Object> pageParams = new HashMap<>(params);
            pageParams.put("afterId", afterId);
            List<Map<String, Object>> masters = jdbcTemplate.queryForList(
                    "SELECT m.* FROM scm_inv_service." + sourceMaster + " m"
                            + " WHERE m.company_id = :companyId"
                            + buildFilter(request, pageParams, "m.item_id", "m.site_id")
                            + " AND m.id > :afterId ORDER BY m.id LIMIT 2000", pageParams);
            if (masters.isEmpty()) break;
            Map<Long, Long> resolvedMasterIds = resolveTargetIds(targetMaster, companyId, masters);
            for (Map<String, Object> row : masters) {
                Long sourceId = longValue(row.get("id"));
                afterId = sourceId;
                Long targetId = resolvedMasterIds.get(sourceId);
                idMap.put(sourceId, targetId);
                row.put("id", targetId);
                row.put("update_by", requester);
                row.put("modified_date", new java.sql.Timestamp(System.currentTimeMillis()));
            }
            normalizeInventoryUnits(companyId, sourceMaster, masters, catalog);
            batchUpsert(targetMaster, masters);
            masterCount += masters.size();
        }

        long historyCount = 0;
        afterId = Long.MIN_VALUE;
        Map<Long, Long> lastCreateMillisByParent = new HashMap<>();
        while (true) {
            Map<String, Object> pageParams = new HashMap<>(params);
            pageParams.put("afterId", afterId);
            List<Map<String, Object>> histories = jdbcTemplate.queryForList(
                    "SELECT h.* FROM scm_inv_service." + sourceHistory + " h"
                            + " LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id"
                            + " JOIN scm_inv_service." + sourceMaster + " source_parent"
                            + " ON source_parent.company_id=h.company_id"
                            + " AND source_parent.id=h." + historyParentColumn
                            + " WHERE h.company_id = :companyId"
                            + buildFilter(request, pageParams, "h.item_id", "h.site_id")
                            + (months.isEmpty() ? "" : " AND TO_CHAR(" + historyTimeline
                            + ",'YYYY-MM') IN (:months)")
                            + " AND h.id > :afterId ORDER BY h.id LIMIT 2000", pageParams);
            if (histories.isEmpty()) break;
            afterId = longValue(histories.get(histories.size() - 1).get("id"));
            normalizeInventoryUnits(companyId, sourceHistory, histories, catalog);
            Map<Long, Long> resolvedHistoryIds = resolveTargetIds(targetHistory, companyId, histories);
            for (Map<String, Object> row : histories) {
                Long newParentId = idMap.get(longValue(row.get(historyParentColumn)));
                if (newParentId == null) {
                    throw new IllegalStateException("Cannot rebuild " + targetHistory + ": history "
                            + row.get("id") + " has no matching " + targetMaster + " parent");
                }
                Long sourceHistoryId = longValue(row.get("id"));
                row.put("id", resolvedHistoryIds.get(sourceHistoryId));
                row.put(historyParentColumn, newParentId);
                row.put("update_by", requester);
                row.put("modified_date", new java.sql.Timestamp(System.currentTimeMillis()));
            }
            applyHistoryAudit(companyId, requester, histories,
                    Boolean.TRUE.equals(request.getRebuildFromHeader()), historyParentColumn,
                    lastCreateMillisByParent);
            batchUpsert(targetHistory, histories);
            historyCount += histories.size();
        }
        log.info("WAC migrate copied {} -> {} masters={} and {} -> {} histories={} companyId={}",
                sourceMaster, targetMaster, masterCount, sourceHistory, targetHistory, historyCount, companyId);
        return Map.of("masters", masterCount, "histories", historyCount);
    }

    public void validateTransactionUnits(RequestContext context, WacRecalculateRequest request) {
        validateTransactionUnits(context.getCompanyId(), request, loadCatalog(context));
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
public void validateTransactionUnits(Long companyId,
                                          WacRecalculateRequest request) {
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        String invFilter = buildFilter(request, params, "tx.item_id", "tx.site_id");
        String lotFilter = buildFilter(request, params, "tx.item_id", "tx.site_id");
        params.put("detailLimit", detailLimit(request));
        List<Map<String, Object>> invalid = jdbcTemplate.queryForList(InventoryUnitConversionSql.withEvidence("""
                // inventory_transaction_unit_validation
                SELECT COUNT(*) OVER() total_count,u.*,ih.code header_code,i.code item_code,i.name item_name,
                       'UNIT_CONVERSION_MISSING_OR_CONFLICTING' reason,
                       'Kiểm tra đơn vị và quy đổi; snapshot/lịch sử thiếu hoặc không cho cùng một tỷ lệ chính xác.' suggestion
                FROM (
                  SELECT 'inv_transaction' transaction_table,tx.id transaction_id,tx.inv_header_id,
                         tx.item_id,tx.unit transaction_unit,item.unit item_unit,
                         tx.site_id,tx.warehouse_id,tx.location_id,tx.quantity,tx.base_unit,tx.base_quantity
                  FROM scm_inv_service.inv_transaction tx
                  JOIN scm_inv_service.inv_header ih
                    ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id AND ih.status=1
                  LEFT JOIN scm_inv_service.item item
                    ON item.company_id=tx.company_id AND item.id=tx.item_id
                  WHERE tx.company_id=:companyId AND tx.status<>0%s
                    AND (item.id IS NULL OR NULLIF(TRIM(tx.unit),'') IS NULL
                      OR NULLIF(TRIM(item.unit),'') IS NULL
                      OR (LOWER(tx.unit)<>LOWER(item.unit)
                        AND NOT EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=tx.id)
                        AND NOT EXISTS (
                        SELECT 1 FROM scm_inv_service.item_exchange exchange
                        WHERE exchange.company_id=tx.company_id AND exchange.item_id=tx.item_id
                          AND exchange.status=1 AND exchange.rate>0
                          AND ((LOWER(exchange.from_unit)=LOWER(tx.unit)
                                AND LOWER(exchange.to_unit)=LOWER(item.unit))
                            OR (LOWER(exchange.from_unit)=LOWER(item.unit)
                                AND LOWER(exchange.to_unit)=LOWER(tx.unit))))))
                  UNION ALL
                  SELECT 'lot_transaction',tx.id,tx.inv_header_id,tx.item_id,tx.unit,item.unit,
                         tx.site_id,tx.warehouse_id,tx.location_id,tx.quantity,NULL::varchar,NULL::numeric
                  FROM scm_inv_service.lot_transaction tx
                  JOIN scm_inv_service.inv_header ih
                    ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id AND ih.status=1
                  LEFT JOIN scm_inv_service.item item
                    ON item.company_id=tx.company_id AND item.id=tx.item_id
                  LEFT JOIN scm_inv_service.inv_transaction parent_tx ON parent_tx.company_id=tx.company_id
                    AND parent_tx.id=tx.inv_transaction_id AND parent_tx.inv_header_id=tx.inv_header_id
                  WHERE tx.company_id=:companyId AND tx.status<>0%s
                    AND (item.id IS NULL OR NULLIF(TRIM(tx.unit),'') IS NULL
                      OR NULLIF(TRIM(item.unit),'') IS NULL
                      OR (LOWER(tx.unit)<>LOWER(item.unit)
                        AND NOT EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=parent_tx.id
                          AND LOWER(tx.unit)=LOWER(parent_tx.unit))
                        AND NOT EXISTS (
                        SELECT 1 FROM scm_inv_service.item_exchange exchange
                        WHERE exchange.company_id=tx.company_id AND exchange.item_id=tx.item_id
                          AND exchange.status=1 AND exchange.rate>0
                          AND ((LOWER(exchange.from_unit)=LOWER(tx.unit)
                                AND LOWER(exchange.to_unit)=LOWER(item.unit))
                            OR (LOWER(exchange.from_unit)=LOWER(item.unit)
                                AND LOWER(exchange.to_unit)=LOWER(tx.unit))))))
                ) u
                LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=:companyId AND ih.id=u.inv_header_id
                LEFT JOIN scm_inv_service.item i ON i.company_id=:companyId AND i.id=u.item_id
                ORDER BY transaction_table,transaction_id LIMIT :detailLimit
                """.formatted(invFilter, lotFilter)), params);
        if (!invalid.isEmpty()) {
            long total = ((Number) invalid.getFirst().get("total_count")).longValue();
            throw new InventoryWorkspaceValidationException(Map.of("companyId", companyId,
                    "targetTable", "migrate", "readyToMerge", false, "totalErrors", total,
                    "issues", List.of(Map.of("rule", "UNIT_CONVERSION", "totalRows", total,
                            "truncated", total > invalid.size(), "details", invalid))));
        }
    }
    */
    private void validateTransactionUnits(Long companyId,
                                          WacRecalculateRequest request, String catalog) {
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("mdItems", catalog);
        String invFilter = buildFilter(request, params, "tx.item_id", "tx.site_id");
        String lotFilter = buildFilter(request, params, "tx.item_id", "tx.site_id");
        params.put("detailLimit", detailLimit(request));
        List<Map<String, Object>> invalid = jdbcTemplate.queryForList(InventoryUnitConversionSql.withCatalogEvidence("""
                /* inventory_transaction_unit_validation */
                SELECT COUNT(*) OVER() total_count,u.*,ih.code header_code,i.code item_code,i.name item_name,
                       'UNIT_CONVERSION_MISSING_OR_CONFLICTING' reason,
                       'Kiểm tra đơn vị và quy đổi; snapshot/lịch sử thiếu hoặc không cho cùng một tỷ lệ chính xác.' suggestion
                FROM (
                  SELECT 'inv_transaction' transaction_table,tx.id transaction_id,tx.inv_header_id,
                         tx.item_id,tx.unit transaction_unit,item.unit item_unit,
                         tx.site_id,tx.warehouse_id,tx.location_id,tx.quantity,tx.base_unit,tx.base_quantity
                  FROM scm_inv_service.inv_transaction tx
                  JOIN scm_inv_service.inv_header ih
                    ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id AND ih.status=1
                  LEFT JOIN md_items item
                    ON item.company_id=tx.company_id AND item.id=tx.item_id
                  WHERE tx.company_id=:companyId AND tx.status<>0%s
                    AND (item.id IS NULL OR NULLIF(TRIM(tx.unit),'') IS NULL
                      OR NULLIF(TRIM(item.unit),'') IS NULL
                      OR (LOWER(tx.unit)<>LOWER(item.unit)
                        AND NOT EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=tx.id)
                        AND NOT EXISTS (
                        SELECT 1 FROM md_item_exchanges exchange
                        WHERE exchange.company_id=tx.company_id AND exchange.item_id=tx.item_id
                          AND exchange.status=1 AND exchange.rate>0
                          AND ((LOWER(exchange.from_unit)=LOWER(tx.unit)
                                AND LOWER(exchange.to_unit)=LOWER(item.unit))
                            OR (LOWER(exchange.from_unit)=LOWER(item.unit)
                                AND LOWER(exchange.to_unit)=LOWER(tx.unit))))))
                  UNION ALL
                  SELECT 'lot_transaction',tx.id,tx.inv_header_id,tx.item_id,tx.unit,item.unit,
                         tx.site_id,tx.warehouse_id,tx.location_id,tx.quantity,NULL::varchar,NULL::numeric
                  FROM scm_inv_service.lot_transaction tx
                  JOIN scm_inv_service.inv_header ih
                    ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id AND ih.status=1
                  LEFT JOIN md_items item
                    ON item.company_id=tx.company_id AND item.id=tx.item_id
                  LEFT JOIN scm_inv_service.inv_transaction parent_tx ON parent_tx.company_id=tx.company_id
                    AND parent_tx.id=tx.inv_transaction_id AND parent_tx.inv_header_id=tx.inv_header_id
                  WHERE tx.company_id=:companyId AND tx.status<>0%s
                    AND (item.id IS NULL OR NULLIF(TRIM(tx.unit),'') IS NULL
                      OR NULLIF(TRIM(item.unit),'') IS NULL
                      OR (LOWER(tx.unit)<>LOWER(item.unit)
                        AND NOT EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=parent_tx.id
                          AND LOWER(tx.unit)=LOWER(parent_tx.unit))
                        AND NOT EXISTS (
                        SELECT 1 FROM md_item_exchanges exchange
                        WHERE exchange.company_id=tx.company_id AND exchange.item_id=tx.item_id
                          AND exchange.status=1 AND exchange.rate>0
                          AND ((LOWER(exchange.from_unit)=LOWER(tx.unit)
                                AND LOWER(exchange.to_unit)=LOWER(item.unit))
                            OR (LOWER(exchange.from_unit)=LOWER(item.unit)
                                AND LOWER(exchange.to_unit)=LOWER(tx.unit))))))
                ) u
                LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=:companyId AND ih.id=u.inv_header_id
                LEFT JOIN md_items i ON i.company_id=:companyId AND i.id=u.item_id
                ORDER BY transaction_table,transaction_id LIMIT :detailLimit
                """.formatted(invFilter, lotFilter)), params);
        if (!invalid.isEmpty()) {
            long total = ((Number) invalid.getFirst().get("total_count")).longValue();
            throw new InventoryWorkspaceValidationException(Map.of("companyId", companyId,
                    "targetTable", "migrate", "readyToMerge", false, "totalErrors", total,
                    "issues", List.of(Map.of("rule", "UNIT_CONVERSION", "totalRows", total,
                            "truncated", total > invalid.size(), "details", invalid))));
        }
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
private void normalizeInventoryUnits(Long companyId, String table,
                                         List<Map<String, Object>> rows) {
        if (rows.isEmpty()) return;
        Set<Long> itemIds = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            Long itemId = longValue(row.get("item_id"));
            if (itemId != null) itemIds.add(itemId);
        }
        if (itemIds.isEmpty()) return;
        List<Map<String, Object>> definitions = jdbcTemplate.queryForList(InventoryUnitConversionSql.withEvidence("""
                SELECT item.id item_id,item.unit base_unit,exchange.from_unit,exchange.to_unit,exchange.rate
                FROM scm_inv_service.item item
                LEFT JOIN scm_inv_service.item_exchange exchange
                  ON exchange.company_id=item.company_id AND exchange.item_id=item.id
                 AND exchange.status=1 AND exchange.rate>0
                WHERE item.company_id=:companyId AND item.id IN (:itemIds)
                ORDER BY item.id,exchange.modified_date DESC NULLS LAST,exchange.id DESC
                """), Map.of("companyId", companyId, "itemIds", itemIds));
        Map<Long, String> baseUnits = new HashMap<>();
        Map<String, BigDecimal> factors = new HashMap<>();
        for (Map<String, Object> definition : definitions) {
            Long itemId = longValue(definition.get("item_id"));
            String baseUnit = trimmed(definition.get("base_unit"));
            if (itemId == null || baseUnit == null) continue;
            baseUnits.put(itemId, baseUnit);
            String fromUnit = trimmed(definition.get("from_unit"));
            String toUnit = trimmed(definition.get("to_unit"));
            BigDecimal rate = definition.get("rate") == null ? null : decimalValue(definition.get("rate"));
            if (fromUnit == null || toUnit == null || rate == null || rate.signum() <= 0) continue;
            if (toUnit.equalsIgnoreCase(baseUnit)) {
                factors.putIfAbsent(unitKey(itemId, fromUnit), rate);
            }
            if (fromUnit.equalsIgnoreCase(baseUnit)) {
                factors.putIfAbsent(unitKey(itemId, toUnit), BigDecimal.ONE.divide(rate, UNIT_MATH));
            }
        }
        for (Map<String, Object> row : rows) {
            Long itemId = longValue(row.get("item_id"));
            String baseUnit = baseUnits.get(itemId);
            String sourceUnit = trimmed(row.get("unit"));
            if (baseUnit == null || sourceUnit == null) {
                throw new IllegalStateException("Cannot normalize " + table + " id=" + row.get("id")
                        + ": item or unit is missing for item_id=" + itemId);
            }
            BigDecimal factor = sourceUnit.equalsIgnoreCase(baseUnit)
                    ? BigDecimal.ONE : factors.get(unitKey(itemId, sourceUnit));
            if (factor == null || factor.signum() <= 0) {
                throw new IllegalStateException("Cannot normalize " + table + " id=" + row.get("id")
                        + ": unit " + sourceUnit + " has no active positive conversion to item.unit "
                        + baseUnit + " for item_id=" + itemId);
            }
            if (factor.compareTo(BigDecimal.ONE) != 0) {
                for (String column : QUANTITY_COLUMNS) multiplyIfPresent(row, column, factor);
                for (String column : COST_COLUMNS) divideIfPresent(row, column, factor);
            }
            row.put("unit", baseUnit);
        }
    }
    */
    private void normalizeInventoryUnits(Long companyId, String table,
                                         List<Map<String, Object>> rows, String catalog) {
        if (rows.isEmpty()) return;
        Set<Long> itemIds = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            Long itemId = longValue(row.get("item_id"));
            if (itemId != null) itemIds.add(itemId);
        }
        if (itemIds.isEmpty()) return;
        List<Map<String, Object>> definitions = jdbcTemplate.queryForList(InventoryUnitConversionSql.withCatalogEvidence("""
                SELECT item.id item_id,item.unit base_unit,exchange.from_unit,exchange.to_unit,exchange.rate
                FROM md_items item
                LEFT JOIN md_item_exchanges exchange
                  ON exchange.company_id=item.company_id AND exchange.item_id=item.id
                 AND exchange.status=1 AND exchange.rate>0
                WHERE item.company_id=:companyId AND item.id IN (:itemIds)
                ORDER BY item.id,exchange.modified_date DESC NULLS LAST,exchange.id DESC
                """), Map.of("companyId", companyId, "itemIds", itemIds, "mdItems", catalog));
        Map<Long, String> baseUnits = new HashMap<>();
        Map<String, BigDecimal> factors = new HashMap<>();
        for (Map<String, Object> definition : definitions) {
            Long itemId = longValue(definition.get("item_id"));
            String baseUnit = trimmed(definition.get("base_unit"));
            if (itemId == null || baseUnit == null) continue;
            baseUnits.put(itemId, baseUnit);
            String fromUnit = trimmed(definition.get("from_unit"));
            String toUnit = trimmed(definition.get("to_unit"));
            BigDecimal rate = definition.get("rate") == null ? null : decimalValue(definition.get("rate"));
            if (fromUnit == null || toUnit == null || rate == null || rate.signum() <= 0) continue;
            if (toUnit.equalsIgnoreCase(baseUnit)) {
                factors.putIfAbsent(unitKey(itemId, fromUnit), rate);
            }
            if (fromUnit.equalsIgnoreCase(baseUnit)) {
                factors.putIfAbsent(unitKey(itemId, toUnit), BigDecimal.ONE.divide(rate, UNIT_MATH));
            }
        }
        for (Map<String, Object> row : rows) {
            Long itemId = longValue(row.get("item_id"));
            String baseUnit = baseUnits.get(itemId);
            String sourceUnit = trimmed(row.get("unit"));
            if (baseUnit == null || sourceUnit == null) {
                throw new IllegalStateException("Cannot normalize " + table + " id=" + row.get("id")
                        + ": item or unit is missing for item_id=" + itemId);
            }
            BigDecimal factor = sourceUnit.equalsIgnoreCase(baseUnit)
                    ? BigDecimal.ONE : factors.get(unitKey(itemId, sourceUnit));
            if (factor == null || factor.signum() <= 0) {
                throw new IllegalStateException("Cannot normalize " + table + " id=" + row.get("id")
                        + ": unit " + sourceUnit + " has no active positive conversion to item.unit "
                        + baseUnit + " for item_id=" + itemId);
            }
            if (factor.compareTo(BigDecimal.ONE) != 0) {
                for (String column : QUANTITY_COLUMNS) multiplyIfPresent(row, column, factor);
                for (String column : COST_COLUMNS) divideIfPresent(row, column, factor);
            }
            row.put("unit", baseUnit);
        }
    }

    private void multiplyIfPresent(Map<String, Object> row, String column, BigDecimal factor) {
        if (row.get(column) != null) row.put(column, decimalValue(row.get(column)).multiply(factor, UNIT_MATH));
    }

    private void divideIfPresent(Map<String, Object> row, String column, BigDecimal factor) {
        if (row.get(column) != null) row.put(column, decimalValue(row.get(column)).divide(factor, UNIT_MATH));
    }

    private String unitKey(Long itemId, String unit) {
        return itemId + "|" + unit.trim().toLowerCase(Locale.ROOT);
    }

    private String trimmed(Object value) {
        String result = value == null ? null : value.toString().trim();
        return result == null || result.isEmpty() ? null : result;
    }

    private String buildFilter(WacRecalculateRequest request, Map<String, Object> params,
                               String itemColumn, String siteColumn) {
        List<ItemSiteTarget> targets = request.getTargets() == null
                ? Collections.emptyList() : request.getTargets().stream()
                .filter(t -> t != null && t.getItemId() != null && t.getSiteId() != null).toList();
        if (!targets.isEmpty()) {
            List<String> predicates = new ArrayList<>();
            for (int i = 0; i < targets.size(); i++) {
                params.put("pairItem" + i, targets.get(i).getItemId());
                params.put("pairSite" + i, targets.get(i).getSiteId());
                predicates.add("(" + itemColumn + " = :pairItem" + i + " AND "
                        + siteColumn + " = :pairSite" + i + ")");
            }
            return " AND (" + String.join(" OR ", predicates) + ")";
        }
        StringBuilder filter = new StringBuilder();
        if (request.getItemIds() != null && !request.getItemIds().isEmpty()) {
            params.put("itemIds", request.getItemIds());
            filter.append(" AND ").append(itemColumn).append(" IN (:itemIds)");
        }
        if (request.getSiteIds() != null && !request.getSiteIds().isEmpty()) {
            params.put("siteIds", request.getSiteIds());
            filter.append(" AND ").append(siteColumn).append(" IN (:siteIds)");
        }
        return filter.toString();
    }

    private boolean targetHistoryIsEmpty(Long companyId, WacRecalculateRequest request,
                                         String table) {
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        String filter = buildFilter(request, params, "item_id", "site_id");
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM scm_inv_service." + table
                + " WHERE company_id=:companyId" + filter, params, Long.class);
        return count == null || count == 0;
    }

    private boolean shouldRebuild(WacRecalculateRequest request) {
        return Boolean.TRUE.equals(request.getRebuildFromHeader())
                || (request.getMonths() != null && !request.getMonths().isEmpty());
    }

    private List<String> validateMonths(List<String> months) {
        if (months == null || months.isEmpty()) return Collections.emptyList();
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String month : months) {
            if (month == null) continue;
            try {
                result.add(java.time.YearMonth.parse(month.trim()).toString());
            } catch (java.time.format.DateTimeParseException e) {
                throw new IllegalArgumentException("Invalid month '" + month + "'. Expected yyyy-MM", e);
            }
        }
        return new ArrayList<>(result);
    }

    private Map<Long, Long> resolveTargetIds(String targetTable, Long companyId,
                                             List<Map<String, Object>> sourceRows) {
        Set<Long> sourceIds = new HashSet<>();
        for (Map<String, Object> row : sourceRows) {
            Long id = longValue(row.get("id"));
            if (id != null) sourceIds.add(id);
        }
        Map<Long, Long> result = new HashMap<>();
        sourceIds.forEach(id -> result.put(id, id));
        if (!sourceIds.isEmpty()) {
            List<Map<String, Object>> conflicts = jdbcTemplate.queryForList(
                    "SELECT id,company_id FROM scm_inv_service." + targetTable
                            + " WHERE id IN (:ids) AND company_id<>:companyId",
                    Map.of("ids", sourceIds, "companyId", companyId));
            for (Map<String, Object> conflict : conflicts) {
                result.put(longValue(conflict.get("id")), SnowflakeId.getInstance().nextId());
            }
        }
        return result;
    }

    private void applyHistoryAudit(Long companyId, String requester, List<Map<String, Object>> histories,
                                   boolean rebuildFromHeader, String historyParentColumn,
                                   Map<Long, Long> lastCreateMillisByParent) {
        if (!rebuildFromHeader) {
            for (Map<String, Object> history : histories) {
                history.put("create_by", requester);
                history.put("update_by", requester);
                history.put("create_date", nextHistoryCreateDate(
                        history.get("create_date"), longValue(history.get(historyParentColumn)),
                        lastCreateMillisByParent));
                history.put("modified_date", nextHistoryModifiedDate());
            }
            return;
        }
        Set<Long> headerIds = new HashSet<>();
        for (Map<String, Object> history : histories) {
            Long headerId = longValue(history.get("inv_header_id"));
            if (headerId != null) headerIds.add(headerId);
        }
        Map<Long, Map<String, Object>> headers = new HashMap<>();
        if (!headerIds.isEmpty()) {
            for (Map<String, Object> header : jdbcTemplate.queryForList(
                    "SELECT id,trans_date FROM scm_inv_service.inv_header"
                            + " WHERE company_id=:companyId AND id IN (:headerIds)",
                    Map.of("companyId", companyId, "headerIds", headerIds))) {
                headers.put(longValue(header.get("id")), header);
            }
        }
        for (Map<String, Object> history : histories) {
            Map<String, Object> header = headers.get(longValue(history.get("inv_header_id")));
            if (rebuildFromHeader && header != null) {
                Object transDate = header.get("trans_date");
                if (transDate != null) {
                    history.put("create_date", transDate);
                    if (history.containsKey("trans_date")) history.put("trans_date", transDate);
                }
            }
            history.put("create_by", requester);
            history.put("update_by", requester);
            if (!rebuildFromHeader) {
                history.put("create_date", nextHistoryCreateDate(
                        history.get("create_date"), longValue(history.get(historyParentColumn)),
                        lastCreateMillisByParent));
            }
            history.put("modified_date", nextHistoryModifiedDate());
        }
    }

    private java.sql.Timestamp nextHistoryCreateDate(Object preferredDate, Long parentId,
                                                      Map<Long, Long> lastCreateMillisByParent) {
        long preferredMillis = preferredDate instanceof Date date
                ? date.getTime()
                : System.currentTimeMillis();
        long previousMillis = lastCreateMillisByParent.getOrDefault(parentId, Long.MIN_VALUE);
        long nextMillis = previousMillis == Long.MIN_VALUE
                ? preferredMillis
                : Math.max(preferredMillis, previousMillis + 1);
        lastCreateMillisByParent.put(parentId, nextMillis);
        return new java.sql.Timestamp(nextMillis);
    }

    /** Một statement tái dùng cho cả page; vòng ngoài chỉ chia chunk 500 row, không save DB từng master/history. */
    private void batchUpsert(String table, List<Map<String, Object>> rows) {
        if (rows.isEmpty()) {
            return;
        }

        List<String> columns = new ArrayList<>(rows.get(0).keySet());
        String updates = columns.stream().filter(column -> !"id".equalsIgnoreCase(column))
                .map(column -> column + "=EXCLUDED." + column)
                .reduce((a, b) -> a + "," + b).orElse("id=EXCLUDED.id");
        String sql = "INSERT INTO scm_inv_service." + table + " (" + String.join(",", columns)
                + ") VALUES (" + columns.stream().map(c -> ":" + c).reduce((a, b) -> a + "," + b).orElse("") + ")"
                + " ON CONFLICT (id) DO UPDATE SET " + updates;
        for (int offset = 0; offset < rows.size(); offset += 500) {
            int end = Math.min(offset + 500, rows.size());
            SqlParameterSource[] batch = rows.subList(offset, end).stream()
                    .map(MapSqlParameterSource::new).toArray(SqlParameterSource[]::new);
            jdbcTemplate.batchUpdate(sql, batch);
        }
    }

    /** Clean rebuild gửi một JSONB/chunk; PostgreSQL ép đúng kiểu cột, không bind hàng chục nghìn tham số. */
    private void bulkUpsert(String table, List<Map<String, Object>> rows) {
        if (rows.isEmpty()) {
            return;
        }
        if (!MIGRATE_SOURCE_TABLES.containsKey(table)) {
            throw new IllegalArgumentException("Unsupported migrate table: " + table);
        }
        List<String> columns = new ArrayList<>(rows.getFirst().keySet());
        String updates = columns.stream().filter(column -> !"id".equalsIgnoreCase(column))
                .map(column -> column + "=EXCLUDED." + column).collect(Collectors.joining(","));
        String projection = columns.stream().map(column -> "p." + column).collect(Collectors.joining(","));
        String statement = "INSERT INTO scm_inv_service." + table + " (" + String.join(",", columns)
                + ") SELECT " + projection + " FROM jsonb_populate_recordset(NULL::scm_inv_service." + table
                + ",CAST(:rows AS jsonb)) p WHERE TRUE ON CONFLICT (id) DO UPDATE SET " + updates;
        int chunkSize = 500;
        for (int offset = 0; offset < rows.size(); offset += chunkSize) {
            int end = Math.min(offset + chunkSize, rows.size());
            List<Map<String, Object>> payload = new ArrayList<>(end - offset);
            for (int index = offset; index < end; index++) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (String column : columns) {
                    Object value = rows.get(index).get(column);
                    // Timestamp giữ đúng Instant, không để Jackson biến ngày thành epoch number cho PG cast.
                    if (value instanceof Timestamp time) {
                        value = time.toInstant().toString();
                    } else if (value instanceof java.sql.Date date) {
                        // java.sql.Date khác java.util.Date của audit: giữ ngày lịch, không đổi múi giờ.
                        value = date.toLocalDate().toString();
                    } else if (value instanceof TemporalAccessor temporal) {
                        value = temporal.toString();
                    }
                    row.put(column, value);
                }
                payload.add(row);
            }
            try {
                jdbcTemplate.update(statement, Map.of("rows", WORKSPACE_JSON.writeValueAsString(payload)));
            } catch (JsonProcessingException failure) {
                throw new IllegalStateException("Không tạo được payload ghi workspace " + table, failure);
            }
        }
    }

    private int detailLimit(WacRecalculateRequest request) {
        Integer requested = request.getMaxDifferenceDetails();
        if (requested == null || requested <= 0) return 100;
        return Math.min(requested, 1000);
    }

    private Map<String, Object> replayParams(Long companyId, String requester,
                                              WacRecalculateRequest request) {
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("requester", requester);
        List<String> months = validateMonths(request.getMonths());
        params.put("replayAllMonths", months.isEmpty());
        params.put("replayFromMonth", months.isEmpty() ? "" : Collections.min(months));
        return params;
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
private List<Map<String, Object>> findNegativeMovements(String historyTable, String parentColumn,
                                                             Long companyId, int limit,
                                                             WacRecalculateRequest request) {
        Set<String> allowedTables = Set.of("item_warehouse_history", "migrate_item_warehouse_history",
                "lot_history", "migrate_lot_history");
        Set<String> allowedParents = Set.of("item_warehouse_id", "lot_id");
        if (!allowedTables.contains(historyTable) || !allowedParents.contains(parentColumn)) {
            throw new IllegalArgumentException("Unsupported negative movement trace source");
        }
        boolean fromHeader = Boolean.TRUE.equals(request.getRebuildFromHeader());
        String timeline = timelineExpression(fromHeader, "h", "ih");
        String sql = """
                WITH %s,
                movements AS (
                    SELECT h.id AS history_id, h.%s AS parent_id, h.inv_header_id,
                           h.inv_transaction_id, h.item_id, h.site_id, h.warehouse_id,
                           h.location_id, h.command, h.quantity, h.unit, h.trans_date,
                           ih.code AS header_code, ih.transaction AS header_transaction,i.code item_code,i.name item_name,
                           s.code site_code,w.code warehouse_code,loc.code location_code,
                           ih.trans_date AS header_trans_date,
                           CASE WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                                WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END AS movement,
                           COALESCE(o.balance,0)+SUM(CASE WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                                    WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END)
                             OVER (PARTITION BY h.%s
                                   ORDER BY %s,
                                            CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) AS balance_after
                    FROM scm_inv_service.%s h
                    JOIN opening o ON o.id=h.%s
                    LEFT JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    LEFT JOIN scm_inv_service.item i ON i.company_id=h.company_id AND i.id=h.item_id
                    LEFT JOIN scm_inv_service.site s ON s.company_id=h.company_id AND s.id=h.site_id
                    LEFT JOIN scm_inv_service.warehouse w ON w.company_id=h.company_id AND w.id=h.warehouse_id
                    LEFT JOIN scm_inv_service.warehouse_location loc
                      ON loc.company_id=h.company_id AND loc.id=h.location_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1))
                SELECT history_id,parent_id,inv_header_id,header_code,header_transaction,
                       inv_transaction_id,item_id,item_code,item_name,site_id,warehouse_id,location_id,
                       site_code,warehouse_code,location_code,command,quantity,unit,
                       COALESCE(header_trans_date,trans_date) trans_date,TO_CHAR(%s,'YYYY-MM-DD') AS movement_date,
                       balance_after-movement AS balance_before,balance_after
                FROM movements WHERE balance_after < 0
                ORDER BY movement_date,parent_id,history_id LIMIT :detailLimit
                """.formatted(openingCte("item_warehouse_id".equals(parentColumn), fromHeader),
                    parentColumn, parentColumn, timeline, historyTable, parentColumn,
                    fromHeader ? "COALESCE(header_trans_date,trans_date)" : "trans_date");
        return jdbcTemplate.queryForList(sql, Map.of("companyId", companyId, "detailLimit", limit));
    }
    */
    private List<Map<String, Object>> findNegativeMovements(String historyTable, String parentColumn,
                                                             Long companyId, int limit,
                                                             WacRecalculateRequest request, String requester) {
        Set<String> allowedTables = Set.of("item_warehouse_history", "migrate_item_warehouse_history",
                "lot_history", "migrate_lot_history");
        Set<String> allowedParents = Set.of("item_warehouse_id", "lot_id");
        if (!allowedTables.contains(historyTable) || !allowedParents.contains(parentColumn)) {
            throw new IllegalArgumentException("Unsupported negative movement trace source");
        }
        boolean fromHeader = Boolean.TRUE.equals(request.getRebuildFromHeader());
        String timeline = timelineExpression(fromHeader, "h", "ih");
        String sql = """
                WITH %s,
                movements AS (
                    SELECT h.id AS history_id, h.%s AS parent_id, h.inv_header_id,
                           h.inv_transaction_id, h.item_id, h.site_id, h.warehouse_id,
                           h.location_id, h.command, h.quantity, h.unit, h.trans_date,
                           ih.code AS header_code, ih.transaction AS header_transaction,
                           ih.trans_date AS header_trans_date,
                           CASE WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                                WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END AS movement,
                           COALESCE(o.balance,0)+SUM(CASE WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                                    WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END)
                             OVER (PARTITION BY h.%s
                                   ORDER BY %s,
                                            CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) AS balance_after
                    FROM scm_inv_service.%s h
                    JOIN opening o ON o.id=h.%s
                    LEFT JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1))
                SELECT history_id,parent_id,inv_header_id,header_code,header_transaction,
                       inv_transaction_id,item_id,site_id,warehouse_id,location_id,
                       command,quantity,unit,
                       COALESCE(header_trans_date,trans_date) trans_date,TO_CHAR(%s,'YYYY-MM-DD') AS movement_date,
                       balance_after-movement AS balance_before,balance_after
                FROM movements WHERE balance_after < 0
                ORDER BY movement_date,parent_id,history_id LIMIT :detailLimit
                """.formatted(openingCte("item_warehouse_id".equals(parentColumn), fromHeader),
                    parentColumn, parentColumn, timeline, historyTable, parentColumn,
                    fromHeader ? "COALESCE(header_trans_date,trans_date)" : "trans_date");
        return mdCatalog.enrichCatalogMaps(RequestContext.of(companyId, requester),
                jdbcTemplate.queryForList(sql, Map.of("companyId", companyId, "detailLimit", limit)));
    }

    private Integer countNegativeMovements(String historyTable, String parentColumn, Long companyId,
                                           WacRecalculateRequest request) {
        if (!Set.of("item_warehouse_history", "migrate_item_warehouse_history",
                "lot_history", "migrate_lot_history").contains(historyTable)
                || !Set.of("item_warehouse_id", "lot_id").contains(parentColumn)) {
            throw new IllegalArgumentException("Unsupported negative movement source");
        }
        boolean fromHeader = Boolean.TRUE.equals(request.getRebuildFromHeader());
        String timeline = timelineExpression(fromHeader, "h", "ih");
        String sql = """
                WITH %s,
                movements AS (
                    SELECT COALESCE(o.balance,0)+SUM(CASE WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                               WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END)
                           OVER (PARTITION BY h.%s ORDER BY %s,
                                 CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) balance
                    FROM scm_inv_service.%s h JOIN opening o ON o.id=h.%s
                    LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1))
                SELECT COUNT(*) FROM movements WHERE balance<0
                """.formatted(openingCte("item_warehouse_id".equals(parentColumn), fromHeader),
                parentColumn, timeline, historyTable, parentColumn);
        return jdbcTemplate.queryForObject(sql, Map.of("companyId", companyId), Integer.class);
    }

    private InventoryWorkspaceValidationException negativeMovementException(Long companyId, String table,
            int total, List<Map<String, Object>> details) {
        return new InventoryWorkspaceValidationException(Map.of("companyId", companyId,
                "targetTable", "migrate", "readyToMerge", false, "totalErrors", total,
                "issues", List.of(Map.of("table", table, "rule", "NEGATIVE_TIMELINE", "totalRows", total,
                        "truncated", total > details.size(), "details", details))));
    }

    private String openingCte(boolean warehouse, boolean fromHeader) {
        if (fromHeader) {
            return "opening AS (SELECT id,0::numeric balance FROM scm_inv_service."
                    + (warehouse ? "migrate_item_warehouse" : "migrate_lot_master")
                    + " WHERE company_id=:companyId)";
        }
        // Snapshot nguồn phản ánh thứ tự duyệt thực tế. Đầu kỳ phải lấy từ snapshot được ghi đầu tiên;
        // lấy bản ghi backdate đầu tiên theo ngày nghiệp vụ sẽ cộng trùng số dư đã có lúc duyệt muộn.
        String timeline = fromHeader ? "h.create_date" : timelineExpression(false, "h", "ih");
        String lotFallback = fromHeader ? "CASE WHEN EXISTS (SELECT 1 FROM scm_inv_service.migrate_lot_history mh"
                + " JOIN scm_inv_service.inv_header doc ON doc.company_id=mh.company_id AND doc.id=mh.inv_header_id"
                + " WHERE mh.company_id=l.company_id AND mh.lot_id=l.id AND mh.status=1 AND doc.status=1)"
                + " THEN 0 ELSE source.available END" : "source.available";
        String warehouseFallback = fromHeader ? "CASE WHEN EXISTS (SELECT 1"
                + " FROM scm_inv_service.migrate_item_warehouse_history mh"
                + " JOIN scm_inv_service.inv_header doc ON doc.company_id=mh.company_id AND doc.id=mh.inv_header_id"
                + " WHERE mh.company_id=w.company_id AND mh.item_warehouse_id=w.id AND mh.status=1 AND doc.status=1)"
                + " THEN 0 ELSE source.on_hand END" : "source.on_hand";
        if (!warehouse) {
            return """
                    source_lot_rows AS (
                        SELECT h.lot_id,
                               FIRST_VALUE(COALESCE(h.available,0)-CASE
                                   WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                                   WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END)
                                 OVER (PARTITION BY h.lot_id ORDER BY %s,
                                       CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) balance,
                               ROW_NUMBER() OVER (PARTITION BY h.lot_id
                                 ORDER BY %s,
                                          CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) rn
                        FROM scm_inv_service.lot_history h
                        LEFT JOIN scm_inv_service.inv_header ih
                          ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                        WHERE h.company_id=:companyId AND h.status=1
                          AND (h.inv_header_id IS NULL OR ih.status=1)),
                    opening AS (
                        SELECT l.id,COALESCE(r.balance,%s,0) balance
                        FROM scm_inv_service.migrate_lot_master l
                        LEFT JOIN scm_inv_service.lot_master source
                          ON source.company_id=l.company_id AND source.id=l.id
                        LEFT JOIN source_lot_rows r ON r.lot_id=l.id AND r.rn=1
                        WHERE l.company_id=:companyId)
                    """.formatted(timeline, timeline, lotFallback);
        }
        return """
                source_lot_rows AS (
                    SELECT h.item_id,h.site_id,h.warehouse_id,h.location_id,h.lot_id,
                           FIRST_VALUE(COALESCE(h.available,0)-CASE
                               WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                               WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END)
                             OVER (PARTITION BY h.lot_id ORDER BY %s,
                                   CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) balance,
                           ROW_NUMBER() OVER (PARTITION BY h.lot_id
                             ORDER BY %s,
                                      CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) rn
                    FROM scm_inv_service.lot_history h
                    LEFT JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1)),
                source_lot_opening AS (
                    SELECT item_id,site_id,warehouse_id,location_id,SUM(balance) balance
                    FROM source_lot_rows WHERE rn=1 GROUP BY item_id,site_id,warehouse_id,location_id),
                source_warehouse_rows AS (
                    SELECT h.item_warehouse_id,
                           FIRST_VALUE(COALESCE(h.on_hand,0)-CASE
                               WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                               WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END)
                             OVER (PARTITION BY h.item_warehouse_id
                               ORDER BY %s,
                                        CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) balance,
                           ROW_NUMBER() OVER (PARTITION BY h.item_warehouse_id
                             ORDER BY %s,
                                      CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) rn
                    FROM scm_inv_service.item_warehouse_history h
                    LEFT JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1)),
                source_warehouse_opening AS (
                    SELECT item_warehouse_id,balance FROM source_warehouse_rows WHERE rn=1),
                opening AS (
                    SELECT w.id,COALESCE(lo.balance,wo.balance,%s,0) balance
                    FROM scm_inv_service.migrate_item_warehouse w
                    LEFT JOIN scm_inv_service.item_warehouse source
                      ON source.company_id=w.company_id AND source.id=w.id
                    LEFT JOIN source_lot_opening lo ON lo.item_id=w.item_id AND lo.site_id=w.site_id
                      AND lo.warehouse_id=w.warehouse_id AND lo.location_id IS NOT DISTINCT FROM w.location_id
                    LEFT JOIN source_warehouse_opening wo ON wo.item_warehouse_id=w.id
                    WHERE w.company_id=:companyId)
                """.formatted(timeline, timeline, timeline, timeline, warehouseFallback);
    }

    private String timelineExpression(boolean rebuildFromHeader, String historyAlias, String headerAlias) {
        return timelineExpression(rebuildFromHeader, historyAlias, headerAlias, true);
    }

    private String timelineExpression(boolean rebuildFromHeader, String historyAlias,
                                      String headerAlias, boolean historyHasTransDate) {
        // Backdate bất thường: nếu ngày hiệu lực cách ngày tạo history quá 24 giờ,
        // dùng create_date làm trục correction; giao dịch bình thường vẫn dùng trans_date.
        String historyTimeline = historyHasTransDate
                ? "CASE WHEN " + headerAlias + ".trans_date IS NOT NULL AND "
                + historyAlias + ".create_date > " + headerAlias + ".trans_date + INTERVAL '1 day' "
                + "THEN " + historyAlias + ".create_date ELSE COALESCE(" + headerAlias + ".trans_date,"
                + historyAlias + ".trans_date," + historyAlias + ".create_date) END"
                : historyAlias + ".create_date";
        if (rebuildFromHeader) {
            // Header migrate có thể cùng ngày nghiệp vụ nhưng khác phần giờ (GI thường 00:00).
            // Chỉ dùng ngày làm bucket để các ORDER BY phía gọi áp INCREASE trước DECREASE;
            // create_date/id vẫn là khóa ổn định bên trong cùng nhóm nghiệp vụ.
            return "CAST(COALESCE(" + headerAlias + ".trans_date," + historyAlias
                    + (historyHasTransDate ? ".trans_date," + historyAlias : "") + ".create_date) AS date)";
        }
        return historyTimeline;
    }

    private String standaloneTimelineExpression(boolean rebuildFromHeader, String historyAlias,
                                                boolean historyHasTransDate) {
        String historyTimeline = historyHasTransDate
                ? historyAlias + ".trans_date," + historyAlias + ".create_date"
                : historyAlias + ".create_date";
        if (!rebuildFromHeader) {
            return historyHasTransDate ? "COALESCE(" + historyTimeline + ")" : historyTimeline;
        }
        return "COALESCE((SELECT ih.trans_date FROM scm_inv_service.inv_header ih"
                + " WHERE ih.company_id=" + historyAlias + ".company_id"
                + " AND ih.id=" + historyAlias + ".inv_header_id)," + historyTimeline + ")";
    }

    private void replayWarehouse(Long companyId, String requester,
                                 WacRecalculateRequest request) {
        Map<String, Object> params = replayParams(companyId, requester, request);
        boolean fromHeader = Boolean.TRUE.equals(request.getRebuildFromHeader());
        String timeline = timelineExpression(fromHeader, "h", "ih");
        validateCommands("migrate_item_warehouse_history", companyId);
        validateTransferConservation("migrate_item_warehouse_history", companyId);
        Integer negative = countNegativeMovements(
                "migrate_item_warehouse_history", "item_warehouse_id", companyId, request);
        if (negative != null && negative > 0) {
            List<Map<String, Object>> details = findNegativeMovements(
                    "migrate_item_warehouse_history", "item_warehouse_id", companyId, detailLimit(request), request, requester);
            throw negativeMovementException(companyId, "migrate_item_warehouse_history", negative, details);
        }
        jdbcTemplate.update("""
                WITH %s,
                replay AS (
                    SELECT h.id,%s movement_date,
                           ROW_NUMBER() OVER (ORDER BY h.id) audit_sequence,
                           COALESCE(o.balance,0)+SUM(CASE WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                                    WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END)
                           OVER (PARTITION BY h.item_warehouse_id
                                 ORDER BY %s,
                                          CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) AS new_on_hand
                    FROM scm_inv_service.migrate_item_warehouse_history h
                    JOIN opening o ON o.id=h.item_warehouse_id
                    LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1))
                UPDATE scm_inv_service.migrate_item_warehouse_history h
                SET on_hand=r.new_on_hand,
                    available=r.new_on_hand-COALESCE(h.allocated,0), update_by=:requester,
                    modified_date=statement_timestamp() + r.audit_sequence * INTERVAL '1 millisecond'
                FROM replay r WHERE h.id=r.id
                  AND (:replayAllMonths OR TO_CHAR(r.movement_date,'YYYY-MM')>=:replayFromMonth)
                """.formatted(openingCte(true, fromHeader), timeline, timeline), params);
        jdbcTemplate.update("""
                WITH latest AS (
                    SELECT DISTINCT ON (h.item_warehouse_id) h.item_warehouse_id, h.on_hand, h.allocated,
                           h.allocated_so, h.allocated_gi
                    FROM scm_inv_service.migrate_item_warehouse_history h
                    LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1)
                    ORDER BY h.item_warehouse_id,%s DESC,
                             CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END DESC,h.create_date DESC,h.id DESC)
                UPDATE scm_inv_service.migrate_item_warehouse w
                SET on_hand=l.on_hand, allocated=COALESCE(l.allocated,0),
                    available=l.on_hand-COALESCE(l.allocated,0), allocated_so=COALESCE(l.allocated_so,0),
                    allocated_gi=COALESCE(l.allocated_gi,0), update_by=:requester, modified_date=NOW()
                FROM latest l WHERE w.company_id=:companyId AND w.id=l.item_warehouse_id
                """.formatted(timeline), params);
    }

    private void replayLots(Long companyId, String requester,
                            WacRecalculateRequest request) {
        Map<String, Object> params = replayParams(companyId, requester, request);
        boolean fromHeader = Boolean.TRUE.equals(request.getRebuildFromHeader());
        params.put("restoreFromHeaders", fromHeader);
        String timeline = timelineExpression(fromHeader, "h", "ih");
        validateCommands("migrate_lot_history", companyId);
        validateTransferConservation("migrate_lot_history", companyId);
        Integer negative = countNegativeMovements("migrate_lot_history", "lot_id", companyId, request);
        if (negative != null && negative > 0) {
            List<Map<String, Object>> details = findNegativeMovements(
                    "migrate_lot_history", "lot_id", companyId, detailLimit(request), request, requester);
            throw negativeMovementException(companyId, "migrate_lot_history", negative, details);
        }
        // Chỉ cặp LOT được phép cập nhật master lô; lúc này history lô đã được copy/phục hồi xong.
        jdbcTemplate.update("""
                WITH receipts AS (
                    SELECT h.lot_id, SUM(COALESCE(h.quantity,0)) quantity,
                           (ARRAY_AGG(h.unit_cost ORDER BY COALESCE(h.trans_date,h.create_date),h.id)
                              FILTER (WHERE h.unit_cost IS NOT NULL))[1] unit_cost
                    FROM scm_inv_service.migrate_lot_history h
                    JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1 AND h.command='INCREASE'
                      AND ih.status=1
                      AND (ih.transaction LIKE 'GR%%'
                        OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GR','SR')
                        OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GR','SR'))
                      AND COALESCE(ih.ref_type,'')<>'DOCUMENT-CANCEL'
                    GROUP BY h.lot_id)
                UPDATE scm_inv_service.migrate_lot_master l
                SET quantity=r.quantity, unit_cost=COALESCE(r.unit_cost,l.unit_cost),
                    update_by=:requester, modified_date=NOW()
                FROM receipts r WHERE l.company_id=:companyId AND l.id=r.lot_id
                  AND NOT :restoreFromHeaders
                """, params);
        jdbcTemplate.update("""
                WITH %s,
                replay AS (
                    SELECT h.id,%s movement_date,
                           ROW_NUMBER() OVER (ORDER BY h.id) audit_sequence,
                           COALESCE(o.balance,0)+SUM(CASE WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                                    WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END)
                           OVER (PARTITION BY h.lot_id
                                 ORDER BY %s,
                                          CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END,h.create_date,h.id) new_available
                    FROM scm_inv_service.migrate_lot_history h JOIN opening o ON o.id=h.lot_id
                    LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1))
                UPDATE scm_inv_service.migrate_lot_history h
                SET available=r.new_available, total_amount=COALESCE(h.unit_cost,0)*COALESCE(h.quantity,0),
                    update_by=:requester,
                    modified_date=statement_timestamp() + r.audit_sequence * INTERVAL '1 millisecond'
                FROM replay r WHERE h.id=r.id
                  AND (:replayAllMonths OR TO_CHAR(r.movement_date,'YYYY-MM')>=:replayFromMonth)
                """.formatted(openingCte(false, fromHeader), timeline, timeline), params);

        // Workspace vừa nạp có thể chưa có thống kê: ép tính DISTINCT ON đúng một lần trước khi nối bảng đích.
        // Không self-join master trong CTE (planner có thể quét lặp theo từng lô); đọc giá trị cũ từ l ở UPDATE.
        // Full rebuild bảo toàn giá/giá trị master đã tính ở page; legacy mới lấy giá history cuối như trước.
        jdbcTemplate.update("""
                WITH latest AS MATERIALIZED (
                    SELECT DISTINCT ON (h.lot_id) h.lot_id,h.available,h.unit_cost
                    FROM scm_inv_service.migrate_lot_history h
                    LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1)
                    ORDER BY h.lot_id,%s DESC,
                             CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END DESC,h.create_date DESC,h.id DESC)
                UPDATE scm_inv_service.migrate_lot_master l
                SET available=x.available,
                    unit_cost=CASE WHEN :restoreFromHeaders THEN l.unit_cost
                                   ELSE COALESCE(x.unit_cost,l.unit_cost) END,
                    total_amount=CASE WHEN :restoreFromHeaders THEN l.total_amount
                                      ELSE x.available*COALESCE(x.unit_cost,l.unit_cost,0) END,
                    status=CASE WHEN x.available=0 THEN 0 ELSE 1 END,
                    update_by=:requester, modified_date=NOW()
                FROM latest x WHERE l.company_id=:companyId AND l.id=x.lot_id
                """.formatted(timeline), params);
    }

    private void assertTables(String... tables) {
        for (String table : tables) {
            ensureTable(table);
            try {
                jdbcTemplate.queryForList("SELECT 1 FROM scm_inv_service." + table + " LIMIT 1", Map.of());
            } catch (Exception e) {
                throw new IllegalStateException("Required migrate table does not exist: scm_inv_service." + table, e);
            }
        }
    }

    private void validateCommands(String table, Long companyId) {
        Integer invalid = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM scm_inv_service." + table
                + " WHERE company_id=:companyId AND status=1 AND COALESCE(quantity,0)<>0"
                + " AND UPPER(COALESCE(command,'')) NOT IN ('INCREASE','DECREASE')",
                Map.of("companyId", companyId), Integer.class);
        if (invalid != null && invalid > 0) {
            throw new IllegalStateException("Cannot replay " + table + ": " + invalid
                    + " movement(s) have an invalid command");
        }
    }

    private void validateTransferConservation(String table, Long companyId) {
        Integer invalid = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                    SELECT h.inv_header_id, h.item_id, LOWER(COALESCE(h.unit,'')) unit,
                           SUM(CASE WHEN h.command='INCREASE' THEN COALESCE(h.quantity,0)
                                    WHEN h.command='DECREASE' THEN -COALESCE(h.quantity,0) ELSE 0 END) net_quantity,
                           COUNT(*) FILTER (WHERE h.command='INCREASE') increase_rows,
                           COUNT(*) FILTER (WHERE h.command='DECREASE') decrease_rows
                    FROM scm_inv_service.%s h
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1 AND ih.status=1
                      AND ih.transaction LIKE 'TRANSFER%%'
                    GROUP BY h.inv_header_id,h.item_id,LOWER(COALESCE(h.unit,''))
                ) transfer_pair
                WHERE net_quantity<>0 OR increase_rows=0 OR decrease_rows=0
                """.formatted(table), Map.of("companyId", companyId), Integer.class);
        if (invalid != null && invalid > 0) {
            throw new IllegalStateException("Cannot replay " + table + ": " + invalid
                    + " transfer group(s) do not balance source DECREASE and target INCREASE");
        }
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
private void validateTransferAllocations(Long companyId, WacRecalculateRequest request) {
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("requireTargetLots", !Boolean.TRUE.equals(request.getRebuildFromHeader()));
        params.put("detailLimit", detailLimit(request));
        String selectedFilter = buildFilter(request, params, "candidate.item_id", "candidate.site_id");
        List<Map<String, Object>> invalid = jdbcTemplate.queryForList("""
                WITH selected_refs AS (
                    SELECT DISTINCT candidate.inv_header_id, candidate.ref_code
                    FROM scm_inv_service.lot_transaction candidate
                    JOIN scm_inv_service.inv_header selected_header
                      ON selected_header.company_id=candidate.company_id
                     AND selected_header.id=candidate.inv_header_id
                    WHERE candidate.company_id=:companyId AND candidate.status=1
                      AND selected_header.status=1
                      AND selected_header.transaction LIKE 'TRANSFER%%'%s
                ), transfer_pairs AS (
                    SELECT lt.inv_header_id,lt.ref_code,ARRAY_AGG(DISTINCT lt.item_id)::text item_ids,
                           ARRAY_AGG(DISTINCT item.code)::text item_codes,
                           COUNT(*) FILTER (WHERE LOWER(COALESCE(lt.ref_type,''))='source') source_rows,
                           COUNT(*) FILTER (WHERE LOWER(COALESCE(lt.ref_type,''))='target') target_rows,
                           SUM(COALESCE(lt.quantity,0)) FILTER
                             (WHERE LOWER(COALESCE(lt.ref_type,''))='source') source_quantity,
                           SUM(COALESCE(lt.quantity,0)) FILTER
                             (WHERE LOWER(COALESCE(lt.ref_type,''))='target') target_quantity,
                           COUNT(*) FILTER (WHERE LOWER(COALESCE(lt.ref_type,''))='target'
                             AND COALESCE(lt.lot_id,0)<=0) unresolved_target_lots
                    FROM scm_inv_service.lot_transaction lt
                    LEFT JOIN scm_inv_service.item item ON item.company_id=lt.company_id AND item.id=lt.item_id
                    JOIN selected_refs selected ON selected.inv_header_id=lt.inv_header_id
                      AND selected.ref_code IS NOT DISTINCT FROM lt.ref_code
                    WHERE lt.company_id=:companyId AND lt.status<>0
                    GROUP BY lt.inv_header_id,lt.ref_code
                )
                SELECT COUNT(*) OVER() total_count,p.*,ih.code header_code
                FROM transfer_pairs p JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=:companyId AND ih.id=p.inv_header_id
                WHERE p.ref_code IS NULL OR p.ref_code='' OR source_rows=0 OR target_rows=0
                   OR (unresolved_target_lots>0 AND :requireTargetLots)
                   OR COALESCE(source_quantity,0)<>COALESCE(target_quantity,0)
                ORDER BY p.inv_header_id,p.ref_code LIMIT :detailLimit
                """.formatted(selectedFilter), params);
        if (!invalid.isEmpty()) {
            long total = ((Number) invalid.getFirst().get("total_count")).longValue();
            throw new InventoryWorkspaceValidationException(Map.of("companyId", companyId, "targetTable", "migrate",
                    "readyToMerge", false, "totalErrors", total, "issues", List.of(Map.of(
                            "rule", "TRANSFER_SOURCE_TARGET", "totalRows", total,
                            "truncated", total > invalid.size(), "details", invalid))));
        }
    }
    */
    private void validateTransferAllocations(Long companyId, WacRecalculateRequest request, String catalog) {
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("mdItems", catalog);
        params.put("requireTargetLots", !Boolean.TRUE.equals(request.getRebuildFromHeader()));
        params.put("detailLimit", detailLimit(request));
        String selectedFilter = buildFilter(request, params, "candidate.item_id", "candidate.site_id");
        List<Map<String, Object>> invalid = jdbcTemplate.queryForList(InventoryUnitConversionSql.withCatalog("""
                WITH selected_refs AS (
                    SELECT DISTINCT candidate.inv_header_id, candidate.ref_code
                    FROM scm_inv_service.lot_transaction candidate
                    JOIN scm_inv_service.inv_header selected_header
                      ON selected_header.company_id=candidate.company_id
                     AND selected_header.id=candidate.inv_header_id
                    WHERE candidate.company_id=:companyId AND candidate.status=1
                      AND selected_header.status=1
                      AND selected_header.transaction LIKE 'TRANSFER%%'%s
                ), transfer_pairs AS (
                    SELECT lt.inv_header_id,lt.ref_code,ARRAY_AGG(DISTINCT lt.item_id)::text item_ids,
                           ARRAY_AGG(DISTINCT item.code)::text item_codes,
                           COUNT(*) FILTER (WHERE LOWER(COALESCE(lt.ref_type,''))='source') source_rows,
                           COUNT(*) FILTER (WHERE LOWER(COALESCE(lt.ref_type,''))='target') target_rows,
                           SUM(COALESCE(lt.quantity,0)) FILTER
                             (WHERE LOWER(COALESCE(lt.ref_type,''))='source') source_quantity,
                           SUM(COALESCE(lt.quantity,0)) FILTER
                             (WHERE LOWER(COALESCE(lt.ref_type,''))='target') target_quantity,
                           COUNT(*) FILTER (WHERE LOWER(COALESCE(lt.ref_type,''))='target'
                             AND COALESCE(lt.lot_id,0)<=0) unresolved_target_lots
                    FROM scm_inv_service.lot_transaction lt
                    LEFT JOIN md_items item ON item.company_id=lt.company_id AND item.id=lt.item_id
                    JOIN selected_refs selected ON selected.inv_header_id=lt.inv_header_id
                      AND selected.ref_code IS NOT DISTINCT FROM lt.ref_code
                    WHERE lt.company_id=:companyId AND lt.status<>0
                    GROUP BY lt.inv_header_id,lt.ref_code
                )
                SELECT COUNT(*) OVER() total_count,p.*,ih.code header_code
                FROM transfer_pairs p JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=:companyId AND ih.id=p.inv_header_id
                WHERE p.ref_code IS NULL OR p.ref_code='' OR source_rows=0 OR target_rows=0
                   OR (unresolved_target_lots>0 AND :requireTargetLots)
                   OR COALESCE(source_quantity,0)<>COALESCE(target_quantity,0)
                ORDER BY p.inv_header_id,p.ref_code LIMIT :detailLimit
                """.formatted(selectedFilter)), params);
        if (!invalid.isEmpty()) {
            long total = ((Number) invalid.getFirst().get("total_count")).longValue();
            throw new InventoryWorkspaceValidationException(Map.of("companyId", companyId, "targetTable", "migrate",
                    "readyToMerge", false, "totalErrors", total, "issues", List.of(Map.of(
                            "rule", "TRANSFER_SOURCE_TARGET", "totalRows", total,
                            "truncated", total > invalid.size(), "details", invalid))));
        }
    }

    private Long longValue(Object value) {
        return value instanceof Number number ? number.longValue()
                : value == null ? null : Long.valueOf(value.toString());
    }

    private java.math.BigDecimal decimalValue(Object value) {
        if (value instanceof java.math.BigDecimal decimal) return decimal;
        if (value instanceof Number number) return new java.math.BigDecimal(number.toString());
        return value == null ? java.math.BigDecimal.ZERO : new java.math.BigDecimal(value.toString());
    }
}
