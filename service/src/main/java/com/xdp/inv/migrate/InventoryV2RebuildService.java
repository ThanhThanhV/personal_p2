package com.xdp.inv.migrate;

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

@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryV2RebuildService {

    public static final String ITEM_SITE = "ITEM_SITE";
    public static final String ITEM_WAREHOUSE = "ITEM_WAREHOUSE";
    public static final String LOT = "LOT";
    private static final Set<String> SUPPORTED = Set.of(ITEM_SITE, ITEM_WAREHOUSE, LOT);
    private static final Map<String, String> V2_SOURCE_TABLES = Map.of(
            "item_site_v2", "item_site",
            "item_site_history_v2", "item_site_history",
            "item_warehouse_v2", "item_warehouse",
            "item_warehouse_history_v2", "item_warehouse_history",
            "lot_master_v2", "lot_master",
            "lot_history_v2", "lot_history");

    private final NamedParameterJdbcTemplate jdbcTemplate;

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

    public void ensureV2Table(String table) {
        String normalized = table == null ? "" : table.trim().toLowerCase(Locale.ROOT)
                .replace("scm_inv_service.", "");
        String source = V2_SOURCE_TABLES.get(normalized);
        if (source == null) {
            throw new IllegalArgumentException("Unsupported V2 table: " + table);
        }
        jdbcTemplate.update("CREATE TABLE IF NOT EXISTS scm_inv_service." + normalized
                + " (LIKE scm_inv_service." + source + " INCLUDING ALL)", Collections.emptyMap());
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rebuildPhysicalPairs(Long companyId, String requester,
                                                     MigrateRequest.RecalculateWacRequest request,
                                                     Set<String> pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (Boolean.TRUE.equals(request.getUseProd())) {
            result.put("skipped", true);
            return result;
        }
        if (pairs.contains(ITEM_WAREHOUSE) || pairs.contains(LOT)) {
            validateTransferAllocations(companyId, request);
        }
        if (Boolean.TRUE.equals(request.getCheck())) {
            return checkPhysicalPairs(companyId, request, pairs);
        }
        long started = System.nanoTime();
        if (pairs.contains(ITEM_SITE)) {
            long pairStarted = System.nanoTime();
            assertTables("item_site_v2", "item_site_history_v2");
            if (shouldRebuild(request)
                    || targetHistoryIsEmpty(companyId, request, "item_site_history_v2")) {
                result.put("itemSite", rebuildItemSitePair(companyId, requester, request));
            } else {
                result.put("itemSite", Map.of("reusedExistingV2", true));
            }
            validateCommands("item_site_history_v2", companyId);
            validateTransferConservation("item_site_history_v2", companyId);
            log.info("WAC V2 rebuild pair ITEM_SITE completed companyId={} elapsedMs={}",
                    companyId, (System.nanoTime() - pairStarted) / 1_000_000L);
        }
        if (pairs.contains(ITEM_WAREHOUSE)) {
            long pairStarted = System.nanoTime();
            assertTables("item_warehouse_v2", "item_warehouse_history_v2");
            if (shouldRebuild(request)
                    || targetHistoryIsEmpty(companyId, request, "item_warehouse_history_v2")) {
                result.put("itemWarehouse", rebuildPair(companyId, requester, request,
                        "item_warehouse", "item_warehouse_v2",
                        "item_warehouse_history", "item_warehouse_history_v2", "item_warehouse_id"));
            } else {
                result.put("itemWarehouse", Map.of("reusedExistingV2", true));
            }
            replayWarehouse(companyId, requester);
            log.info("WAC V2 rebuild pair ITEM_WAREHOUSE completed companyId={} elapsedMs={}",
                    companyId, (System.nanoTime() - pairStarted) / 1_000_000L);
        }
        if (pairs.contains(LOT)) {
            long pairStarted = System.nanoTime();
            assertTables("lot_master_v2", "lot_history_v2");
            if (shouldRebuild(request)
                    || targetHistoryIsEmpty(companyId, request, "lot_history_v2")) {
                result.put("lot", rebuildPair(companyId, requester, request,
                        "lot_master", "lot_master_v2", "lot_history", "lot_history_v2", "lot_id"));
            } else {
                result.put("lot", Map.of("reusedExistingV2", true));
            }
            replayLots(companyId, requester);
            log.info("WAC V2 rebuild pair LOT completed companyId={} elapsedMs={}",
                    companyId, (System.nanoTime() - pairStarted) / 1_000_000L);
        }
        result.put("elapsedMs", (System.nanoTime() - started) / 1_000_000L);
        return result;
    }

    private Map<String, Object> rebuildItemSitePair(Long companyId, String requester,
                                                     MigrateRequest.RecalculateWacRequest request) {
        if (!isCompanyPricing(companyId)) {
            return rebuildPair(companyId, requester, request, "item_site", "item_site_v2",
                    "item_site_history", "item_site_history_v2", "item_site_id");
        }
        List<MigrateRequest.ItemSiteTarget> originalTargets = request.getTargets();
        List<Long> originalSiteIds = request.getSiteIds();
        List<Long> originalItemIds = request.getItemIds();
        LinkedHashSet<Long> itemIds = new LinkedHashSet<>();
        if (originalItemIds != null) itemIds.addAll(originalItemIds);
        if (originalTargets != null) {
            originalTargets.stream().filter(Objects::nonNull).map(MigrateRequest.ItemSiteTarget::getItemId)
                    .filter(Objects::nonNull).forEach(itemIds::add);
        }
        request.setTargets(Collections.emptyList());
        request.setSiteIds(Collections.emptyList());
        request.setItemIds(new ArrayList<>(itemIds));
        try {
            return rebuildPair(companyId, requester, request, "item_site", "item_site_v2",
                    "item_site_history", "item_site_history_v2", "item_site_id");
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
                                                   MigrateRequest.RecalculateWacRequest request,
                                                   Set<String> pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> params = Map.of("companyId", companyId,
                "tolerance", request.getDifferenceTolerance() == null
                        ? new java.math.BigDecimal("0.000001") : request.getDifferenceTolerance().abs());
        if (pairs.contains(ITEM_WAREHOUSE)) {
            assertTables("item_warehouse_v2", "item_warehouse_history_v2");
            Integer negative = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM (
                      SELECT SUM(CASE WHEN command='INCREASE' THEN COALESCE(quantity,0)
                                      WHEN command='DECREASE' THEN -COALESCE(quantity,0) ELSE 0 END)
                        OVER (PARTITION BY item_warehouse_id ORDER BY COALESCE(trans_date,create_date),create_date,id) balance
                      FROM scm_inv_service.item_warehouse_history_v2 WHERE company_id=:companyId AND status=1
                    ) x WHERE balance < 0
                    """, params, Integer.class);
            Integer mismatch = jdbcTemplate.queryForObject("""
                    WITH latest AS (
                      SELECT DISTINCT ON (item_warehouse_id) item_warehouse_id,on_hand,available
                      FROM scm_inv_service.item_warehouse_history_v2 WHERE company_id=:companyId AND status=1
                      ORDER BY item_warehouse_id,COALESCE(trans_date,create_date) DESC,create_date DESC,id DESC)
                    SELECT COUNT(*) FROM scm_inv_service.item_warehouse_v2 w JOIN latest l ON l.item_warehouse_id=w.id
                    WHERE w.company_id=:companyId AND
                      (ABS(COALESCE(w.on_hand,0)-COALESCE(l.on_hand,0))>:tolerance OR
                       ABS(COALESCE(w.available,0)-COALESCE(l.available,0))>:tolerance)
                    """, params, Integer.class);
            result.put("itemWarehouseNegativeMovements", negative);
            result.put("itemWarehouseMasterDifferences", mismatch);
        }
        if (pairs.contains(LOT)) {
            assertTables("lot_master_v2", "lot_history_v2");
            Integer negative = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM (
                      SELECT SUM(CASE WHEN command='INCREASE' THEN COALESCE(quantity,0)
                                      WHEN command='DECREASE' THEN -COALESCE(quantity,0) ELSE 0 END)
                        OVER (PARTITION BY lot_id ORDER BY COALESCE(trans_date,create_date),create_date,id) balance
                      FROM scm_inv_service.lot_history_v2 WHERE company_id=:companyId AND status=1
                    ) x WHERE balance < 0
                    """, params, Integer.class);
            Integer mismatch = jdbcTemplate.queryForObject("""
                    WITH latest AS (
                      SELECT DISTINCT ON (lot_id) lot_id,available
                      FROM scm_inv_service.lot_history_v2 WHERE company_id=:companyId AND status=1
                      ORDER BY lot_id,COALESCE(trans_date,create_date) DESC,create_date DESC,id DESC)
                    SELECT COUNT(*) FROM scm_inv_service.lot_master_v2 l JOIN latest x ON x.lot_id=l.id
                    WHERE l.company_id=:companyId AND
                      (ABS(COALESCE(l.available,0)-COALESCE(x.available,0))>:tolerance OR
                       ABS(COALESCE(l.total_amount,0)-COALESCE(l.unit_cost,0)*COALESCE(l.available,0))>:tolerance)
                    """, params, Integer.class);
            result.put("lotNegativeMovements", negative);
            result.put("lotMasterDifferences", mismatch);
        }
        result.put("checkOnly", true);
        return result;
    }

    private Map<String, Object> rebuildPair(Long companyId, String requester,
                                             MigrateRequest.RecalculateWacRequest request,
                                             String sourceMaster, String targetMaster,
                                             String sourceHistory, String targetHistory,
                                             String historyParentColumn) {
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        List<String> months = validateMonths(request.getMonths());
        if (!months.isEmpty()) params.put("months", months);
        String filter = buildFilter(request, params, "item_id", "site_id");

        if (months.isEmpty()) {
            jdbcTemplate.update("DELETE FROM scm_inv_service." + targetHistory
                    + " WHERE company_id = :companyId" + filter, params);
            jdbcTemplate.update("DELETE FROM scm_inv_service." + targetMaster
                    + " WHERE company_id = :companyId" + filter, params);
        } else {
            jdbcTemplate.update("DELETE FROM scm_inv_service." + targetHistory + " h"
                    + " WHERE h.company_id=:companyId" + buildFilter(request, params, "h.item_id", "h.site_id")
                    + " AND TO_CHAR(COALESCE((SELECT ih.trans_date FROM scm_inv_service.inv_header ih"
                    + " WHERE ih.company_id=h.company_id AND ih.id=h.inv_header_id),h.create_date),'YYYY-MM') IN (:months)", params);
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
                            + (months.isEmpty() ? "" : " AND EXISTS (SELECT 1 FROM scm_inv_service." + sourceHistory
                            + " sh LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=sh.company_id AND ih.id=sh.inv_header_id"
                            + " WHERE sh.company_id=m.company_id AND sh." + historyParentColumn + "=m.id"
                            + " AND TO_CHAR(COALESCE(ih.trans_date,sh.create_date),'YYYY-MM') IN (:months))")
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
            batchUpsert(targetMaster, masters);
            masterCount += masters.size();
        }

        long historyCount = 0;
        afterId = Long.MIN_VALUE;
        while (true) {
            Map<String, Object> pageParams = new HashMap<>(params);
            pageParams.put("afterId", afterId);
            List<Map<String, Object>> histories = jdbcTemplate.queryForList(
                    "SELECT h.* FROM scm_inv_service." + sourceHistory + " h"
                            + " LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id"
                            + " WHERE h.company_id = :companyId"
                            + buildFilter(request, pageParams, "h.item_id", "h.site_id")
                            + (months.isEmpty() ? "" : " AND TO_CHAR(COALESCE(ih.trans_date,h.create_date),'YYYY-MM') IN (:months)")
                            + " AND h.id > :afterId ORDER BY h.id LIMIT 2000", pageParams);
            if (histories.isEmpty()) break;
            afterId = longValue(histories.get(histories.size() - 1).get("id"));
            if (!"item_site_history".equals(sourceHistory)) {
                refreshGrReceiptQuantities(companyId, sourceHistory, histories);
                refreshInventoryMovementQuantities(companyId, request, sourceHistory, histories);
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
            applyHistoryAudit(companyId, requester, histories);
            batchUpsert(targetHistory, histories);
            historyCount += histories.size();
        }
        log.info("WAC V2 copied {} -> {} masters={} and {} -> {} histories={} companyId={}",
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
                           COALESCE(it.base_quantity,it.quantity,0) transaction_quantity,
                           COUNT(*) OVER (PARTITION BY lm.inv_transaction_id) lot_count,
                           SUM(COALESCE(lm.quantity,0)) OVER (PARTITION BY lm.inv_transaction_id) allocated_quantity
                    FROM scm_inv_service.lot_master lm
                    JOIN scm_inv_service.inv_transaction it
                      ON it.company_id=lm.company_id AND it.id=lm.inv_transaction_id
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=it.company_id AND ih.id=it.inv_header_id
                    WHERE lm.company_id=:companyId AND lm.status IN (0,1) AND it.status=1
                      AND lm.inv_header_id IN (:headerIds) AND ih.status IN (1,4)
                      AND (ih.transaction LIKE 'GR%%' OR ih.transaction='GR')
                      AND COALESCE(ih.ref_type,'')<>'DOCUMENT-CANCEL'
                    """, params);
            for (Map<String, Object> row : rows) {
                BigDecimal transactionQuantity = decimalValue(row.get("transaction_quantity")).abs();
                BigDecimal allocatedQuantity = decimalValue(row.get("allocated_quantity")).abs();
                long lotCount = Optional.ofNullable(longValue(row.get("lot_count"))).orElse(0L);
                if (lotCount > 1 && transactionQuantity.compareTo(allocatedQuantity) != 0) {
                    throw new IllegalStateException("Cannot rebuild GR lot allocation: inv_transaction_id="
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
                           ABS(COALESCE(it.base_quantity,it.quantity,0)) movement_quantity
                    FROM scm_inv_service.inv_transaction it
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=it.company_id AND ih.id=it.inv_header_id
                    WHERE it.company_id=:companyId AND it.status=1 AND ih.status IN (1,4)
                      AND it.inv_header_id IN (:headerIds)
                      AND (ih.transaction LIKE 'GR%%' OR ih.transaction='GR')
                    """, params);
            rows.forEach(row -> receipts.put(movementKey(row, false), row));
        }
        for (Map<String, Object> history : histories) {
            Map<String, Object> receipt = receipts.get(movementKey(history, lotHistory));
            if (receipt != null) history.put("quantity", receipt.get("movement_quantity"));
        }
    }

    /**
     * Production history supplies non-inventory movements (reserve/transfer/split). For approved
     * GR/GI documents, lot_transaction is the allocation source of truth, so replace stale history
     * quantities and normalize the direction before replaying the V2 timeline.
     */
    private void refreshInventoryMovementQuantities(Long companyId,
                                                    MigrateRequest.RecalculateWacRequest request,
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
                SELECT lt.inv_header_id, lt.inv_transaction_id, lt.item_id, lt.site_id,
                       lt.warehouse_id, lt.location_id%s,
                       SUM(COALESCE(lt.quantity,0)) AS movement_quantity,
                       SUM(COALESCE(lt.quantity,0)*COALESCE(lt.unit_cost,0))
                         / NULLIF(SUM(COALESCE(lt.quantity,0)),0) AS movement_unit_cost,
                       CASE
                         WHEN (ih.transaction LIKE 'GI%%' OR ih.transaction='GI')
                           THEN CASE WHEN ih.ref_type='DOCUMENT-CANCEL' THEN 'INCREASE' ELSE 'DECREASE' END
                         WHEN ih.transaction LIKE 'ADJ-IN%%' THEN 'INCREASE'
                         WHEN ih.transaction LIKE 'ADJ-OUT%%' THEN 'DECREASE'
                         WHEN (ih.transaction LIKE 'TRN%%' OR ih.transaction LIKE 'TRANSFER%%')
                           THEN CASE WHEN LOWER(COALESCE(lt.ref_type,''))='source' THEN 'DECREASE'
                                     WHEN LOWER(COALESCE(lt.ref_type,''))='target' THEN 'INCREASE' END
                       END AS movement_command
                FROM scm_inv_service.lot_transaction lt
                JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=lt.company_id AND ih.id=lt.inv_header_id
                WHERE lt.company_id=:companyId AND lt.status=1 AND ih.status IN (1,4)
                  AND lt.inv_header_id IN (:headerIds)
                  AND ((ih.transaction LIKE 'GI%%' OR ih.transaction='GI')
                    OR ih.transaction LIKE 'ADJ%%'
                    OR ih.transaction LIKE 'TRN%%'
                    OR ih.transaction LIKE 'TRANSFER%%')%s
                GROUP BY lt.inv_header_id, lt.inv_transaction_id, lt.item_id, lt.site_id,
                         lt.warehouse_id, lt.location_id%s, ih.transaction, ih.ref_type, lt.ref_type
                """.formatted(lotSelect, filter, lotGroup), params);
        Map<String, Map<String, Object>> byMovement = new HashMap<>();
        for (Map<String, Object> movement : movements) {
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

    private String buildFilter(MigrateRequest.RecalculateWacRequest request, Map<String, Object> params,
                               String itemColumn, String siteColumn) {
        List<MigrateRequest.ItemSiteTarget> targets = request.getTargets() == null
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

    private boolean targetHistoryIsEmpty(Long companyId, MigrateRequest.RecalculateWacRequest request,
                                         String table) {
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        String filter = buildFilter(request, params, "item_id", "site_id");
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM scm_inv_service." + table
                + " WHERE company_id=:companyId" + filter, params, Long.class);
        return count == null || count == 0;
    }

    private boolean shouldRebuild(MigrateRequest.RecalculateWacRequest request) {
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

    private void applyHistoryAudit(Long companyId, String requester, List<Map<String, Object>> histories) {
        Set<Long> headerIds = new HashSet<>();
        for (Map<String, Object> history : histories) {
            Long headerId = longValue(history.get("inv_header_id"));
            if (headerId != null) headerIds.add(headerId);
        }
        Map<Long, Map<String, Object>> headers = new HashMap<>();
        if (!headerIds.isEmpty()) {
            for (Map<String, Object> header : jdbcTemplate.queryForList(
                    "SELECT id,trans_date,create_by FROM scm_inv_service.inv_header"
                            + " WHERE company_id=:companyId AND id IN (:headerIds)",
                    Map.of("companyId", companyId, "headerIds", headerIds))) {
                headers.put(longValue(header.get("id")), header);
            }
        }
        java.sql.Timestamp now = new java.sql.Timestamp(System.currentTimeMillis());
        for (Map<String, Object> history : histories) {
            Map<String, Object> header = headers.get(longValue(history.get("inv_header_id")));
            if (header != null) {
                Object transDate = header.get("trans_date");
                if (transDate != null) {
                    history.put("create_date", transDate);
                    if (history.containsKey("trans_date")) history.put("trans_date", transDate);
                }
                String headerCreateBy = Objects.toString(header.get("create_by"), "").trim();
                if (!headerCreateBy.isEmpty()) history.put("create_by", headerCreateBy);
            }
            history.put("update_by", requester);
            history.put("modified_date", now);
        }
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

    private void replayWarehouse(Long companyId, String requester) {
        Map<String, Object> params = Map.of("companyId", companyId, "requester", requester);
        validateCommands("item_warehouse_history_v2", companyId);
        validateTransferConservation("item_warehouse_history_v2", companyId);
        Integer negative = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                    SELECT SUM(CASE WHEN command = 'INCREASE' THEN COALESCE(quantity,0)
                                    WHEN command = 'DECREASE' THEN -COALESCE(quantity,0) ELSE 0 END)
                           OVER (PARTITION BY item_warehouse_id ORDER BY COALESCE(trans_date,create_date), create_date, id) balance
                    FROM scm_inv_service.item_warehouse_history_v2
                    WHERE company_id=:companyId AND status=1
                ) movements WHERE balance < 0
                """, params, Integer.class);
        if (negative != null && negative > 0) {
            throw new IllegalStateException("Cannot rebuild item_warehouse_v2: " + negative
                    + " history movement(s) make on_hand negative");
        }
        jdbcTemplate.update("""
                WITH replay AS (
                    SELECT id,
                           SUM(CASE WHEN command='INCREASE' THEN COALESCE(quantity,0)
                                    WHEN command='DECREASE' THEN -COALESCE(quantity,0) ELSE 0 END)
                           OVER (PARTITION BY item_warehouse_id ORDER BY COALESCE(trans_date,create_date), create_date, id) AS new_on_hand
                    FROM scm_inv_service.item_warehouse_history_v2
                    WHERE company_id=:companyId AND status=1)
                UPDATE scm_inv_service.item_warehouse_history_v2 h
                SET on_hand=r.new_on_hand,
                    available=r.new_on_hand-COALESCE(h.allocated,0), update_by=:requester, modified_date=NOW()
                FROM replay r WHERE h.id=r.id
                """, params);
        jdbcTemplate.update("""
                WITH receipts AS (
                    SELECT h.lot_id, SUM(COALESCE(h.quantity,0)) quantity,
                           (ARRAY_AGG(h.unit_cost ORDER BY COALESCE(h.trans_date,h.create_date),h.id)
                              FILTER (WHERE h.unit_cost IS NOT NULL))[1] unit_cost
                    FROM scm_inv_service.lot_history_v2 h
                    JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                    WHERE h.company_id=:companyId AND h.status=1 AND h.command='INCREASE'
                      AND (ih.transaction LIKE 'GR%%' OR ih.transaction='GR')
                      AND COALESCE(ih.ref_type,'')<>'DOCUMENT-CANCEL'
                    GROUP BY h.lot_id)
                UPDATE scm_inv_service.lot_master_v2 l
                SET quantity=r.quantity, unit_cost=COALESCE(r.unit_cost,l.unit_cost),
                    update_by=:requester, modified_date=NOW()
                FROM receipts r WHERE l.company_id=:companyId AND l.id=r.lot_id
                """, params);
        jdbcTemplate.update("""
                WITH latest AS (
                    SELECT DISTINCT ON (item_warehouse_id) item_warehouse_id, on_hand, allocated,
                           allocated_so, allocated_gi
                    FROM scm_inv_service.item_warehouse_history_v2
                    WHERE company_id=:companyId AND status=1
                    ORDER BY item_warehouse_id, COALESCE(trans_date,create_date) DESC, create_date DESC, id DESC)
                UPDATE scm_inv_service.item_warehouse_v2 w
                SET on_hand=l.on_hand, allocated=COALESCE(l.allocated,0),
                    available=l.on_hand-COALESCE(l.allocated,0), allocated_so=COALESCE(l.allocated_so,0),
                    allocated_gi=COALESCE(l.allocated_gi,0), update_by=:requester, modified_date=NOW()
                FROM latest l WHERE w.company_id=:companyId AND w.id=l.item_warehouse_id
                """, params);
    }

    private void replayLots(Long companyId, String requester) {
        Map<String, Object> params = Map.of("companyId", companyId, "requester", requester);
        validateCommands("lot_history_v2", companyId);
        validateTransferConservation("lot_history_v2", companyId);
        Integer negative = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM (
                    SELECT SUM(CASE WHEN command='INCREASE' THEN COALESCE(quantity,0)
                                    WHEN command='DECREASE' THEN -COALESCE(quantity,0) ELSE 0 END)
                           OVER (PARTITION BY lot_id ORDER BY COALESCE(trans_date,create_date), create_date, id) balance
                    FROM scm_inv_service.lot_history_v2 WHERE company_id=:companyId AND status=1
                ) movements WHERE balance < 0
                """, params, Integer.class);
        if (negative != null && negative > 0) {
            throw new IllegalStateException("Cannot rebuild lot_master_v2: " + negative
                    + " history movement(s) make lot available negative");
        }
        jdbcTemplate.update("""
                WITH replay AS (
                    SELECT id,
                           SUM(CASE WHEN command='INCREASE' THEN COALESCE(quantity,0)
                                    WHEN command='DECREASE' THEN -COALESCE(quantity,0) ELSE 0 END)
                           OVER (PARTITION BY lot_id ORDER BY COALESCE(trans_date,create_date), create_date, id) new_available
                    FROM scm_inv_service.lot_history_v2 WHERE company_id=:companyId AND status=1)
                UPDATE scm_inv_service.lot_history_v2 h
                SET available=r.new_available, total_amount=COALESCE(h.unit_cost,0)*COALESCE(h.quantity,0),
                    update_by=:requester, modified_date=NOW()
                FROM replay r WHERE h.id=r.id
                """, params);
        jdbcTemplate.update("""
                WITH latest AS (
                    SELECT DISTINCT ON (lot_id) lot_id, available, unit_cost
                    FROM scm_inv_service.lot_history_v2 WHERE company_id=:companyId AND status=1
                    ORDER BY lot_id, COALESCE(trans_date,create_date) DESC, create_date DESC, id DESC)
                UPDATE scm_inv_service.lot_master_v2 l
                SET available=x.available, unit_cost=COALESCE(x.unit_cost,l.unit_cost),
                    total_amount=x.available*COALESCE(x.unit_cost,l.unit_cost,0),
                    status=CASE WHEN x.available=0 THEN 0 ELSE 1 END,
                    update_by=:requester, modified_date=NOW()
                FROM latest x WHERE l.company_id=:companyId AND l.id=x.lot_id
                """, params);
    }

    private void assertTables(String... tables) {
        for (String table : tables) {
            ensureV2Table(table);
            try {
                jdbcTemplate.queryForList("SELECT 1 FROM scm_inv_service." + table + " LIMIT 1", Map.of());
            } catch (Exception e) {
                throw new IllegalStateException("Required V2 table does not exist: scm_inv_service." + table, e);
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
                    WHERE h.company_id=:companyId AND h.status=1 AND ih.status IN (1,4)
                      AND (ih.transaction LIKE 'TRN%%' OR ih.transaction LIKE 'TRANSFER%%')
                    GROUP BY h.inv_header_id,h.item_id,LOWER(COALESCE(h.unit,''))
                ) transfer_pair
                WHERE net_quantity<>0 OR increase_rows=0 OR decrease_rows=0
                """.formatted(table), Map.of("companyId", companyId), Integer.class);
        if (invalid != null && invalid > 0) {
            throw new IllegalStateException("Cannot replay " + table + ": " + invalid
                    + " transfer group(s) do not balance source DECREASE and target INCREASE");
        }
    }

    private void validateTransferAllocations(Long companyId, MigrateRequest.RecalculateWacRequest request) {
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
                      AND selected_header.status IN (1,4)
                      AND (selected_header.transaction LIKE 'TRN%%'
                        OR selected_header.transaction LIKE 'TRANSFER%%')%s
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
                    WHERE lt.company_id=:companyId AND lt.status=1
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
