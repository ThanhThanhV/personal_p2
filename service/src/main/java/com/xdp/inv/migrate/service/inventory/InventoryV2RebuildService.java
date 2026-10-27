package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.migrate.constant.MigrationConstants;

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

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Dựng và đối soát tồn trong sáu bảng *_migrate; các bảng không hậu tố là nguồn chuẩn. */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryV2RebuildService {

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
            "item_site_migrate", "item_site",
            "item_site_history_migrate", "item_site_history",
            "item_warehouse_migrate", "item_warehouse",
            "item_warehouse_history_migrate", "item_warehouse_history",
            "lot_master_migrate", "lot_master",
            "lot_history_migrate", "lot_history");

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final AtomicLong lastHistoryModifiedMillis = new AtomicLong();

    private java.sql.Timestamp nextHistoryModifiedDate() {
        long currentMillis = System.currentTimeMillis();
        long nextMillis = lastHistoryModifiedMillis.updateAndGet(
                previous -> Math.max(currentMillis, previous + 1));
        return new java.sql.Timestamp(nextMillis);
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

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rebuild(Long companyId, String requester,
                                                     WacRecalculateRequest request,
                                                     Set<String> pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (Boolean.TRUE.equals(request.getUseProd())) {
            result.put("skipped", true);
            return result;
        }
        validateTransactionUnits(companyId, request);
        if (pairs.contains(ITEM_WAREHOUSE) || pairs.contains(LOT)) {
            validateTransferAllocations(companyId, request);
        }
        if (Boolean.TRUE.equals(request.getCheck())) {
            return checkPhysicalPairs(companyId, request, pairs);
        }
        long started = System.nanoTime();
        if (pairs.contains(ITEM_SITE)) {
            long pairStarted = System.nanoTime();
            assertTables("item_site_migrate", "item_site_history_migrate");
            if (shouldRebuild(request)
                    || targetHistoryIsEmpty(companyId, request, "item_site_history_migrate")) {
                result.put("itemSite", rebuildItemSitePair(companyId, requester, request));
            } else {
                result.put("itemSite", Map.of("reusedExistingV2", true));
            }
            validateCommands("item_site_history_migrate", companyId);
            validateTransferConservation("item_site_history_migrate", companyId);
            log.info("WAC migrate rebuild pair ITEM_SITE completed companyId={} elapsedMs={}",
                    companyId, (System.nanoTime() - pairStarted) / 1_000_000L);
        }
        if (pairs.contains(ITEM_WAREHOUSE)) {
            long pairStarted = System.nanoTime();
            assertTables("item_warehouse_migrate", "item_warehouse_history_migrate");
            if (shouldRebuild(request)
                    || targetHistoryIsEmpty(companyId, request, "item_warehouse_history_migrate")) {
                result.put("itemWarehouse", rebuildPair(companyId, requester, request,
                        "item_warehouse", "item_warehouse_migrate",
                        "item_warehouse_history", "item_warehouse_history_migrate", "item_warehouse_id"));
            } else {
                result.put("itemWarehouse", Map.of("reusedExistingV2", true));
            }
            replayWarehouse(companyId, requester, request);
            log.info("WAC migrate rebuild pair ITEM_WAREHOUSE completed companyId={} elapsedMs={}",
                    companyId, (System.nanoTime() - pairStarted) / 1_000_000L);
        }
        if (pairs.contains(LOT)) {
            long pairStarted = System.nanoTime();
            assertTables("lot_master_migrate", "lot_history_migrate");
            if (shouldRebuild(request)
                    || targetHistoryIsEmpty(companyId, request, "lot_history_migrate")) {
                result.put("lot", rebuildPair(companyId, requester, request,
                        "lot_master", "lot_master_migrate", "lot_history", "lot_history_migrate", "lot_id"));
            } else {
                result.put("lot", Map.of("reusedExistingV2", true));
            }
            replayLots(companyId, requester, request);
            log.info("WAC migrate rebuild pair LOT completed companyId={} elapsedMs={}",
                    companyId, (System.nanoTime() - pairStarted) / 1_000_000L);
        }
        result.put("elapsedMs", (System.nanoTime() - started) / 1_000_000L);
        return result;
    }

    private Map<String, Object> rebuildItemSitePair(Long companyId, String requester,
                                                     WacRecalculateRequest request) {
        if (!isCompanyPricing(companyId)) {
            return rebuildPair(companyId, requester, request, "item_site", "item_site_migrate",
                    "item_site_history", "item_site_history_migrate", "item_site_id");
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
            return rebuildPair(companyId, requester, request, "item_site", "item_site_migrate",
                    "item_site_history", "item_site_history_migrate", "item_site_id");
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

    private Map<String, Object> checkPhysicalPairs(Long companyId,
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
            assertTables("item_warehouse_migrate", "item_warehouse_history_migrate");
            Integer negative = countNegativeMovements("item_warehouse_history", "item_warehouse_id",
                    companyId, request);
            Integer mismatch = jdbcTemplate.queryForObject("""
                    WITH latest AS (
                      SELECT DISTINCT ON (h.item_warehouse_id) h.item_warehouse_id,h.on_hand,h.available
                      FROM scm_inv_service.item_warehouse_history_migrate h
                      LEFT JOIN scm_inv_service.inv_header ih
                        ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                      WHERE h.company_id=:companyId AND h.status=1
                        AND (h.inv_header_id IS NULL OR ih.status=1)
                      ORDER BY h.item_warehouse_id,%s DESC,
                               CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END DESC,h.create_date DESC,h.id DESC)
                    SELECT COUNT(*) FROM scm_inv_service.item_warehouse_migrate w JOIN latest l ON l.item_warehouse_id=w.id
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
                    SELECT COUNT(*) FROM scm_inv_service.item_warehouse_history_migrate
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
                    "item_warehouse_history", "item_warehouse_id", companyId, detailLimit(request), request));
            result.put("itemWarehouseMasterDifferences", mismatch);
            result.put("itemWarehouseMasterDifferenceDetails", jdbcTemplate.queryForList("""
                    WITH latest AS (
                      SELECT DISTINCT ON (h.item_warehouse_id) h.id history_id,h.item_warehouse_id,
                             h.inv_header_id,h.inv_transaction_id,h.on_hand,h.available,h.trans_date,h.create_date
                      FROM scm_inv_service.item_warehouse_history_migrate h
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
                    FROM scm_inv_service.item_warehouse_migrate w JOIN latest l ON l.item_warehouse_id=w.id
                    WHERE w.company_id=:companyId AND
                      (ABS(COALESCE(w.on_hand,0)-COALESCE(l.on_hand,0))>:tolerance OR
                       ABS(COALESCE(w.available,0)-COALESCE(l.available,0))>:tolerance)
                    ORDER BY w.item_id,w.site_id,w.warehouse_id,w.location_id NULLS FIRST
                    LIMIT :detailLimit
                    """.formatted(checkTimeline), params));
        }
        if (pairs.contains(LOT)) {
            assertTables("lot_master_migrate", "lot_history_migrate");
            Integer negative = countNegativeMovements("lot_history", "lot_id", companyId, request);
            Integer mismatch = jdbcTemplate.queryForObject("""
                    WITH latest AS (
                      SELECT DISTINCT ON (h.lot_id) h.lot_id,h.available
                      FROM scm_inv_service.lot_history_migrate h
                      LEFT JOIN scm_inv_service.inv_header ih
                        ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                      WHERE h.company_id=:companyId AND h.status=1
                        AND (h.inv_header_id IS NULL OR ih.status=1)
                      ORDER BY h.lot_id,%s DESC,
                               CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END DESC,h.create_date DESC,h.id DESC)
                    SELECT COUNT(*) FROM scm_inv_service.lot_master_migrate l JOIN latest x ON x.lot_id=l.id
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
                    SELECT COUNT(*) FROM scm_inv_service.lot_history_migrate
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
                    "lot_history", "lot_id", companyId, detailLimit(request), request));
            result.put("lotMasterDifferences", mismatch);
            result.put("lotMasterDifferenceDetails", jdbcTemplate.queryForList("""
                    WITH latest AS (
                      SELECT DISTINCT ON (h.lot_id) h.id history_id,h.lot_id,h.inv_header_id,
                             h.inv_transaction_id,h.available,h.unit_cost,h.trans_date,h.create_date
                      FROM scm_inv_service.lot_history_migrate h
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
                    FROM scm_inv_service.lot_master_migrate l JOIN latest x ON x.lot_id=l.id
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
                                             String historyParentColumn) {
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
            normalizeInventoryUnits(companyId, sourceMaster, masters);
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
            normalizeInventoryUnits(companyId, sourceHistory, histories);
            if (!"item_site_history".equals(sourceHistory)) {
                if (Boolean.TRUE.equals(request.getRebuildFromHeader())) {
                    refreshGrReceiptQuantities(companyId, sourceHistory, histories);
                    refreshInventoryMovementQuantities(companyId, request, sourceHistory, histories);
                }
            }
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

    private void refreshGrReceiptQuantities(Long companyId, String sourceHistory,
                                            List<Map<String, Object>> histories) {
        if (histories.isEmpty()) return;
        boolean lotHistory = "lot_history".equals(sourceHistory);
        Set<Long> headerIds = histories.stream().map(row -> longValue(row.get("inv_header_id")))
                .filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        if (headerIds.isEmpty()) return;
        Map<String, Object> params = Map.of("companyId", companyId, "headerIds", headerIds);
        Map<String, Map<String, Object>> receipts = new HashMap<>();
        if (lotHistory) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                    SELECT lm.inv_header_id,lm.inv_transaction_id,lm.id lot_id,lm.item_id,lm.site_id,
                           lm.warehouse_id,lm.location_id,lm.quantity lot_quantity,
                           CASE
                             WHEN LOWER(COALESCE(it.unit,''))=LOWER(COALESCE(item.unit,'')) THEN COALESCE(it.quantity,0)
                             WHEN direct_exchange.rate>0 THEN COALESCE(it.quantity,0)*direct_exchange.rate
                             WHEN reverse_exchange.rate>0 THEN COALESCE(it.quantity,0)/reverse_exchange.rate
                           END transaction_quantity,
                           COUNT(*) OVER (PARTITION BY lm.inv_transaction_id) lot_count,
                           SUM(COALESCE(lm.quantity,0)) OVER (PARTITION BY lm.inv_transaction_id) allocated_quantity
                    FROM scm_inv_service.lot_master lm
                    JOIN scm_inv_service.inv_transaction it
                      ON it.company_id=lm.company_id AND it.id=lm.inv_transaction_id
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=it.company_id AND ih.id=it.inv_header_id
                    JOIN scm_inv_service.item item
                      ON item.company_id=it.company_id AND item.id=it.item_id
                    LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                      WHERE exchange.company_id=it.company_id AND exchange.item_id=it.item_id AND exchange.status=1
                        AND LOWER(exchange.from_unit)=LOWER(it.unit) AND LOWER(exchange.to_unit)=LOWER(item.unit)
                      ORDER BY exchange.modified_date DESC NULLS LAST,exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                    LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                      WHERE exchange.company_id=it.company_id AND exchange.item_id=it.item_id AND exchange.status=1
                        AND LOWER(exchange.from_unit)=LOWER(item.unit) AND LOWER(exchange.to_unit)=LOWER(it.unit)
                      ORDER BY exchange.modified_date DESC NULLS LAST,exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                    WHERE lm.company_id=:companyId AND lm.status IN (0,1) AND it.status<>0
                      AND lm.inv_header_id IN (:headerIds) AND ih.status=1
                      AND (ih.transaction LIKE 'GR%%'
                        OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GR','SR')
                        OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GR','SR'))
                      AND COALESCE(ih.ref_type,'')<>'DOCUMENT-CANCEL'
                      AND EXISTS (
                          SELECT 1 FROM scm_inv_service.lot_history source_history
                          WHERE source_history.company_id=lm.company_id
                            AND source_history.lot_id=lm.id
                            AND source_history.inv_transaction_id=lm.inv_transaction_id
                            AND source_history.status=1)
                    """, params);
            for (Map<String, Object> row : rows) {
                if (row.get("transaction_quantity") == null) {
                    throw new IllegalStateException("Missing unit conversion for inbound inv_transaction_id="
                            + row.get("inv_transaction_id"));
                }
                BigDecimal transactionQuantity = decimalValue(row.get("transaction_quantity")).abs();
                BigDecimal allocatedQuantity = decimalValue(row.get("allocated_quantity")).abs();
                long lotCount = Optional.ofNullable(longValue(row.get("lot_count"))).orElse(0L);
                if (lotCount > 1 && transactionQuantity.compareTo(allocatedQuantity) != 0) {
                    throw new IllegalStateException("Cannot rebuild inbound lot allocation: inv_transaction_id="
                            + row.get("inv_transaction_id") + " quantity=" + transactionQuantity
                            + " but " + lotCount + " lots allocate " + allocatedQuantity
                            + ". Explicit per-lot quantities are required.");
                }
                row.put("movement_quantity", lotCount == 1
                        ? transactionQuantity : decimalValue(row.get("lot_quantity")).abs());
                receipts.put(movementKey(row, true), row);
            }
        } else {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                    SELECT it.inv_header_id,it.id inv_transaction_id,it.item_id,it.site_id,
                           it.warehouse_id,it.location_id,NULL::bigint lot_transaction_id,
                           ABS(CASE
                             WHEN LOWER(COALESCE(it.unit,''))=LOWER(COALESCE(item.unit,'')) THEN COALESCE(it.quantity,0)
                             WHEN direct_exchange.rate>0 THEN COALESCE(it.quantity,0)*direct_exchange.rate
                             WHEN reverse_exchange.rate>0 THEN COALESCE(it.quantity,0)/reverse_exchange.rate
                           END) movement_quantity
                    FROM scm_inv_service.inv_transaction it
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=it.company_id AND ih.id=it.inv_header_id
                    JOIN scm_inv_service.item item
                      ON item.company_id=it.company_id AND item.id=it.item_id
                    LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                      WHERE exchange.company_id=it.company_id AND exchange.item_id=it.item_id AND exchange.status=1
                        AND LOWER(exchange.from_unit)=LOWER(it.unit) AND LOWER(exchange.to_unit)=LOWER(item.unit)
                      ORDER BY exchange.modified_date DESC NULLS LAST,exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                    LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                      WHERE exchange.company_id=it.company_id AND exchange.item_id=it.item_id AND exchange.status=1
                        AND LOWER(exchange.from_unit)=LOWER(item.unit) AND LOWER(exchange.to_unit)=LOWER(it.unit)
                      ORDER BY exchange.modified_date DESC NULLS LAST,exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                    WHERE it.company_id=:companyId AND it.status<>0 AND ih.status=1
                      AND it.inv_header_id IN (:headerIds)
                      AND (ih.transaction LIKE 'GR%%'
                        OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GR','SR')
                        OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GR','SR'))
                    """, params);
            for (Map<String, Object> row : rows) {
                if (row.get("movement_quantity") == null) {
                    throw new IllegalStateException("Missing unit conversion for inbound inv_transaction_id="
                            + row.get("inv_transaction_id"));
                }
                receipts.put(movementKey(row, false), row);
            }
        }
        for (Map<String, Object> history : histories) {
            Map<String, Object> receipt = receipts.get(movementKey(history, lotHistory));
            if (receipt != null) history.put("quantity", receipt.get("movement_quantity"));
        }
    }

    /**
     * Production history supplies non-inventory movements (reserve/transfer/split). For approved
     * GR/GI documents, lot_transaction is the allocation source of truth, so replace stale history
     * quantities and normalize the direction before replaying the migrate timeline.
     */
    private void refreshInventoryMovementQuantities(Long companyId,
                                                    WacRecalculateRequest request,
                                                    String sourceHistory,
                                                    List<Map<String, Object>> histories) {
        if (histories.isEmpty()) return;
        boolean lotHistory = "lot_history".equals(sourceHistory);
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        Set<Long> headerIds = new HashSet<>();
        for (Map<String, Object> history : histories) {
            Long headerId = longValue(history.get("inv_header_id"));
            if (headerId != null) headerIds.add(headerId);
        }
        if (headerIds.isEmpty()) return;
        params.put("headerIds", headerIds);
        String filter = buildFilter(request, params, "lt.item_id", "lt.site_id");
        String lotSelect = lotHistory ? ", lt.lot_id" : ", lt.id AS lot_transaction_id";
        String lotGroup = lotHistory ? ", lt.lot_id" : ", lt.id";
        List<Map<String, Object>> movements = jdbcTemplate.queryForList("""
                WITH normalized AS (
                  SELECT lt.*, item.unit AS base_unit,
                         CASE
                           WHEN normalized_header.transaction LIKE 'TRANSFER%%'
                             OR UPPER(COALESCE(lt.action,''))='TRANSFER'
                             THEN COALESCE(lt.quantity,0)
                           WHEN LOWER(COALESCE(lt.unit,''))=LOWER(COALESCE(item.unit,'')) THEN COALESCE(lt.quantity,0)
                           WHEN direct_exchange.rate>0 THEN COALESCE(lt.quantity,0)*direct_exchange.rate
                           WHEN reverse_exchange.rate>0 THEN COALESCE(lt.quantity,0)/reverse_exchange.rate
                         END AS normalized_quantity,
                         CASE
                           -- TRANSFER phải dùng snapshot giá vốn bất biến tại lúc duyệt.
                           -- unit_cost chỉ là fallback cho dữ liệu lịch sử chưa có snapshot.
                           WHEN normalized_header.transaction LIKE 'TRANSFER%%'
                             OR UPPER(COALESCE(lt.action,''))='TRANSFER'
                             THEN COALESCE(lt.unit_cost_at_time,lt.unit_cost)
                           WHEN LOWER(COALESCE(lt.unit,''))=LOWER(COALESCE(item.unit,''))
                             THEN inventory_cost.unit_cost
                           WHEN direct_exchange.rate>0
                             THEN inventory_cost.unit_cost/direct_exchange.rate
                           WHEN reverse_exchange.rate>0
                             THEN inventory_cost.unit_cost*reverse_exchange.rate
                         END AS base_unit_cost
                  FROM scm_inv_service.lot_transaction lt
                  JOIN scm_inv_service.inv_header normalized_header
                    ON normalized_header.company_id=lt.company_id
                   AND normalized_header.id=lt.inv_header_id
                  JOIN scm_inv_service.item item
                    ON item.company_id=lt.company_id AND item.id=lt.item_id
                  CROSS JOIN LATERAL (
                    SELECT CASE
                      -- ADJ-IN thay giá lớp lô; at_time chỉ là giá trước điều chỉnh.
                      WHEN normalized_header.transaction LIKE 'ADJ-IN%%'
                        OR normalized_header.trans_type='ADJ-IN'
                        THEN COALESCE(NULLIF(lt.unit_cost,0),lt.unit_cost_at_time,0)
                      ELSE COALESCE(lt.unit_cost_at_time,lt.unit_cost,0)
                    END unit_cost
                  ) inventory_cost
                  LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                    WHERE exchange.company_id=lt.company_id AND exchange.item_id=lt.item_id AND exchange.status=1
                      AND LOWER(exchange.from_unit)=LOWER(lt.unit) AND LOWER(exchange.to_unit)=LOWER(item.unit)
                    ORDER BY exchange.modified_date DESC NULLS LAST,exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                  LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                    WHERE exchange.company_id=lt.company_id AND exchange.item_id=lt.item_id AND exchange.status=1
                      AND LOWER(exchange.from_unit)=LOWER(item.unit) AND LOWER(exchange.to_unit)=LOWER(lt.unit)
                    ORDER BY exchange.modified_date DESC NULLS LAST,exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                  WHERE lt.company_id=:companyId AND lt.status<>0
                )
                SELECT lt.inv_header_id, lt.inv_transaction_id, lt.item_id, lt.site_id,
                       lt.warehouse_id, lt.location_id%s,
                       SUM(lt.normalized_quantity) AS movement_quantity,
                       SUM(lt.normalized_quantity*lt.base_unit_cost)
                         / NULLIF(SUM(lt.normalized_quantity),0) AS movement_unit_cost,
                       COUNT(*) FILTER (
                         WHERE ih.transaction LIKE 'TRANSFER%%'
                           AND lt.base_unit_cost IS NULL) AS missing_cost_count,
                       COUNT(*) FILTER (
                         WHERE ih.transaction LIKE 'TRANSFER%%'
                           AND lt.base_unit_cost<0) AS negative_cost_count,
                       BOOL_OR(ih.transaction LIKE 'TRANSFER%%') AS transfer_movement,
                       CASE
                         WHEN (ih.transaction LIKE 'GI%%'
                           OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GI','SI')
                           OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GI','SI','GI-RET'))
                           THEN CASE WHEN ih.ref_type='DOCUMENT-CANCEL' THEN 'INCREASE' ELSE 'DECREASE' END
                         WHEN (ih.transaction LIKE 'ADJ-IN%%' OR ih.trans_type='ADJ-IN')
                           THEN CASE WHEN ih.ref_type='DOCUMENT-CANCEL' THEN 'DECREASE' ELSE 'INCREASE' END
                         WHEN (ih.transaction LIKE 'ADJ-OUT%%' OR ih.trans_type='ADJ-OUT')
                           THEN CASE WHEN ih.ref_type='DOCUMENT-CANCEL' THEN 'INCREASE' ELSE 'DECREASE' END
                         WHEN ih.transaction LIKE 'TRANSFER%%'
                           THEN CASE WHEN LOWER(COALESCE(lt.ref_type,''))='source' THEN 'DECREASE'
                                     WHEN LOWER(COALESCE(lt.ref_type,''))='target' THEN 'INCREASE' END
                       END AS movement_command
                FROM normalized lt
                JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=lt.company_id AND ih.id=lt.inv_header_id
                WHERE ih.status=1
                  AND lt.inv_header_id IN (:headerIds)
                  AND ((ih.transaction LIKE 'GI%%'
                        OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GI','SI')
                        OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GI','SI','GI-RET'))
                    OR ih.transaction LIKE 'ADJ%%'
                    OR ih.trans_type IN ('ADJ-IN','ADJ-OUT')
                    OR ih.transaction LIKE 'TRANSFER%%')%s
                GROUP BY lt.inv_header_id, lt.inv_transaction_id, lt.item_id, lt.site_id,
                         lt.warehouse_id, lt.location_id%s, ih.transaction, ih.trans_type, ih.ref_type, lt.ref_type
                """.formatted(lotSelect, filter, lotGroup), params);
        Map<String, Map<String, Object>> byMovement = new HashMap<>();
        for (Map<String, Object> movement : movements) {
            Long missingCostCount = longValue(movement.get("missing_cost_count"));
            Long negativeCostCount = longValue(movement.get("negative_cost_count"));
            java.math.BigDecimal movementQuantity = decimalValue(movement.get("movement_quantity"));
            boolean transferMovement = Boolean.TRUE.equals(movement.get("transfer_movement"));
            if (transferMovement && missingCostCount != null && missingCostCount > 0) {
                throw new IllegalStateException("Cannot rebuild TRANSFER inventory: missing inventory-cost "
                        + "snapshot for header/transaction " + movement.get("inv_header_id") + "/"
                        + movement.get("inv_transaction_id"));
            }
            if (transferMovement && negativeCostCount != null && negativeCostCount > 0) {
                throw new IllegalStateException("Cannot rebuild TRANSFER inventory: negative inventory-cost "
                        + "snapshot for header/transaction " + movement.get("inv_header_id") + "/"
                        + movement.get("inv_transaction_id"));
            }
            if (transferMovement && movementQuantity.compareTo(java.math.BigDecimal.ZERO) <= 0) {
                throw new IllegalStateException("Cannot rebuild TRANSFER inventory: non-positive quantity "
                        + "for header/transaction " + movement.get("inv_header_id") + "/"
                        + movement.get("inv_transaction_id"));
            }
            byMovement.put(movementKey(movement, lotHistory), movement);
        }
        Map<String, Long> matchingHistoryCounts = histories.stream()
                .map(row -> movementKey(row, lotHistory))
                .filter(byMovement::containsKey)
                .collect(java.util.stream.Collectors.groupingBy(key -> key, java.util.stream.Collectors.counting()));
        Optional<Map.Entry<String, Long>> ambiguous = matchingHistoryCounts.entrySet().stream()
                .filter(entry -> entry.getValue() > 1).findFirst();
        if (ambiguous.isPresent()) {
            throw new IllegalStateException("Cannot safely rebuild " + sourceHistory
                    + ": multiple history rows map to one lot_transaction movement: " + ambiguous.get().getKey());
        }
        for (Map<String, Object> history : histories) {
            Map<String, Object> movement = byMovement.get(movementKey(history, lotHistory));
            if (movement != null) {
                history.put("quantity", movement.get("movement_quantity"));
                history.put("command", movement.get("movement_command"));
                if (lotHistory && movement.get("movement_unit_cost") != null) {
                    history.put("unit_cost", movement.get("movement_unit_cost"));
                    java.math.BigDecimal quantity = decimalValue(movement.get("movement_quantity"));
                    java.math.BigDecimal unitCost = decimalValue(movement.get("movement_unit_cost"));
                    history.put("total_amount", quantity.multiply(unitCost));
                }
            }
        }
    }

    private void validateTransactionUnits(Long companyId,
                                          WacRecalculateRequest request) {
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        String invFilter = buildFilter(request, params, "tx.item_id", "tx.site_id");
        String lotFilter = buildFilter(request, params, "tx.item_id", "tx.site_id");
        List<Map<String, Object>> invalid = jdbcTemplate.queryForList("""
                SELECT transaction_table,transaction_id,inv_header_id,item_id,transaction_unit,item_unit
                FROM (
                  SELECT 'inv_transaction' transaction_table,tx.id transaction_id,tx.inv_header_id,
                         tx.item_id,tx.unit transaction_unit,item.unit item_unit
                  FROM scm_inv_service.inv_transaction tx
                  JOIN scm_inv_service.inv_header ih
                    ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id AND ih.status=1
                  LEFT JOIN scm_inv_service.item item
                    ON item.company_id=tx.company_id AND item.id=tx.item_id
                  WHERE tx.company_id=:companyId AND tx.status<>0%s
                    AND (item.id IS NULL OR NULLIF(TRIM(tx.unit),'') IS NULL
                      OR NULLIF(TRIM(item.unit),'') IS NULL
                      OR (LOWER(tx.unit)<>LOWER(item.unit) AND NOT EXISTS (
                        SELECT 1 FROM scm_inv_service.item_exchange exchange
                        WHERE exchange.company_id=tx.company_id AND exchange.item_id=tx.item_id
                          AND exchange.status=1 AND exchange.rate>0
                          AND ((LOWER(exchange.from_unit)=LOWER(tx.unit)
                                AND LOWER(exchange.to_unit)=LOWER(item.unit))
                            OR (LOWER(exchange.from_unit)=LOWER(item.unit)
                                AND LOWER(exchange.to_unit)=LOWER(tx.unit))))))
                  UNION ALL
                  SELECT 'lot_transaction',tx.id,tx.inv_header_id,tx.item_id,tx.unit,item.unit
                  FROM scm_inv_service.lot_transaction tx
                  JOIN scm_inv_service.inv_header ih
                    ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id AND ih.status=1
                  LEFT JOIN scm_inv_service.item item
                    ON item.company_id=tx.company_id AND item.id=tx.item_id
                  WHERE tx.company_id=:companyId AND tx.status<>0%s
                    AND (item.id IS NULL OR NULLIF(TRIM(tx.unit),'') IS NULL
                      OR NULLIF(TRIM(item.unit),'') IS NULL
                      OR (LOWER(tx.unit)<>LOWER(item.unit) AND NOT EXISTS (
                        SELECT 1 FROM scm_inv_service.item_exchange exchange
                        WHERE exchange.company_id=tx.company_id AND exchange.item_id=tx.item_id
                          AND exchange.status=1 AND exchange.rate>0
                          AND ((LOWER(exchange.from_unit)=LOWER(tx.unit)
                                AND LOWER(exchange.to_unit)=LOWER(item.unit))
                            OR (LOWER(exchange.from_unit)=LOWER(item.unit)
                                AND LOWER(exchange.to_unit)=LOWER(tx.unit))))))
                ) invalid_units
                ORDER BY transaction_table,transaction_id LIMIT 20
                """.formatted(invFilter, lotFilter), params);
        if (!invalid.isEmpty()) {
            throw new IllegalStateException("Cannot rebuild inventory: transaction unit is not valid "
                    + "for the item or has no active positive conversion to item.unit. Details=" + invalid);
        }
    }

    private void normalizeInventoryUnits(Long companyId, String table,
                                         List<Map<String, Object>> rows) {
        if (rows.isEmpty()) return;
        Set<Long> itemIds = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            Long itemId = longValue(row.get("item_id"));
            if (itemId != null) itemIds.add(itemId);
        }
        if (itemIds.isEmpty()) return;
        List<Map<String, Object>> definitions = jdbcTemplate.queryForList("""
                SELECT item.id item_id,item.unit base_unit,exchange.from_unit,exchange.to_unit,exchange.rate
                FROM scm_inv_service.item item
                LEFT JOIN scm_inv_service.item_exchange exchange
                  ON exchange.company_id=item.company_id AND exchange.item_id=item.id
                 AND exchange.status=1 AND exchange.rate>0
                WHERE item.company_id=:companyId AND item.id IN (:itemIds)
                ORDER BY item.id,exchange.modified_date DESC NULLS LAST,exchange.id DESC
                """, Map.of("companyId", companyId, "itemIds", itemIds));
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

    private String movementKey(Map<String, Object> row, boolean includeLot) {
        return Objects.toString(row.get("inv_header_id"), "") + '|'
                + Objects.toString(row.get("inv_transaction_id"), "") + '|'
                + Objects.toString(row.get("item_id"), "") + '|'
                + Objects.toString(row.get("site_id"), "") + '|'
                + Objects.toString(row.get("warehouse_id"), "") + '|'
                + Objects.toString(row.get("location_id"), "")
                + (includeLot ? '|' + Objects.toString(row.get("lot_id"), "")
                : '|' + Objects.toString(row.get("lot_transaction_id"), ""));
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
            history.put("create_date", nextHistoryCreateDate(
                    history.get("create_date"), longValue(history.get(historyParentColumn)),
                    lastCreateMillisByParent));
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

    private void batchUpsert(String table, List<Map<String, Object>> rows) {
        if (rows.isEmpty()) return;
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

    private List<Map<String, Object>> findNegativeMovements(String historyTable, String parentColumn,
                                                             Long companyId, int limit,
                                                             WacRecalculateRequest request) {
        Set<String> allowedTables = Set.of("item_warehouse_history", "item_warehouse_history_migrate",
                "lot_history", "lot_history_migrate");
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
                           h.location_id, h.command, h.quantity, h.trans_date,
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
                       command,quantity,%s AS movement_date,
                       balance_after-movement AS balance_before,balance_after
                FROM movements WHERE balance_after < 0
                ORDER BY movement_date,parent_id,history_id LIMIT :detailLimit
                """.formatted(openingCte("item_warehouse_id".equals(parentColumn), fromHeader),
                    parentColumn, parentColumn, timeline, historyTable, parentColumn,
                    fromHeader ? "COALESCE(header_trans_date,trans_date)" : "trans_date");
        return jdbcTemplate.queryForList(sql, Map.of("companyId", companyId, "detailLimit", limit));
    }

    private Integer countNegativeMovements(String historyTable, String parentColumn, Long companyId,
                                           WacRecalculateRequest request) {
        if (!Set.of("item_warehouse_history", "item_warehouse_history_migrate",
                "lot_history", "lot_history_migrate").contains(historyTable)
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

    private String openingCte(boolean warehouse, boolean fromHeader) {
        String timeline = timelineExpression(fromHeader, "h", "ih");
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
                        SELECT l.id,COALESCE(r.balance,l.available,0) balance
                        FROM scm_inv_service.lot_master l
                        LEFT JOIN source_lot_rows r ON r.lot_id=l.id AND r.rn=1
                        WHERE l.company_id=:companyId)
                    """.formatted(timeline, timeline);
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
                    SELECT w.id,COALESCE(lo.balance,wo.balance,w.on_hand,0) balance
                    FROM scm_inv_service.item_warehouse w
                    LEFT JOIN source_lot_opening lo ON lo.item_id=w.item_id AND lo.site_id=w.site_id
                      AND lo.warehouse_id=w.warehouse_id AND lo.location_id IS NOT DISTINCT FROM w.location_id
                    LEFT JOIN source_warehouse_opening wo ON wo.item_warehouse_id=w.id
                    WHERE w.company_id=:companyId)
                """.formatted(timeline, timeline, timeline, timeline);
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
            return "CAST(" + historyTimeline + " AS date)";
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
        validateCommands("item_warehouse_history_migrate", companyId);
        validateTransferConservation("item_warehouse_history_migrate", companyId);
        Integer negative = countNegativeMovements(
                "item_warehouse_history_migrate", "item_warehouse_id", companyId, request);
        if (negative != null && negative > 0) {
            List<Map<String, Object>> details = findNegativeMovements(
                    "item_warehouse_history_migrate", "item_warehouse_id", companyId, 10, request);
            throw new IllegalStateException("Cannot rebuild item_warehouse_migrate: " + negative
                    + " history movement(s) make on_hand negative. First errors: " + details);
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
                    FROM scm_inv_service.item_warehouse_history_migrate h
                    JOIN opening o ON o.id=h.item_warehouse_id
                    LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1))
                UPDATE scm_inv_service.item_warehouse_history_migrate h
                SET on_hand=r.new_on_hand,
                    available=r.new_on_hand-COALESCE(h.allocated,0), update_by=:requester,
                    modified_date=statement_timestamp() + r.audit_sequence * INTERVAL '1 millisecond'
                FROM replay r WHERE h.id=r.id
                  AND (:replayAllMonths OR TO_CHAR(r.movement_date,'YYYY-MM')>=:replayFromMonth)
                """.formatted(openingCte(true, fromHeader), timeline, timeline), params);
        jdbcTemplate.update("""
                WITH receipts AS (
                    SELECT h.lot_id, SUM(COALESCE(h.quantity,0)) quantity,
                           (ARRAY_AGG(h.unit_cost ORDER BY COALESCE(h.trans_date,h.create_date),h.id)
                              FILTER (WHERE h.unit_cost IS NOT NULL))[1] unit_cost
                    FROM scm_inv_service.lot_history_migrate h
                    JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1 AND h.command='INCREASE'
                      AND ih.status=1
                      AND (ih.transaction LIKE 'GR%%'
                        OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GR','SR')
                        OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GR','SR'))
                      AND COALESCE(ih.ref_type,'')<>'DOCUMENT-CANCEL'
                    GROUP BY h.lot_id)
                UPDATE scm_inv_service.lot_master_migrate l
                SET quantity=r.quantity, unit_cost=COALESCE(r.unit_cost,l.unit_cost),
                    update_by=:requester, modified_date=NOW()
                FROM receipts r WHERE l.company_id=:companyId AND l.id=r.lot_id
                """, params);
        jdbcTemplate.update("""
                WITH latest AS (
                    SELECT DISTINCT ON (h.item_warehouse_id) h.item_warehouse_id, h.on_hand, h.allocated,
                           h.allocated_so, h.allocated_gi
                    FROM scm_inv_service.item_warehouse_history_migrate h
                    LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1)
                    ORDER BY h.item_warehouse_id,%s DESC,
                             CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END DESC,h.create_date DESC,h.id DESC)
                UPDATE scm_inv_service.item_warehouse_migrate w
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
        String timeline = timelineExpression(fromHeader, "h", "ih");
        validateCommands("lot_history_migrate", companyId);
        validateTransferConservation("lot_history_migrate", companyId);
        Integer negative = countNegativeMovements("lot_history_migrate", "lot_id", companyId, request);
        if (negative != null && negative > 0) {
            List<Map<String, Object>> details = findNegativeMovements(
                    "lot_history_migrate", "lot_id", companyId, 10, request);
            throw new IllegalStateException("Cannot rebuild lot_master_migrate: " + negative
                    + " history movement(s) make lot available negative. First errors: " + details);
        }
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
                    FROM scm_inv_service.lot_history_migrate h JOIN opening o ON o.id=h.lot_id
                    LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1))
                UPDATE scm_inv_service.lot_history_migrate h
                SET available=r.new_available, total_amount=COALESCE(h.unit_cost,0)*COALESCE(h.quantity,0),
                    update_by=:requester,
                    modified_date=statement_timestamp() + r.audit_sequence * INTERVAL '1 millisecond'
                FROM replay r WHERE h.id=r.id
                  AND (:replayAllMonths OR TO_CHAR(r.movement_date,'YYYY-MM')>=:replayFromMonth)
                """.formatted(openingCte(false, fromHeader), timeline, timeline), params);
        jdbcTemplate.update("""
                WITH latest AS (
                    SELECT DISTINCT ON (h.lot_id) h.lot_id,h.available,h.unit_cost
                    FROM scm_inv_service.lot_history_migrate h
                    LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1
                      AND (h.inv_header_id IS NULL OR ih.status=1)
                    ORDER BY h.lot_id,%s DESC,
                             CASE WHEN h.command='INCREASE' THEN 0 ELSE 1 END DESC,h.create_date DESC,h.id DESC)
                UPDATE scm_inv_service.lot_master_migrate l
                SET available=x.available, unit_cost=COALESCE(x.unit_cost,l.unit_cost),
                    total_amount=x.available*COALESCE(x.unit_cost,l.unit_cost,0),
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

    private void validateTransferAllocations(Long companyId, WacRecalculateRequest request) {
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        String selectedFilter = buildFilter(request, params, "candidate.item_id", "candidate.site_id");
        Integer invalid = jdbcTemplate.queryForObject("""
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
                    SELECT lt.inv_header_id,lt.ref_code,
                           COUNT(*) FILTER (WHERE LOWER(COALESCE(lt.ref_type,''))='source') source_rows,
                           COUNT(*) FILTER (WHERE LOWER(COALESCE(lt.ref_type,''))='target') target_rows,
                           SUM(COALESCE(lt.quantity,0)) FILTER
                             (WHERE LOWER(COALESCE(lt.ref_type,''))='source') source_quantity,
                           SUM(COALESCE(lt.quantity,0)) FILTER
                             (WHERE LOWER(COALESCE(lt.ref_type,''))='target') target_quantity,
                           COUNT(*) FILTER (WHERE LOWER(COALESCE(lt.ref_type,''))='target'
                             AND COALESCE(lt.lot_id,0)<=0) unresolved_target_lots
                    FROM scm_inv_service.lot_transaction lt
                    JOIN selected_refs selected ON selected.inv_header_id=lt.inv_header_id
                      AND selected.ref_code IS NOT DISTINCT FROM lt.ref_code
                    WHERE lt.company_id=:companyId AND lt.status<>0
                    GROUP BY lt.inv_header_id,lt.ref_code
                )
                SELECT COUNT(*) FROM transfer_pairs
                WHERE ref_code IS NULL OR ref_code='' OR source_rows=0 OR target_rows=0
                   OR unresolved_target_lots>0
                   OR COALESCE(source_quantity,0)<>COALESCE(target_quantity,0)
                """.formatted(selectedFilter), params, Integer.class);
        if (invalid != null && invalid > 0) {
            throw new IllegalStateException("Cannot rebuild transfer inventory: " + invalid
                    + " ref_code pair(s) are missing SOURCE/TARGET, have unequal quantities,"
                    + " or still contain TARGET lot_id=0");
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
