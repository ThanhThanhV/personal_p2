package com.xdp.inv.migrate.service.wac;

import com.xdp.inv.migrate.service.inventory.InventoryV2RebuildService;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidator;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.migrate.service.inventory.InventoryResyncScope;
import com.xdp.inv.migrate.service.inventory.InventoryUnitConversionSql;
import com.xdp.inv.migrate.constant.MigrationConstants;
import com.xdp.inv.migrate.service.revalue.InventoryWorkspaceValuation;

import com.xdp.inv.migrate.dto.wac.ItemSiteTarget;
import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.handler.sync_calculation.common.WacCalculator;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.TimeUnit;

/**
 * Điều phối kiểm tra và phục hồi WAC cho ITEM_SITE, ITEM_WAREHOUSE và LOT trong workspace migrate_*.
 *
 * <p>Với rebuildFromHeader=true, lấy chứng từ đã duyệt làm nguồn: dựng vật lý theo page, replay WAC/giá
 * trong RAM, lập patch rồi ghi batch. Thứ tự đầy đủ theo ngày nghiệp vụ và quan hệ nguồn/đảo;
 * calculator/history giữ cùng ordinal, không lấy WAC cuối kỳ để gán ngược mọi giao dịch.</p>
 *
 * <p>Check đầy đủ dùng chính pipeline apply trong savepoint rồi rollback. Apply WAC chỉ chốt workspace;
 * API merge mới kiểm nguồn và kế toán để publish sáu bảng chính cùng tổng phiếu/Nợ-Có.
 * Các API history/GR/GI legacy vẫn được giữ theo contract riêng.</p>
 *
 * <p>Khóa company dùng chung với merge/revalue/job tháng. Vòng movement chỉ tính trên map đã nạp;
 * điểm I/O theo page hoặc JDBC batch được giữ ngoài vòng tính từng dòng.</p>
 */
@Slf4j
@Service
@Transactional
public class WacMigrationService {

    private static final String CMD_INCREASE = MigrationConstants.Command.INCREASE;
    private static final String CMD_DECREASE = MigrationConstants.Command.DECREASE;
    private static final String REF_TYPE_DOC_CANCEL = MigrationConstants.ReferenceType.DOCUMENT_CANCEL;
    private static final BigDecimal DEFAULT_DIFFERENCE_TOLERANCE = new BigDecimal("0.000001");
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final MdInventoryCatalog mdCatalog;
    @Autowired(required = false)
    private InventoryV2RebuildService inventoryV2RebuildService;
    @Autowired(required = false)
    private RedissonClient redissonClient;
    private final ReentrantLock syncLock = new ReentrantLock();
    private final AtomicLong lastHistoryModifiedMillis = new AtomicLong();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public WacMigrationService(NamedParameterJdbcTemplate jdbcTemplate, MdInventoryCatalog mdCatalog) {
        this.jdbcTemplate = jdbcTemplate;
        this.mdCatalog = mdCatalog;
    }

    private java.sql.Timestamp nextHistoryModifiedDate() {
        long currentMillis = System.currentTimeMillis();
        long nextMillis = lastHistoryModifiedMillis.updateAndGet(
                previous -> Math.max(currentMillis, previous + 1));
        return new java.sql.Timestamp(nextMillis);
    }

    @Transactional(rollbackFor = Exception.class)
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    public Map<String, Object> calculateGrAverageCost(RequestContext context, WacRecalculateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required for calculate-gr-avg-cost operation.");
        }
        if (Boolean.TRUE.equals(request.getRebuildFromHeader()) && inventoryV2RebuildService != null) {
            return recalculateAll(context, request);
        }
        request.normalizeTargetTable();
        lockWorkspaceForWrite(context, request);

        List<Long> siteIdsFilter = request.getSiteIds() != null ? request.getSiteIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<Long> itemIdsFilter = request.getItemIds() != null ? request.getItemIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<ItemSiteTarget> targets = validateTargets(request.getTargets());

        Long companyId = context.getCompanyId();
        boolean companyPricing = isCompanyPricing(companyId);
        String pricingSiteSql = companyPricing ? "CAST(0 AS bigint)" : "it.site_id";

        StringBuilder txCostSql = new StringBuilder("""
            SELECT it.inv_header_id, %s AS site_id, it.item_id,
                   SUM(CASE
                       WHEN COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(item.unit), '') THEN COALESCE(it.quantity, 0)
                                    WHEN LOWER(it.base_unit)=LOWER(item.unit) AND it.base_quantity>0
                                    AND EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                    THEN it.base_quantity
                       WHEN direct_exchange.rate > 0 THEN COALESCE(it.quantity, 0) * direct_exchange.rate
                       WHEN reverse_exchange.rate > 0 THEN COALESCE(it.quantity, 0) / reverse_exchange.rate
                       ELSE NULL
                   END) AS total_qty,
                   SUM(COALESCE(it.total_amount, 0)) AS total_amount
            FROM scm_inv_service.inv_transaction it
            JOIN scm_inv_service.inv_header ih ON it.inv_header_id = ih.id
            JOIN scm_inv_service.item item ON item.id = it.item_id AND item.company_id = it.company_id
            LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                  AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(item.unit)
                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
            LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                  AND LOWER(exchange.from_unit) = LOWER(item.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
            WHERE it.company_id = :companyId
              AND (ih.transaction LIKE 'GR%%' OR ih.transaction = 'GR')
              AND ih.status = 1
              AND it.status <> 0
            """.formatted(pricingSiteSql));

        Map<String, Object> txParams = new HashMap<>();
        txParams.put("companyId", companyId);

        if (!targets.isEmpty()) {
            appendTargetFilter(txCostSql, txParams, targets, "it.site_id", "it.item_id", companyPricing);
        } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
            txCostSql.append(" AND it.site_id IN (:siteIds)");
            txParams.put("siteIds", siteIdsFilter);
        }
        if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
            txCostSql.append(" AND it.item_id IN (:itemIds)");
            txParams.put("itemIds", itemIdsFilter);
        }

        txCostSql.append(" GROUP BY it.inv_header_id, ").append(pricingSiteSql).append(", it.item_id");
        List<Map<String, Object>> txCosts = jdbcTemplate.queryForList(
                InventoryUnitConversionSql.withEvidence(txCostSql.toString()), txParams);

        RLock distributedLock = acquireValuationLock(companyId);
        syncLock.lock();
        try {
        Set<String> pairs = inventoryV2RebuildService == null
                ? Set.of(InventoryV2RebuildService.ITEM_SITE)
                : inventoryV2RebuildService.resolvePairs(request.getRebuildPairs());
        Set<String> physicalPairs = physicalPairsForRequest(pairs, request);
        Map<String, Object> physicalResult = inventoryV2RebuildService == null
                ? Collections.emptyMap()
                : physicalPairs.isEmpty() ? Collections.emptyMap()
                : inventoryV2RebuildService.rebuild(
                        companyId, context.getRequester(), request, physicalPairs);
        Map<String, Object> itemSiteResult = Collections.emptyMap();
        if (pairs.contains(InventoryV2RebuildService.ITEM_SITE)) {
            Boolean originalRebuild = request.getRebuildFromHeader();
            if (isPreparedPair(physicalResult.get("itemSite"))) {
                request.setRebuildFromHeader(false);
            }
            try {
                itemSiteResult = replayHistory(context, request);
            } finally {
                request.setRebuildFromHeader(originalRebuild);
            }
            if ("error".equals(itemSiteResult.get("status"))) {
                throw new IllegalStateException(itemSiteResult.toString());
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "success");
        result.put("step", "1_CALCULATE_GR_AVG_COST_AND_REBUILD_INVENTORY_V2");
        result.put("pricingScope", companyPricing ? "COMPANY" : "SITE");
        result.put("totalGrReceiptRowsScanned", txCosts.size());
        result.put("checkOnly", Boolean.TRUE.equals(request.getCheck()));
        result.put("rebuildPairs", pairs);
        result.put("months", request.getMonths() == null ? Collections.emptyList() : request.getMonths());
        result.put("physicalInventoryV2", physicalResult);
        result.put("itemSiteWac", itemSiteResult);
        result.put("totalValidationErrors", itemSiteResult.getOrDefault("totalValidationErrors", 0));
        result.put("validationErrors", itemSiteResult.getOrDefault("validationErrors", Collections.emptyList()));
        result.put("targetTable", Boolean.TRUE.equals(request.getUseProd()) ? "prod" : "migrate");
        result.put("workspaceValidation", validateWorkspace(context, request, pairs));
        result.put("message", Boolean.TRUE.equals(request.getCheck())
                ? "Kiểm tra giá GR và các cặp tồn kho migrate thành công; không ghi dữ liệu."
                : "Tính giá GR và dựng đầy đủ các cặp tồn kho migrate thành công.");
        return result;
        } finally {
            syncLock.unlock();
            releaseValuationLock(distributedLock);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    */
    public Map<String, Object> calculateGrAverageCost(RequestContext context, WacRecalculateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required for calculate-gr-avg-cost operation.");
        }
        if (Boolean.TRUE.equals(request.getRebuildFromHeader()) && inventoryV2RebuildService != null) {
            return recalculateAll(context, request);
        }
        request.normalizeTargetTable();
        String catalog = InventoryUnitConversionSql.loadCatalog(jdbcTemplate, mdCatalog, context);
        lockWorkspaceForWrite(context, request);

        List<Long> siteIdsFilter = request.getSiteIds() != null ? request.getSiteIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<Long> itemIdsFilter = request.getItemIds() != null ? request.getItemIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<ItemSiteTarget> targets = validateTargets(request.getTargets());

        Long companyId = context.getCompanyId();
        boolean companyPricing = isCompanyPricing(companyId);
        String pricingSiteSql = companyPricing ? "CAST(0 AS bigint)" : "it.site_id";

        StringBuilder txCostSql = new StringBuilder("""
            SELECT it.inv_header_id, %s AS site_id, it.item_id,
                   SUM(CASE
                       WHEN COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(item.unit), '') THEN COALESCE(it.quantity, 0)
                                    WHEN LOWER(it.base_unit)=LOWER(item.unit) AND it.base_quantity>0
                                    AND EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                    THEN it.base_quantity
                       WHEN direct_exchange.rate > 0 THEN COALESCE(it.quantity, 0) * direct_exchange.rate
                       WHEN reverse_exchange.rate > 0 THEN COALESCE(it.quantity, 0) / reverse_exchange.rate
                       ELSE NULL
                   END) AS total_qty,
                   SUM(COALESCE(it.total_amount, 0)) AS total_amount
            FROM scm_inv_service.inv_transaction it
            JOIN scm_inv_service.inv_header ih ON it.inv_header_id = ih.id
            JOIN md_items item ON item.id = it.item_id AND item.company_id = it.company_id
            LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                  AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(item.unit)
                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
            LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                  AND LOWER(exchange.from_unit) = LOWER(item.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
            WHERE it.company_id = :companyId
              AND (ih.transaction LIKE 'GR%%' OR ih.transaction = 'GR')
              AND ih.status = 1
              AND it.status <> 0
            """.formatted(pricingSiteSql));

        Map<String, Object> txParams = new HashMap<>();
        txParams.put("companyId", companyId);
        txParams.put("mdItems", catalog);

        if (!targets.isEmpty()) {
            appendTargetFilter(txCostSql, txParams, targets, "it.site_id", "it.item_id", companyPricing);
        } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
            txCostSql.append(" AND it.site_id IN (:siteIds)");
            txParams.put("siteIds", siteIdsFilter);
        }
        if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
            txCostSql.append(" AND it.item_id IN (:itemIds)");
            txParams.put("itemIds", itemIdsFilter);
        }

        txCostSql.append(" GROUP BY it.inv_header_id, ").append(pricingSiteSql).append(", it.item_id");
        List<Map<String, Object>> txCosts = jdbcTemplate.queryForList(
                InventoryUnitConversionSql.withCatalogEvidence(txCostSql.toString()), txParams);

        RLock distributedLock = acquireValuationLock(companyId);
        syncLock.lock();
        try {
        Set<String> pairs = inventoryV2RebuildService == null
                ? Set.of(InventoryV2RebuildService.ITEM_SITE)
                : inventoryV2RebuildService.resolvePairs(request.getRebuildPairs());
        Set<String> physicalPairs = physicalPairsForRequest(pairs, request);
        Map<String, Object> physicalResult = inventoryV2RebuildService == null
                ? Collections.emptyMap()
                : physicalPairs.isEmpty() ? Collections.emptyMap()
                : inventoryV2RebuildService.rebuild(
                        companyId, context.getRequester(), request, physicalPairs);
        Map<String, Object> itemSiteResult = Collections.emptyMap();
        if (pairs.contains(InventoryV2RebuildService.ITEM_SITE)) {
            Boolean originalRebuild = request.getRebuildFromHeader();
            if (isPreparedPair(physicalResult.get("itemSite"))) {
                request.setRebuildFromHeader(false);
            }
            try {
                itemSiteResult = replayHistory(context, request);
            } finally {
                request.setRebuildFromHeader(originalRebuild);
            }
            if ("error".equals(itemSiteResult.get("status"))) {
                throw new IllegalStateException(itemSiteResult.toString());
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "success");
        result.put("step", "1_CALCULATE_GR_AVG_COST_AND_REBUILD_INVENTORY_V2");
        result.put("pricingScope", companyPricing ? "COMPANY" : "SITE");
        result.put("totalGrReceiptRowsScanned", txCosts.size());
        result.put("checkOnly", Boolean.TRUE.equals(request.getCheck()));
        result.put("rebuildPairs", pairs);
        result.put("months", request.getMonths() == null ? Collections.emptyList() : request.getMonths());
        result.put("physicalInventoryV2", physicalResult);
        result.put("itemSiteWac", itemSiteResult);
        result.put("totalValidationErrors", itemSiteResult.getOrDefault("totalValidationErrors", 0));
        result.put("validationErrors", itemSiteResult.getOrDefault("validationErrors", Collections.emptyList()));
        result.put("targetTable", Boolean.TRUE.equals(request.getUseProd()) ? "prod" : "migrate");
        result.put("workspaceValidation", validateWorkspace(context, request, pairs));
        result.put("message", Boolean.TRUE.equals(request.getCheck())
                ? "Kiểm tra giá GR và các cặp tồn kho migrate thành công; không ghi dữ liệu."
                : "Tính giá GR và dựng đầy đủ các cặp tồn kho migrate thành công.");
        return result;
        } finally {
            syncLock.unlock();
            releaseValuationLock(distributedLock);
        }
    }

    @Transactional(rollbackFor = Exception.class)

    public Map<String, Object> recalculateHistory(RequestContext context, WacRecalculateRequest request) {
        if (request != null && Boolean.TRUE.equals(request.getRebuildFromHeader())
                && inventoryV2RebuildService != null) {
            return recalculateAll(context, request);
        }
        return replayHistory(context, request);
    }

    private Map<String, Object> replayHistory(RequestContext context, WacRecalculateRequest request) {
        return replayHistory(context, request, false);
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    private Map<String, Object> replayHistory(RequestContext context, WacRecalculateRequest request,
                                             boolean workspaceLocked) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required for recalculate-wac-history operation.");
        }
        request.normalizeTargetTable();
        if (!workspaceLocked) {
            lockWorkspaceForWrite(context, request);
        }

        boolean isCheckOnly = Boolean.TRUE.equals(request.getCheck());
        BigDecimal differenceTolerance = request.getDifferenceTolerance() == null
                ? DEFAULT_DIFFERENCE_TOLERANCE
                : request.getDifferenceTolerance().abs();
        int maxDifferenceDetails = request.getMaxDifferenceDetails() == null
                ? 0
                : Math.max(request.getMaxDifferenceDetails(), 0);
        List<Long> siteIdsFilter = request.getSiteIds() != null ? request.getSiteIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<Long> itemIdsFilter = request.getItemIds() != null ? request.getItemIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<ItemSiteTarget> targets = validateTargets(request.getTargets());

        String[] targetTables = resolveTables(request);
        String siteTable = targetTables[0];
        String historyTable = targetTables[1];
        boolean migrateTarget = historyTable.startsWith("scm_inv_service.migrate_");

        // Migrate tables form an isolated workspace. It is safe to create its structure even for a
        // check-only request; production business data is never mutated here.
        if (!workspaceLocked && !checkTableExists(siteTable, migrateTarget)) {
            return buildTableNotFoundErrorResult(siteTable);
        }
        if (!workspaceLocked && !checkTableExists(historyTable, migrateTarget)) {
            return buildTableNotFoundErrorResult(historyTable);
        }
        boolean companyPricing = isCompanyPricing(context.getCompanyId());
        if (migrateTarget) {
            // A first check against a newly-created migrate workspace must not report a
            // misleading zero-row success. Seed the isolated workspace when empty;
            // check-only never forces a rebuild and never writes production tables.
            boolean forceRebuild = !isCheckOnly && Boolean.TRUE.equals(request.getRebuildFromHeader());
            ensureMigrateDataSeeded(siteTable, historyTable, forceRebuild,
                    context.getCompanyId(), companyPricing, context.getRequester());
        }

        RLock distributedLock = workspaceLocked ? null : acquireValuationLock(context.getCompanyId());
        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            String requester = context.getRequester();
            String itemSiteJoin = companyPricing
                    ? "item_site.site_id = 0"
                    : "item_site.site_id = it.site_id";

            int deactivatedOrphanRows = 0;
            int deactivatedDraftRows = 0;

            if (!isCheckOnly) {
                // 0. Dọn dẹp dữ liệu lịch sử mồ côi / rác trước khi tính toán
                String deactivateOrphanSql = String.format("""
                    UPDATE %s
                    SET status = 0, update_by = :requester, modified_date = NOW(),
                        version = COALESCE(version, 0) + 1
                    WHERE company_id = :companyId AND status = 1 AND inv_header_id IS NOT NULL
                      AND inv_header_id NOT IN (SELECT id FROM scm_inv_service.inv_header WHERE company_id = :companyId)
                    """, historyTable);
                deactivatedOrphanRows = jdbcTemplate.update(deactivateOrphanSql, Map.of("companyId", companyId, "requester", requester));

                String deactivateDraftSql = String.format("""
                    UPDATE %s
                    SET status = 0, update_by = :requester, modified_date = NOW(),
                        version = COALESCE(version, 0) + 1
                    WHERE company_id = :companyId AND status = 1 AND inv_header_id IS NOT NULL
                      AND inv_header_id IN (SELECT id FROM scm_inv_service.inv_header WHERE company_id = :companyId AND status = 5)
                    """, historyTable);
                deactivatedDraftRows = jdbcTemplate.update(deactivateDraftSql, Map.of("companyId", companyId, "requester", requester));
            }

            // 1. Tính toán giá trung bình nhập cho từng (inv_header_id, item_site_id) từ inv_transaction (GR%)
            StringBuilder txCostSql = new StringBuilder("""
                SELECT it.inv_header_id, it.id AS inv_transaction_id, item_site.id AS item_site_id,
                       SUM(CASE
                           WHEN COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(item_site.unit), '') THEN COALESCE(it.quantity, 0)
                                    WHEN LOWER(it.base_unit)=LOWER(item_site.unit) AND it.base_quantity>0
                                    AND EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                    THEN it.base_quantity
                           WHEN direct_exchange.rate > 0 THEN COALESCE(it.quantity, 0) * direct_exchange.rate
                           WHEN reverse_exchange.rate > 0 THEN COALESCE(it.quantity, 0) / reverse_exchange.rate
                           ELSE NULL
                       END) AS total_qty,
                       SUM(CASE WHEN COALESCE(LOWER(it.unit), '') <> COALESCE(LOWER(item_site.unit), '')
                                    AND direct_exchange.rate IS NULL AND reverse_exchange.rate IS NULL
                                    AND NOT EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                THEN 1 ELSE 0 END) AS missing_conversion_count,
                       SUM(CASE
                           -- GI-RET và ADJ-OUT đích danh phải giảm giá trị tồn
                           -- theo snapshot giá gốc của các lớp lô, không theo giá
                           -- trình bày/giá thủ công trên inv_transaction.
                           WHEN UPPER(COALESCE(ih.transaction,'')) = 'GI-RET'
                             OR UPPER(COALESCE(ih.trans_type,'')) = 'GI-RET'
                             OR ((UPPER(COALESCE(ih.transaction,'')) = 'ADJ-OUT'
                                  OR UPPER(COALESCE(ih.trans_type,'')) = 'ADJ-OUT')
                                 AND UPPER(COALESCE(it.pricing_method,item.pricing_method,''))
                                     = 'MANUAL_SPECIFIC_COST')
                           THEN (SELECT SUM(COALESCE(lt.quantity,0)
                                                   * COALESCE(lt.unit_cost_at_time,lt.unit_cost))
                                 FROM scm_inv_service.lot_transaction lt
                                 WHERE lt.company_id=it.company_id
                                   AND lt.inv_transaction_id=it.id AND lt.status<>0)
                           ELSE COALESCE(it.total_amount,0)
                       END) AS total_amount,
                       SUM(CASE
                           WHEN (UPPER(COALESCE(ih.transaction,'')) = 'GI-RET'
                              OR UPPER(COALESCE(ih.trans_type,'')) = 'GI-RET'
                              OR ((UPPER(COALESCE(ih.transaction,'')) = 'ADJ-OUT'
                                   OR UPPER(COALESCE(ih.trans_type,'')) = 'ADJ-OUT')
                                  AND UPPER(COALESCE(it.pricing_method,item.pricing_method,''))
                                      = 'MANUAL_SPECIFIC_COST'))
                            AND (NOT EXISTS (
                                    SELECT 1 FROM scm_inv_service.lot_transaction lt
                                    WHERE lt.company_id=it.company_id
                                      AND lt.inv_transaction_id=it.id AND lt.status<>0)
                              OR EXISTS (
                                    SELECT 1 FROM scm_inv_service.lot_transaction lt
                                    WHERE lt.company_id=it.company_id
                                      AND lt.inv_transaction_id=it.id AND lt.status<>0
                                      AND COALESCE(lt.unit_cost_at_time,lt.unit_cost) IS NULL))
                           THEN 1 ELSE 0
                       END) AS missing_inventory_cost_count
                FROM scm_inv_service.inv_transaction it
                JOIN scm_inv_service.inv_header ih ON it.inv_header_id = ih.id
                JOIN scm_inv_service.item item
                  ON item.company_id=it.company_id AND item.id=it.item_id
                JOIN %s item_site ON item_site.company_id = it.company_id
                    AND %s AND item_site.item_id = it.item_id
                LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                    WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                      AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(item_site.unit)
                    ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                    WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                      AND LOWER(exchange.from_unit) = LOWER(item_site.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                    ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                WHERE it.company_id = :companyId
                  AND (
                       ih.transaction LIKE 'GR%%'
                    OR UPPER(COALESCE(ih.transaction, '')) IN ('INV-GR', 'SR', 'ADJ-IN', 'ADJ-OUT', 'GI-RET')
                    OR UPPER(COALESCE(ih.trans_type, '')) IN ('INV-GR', 'SR', 'ADJ-IN', 'ADJ-OUT', 'GI-RET')
                  )
                  AND ih.status = 1
                  AND it.status <> 0
                """.formatted(siteTable, itemSiteJoin));

            Map<String, Object> txParams = new HashMap<>();
            txParams.put("companyId", companyId);

            if (!targets.isEmpty()) {
                appendTargetFilter(txCostSql, txParams, targets, "it.site_id", "it.item_id", companyPricing);
            } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
                txCostSql.append(" AND it.site_id IN (:siteIds)");
                txParams.put("siteIds", siteIdsFilter);
            }
            if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
                txCostSql.append(" AND it.item_id IN (:itemIds)");
                txParams.put("itemIds", itemIdsFilter);
            }

            txCostSql.append(" GROUP BY it.inv_header_id, it.id, item_site.id");
            List<Map<String, Object>> txCosts = jdbcTemplate.queryForList(
                    InventoryUnitConversionSql.withEvidence(txCostSql.toString()), txParams);

            Map<String, BigDecimal> txCostMap = new HashMap<>();
            Map<String, BigDecimal> txQuantityMap = new HashMap<>();
            Map<String, BigDecimal> txAmountMap = new HashMap<>();
            Map<String, BigDecimal> costQuantityByHeaderSite = new HashMap<>();
            Map<String, BigDecimal> adjustmentQuantityByTransaction = new HashMap<>();
            Map<String, BigDecimal> adjustmentAmountByTransaction = new HashMap<>();
            for (Map<String, Object> tc : txCosts) {
                Long headerId = getLong(tc, "inv_header_id");
                Long itemSiteId = getLong(tc, "item_site_id");
                BigDecimal totalQty = getBigDecimal(tc, "total_qty");
                BigDecimal totalAmount = getBigDecimal(tc, "total_amount");
                Long missingConversionCount = getLong(tc, "missing_conversion_count");
                Long missingInventoryCostCount = getLong(tc, "missing_inventory_cost_count");

                if (missingConversionCount != null && missingConversionCount > 0) {
                    throw new IllegalStateException("Missing unit conversion for header/itemSite " + headerId + "/" + itemSiteId);
                }
                if (missingInventoryCostCount != null && missingInventoryCostCount > 0) {
                    throw new IllegalStateException("Missing original lot cost for GI-RET/MANUAL_SPECIFIC_COST "
                            + "ADJ-OUT header/itemSite " + headerId + "/" + itemSiteId);
                }

                BigDecimal weightedCost = BigDecimal.ZERO;
                if (totalQty != null && totalQty.compareTo(BigDecimal.ZERO) > 0 && totalAmount != null) {
                    weightedCost = totalAmount.divide(totalQty, MigrationConstants.DECIMAL_CONTEXT);
                }

                if (headerId != null && itemSiteId != null) {
                    String transactionKey = headerId + "_" + itemSiteId;
                    BigDecimal quantity = costQuantityByHeaderSite.merge(transactionKey, nvl(totalQty), BigDecimal::add);
                    BigDecimal amount = txAmountMap.merge(transactionKey, nvl(totalAmount), BigDecimal::add);
                    txCostMap.put(transactionKey, quantity.signum() > 0
                            ? amount.divide(quantity, MigrationConstants.DECIMAL_CONTEXT) : weightedCost);
                    Long transactionId = getLong(tc, "inv_transaction_id");
                    if (transactionId != null) {
                        String movementKey = transactionKey + "_" + transactionId;
                        adjustmentQuantityByTransaction.put(movementKey, nvl(totalQty));
                        adjustmentAmountByTransaction.put(movementKey, nvl(totalAmount));
                    }
                }
            }

            // TRANSFER target receives the immutable inventory-cost snapshot carried by each
            // inv_transaction's TARGET lots. Keep both per-transaction and header/site rollups:
            // runtime history is per transaction, while legacy/rebuilt history may aggregate rows.
            String transferSiteJoin = companyPricing ? "transfer_site.site_id = 0" : "transfer_site.site_id = lt.site_id";
            StringBuilder transferCostSql = new StringBuilder("""
                    SELECT lt.inv_header_id, lt.inv_transaction_id,
                           transfer_site.id AS item_site_id,
                           SUM(COALESCE(lt.quantity,0)) AS total_qty,
                           SUM(COALESCE(lt.quantity,0)
                               * COALESCE(lt.unit_cost_at_time,lt.unit_cost)) AS total_amount,
                           COUNT(*) FILTER (WHERE COALESCE(lt.unit_cost_at_time,lt.unit_cost) IS NULL)
                               AS missing_cost_count,
                           COUNT(*) FILTER (WHERE COALESCE(lt.unit_cost_at_time,lt.unit_cost)<0)
                               AS negative_cost_count
                    FROM scm_inv_service.lot_transaction lt
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=lt.company_id AND ih.id=lt.inv_header_id
                    JOIN %s transfer_site ON transfer_site.company_id=lt.company_id
                      AND %s AND transfer_site.item_id=lt.item_id
                    WHERE lt.company_id=:companyId AND lt.status<>0 AND ih.status=1
                      AND ih.transaction LIKE 'TRANSFER%%'
                      AND LOWER(COALESCE(lt.ref_type,''))='target'
                    """.formatted(siteTable, transferSiteJoin));
            Map<String, Object> transferCostParams = new HashMap<>();
            transferCostParams.put("companyId", companyId);
            if (!targets.isEmpty()) {
                appendTargetFilter(transferCostSql, transferCostParams, targets,
                        "lt.site_id", "lt.item_id", companyPricing);
            } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
                transferCostSql.append(" AND lt.site_id IN (:siteIds)");
                transferCostParams.put("siteIds", siteIdsFilter);
            }
            if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
                transferCostSql.append(" AND lt.item_id IN (:itemIds)");
                transferCostParams.put("itemIds", itemIdsFilter);
            }
            transferCostSql.append(" GROUP BY lt.inv_header_id, lt.inv_transaction_id, transfer_site.id");
            List<Map<String, Object>> transferCosts = jdbcTemplate.queryForList(
                    transferCostSql.toString(), transferCostParams);
            Map<String, BigDecimal> transferCostByTransactionMap = new HashMap<>();
            Map<String, BigDecimal> transferQuantityByHeaderSite = new HashMap<>();
            Map<String, BigDecimal> transferAmountByHeaderSite = new HashMap<>();
            for (Map<String, Object> transferCost : transferCosts) {
                Long headerId = getLong(transferCost, "inv_header_id");
                Long transactionId = getLong(transferCost, "inv_transaction_id");
                Long itemSiteId = getLong(transferCost, "item_site_id");
                BigDecimal totalQty = nvl(getBigDecimal(transferCost, "total_qty"));
                BigDecimal totalAmount = nvl(getBigDecimal(transferCost, "total_amount"));
                Long missingCostCount = getLong(transferCost, "missing_cost_count");
                Long negativeCostCount = getLong(transferCost, "negative_cost_count");
                if (missingCostCount != null && missingCostCount > 0) {
                    throw new IllegalStateException("Missing inventory cost snapshot for TRANSFER "
                            + "header/transaction/itemSite " + headerId + "/" + transactionId + "/" + itemSiteId);
                }
                if (negativeCostCount != null && negativeCostCount > 0) {
                    throw new IllegalStateException("Negative inventory cost snapshot for TRANSFER "
                            + "header/transaction/itemSite " + headerId + "/" + transactionId + "/" + itemSiteId);
                }
                if (headerId == null || itemSiteId == null
                        || totalQty.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalStateException("Invalid TARGET lot quantity for TRANSFER "
                            + "header/transaction/itemSite " + headerId + "/" + transactionId + "/" + itemSiteId);
                }
                BigDecimal unitCost = totalAmount.divide(totalQty, MigrationConstants.DECIMAL_CONTEXT);
                if (transactionId != null) {
                    transferCostByTransactionMap.put(
                            headerId + "_" + itemSiteId + "_" + transactionId, unitCost);
                }
                String headerSiteKey = headerId + "_" + itemSiteId;
                transferQuantityByHeaderSite.merge(headerSiteKey, totalQty, BigDecimal::add);
                transferAmountByHeaderSite.merge(headerSiteKey, totalAmount, BigDecimal::add);
            }
            transferQuantityByHeaderSite.forEach((key, quantity) -> {
                if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalStateException(
                            "Invalid aggregated TARGET lot quantity for TRANSFER " + key);
                }
                txCostMap.put(key, transferAmountByHeaderSite.getOrDefault(key, BigDecimal.ZERO)
                        .divide(quantity, MigrationConstants.DECIMAL_CONTEXT));
            });

            // 1.2 Lập map danh sách inv_transaction.id cho từng (inv_header_id, site_id)
            StringBuilder txListSql = new StringBuilder("""
                SELECT it.id, it.inv_header_id, item_site.id AS item_site_id,
                       CASE
                           WHEN COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(item_site.unit), '') THEN it.quantity
                                    WHEN LOWER(it.base_unit)=LOWER(item_site.unit) AND it.base_quantity>0
                                    AND EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                    THEN it.base_quantity
                           WHEN direct_exchange.rate > 0 THEN it.quantity * direct_exchange.rate
                           WHEN reverse_exchange.rate > 0 THEN it.quantity / reverse_exchange.rate
                           ELSE NULL
                       END AS converted_quantity
                FROM scm_inv_service.inv_transaction it
                JOIN %s item_site ON item_site.company_id = it.company_id
                    AND %s AND item_site.item_id = it.item_id
                LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                    WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                      AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(item_site.unit)
                    ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                    WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                      AND LOWER(exchange.from_unit) = LOWER(item_site.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                    ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                WHERE it.company_id = :companyId
                  AND it.status <> 0
                """.formatted(siteTable, itemSiteJoin));
            Map<String, Object> txListParams = new HashMap<>();
            txListParams.put("companyId", companyId);
            if (!targets.isEmpty()) {
                appendTargetFilter(txListSql, txListParams, targets, "it.site_id", "it.item_id", companyPricing);
            } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
                txListSql.append(" AND it.site_id IN (:siteIds)");
                txListParams.put("siteIds", siteIdsFilter);
            }
            if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
                txListSql.append(" AND it.item_id IN (:itemIds)");
                txListParams.put("itemIds", itemIdsFilter);
            }
            List<Map<String, Object>> txListRows = jdbcTemplate.queryForList(
                    InventoryUnitConversionSql.withEvidence(txListSql.toString()), txListParams);
            Map<String, List<Long>> headerSiteTxIdsMap = new HashMap<>();
            for (Map<String, Object> txRow : txListRows) {
                Long hId = getLong(txRow, "inv_header_id");
                Long sId = getLong(txRow, "item_site_id");
                Long txId = getLong(txRow, "id");
                BigDecimal convertedQuantity = getBigDecimal(txRow, "converted_quantity");
                if (hId != null && sId != null && txId != null) {
                    if (convertedQuantity == null) {
                        throw new IllegalStateException("Missing unit conversion for inventory transaction " + txId);
                    }
                    String transactionKey = hId + "_" + sId;
                    headerSiteTxIdsMap.computeIfAbsent(transactionKey, k -> new ArrayList<>()).add(txId);
                    txQuantityMap.merge(transactionKey, convertedQuantity, BigDecimal::add);
                }
            }

            // 2. Truy vấn danh sách item_site_history và inv_header kèm theo thông tin Audit, Header Status & ref_type
            StringBuilder historySql = new StringBuilder(String.format("""
                SELECT ish.id, ish.item_site_id, ish.item_id, ish.site_id, ish.inv_header_id,
                       ish.quantity, ish.available AS recorded_available,
                       ish.average_cost AS recorded_average_cost,
                       ish.command, ish.action, ish.unit,
                       item.code AS item_code, item.name AS item_name,
                       site.code AS site_code, site.name AS site_name,
                       ish.transaction_ids AS ish_transaction_ids,
                       ish.create_by AS ish_create_by, ish.create_date AS ish_create_date,
                       ish.update_by AS ish_update_by, ish.modified_date AS ish_modified_date,
                       ih.transaction AS header_transaction, ih.code AS header_code, ih.ref_code AS header_ref_code, ih.ref_type AS header_ref_type,
                       ih.trans_type AS header_trans_type,
                       ih.status AS header_status, ih.canceled AS header_canceled, ih.trans_date AS header_trans_date,
                       ih.create_by AS header_create_by, ih.create_date AS header_create_date,
                       ih.update_by AS header_update_by, ih.modified_date AS header_modified_date
                FROM %s ish
                LEFT JOIN scm_inv_service.inv_header ih ON ish.inv_header_id = ih.id
                LEFT JOIN scm_inv_service.item item ON item.id = ish.item_id AND item.company_id = ish.company_id
                LEFT JOIN scm_inv_service.site site ON site.id = ish.site_id AND site.company_id = ish.company_id
                WHERE ish.company_id = :companyId AND ish.status = 1
                  AND ih.status = 1
                """, historyTable));

            Map<String, Object> histParams = new HashMap<>();
            histParams.put("companyId", companyId);

            if (!targets.isEmpty()) {
                appendTargetFilter(historySql, histParams, targets, "ish.site_id", "ish.item_id", companyPricing);
            } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
                historySql.append(" AND ish.site_id IN (:siteIds)");
                histParams.put("siteIds", siteIdsFilter);
            }
            if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
                historySql.append(" AND ish.item_id IN (:itemIds)");
                histParams.put("itemIds", itemIdsFilter);
            }

            // Dữ liệu migrate thường chỉ có ngày nghiệp vụ (00:00:00), còn create_date là
            // thời điểm migrate nên không thể dùng để quyết định GR hay GI xảy ra trước.
            // Trong cùng một ngày phải nạp toàn bộ chuyển động tăng trước chuyển động giảm;
            // nhờ đó phiếu xuất cuối ngày nhìn thấy đủ các phiếu nhập của chính ngày đó.
            historySql.append(" ORDER BY ish.item_site_id, "
                    + "CASE WHEN ih.trans_date IS NOT NULL AND ish.create_date > ih.trans_date + INTERVAL '1 day' "
                    + "THEN ish.create_date ELSE CAST(COALESCE(ih.trans_date, ish.create_date) AS date) END ASC, "
                    + "CASE "
                    + "WHEN (ih.transaction LIKE 'GR%' "
                    + "   OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GR','SR','ADJ-IN') "
                    + "   OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GR','SR','ADJ-IN')) "
                    + "  THEN CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL' THEN 1 ELSE 0 END "
                    + "WHEN (ih.transaction LIKE 'GI%' "
                    + "   OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GI','SI','ADJ-OUT') "
                    + "   OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GI','SI','ADJ-OUT','GI-RET')) "
                    + "  THEN CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL' THEN 0 ELSE 1 END "
                    + "WHEN UPPER(COALESCE(ish.command,'')) = 'INCREASE' THEN 0 ELSE 1 END ASC, "
                    + "CASE WHEN ih.trans_date IS NOT NULL AND ish.create_date > ih.trans_date + INTERVAL '1 day' "
                    + "THEN ish.create_date ELSE COALESCE(ih.trans_date, ish.create_date) END ASC, "
                    + "COALESCE(ih.create_date, ish.create_date) ASC, ih.id ASC, ish.id ASC");
            List<Map<String, Object>> histories = jdbcTemplate.queryForList(historySql.toString(), histParams);

            Map<String, Long> headerCodeToIdMap = new HashMap<>();
            Map<Long, List<Map<String, Object>>> siteHistoryMap = new LinkedHashMap<>();
            for (Map<String, Object> hist : histories) {
                String hCode = getString(hist, "header_code");
                Long hId = getLong(hist, "inv_header_id");
                if (hCode != null && hId != null) {
                    headerCodeToIdMap.put(hCode, hId);
                }

                Long siteIdKey = getLong(hist, "item_site_id");
                if (siteIdKey != null) {
                    siteHistoryMap.computeIfAbsent(siteIdKey, k -> new ArrayList<>()).add(hist);
                }
            }

            String updateSiteSql = String.format("""
                    UPDATE %s
                    SET available = CASE WHEN :writeAvailable THEN :available ELSE available END,
                        average_cost = :averageCost,
                        last_cost = :lastCost,
                        standard_cost = :standardCost,
                        update_by = :updateBy,
                        modified_date = NOW(),
                        version = COALESCE(version, 0) + 1
                    WHERE id = :id
                    """, siteTable);

            String updateHistSql = String.format("""
                    UPDATE %s
                    SET available = CASE WHEN :writeAvailable THEN :available ELSE available END,
                        average_cost = :averageCost,
                        last_cost = :lastCost,
                        standard_cost = :standardCost,
                        command = :command,
                        old_data = :oldData,
                        transaction_ids = :transactionIds,
                        create_by = :createBy,
                        create_date = :createDate,
                        update_by = :updateBy,
                        modified_date = :modifiedDate,
                        version = COALESCE(version, 0) + 1
                    WHERE id = :id
                    """, historyTable);

            List<MapSqlParameterSource> siteRecalcUpdates = new ArrayList<>();
            List<MapSqlParameterSource> siteHistoryRecalcUpdates = new ArrayList<>();
            List<Map<String, Object>> previews = new ArrayList<>();
            Map<String, BigDecimal> replayedMovementCostMap = new HashMap<>();
            int totalProcessedRows = 0;
            int totalAvailabilityRepairs = 0;

            for (Map.Entry<Long, List<Map<String, Object>>> entry : siteHistoryMap.entrySet()) {
                Long siteIdKey = entry.getKey();
                List<Map<String, Object>> rows = entry.getValue();
                Set<Long> neutralTransferHeaderIds = findNeutralTransferHeaderIds(rows);

                BigDecimal onHand = BigDecimal.ZERO;
                BigDecimal runningTotalAmount = BigDecimal.ZERO;
                BigDecimal averageCost = BigDecimal.ZERO;
                BigDecimal lastCost = BigDecimal.ZERO;
                BigDecimal standardCost = BigDecimal.ZERO;

                String lastUpdateBy = requester;
                BigDecimal previousRecordedAvailable = BigDecimal.ZERO;
                BigDecimal recordedFinalAvailable = BigDecimal.ZERO;
                BigDecimal recordedFinalAverageCost = BigDecimal.ZERO;
                BigDecimal lastOutboundCost = null;
                List<Map<String, Object>> historyDifferences = new ArrayList<>();
                int historyDifferenceCount = 0;
                List<Map<String, Object>> replayErrors = new ArrayList<>();
                List<Map<String, Object>> availabilityRepairs = new ArrayList<>();
                int availabilityRepairCount = 0;
                boolean rebuildSiteAvailable = false;
                long lastHistoryCreateMillis = Long.MIN_VALUE;

                for (Map<String, Object> row : rows) {
                    Long histId = getLong(row, "id");
                    Long headerId = getLong(row, "inv_header_id");
                    String headerTx = getString(row, "header_transaction");
                    String headerTransType = getString(row, "header_trans_type");
                    String headerCode = getString(row, "header_code");
                    String headerRefCode = getString(row, "header_ref_code");
                    String headerRefType = getString(row, "header_ref_type");
                    BigDecimal qty = getBigDecimal(row, "quantity");
                    BigDecimal rawRecordedAvailable = getBigDecimal(row, "recorded_available");
                    boolean missingRecordedAvailable = rawRecordedAvailable == null;
                    BigDecimal rowRecordedAvailable = nvl(rawRecordedAvailable);
                    BigDecimal rowRecordedAverageCost = nvl(getBigDecimal(row, "recorded_average_cost"));
                    String cmd = getString(row, "command");

                    Boolean headerCanceled = getBoolean(row, "header_canceled");
                    boolean isHeaderCanceled = Boolean.TRUE.equals(headerCanceled);
                    boolean isDocCancel = REF_TYPE_DOC_CANCEL.equalsIgnoreCase(headerRefType);
                    boolean isAdjustment = isAdjustmentTransaction(headerTx, headerTransType);
                    boolean isGiReturn = isGiReturnTransaction(headerTx, headerTransType);
                    boolean isTransfer = isTransferTransaction(headerTx);
                    boolean isNeutralTransfer = isTransfer
                            && neutralTransferHeaderIds.contains(headerId);

                    List<Long> movementTransactionIds = parseTransactionIds(
                            row.get("ish_transaction_ids"));
                    if (movementTransactionIds.isEmpty()) {
                        movementTransactionIds = headerSiteTxIdsMap.getOrDefault(
                                headerId + "_" + siteIdKey, Collections.emptyList());
                    }

                    cmd = resolveMovementCommand(
                            cmd, headerTx, headerTransType,
                            isDocCancel || isHeaderCanceled);

                    // Xử lý kế thừa dữ liệu Audit
                    String origCreateBy = getString(row, "header_create_by");
                    if (origCreateBy == null || origCreateBy.isBlank()) origCreateBy = getString(row, "ish_create_by");
                    if (origCreateBy == null || origCreateBy.isBlank()) origCreateBy = "system";
                    if (migrateTarget) origCreateBy = "system";

                    Object origCreateDateObj = row.get("header_trans_date");
                    if (origCreateDateObj == null) origCreateDateObj = row.get("header_create_date");
                    if (origCreateDateObj == null) origCreateDateObj = row.get("ish_create_date");
                    if (origCreateDateObj == null) origCreateDateObj = new Date();
                    long preferredCreateMillis = origCreateDateObj instanceof Date createDate
                            ? createDate.getTime()
                            : System.currentTimeMillis();
                    long normalizedCreateMillis = lastHistoryCreateMillis == Long.MIN_VALUE
                            ? preferredCreateMillis
                            : Math.max(preferredCreateMillis, lastHistoryCreateMillis + 1);
                    lastHistoryCreateMillis = normalizedCreateMillis;
                    origCreateDateObj = new java.sql.Timestamp(normalizedCreateMillis);

                    String origUpdateBy = migrateTarget ? "system" : requester;

                    lastUpdateBy = origUpdateBy;

                    // TRANSFER V2 đã ghi một history theo từng inv_transaction. Không
                    // dùng tổng quantity của cả header cho từng dòng, nếu không phiếu
                    // có nhiều transaction cùng item/site sẽ bị nhân số lượng khi replay.
                    BigDecimal q = isTransfer
                            ? nvl(qty)
                            : txQuantityMap.getOrDefault(headerId + "_" + siteIdKey, nvl(qty));
                    if (isAdjustment) {
                        q = q.abs();
                    }

                    // Tra cứu đơn giá của giao dịch: nếu là phiếu hủy (DOCUMENT-CANCEL / ref_code) thì lấy đơn giá từ phiếu gốc
                    Long targetHeaderId = headerId;
                    if (isDocCancel && headerRefCode != null && headerCodeToIdMap.containsKey(headerRefCode)) {
                        targetHeaderId = headerCodeToIdMap.get(headerRefCode);
                    }
                    String costKey = targetHeaderId + "_" + siteIdKey;
                    BigDecimal itemCost;
                    if (isTransfer && movementTransactionIds.size() == 1) {
                        itemCost = transferCostByTransactionMap.get(
                                targetHeaderId + "_" + siteIdKey + "_"
                                        + movementTransactionIds.getFirst());
                        if (itemCost == null) itemCost = txCostMap.get(costKey);
                    } else {
                        itemCost = replayedMovementCostMap.getOrDefault(
                                costKey, txCostMap.get(costKey));
                    }
                    BigDecimal c = nvl(itemCost);
                    BigDecimal transactionAmount = txAmountMap.get(costKey);
                    // AUDIT có thể có nhiều nguồn kiểm kê trong một phiếu. History chỉ
                    // nhận lượng/tiền của transaction_ids của nó; tổng header là fallback
                    // cho history legacy không có liên kết từng transaction.
                    if (isAdjustment && !movementTransactionIds.isEmpty()) {
                        String movementPrefix = headerId + "_" + siteIdKey + "_";
                        if (movementTransactionIds.stream().distinct()
                                .allMatch(id -> adjustmentAmountByTransaction.containsKey(movementPrefix + id))) {
                            q = movementTransactionIds.stream().distinct()
                                    .map(id -> adjustmentQuantityByTransaction.get(movementPrefix + id))
                                    .reduce(BigDecimal.ZERO, BigDecimal::add).abs();
                            transactionAmount = movementTransactionIds.stream().distinct()
                                    .map(id -> adjustmentAmountByTransaction.get(movementPrefix + id))
                                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                            c = q.signum() > 0
                                    ? transactionAmount.abs().divide(q, MigrationConstants.DECIMAL_CONTEXT)
                                    : transactionAmount.abs();
                        }
                    }
                    if (isAdjustment && q.compareTo(BigDecimal.ZERO) == 0 && transactionAmount != null) {
                        c = transactionAmount.abs();
                    }

                    // Nguồn TRANSFER là một movement xuất: chỉ giảm số lượng/giá trị
                    // theo WAC hiện tại, tuyệt đối không tính lại averageCost nguồn.
                    // Khi hai vế nằm cùng pricing bucket, cả INCREASE và DECREASE dùng
                    // chính WAC đang chạy để movement trung hòa hoàn toàn.
                    boolean isTransferDecrease = isTransfer
                            && CMD_DECREASE.equalsIgnoreCase(cmd);
                    if (isNeutralTransfer || isTransferDecrease
                            || (CMD_DECREASE.equalsIgnoreCase(cmd) && !isDocCancel
                            && !isHeaderCanceled && !isAdjustment && !isGiReturn)) {
                        c = averageCost;
                    }
                    replayedMovementCostMap.put(headerId + "_" + siteIdKey, c);

                    Map<String, Object> oldSiteData = new HashMap<>();
                    oldSiteData.put("id", siteIdKey);
                    oldSiteData.put("available", previousRecordedAvailable);
                    oldSiteData.put("onHand", onHand);
                    oldSiteData.put("lastCost", lastCost);
                    oldSiteData.put("averageCost", averageCost);
                    oldSiteData.put("standardCost", standardCost);
                    String oldDataJson = toJson(oldSiteData);

                    // Xử lý danh sách transaction_ids cho bản ghi lịch sử
                    String origTxIds = getString(row, "ish_transaction_ids");
                    if (origTxIds == null || origTxIds.isBlank()) {
                        origTxIds = toJson(movementTransactionIds);
                    }

                    // Kiểm tra phiếu bị hủy hoặc phiếu hoàn hủy qua ref_code và ref_type = 'DOCUMENT-CANCEL'
                    // 1. Nếu phiếu Nhập GR bị HỦY (INCREASE) mà không có dòng hoàn giảm (DECREASE): bỏ qua dòng INCREASE đơn lẻ
                    if (isHeaderCanceled && !isDocCancel && CMD_INCREASE.equalsIgnoreCase(cmd)) {
                        boolean hasDecreasePair = rows.stream().anyMatch(r ->
                                CMD_DECREASE.equalsIgnoreCase(getString(r, "command"))
                                        && headerCode != null
                                        && headerCode.equals(getString(r, "header_ref_code")));

                        if (!hasDecreasePair) {
                            continue;
                        }
                    }

                    // 2. Nếu phiếu Xuất GI bị HỦY (DECREASE) mà không có dòng hoàn tăng (INCREASE): bỏ qua dòng DECREASE đơn lẻ
                    if (isHeaderCanceled && !isDocCancel && !CMD_INCREASE.equalsIgnoreCase(cmd)) {
                        boolean hasIncreasePair = rows.stream().anyMatch(r ->
                                CMD_INCREASE.equalsIgnoreCase(getString(r, "command"))
                                        && headerCode != null
                                        && headerCode.equals(getString(r, "header_ref_code")));

                        if (!hasIncreasePair) {
                            continue;
                        }
                    }

                    BigDecimal onHandBefore = onHand;
                    BigDecimal averageCostBefore = averageCost;
                    BigDecimal deltaAmount = isAdjustment && transactionAmount != null
                            ? transactionAmount.abs()
                            : q.multiply(c);
                    boolean isIssueDecrease = CMD_DECREASE.equalsIgnoreCase(cmd)
                            && isOutboundTransaction(headerTx, headerTransType)
                            && !isDocCancel && !isHeaderCanceled
                            && !isGiReturn && !isAdjustment;

                    WacCalculator.State replayState = new WacCalculator.State(
                            onHand, runningTotalAmount, averageCost);
                    try {
                        if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                            replayState = WacCalculator.increaseAmount(replayState, q, deltaAmount);
                        } else if (isIssueDecrease || isTransferDecrease) {
                            replayState = WacCalculator.decrease(replayState, q, averageCost);
                        } else {
                            replayState = WacCalculator.decreaseAmount(replayState, q, deltaAmount);
                        }
                        // Runtime TRANSFER giữ nguyên averageCost nguồn kể cả khi đã
                        // chuyển hết số lượng. WacCalculator mặc định đóng bucket về 0,
                        // nên migrate phải phục hồi snapshot giá của vế xuất tại đây.
                        if (isTransferDecrease
                                && replayState.quantity().compareTo(BigDecimal.ZERO) == 0) {
                            replayState = new WacCalculator.State(
                                    BigDecimal.ZERO, BigDecimal.ZERO, averageCostBefore);
                        }
                    } catch (IllegalArgumentException e) {
                        String errorMessage = "Invalid WAC movement: itemSiteId=" + siteIdKey
                                + ", historyId=" + histId + ", headerId=" + headerId
                                + ", command=" + cmd + ", quantity=" + q + ", unitCost=" + c
                                + ", reason=" + e.getMessage();
                        if (!isCheckOnly) throw new IllegalStateException(errorMessage, e);
                        Map<String, Object> replayError = new LinkedHashMap<>();
                        replayError.put("type", "INVALID_WAC_MOVEMENT");
                        replayError.put("message", errorMessage);
                        replayError.put("historyId", histId);
                        replayError.put("invHeaderId", headerId);
                        replayError.put("headerCode", headerCode);
                        replayError.put("transactionIds", origTxIds);
                        replayErrors.add(replayError);
                        continue;
                    }
                    onHand = replayState.quantity();
                    runningTotalAmount = replayState.amount();
                    averageCost = replayState.averageCost();

                    if (CMD_INCREASE.equalsIgnoreCase(cmd) && !isTransfer) { // GR nhập hoặc hủy GI
                        if (c.compareTo(BigDecimal.ZERO) > 0) {
                            lastCost = c;
                            standardCost = c;
                        }
                    }

                    if (onHand.compareTo(BigDecimal.ZERO) < 0) {
                        String errorMessage = String.format(
                                "Negative physical stock while replaying history: itemSiteId=%s, historyId=%s, headerId=%s, onHand=%s",
                                siteIdKey, histId, headerId, onHand);
                        if (!isCheckOnly) {
                            throw new IllegalStateException(errorMessage);
                        }
                        Map<String, Object> replayError = new LinkedHashMap<>();
                        replayError.put("type", "NEGATIVE_PHYSICAL_STOCK");
                        replayError.put("message", errorMessage);
                        replayError.put("historyId", histId);
                        replayError.put("invHeaderId", headerId);
                        replayError.put("headerCode", headerCode);
                        replayError.put("transactionIds", origTxIds);
                        replayError.put("onHand", onHand);
                        replayErrors.add(replayError);
                    }

                    // Tính toán lại giá vốn trung bình WAC dựa trên tổng tiền tồn kho lũy kế và tổng tồn khả dụng còn lại
                    // A GI history row must retain the WAC used for that outbound movement.
                    // The master may reset to zero after the movement when physical stock is exhausted.
                    BigDecimal historyAverageCost = isIssueDecrease || isTransferDecrease
                            ? averageCostBefore : averageCost;
                    if (isIssueDecrease) {
                        lastOutboundCost = c;
                    }

                    // V2 phải phản ánh kết quả replay, không giữ available âm đã lưu sai ở nguồn.
                    // Nếu chính timeline replay âm thì luồng đã dừng ở kiểm tra phía trên; vì vậy chỉ
                    // sửa khi số lưu cũ âm nhưng số dư tính lại đã được chứng minh là không âm.
                    boolean repairNegativeStoredAvailable = migrateTarget
                            && rowRecordedAvailable.compareTo(BigDecimal.ZERO) < 0
                            && onHand.compareTo(BigDecimal.ZERO) >= 0;
                    boolean initializeRebuiltAvailable = migrateTarget
                            && missingRecordedAvailable;
                    boolean writeReplayedAvailable = initializeRebuiltAvailable
                            || repairNegativeStoredAvailable;
                    rebuildSiteAvailable |= writeReplayedAvailable;
                    if (repairNegativeStoredAvailable) {
                        availabilityRepairCount++;
                        totalAvailabilityRepairs++;
                        if (maxDifferenceDetails == 0 || availabilityRepairs.size() < maxDifferenceDetails) {
                            Map<String, Object> repair = new LinkedHashMap<>();
                            repair.put("type", "NEGATIVE_STORED_AVAILABLE");
                            repair.put("historyId", histId);
                            repair.put("invHeaderId", headerId);
                            repair.put("headerCode", headerCode);
                            repair.put("headerRefCode", headerRefCode);
                            repair.put("availableRecorded", rowRecordedAvailable);
                            repair.put("availableReplayed", onHand);
                            repair.put("quantity", q);
                            repair.put("transactionIds", origTxIds);
                            availabilityRepairs.add(repair);
                        }
                    }

                    BigDecimal historyDifference = historyAverageCost.subtract(rowRecordedAverageCost);
                    if (historyDifference.abs().compareTo(differenceTolerance) > 0) {
                        historyDifferenceCount++;
                        if (maxDifferenceDetails == 0 || historyDifferences.size() < maxDifferenceDetails) {
                            Map<String, Object> detail = new LinkedHashMap<>();
                            detail.put("historyId", histId);
                            detail.put("itemSiteId", siteIdKey);
                            detail.put("itemId", getLong(row, "item_id"));
                            detail.put("itemCode", getString(row, "item_code"));
                            detail.put("itemName", getString(row, "item_name"));
                            detail.put("siteId", getLong(row, "site_id"));
                            detail.put("siteCode", getString(row, "site_code"));
                            detail.put("siteName", getString(row, "site_name"));
                            detail.put("invHeaderId", headerId);
                            detail.put("headerCode", headerCode);
                            detail.put("headerTransaction", headerTx);
                            detail.put("headerTransType", headerTransType);
                            detail.put("headerStatus", getLong(row, "header_status"));
                            detail.put("headerCanceled", isHeaderCanceled);
                            detail.put("headerRefType", headerRefType);
                            detail.put("headerRefCode", headerRefCode);
                            detail.put("headerTransDate", row.get("header_trans_date"));
                            detail.put("headerCreateDate", row.get("header_create_date"));
                            detail.put("command", cmd);
                            detail.put("quantity", q);
                            detail.put("onHandBefore", onHandBefore);
                            detail.put("onHandAfter", onHand);
                            detail.put("averageCostBeforeMovement", averageCostBefore);
                            detail.put("averageCostRecorded", rowRecordedAverageCost);
                            detail.put("averageCostReplayed", historyAverageCost);
                            detail.put("difference", historyDifference);
                            detail.put("transactionIds", origTxIds);
                            historyDifferences.add(detail);
                        }
                    }

                    if (histId != null) {
                        siteHistoryRecalcUpdates.add(new MapSqlParameterSource()
                                .addValue("id", histId)
                                .addValue("averageCost", historyAverageCost)
                                .addValue("lastCost", lastCost)
                                .addValue("standardCost", standardCost)
                                .addValue("writeAvailable", writeReplayedAvailable)
                                .addValue("available", onHand)
                                .addValue("command", cmd)
                                .addValue("oldData", oldDataJson)
                             .addValue("transactionIds", origTxIds)
                             .addValue("createBy", origCreateBy)
                             .addValue("createDate", origCreateDateObj)
                             .addValue("updateBy", origUpdateBy)
                             .addValue("modifiedDate", nextHistoryModifiedDate()));
                        totalProcessedRows++;

                        if (!isCheckOnly && siteHistoryRecalcUpdates.size() >= 1000) {
                            writeReplayBatch(historyTable, updateHistSql, siteHistoryRecalcUpdates,
                                    companyId, true, workspaceLocked);
                            siteHistoryRecalcUpdates.clear();
                        }
                    }

                    // History vừa dựng/được sửa tồn phải nối snapshot bằng số đã replay,
                    // không mang available null/âm từ nguồn sang old_data của dòng kế tiếp.
                    previousRecordedAvailable = writeReplayedAvailable ? onHand : rowRecordedAvailable;
                    recordedFinalAvailable = rowRecordedAvailable;
                    recordedFinalAverageCost = rowRecordedAverageCost;
                }

                siteRecalcUpdates.add(new MapSqlParameterSource()
                        .addValue("id", siteIdKey)
                        .addValue("writeAvailable", rebuildSiteAvailable)
                        .addValue("available", onHand)
                        .addValue("averageCost", averageCost)
                         .addValue("lastCost", lastCost)
                         .addValue("standardCost", standardCost)
                         .addValue("updateBy", lastUpdateBy));

                Map<String, Object> preview = new LinkedHashMap<>();
                preview.put("itemSiteId", siteIdKey);
                preview.put("itemId", rows.isEmpty() ? null : getLong(rows.get(rows.size() - 1), "item_id"));
                preview.put("itemCode", rows.isEmpty() ? null : getString(rows.get(rows.size() - 1), "item_code"));
                preview.put("itemName", rows.isEmpty() ? null : getString(rows.get(rows.size() - 1), "item_name"));
                preview.put("siteId", rows.isEmpty() ? null : getLong(rows.get(rows.size() - 1), "site_id"));
                preview.put("siteCode", rows.isEmpty() ? null : getString(rows.get(rows.size() - 1), "site_code"));
                preview.put("siteName", rows.isEmpty() ? null : getString(rows.get(rows.size() - 1), "site_name"));
                preview.put("onHandAfterReplay", onHand);
                preview.put("inventoryAmountAfterReplay", runningTotalAmount);
                preview.put("availablePreserved", recordedFinalAvailable);
                preview.put("averageCostBefore", recordedFinalAverageCost);
                preview.put("averageCostAfter", averageCost);
                preview.put("difference", averageCost.subtract(recordedFinalAverageCost));
                preview.put("lastOutboundCost", lastOutboundCost);
                preview.put("historyDifferenceCount", historyDifferenceCount);
                preview.put("historyDifferencesTruncated", maxDifferenceDetails > 0
                        && historyDifferenceCount > historyDifferences.size());
                preview.put("firstDifference", historyDifferences.isEmpty() ? null : historyDifferences.get(0));
                preview.put("historyDifferences", historyDifferences);
                preview.put("replayErrorCount", replayErrors.size());
                preview.put("replayErrors", replayErrors);
                preview.put("availabilityRepairCount", availabilityRepairCount);
                preview.put("availabilityRepairs", availabilityRepairs);
                previews.add(preview);

                if (!isCheckOnly && siteRecalcUpdates.size() >= 1000) {
                    writeReplayBatch(siteTable, updateSiteSql, siteRecalcUpdates, companyId, false, workspaceLocked);
                    siteRecalcUpdates.clear();
                }
            }

            // 3. Thực thi cập nhật nốt các phần dư còn lại
            if (!isCheckOnly) {
                if (!siteRecalcUpdates.isEmpty()) {
                    writeReplayBatch(siteTable, updateSiteSql, siteRecalcUpdates, companyId, false, workspaceLocked);
                    siteRecalcUpdates.clear();
                }

                if (!siteHistoryRecalcUpdates.isEmpty()) {
                    writeReplayBatch(historyTable, updateHistSql, siteHistoryRecalcUpdates,
                            companyId, true, workspaceLocked);
                    siteHistoryRecalcUpdates.clear();
                }
            }

            Map<String, Object> result = new HashMap<>();
            result.put("status", "success");
            result.put("checkOnly", isCheckOnly);
            result.put("targetSiteTable", siteTable);
            result.put("targetHistoryTable", historyTable);
            result.put("pricingScope", companyPricing ? "COMPANY" : "SITE");
            result.put("deactivatedOrphanRows", deactivatedOrphanRows);
            result.put("deactivatedDraftRows", deactivatedDraftRows);
            result.put("totalSitesProcessed", siteHistoryMap.size());
            result.put("totalHistoryRowsProcessed", totalProcessedRows);
            result.put("previews", previews);
            List<Map<String, Object>> validationErrors = previews.stream()
                    .flatMap(preview -> {
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> historyErrors = (List<Map<String, Object>>) preview
                                .getOrDefault("historyDifferences", Collections.emptyList());
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> replayErrors = (List<Map<String, Object>>) preview
                                .getOrDefault("replayErrors", Collections.emptyList());
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> availabilityRepairs = (List<Map<String, Object>>) preview
                                .getOrDefault("availabilityRepairs", Collections.emptyList());
                        return java.util.stream.Stream.concat(
                                java.util.stream.Stream.concat(historyErrors.stream(), replayErrors.stream()),
                                availabilityRepairs.stream());
                    })
                    .limit(maxDifferenceDetails == 0 ? Long.MAX_VALUE : maxDifferenceDetails)
                    .toList();
            result.put("totalValidationErrors", previews.stream()
                    .mapToInt(preview -> ((Number) preview.getOrDefault("historyDifferenceCount", 0)).intValue()
                            + ((Number) preview.getOrDefault("replayErrorCount", 0)).intValue()
                            + ((Number) preview.getOrDefault("availabilityRepairCount", 0)).intValue())
                    .sum());
            result.put("totalAvailabilityRepairs", totalAvailabilityRepairs);
            result.put("validationErrors", validationErrors);
            result.put("targetTable", migrateTarget ? "migrate" : "prod");
            result.put("workspaceValidation", validateWorkspace(context, request,
                    Set.of(InventoryV2RebuildService.ITEM_SITE)));
            result.put("message", isCheckOnly
                    ? "Dry run WAC recalculation completed successfully."
                    : "WAC recalculation, cancellation pairing, old data cleanup, and database updates completed successfully.");

            return result;
        } finally {
            syncLock.unlock();
            releaseValuationLock(distributedLock);
        }
    }

    // The business check remains read-only. A regular transaction is required so
    // the isolated V2 table structure can be bootstrapped on first use.
    @Transactional(rollbackFor = Exception.class)
    */
    private Map<String, Object> replayHistory(RequestContext context, WacRecalculateRequest request,
                                             boolean workspaceLocked) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required for recalculate-wac-history operation.");
        }
        request.normalizeTargetTable();
        String catalog = InventoryUnitConversionSql.loadCatalog(jdbcTemplate, mdCatalog, context);
        if (!workspaceLocked) {
            lockWorkspaceForWrite(context, request);
        }

        boolean isCheckOnly = Boolean.TRUE.equals(request.getCheck());
        BigDecimal differenceTolerance = request.getDifferenceTolerance() == null
                ? DEFAULT_DIFFERENCE_TOLERANCE
                : request.getDifferenceTolerance().abs();
        int maxDifferenceDetails = request.getMaxDifferenceDetails() == null
                ? 0
                : Math.max(request.getMaxDifferenceDetails(), 0);
        List<Long> siteIdsFilter = request.getSiteIds() != null ? request.getSiteIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<Long> itemIdsFilter = request.getItemIds() != null ? request.getItemIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<ItemSiteTarget> targets = validateTargets(request.getTargets());

        String[] targetTables = resolveTables(request);
        String siteTable = targetTables[0];
        String historyTable = targetTables[1];
        boolean migrateTarget = historyTable.startsWith("scm_inv_service.migrate_");

        // Migrate tables form an isolated workspace. It is safe to create its structure even for a
        // check-only request; production business data is never mutated here.
        if (!workspaceLocked && !checkTableExists(siteTable, migrateTarget)) {
            return buildTableNotFoundErrorResult(siteTable);
        }
        if (!workspaceLocked && !checkTableExists(historyTable, migrateTarget)) {
            return buildTableNotFoundErrorResult(historyTable);
        }
        boolean companyPricing = isCompanyPricing(context.getCompanyId());
        if (migrateTarget) {
            // A first check against a newly-created migrate workspace must not report a
            // misleading zero-row success. Seed the isolated workspace when empty;
            // check-only never forces a rebuild and never writes production tables.
            boolean forceRebuild = !isCheckOnly && Boolean.TRUE.equals(request.getRebuildFromHeader());
            ensureMigrateDataSeeded(siteTable, historyTable, forceRebuild,
                    context.getCompanyId(), companyPricing, context.getRequester(), catalog);
        }

        RLock distributedLock = workspaceLocked ? null : acquireValuationLock(context.getCompanyId());
        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            String requester = context.getRequester();
            String itemSiteJoin = companyPricing
                    ? "item_site.site_id = 0"
                    : "item_site.site_id = it.site_id";

            int deactivatedOrphanRows = 0;
            int deactivatedDraftRows = 0;

            if (!isCheckOnly) {
                // 0. Dọn dẹp dữ liệu lịch sử mồ côi / rác trước khi tính toán
                String deactivateOrphanSql = String.format("""
                    UPDATE %s
                    SET status = 0, update_by = :requester, modified_date = NOW(),
                        version = COALESCE(version, 0) + 1
                    WHERE company_id = :companyId AND status = 1 AND inv_header_id IS NOT NULL
                      AND inv_header_id NOT IN (SELECT id FROM scm_inv_service.inv_header WHERE company_id = :companyId)
                    """, historyTable);
                deactivatedOrphanRows = jdbcTemplate.update(deactivateOrphanSql, Map.of("companyId", companyId, "requester", requester));

                String deactivateDraftSql = String.format("""
                    UPDATE %s
                    SET status = 0, update_by = :requester, modified_date = NOW(),
                        version = COALESCE(version, 0) + 1
                    WHERE company_id = :companyId AND status = 1 AND inv_header_id IS NOT NULL
                      AND inv_header_id IN (SELECT id FROM scm_inv_service.inv_header WHERE company_id = :companyId AND status = 5)
                    """, historyTable);
                deactivatedDraftRows = jdbcTemplate.update(deactivateDraftSql, Map.of("companyId", companyId, "requester", requester));
            }

            // 1. Tính toán giá trung bình nhập cho từng (inv_header_id, item_site_id) từ inv_transaction (GR%)
            StringBuilder txCostSql = new StringBuilder("""
                SELECT it.inv_header_id, it.id AS inv_transaction_id, item_site.id AS item_site_id,
                       SUM(CASE
                           WHEN COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(item_site.unit), '') THEN COALESCE(it.quantity, 0)
                                    WHEN LOWER(it.base_unit)=LOWER(item_site.unit) AND it.base_quantity>0
                                    AND EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                    THEN it.base_quantity
                           WHEN direct_exchange.rate > 0 THEN COALESCE(it.quantity, 0) * direct_exchange.rate
                           WHEN reverse_exchange.rate > 0 THEN COALESCE(it.quantity, 0) / reverse_exchange.rate
                           ELSE NULL
                       END) AS total_qty,
                       SUM(CASE WHEN COALESCE(LOWER(it.unit), '') <> COALESCE(LOWER(item_site.unit), '')
                                    AND direct_exchange.rate IS NULL AND reverse_exchange.rate IS NULL
                                    AND NOT EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                THEN 1 ELSE 0 END) AS missing_conversion_count,
                       SUM(CASE
                           -- GI-RET và ADJ-OUT đích danh phải giảm giá trị tồn
                           -- theo snapshot giá gốc của các lớp lô, không theo giá
                           -- trình bày/giá thủ công trên inv_transaction.
                           WHEN UPPER(COALESCE(ih.transaction,'')) = 'GI-RET'
                             OR UPPER(COALESCE(ih.trans_type,'')) = 'GI-RET'
                             OR ((UPPER(COALESCE(ih.transaction,'')) = 'ADJ-OUT'
                                  OR UPPER(COALESCE(ih.trans_type,'')) = 'ADJ-OUT')
                                 AND UPPER(COALESCE(it.pricing_method,item.pricing_method,''))
                                     = 'MANUAL_SPECIFIC_COST')
                           THEN (SELECT SUM(COALESCE(lt.quantity,0)
                                                   * COALESCE(lt.unit_cost_at_time,lt.unit_cost))
                                 FROM scm_inv_service.lot_transaction lt
                                 WHERE lt.company_id=it.company_id
                                   AND lt.inv_transaction_id=it.id AND lt.status<>0)
                           ELSE COALESCE(it.total_amount,0)
                       END) AS total_amount,
                       SUM(CASE
                           WHEN (UPPER(COALESCE(ih.transaction,'')) = 'GI-RET'
                              OR UPPER(COALESCE(ih.trans_type,'')) = 'GI-RET'
                              OR ((UPPER(COALESCE(ih.transaction,'')) = 'ADJ-OUT'
                                   OR UPPER(COALESCE(ih.trans_type,'')) = 'ADJ-OUT')
                                  AND UPPER(COALESCE(it.pricing_method,item.pricing_method,''))
                                      = 'MANUAL_SPECIFIC_COST'))
                            AND (NOT EXISTS (
                                    SELECT 1 FROM scm_inv_service.lot_transaction lt
                                    WHERE lt.company_id=it.company_id
                                      AND lt.inv_transaction_id=it.id AND lt.status<>0)
                              OR EXISTS (
                                    SELECT 1 FROM scm_inv_service.lot_transaction lt
                                    WHERE lt.company_id=it.company_id
                                      AND lt.inv_transaction_id=it.id AND lt.status<>0
                                      AND COALESCE(lt.unit_cost_at_time,lt.unit_cost) IS NULL))
                           THEN 1 ELSE 0
                       END) AS missing_inventory_cost_count
                FROM scm_inv_service.inv_transaction it
                JOIN scm_inv_service.inv_header ih ON it.inv_header_id = ih.id
                JOIN md_items item
                  ON item.company_id=it.company_id AND item.id=it.item_id
                JOIN %s item_site ON item_site.company_id = it.company_id
                    AND %s AND item_site.item_id = it.item_id
                LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                    WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                      AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(item_site.unit)
                    ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                    WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                      AND LOWER(exchange.from_unit) = LOWER(item_site.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                    ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                WHERE it.company_id = :companyId
                  AND (
                       ih.transaction LIKE 'GR%%'
                    OR UPPER(COALESCE(ih.transaction, '')) IN ('INV-GR', 'SR', 'ADJ-IN', 'ADJ-OUT', 'GI-RET')
                    OR UPPER(COALESCE(ih.trans_type, '')) IN ('INV-GR', 'SR', 'ADJ-IN', 'ADJ-OUT', 'GI-RET')
                  )
                  AND ih.status = 1
                  AND it.status <> 0
                """.formatted(siteTable, itemSiteJoin));

            Map<String, Object> txParams = new HashMap<>();
            txParams.put("companyId", companyId);
            txParams.put("mdItems", catalog);

            if (!targets.isEmpty()) {
                appendTargetFilter(txCostSql, txParams, targets, "it.site_id", "it.item_id", companyPricing);
            } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
                txCostSql.append(" AND it.site_id IN (:siteIds)");
                txParams.put("siteIds", siteIdsFilter);
            }
            if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
                txCostSql.append(" AND it.item_id IN (:itemIds)");
                txParams.put("itemIds", itemIdsFilter);
            }

            txCostSql.append(" GROUP BY it.inv_header_id, it.id, item_site.id");
            List<Map<String, Object>> txCosts = jdbcTemplate.queryForList(
                    InventoryUnitConversionSql.withCatalogEvidence(txCostSql.toString()), txParams);

            Map<String, BigDecimal> txCostMap = new HashMap<>();
            Map<String, BigDecimal> txQuantityMap = new HashMap<>();
            Map<String, BigDecimal> txAmountMap = new HashMap<>();
            Map<String, BigDecimal> costQuantityByHeaderSite = new HashMap<>();
            Map<String, BigDecimal> adjustmentQuantityByTransaction = new HashMap<>();
            Map<String, BigDecimal> adjustmentAmountByTransaction = new HashMap<>();
            for (Map<String, Object> tc : txCosts) {
                Long headerId = getLong(tc, "inv_header_id");
                Long itemSiteId = getLong(tc, "item_site_id");
                BigDecimal totalQty = getBigDecimal(tc, "total_qty");
                BigDecimal totalAmount = getBigDecimal(tc, "total_amount");
                Long missingConversionCount = getLong(tc, "missing_conversion_count");
                Long missingInventoryCostCount = getLong(tc, "missing_inventory_cost_count");

                if (missingConversionCount != null && missingConversionCount > 0) {
                    throw new IllegalStateException("Missing unit conversion for header/itemSite " + headerId + "/" + itemSiteId);
                }
                if (missingInventoryCostCount != null && missingInventoryCostCount > 0) {
                    throw new IllegalStateException("Missing original lot cost for GI-RET/MANUAL_SPECIFIC_COST "
                            + "ADJ-OUT header/itemSite " + headerId + "/" + itemSiteId);
                }

                BigDecimal weightedCost = BigDecimal.ZERO;
                if (totalQty != null && totalQty.compareTo(BigDecimal.ZERO) > 0 && totalAmount != null) {
                    weightedCost = totalAmount.divide(totalQty, MigrationConstants.DECIMAL_CONTEXT);
                }

                if (headerId != null && itemSiteId != null) {
                    String transactionKey = headerId + "_" + itemSiteId;
                    BigDecimal quantity = costQuantityByHeaderSite.merge(transactionKey, nvl(totalQty), BigDecimal::add);
                    BigDecimal amount = txAmountMap.merge(transactionKey, nvl(totalAmount), BigDecimal::add);
                    txCostMap.put(transactionKey, quantity.signum() > 0
                            ? amount.divide(quantity, MigrationConstants.DECIMAL_CONTEXT) : weightedCost);
                    Long transactionId = getLong(tc, "inv_transaction_id");
                    if (transactionId != null) {
                        String movementKey = transactionKey + "_" + transactionId;
                        adjustmentQuantityByTransaction.put(movementKey, nvl(totalQty));
                        adjustmentAmountByTransaction.put(movementKey, nvl(totalAmount));
                    }
                }
            }

            // TRANSFER target receives the immutable inventory-cost snapshot carried by each
            // inv_transaction's TARGET lots. Keep both per-transaction and header/site rollups:
            // runtime history is per transaction, while legacy/rebuilt history may aggregate rows.
            String transferSiteJoin = companyPricing ? "transfer_site.site_id = 0" : "transfer_site.site_id = lt.site_id";
            StringBuilder transferCostSql = new StringBuilder("""
                    SELECT lt.inv_header_id, lt.inv_transaction_id,
                           transfer_site.id AS item_site_id,
                           SUM(COALESCE(lt.quantity,0)) AS total_qty,
                           SUM(COALESCE(lt.quantity,0)
                               * COALESCE(lt.unit_cost_at_time,lt.unit_cost)) AS total_amount,
                           COUNT(*) FILTER (WHERE COALESCE(lt.unit_cost_at_time,lt.unit_cost) IS NULL)
                               AS missing_cost_count,
                           COUNT(*) FILTER (WHERE COALESCE(lt.unit_cost_at_time,lt.unit_cost)<0)
                               AS negative_cost_count
                    FROM scm_inv_service.lot_transaction lt
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id=lt.company_id AND ih.id=lt.inv_header_id
                    JOIN %s transfer_site ON transfer_site.company_id=lt.company_id
                      AND %s AND transfer_site.item_id=lt.item_id
                    WHERE lt.company_id=:companyId AND lt.status<>0 AND ih.status=1
                      AND ih.transaction LIKE 'TRANSFER%%'
                      AND LOWER(COALESCE(lt.ref_type,''))='target'
                    """.formatted(siteTable, transferSiteJoin));
            Map<String, Object> transferCostParams = new HashMap<>();
            transferCostParams.put("companyId", companyId);
            if (!targets.isEmpty()) {
                appendTargetFilter(transferCostSql, transferCostParams, targets,
                        "lt.site_id", "lt.item_id", companyPricing);
            } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
                transferCostSql.append(" AND lt.site_id IN (:siteIds)");
                transferCostParams.put("siteIds", siteIdsFilter);
            }
            if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
                transferCostSql.append(" AND lt.item_id IN (:itemIds)");
                transferCostParams.put("itemIds", itemIdsFilter);
            }
            transferCostSql.append(" GROUP BY lt.inv_header_id, lt.inv_transaction_id, transfer_site.id");
            List<Map<String, Object>> transferCosts = jdbcTemplate.queryForList(
                    transferCostSql.toString(), transferCostParams);
            Map<String, BigDecimal> transferCostByTransactionMap = new HashMap<>();
            Map<String, BigDecimal> transferQuantityByHeaderSite = new HashMap<>();
            Map<String, BigDecimal> transferAmountByHeaderSite = new HashMap<>();
            for (Map<String, Object> transferCost : transferCosts) {
                Long headerId = getLong(transferCost, "inv_header_id");
                Long transactionId = getLong(transferCost, "inv_transaction_id");
                Long itemSiteId = getLong(transferCost, "item_site_id");
                BigDecimal totalQty = nvl(getBigDecimal(transferCost, "total_qty"));
                BigDecimal totalAmount = nvl(getBigDecimal(transferCost, "total_amount"));
                Long missingCostCount = getLong(transferCost, "missing_cost_count");
                Long negativeCostCount = getLong(transferCost, "negative_cost_count");
                if (missingCostCount != null && missingCostCount > 0) {
                    throw new IllegalStateException("Missing inventory cost snapshot for TRANSFER "
                            + "header/transaction/itemSite " + headerId + "/" + transactionId + "/" + itemSiteId);
                }
                if (negativeCostCount != null && negativeCostCount > 0) {
                    throw new IllegalStateException("Negative inventory cost snapshot for TRANSFER "
                            + "header/transaction/itemSite " + headerId + "/" + transactionId + "/" + itemSiteId);
                }
                if (headerId == null || itemSiteId == null
                        || totalQty.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalStateException("Invalid TARGET lot quantity for TRANSFER "
                            + "header/transaction/itemSite " + headerId + "/" + transactionId + "/" + itemSiteId);
                }
                BigDecimal unitCost = totalAmount.divide(totalQty, MigrationConstants.DECIMAL_CONTEXT);
                if (transactionId != null) {
                    transferCostByTransactionMap.put(
                            headerId + "_" + itemSiteId + "_" + transactionId, unitCost);
                }
                String headerSiteKey = headerId + "_" + itemSiteId;
                transferQuantityByHeaderSite.merge(headerSiteKey, totalQty, BigDecimal::add);
                transferAmountByHeaderSite.merge(headerSiteKey, totalAmount, BigDecimal::add);
            }
            transferQuantityByHeaderSite.forEach((key, quantity) -> {
                if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalStateException(
                            "Invalid aggregated TARGET lot quantity for TRANSFER " + key);
                }
                txCostMap.put(key, transferAmountByHeaderSite.getOrDefault(key, BigDecimal.ZERO)
                        .divide(quantity, MigrationConstants.DECIMAL_CONTEXT));
            });

            // 1.2 Lập map danh sách inv_transaction.id cho từng (inv_header_id, site_id)
            StringBuilder txListSql = new StringBuilder("""
                SELECT it.id, it.inv_header_id, item_site.id AS item_site_id,
                       CASE
                           WHEN COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(item_site.unit), '') THEN it.quantity
                                    WHEN LOWER(it.base_unit)=LOWER(item_site.unit) AND it.base_quantity>0
                                    AND EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                    THEN it.base_quantity
                           WHEN direct_exchange.rate > 0 THEN it.quantity * direct_exchange.rate
                           WHEN reverse_exchange.rate > 0 THEN it.quantity / reverse_exchange.rate
                           ELSE NULL
                       END AS converted_quantity
                FROM scm_inv_service.inv_transaction it
                JOIN %s item_site ON item_site.company_id = it.company_id
                    AND %s AND item_site.item_id = it.item_id
                LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                    WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                      AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(item_site.unit)
                    ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                    WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                      AND LOWER(exchange.from_unit) = LOWER(item_site.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                    ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                WHERE it.company_id = :companyId
                  AND it.status <> 0
                """.formatted(siteTable, itemSiteJoin));
            Map<String, Object> txListParams = new HashMap<>();
            txListParams.put("companyId", companyId);
            txListParams.put("mdItems", catalog);
            if (!targets.isEmpty()) {
                appendTargetFilter(txListSql, txListParams, targets, "it.site_id", "it.item_id", companyPricing);
            } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
                txListSql.append(" AND it.site_id IN (:siteIds)");
                txListParams.put("siteIds", siteIdsFilter);
            }
            if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
                txListSql.append(" AND it.item_id IN (:itemIds)");
                txListParams.put("itemIds", itemIdsFilter);
            }
            List<Map<String, Object>> txListRows = jdbcTemplate.queryForList(
                    InventoryUnitConversionSql.withCatalogEvidence(txListSql.toString()), txListParams);
            Map<String, List<Long>> headerSiteTxIdsMap = new HashMap<>();
            for (Map<String, Object> txRow : txListRows) {
                Long hId = getLong(txRow, "inv_header_id");
                Long sId = getLong(txRow, "item_site_id");
                Long txId = getLong(txRow, "id");
                BigDecimal convertedQuantity = getBigDecimal(txRow, "converted_quantity");
                if (hId != null && sId != null && txId != null) {
                    if (convertedQuantity == null) {
                        throw new IllegalStateException("Missing unit conversion for inventory transaction " + txId);
                    }
                    String transactionKey = hId + "_" + sId;
                    headerSiteTxIdsMap.computeIfAbsent(transactionKey, k -> new ArrayList<>()).add(txId);
                    txQuantityMap.merge(transactionKey, convertedQuantity, BigDecimal::add);
                }
            }

            // 2. Truy vấn danh sách item_site_history và inv_header kèm theo thông tin Audit, Header Status & ref_type
            StringBuilder historySql = new StringBuilder(String.format("""
                SELECT ish.id, ish.item_site_id, ish.item_id, ish.site_id, ish.inv_header_id,
                       ish.quantity, ish.available AS recorded_available,
                       ish.average_cost AS recorded_average_cost,
                       ish.command, ish.action, ish.unit,
                       ish.transaction_ids AS ish_transaction_ids,
                       ish.create_by AS ish_create_by, ish.create_date AS ish_create_date,
                       ish.update_by AS ish_update_by, ish.modified_date AS ish_modified_date,
                       ih.transaction AS header_transaction, ih.code AS header_code, ih.ref_code AS header_ref_code, ih.ref_type AS header_ref_type,
                       ih.trans_type AS header_trans_type,
                       ih.status AS header_status, ih.canceled AS header_canceled, ih.trans_date AS header_trans_date,
                       ih.create_by AS header_create_by, ih.create_date AS header_create_date,
                       ih.update_by AS header_update_by, ih.modified_date AS header_modified_date
                FROM %s ish
                LEFT JOIN scm_inv_service.inv_header ih ON ish.inv_header_id = ih.id
                WHERE ish.company_id = :companyId AND ish.status = 1
                  AND ih.status = 1
                """, historyTable));

            Map<String, Object> histParams = new HashMap<>();
            histParams.put("companyId", companyId);

            if (!targets.isEmpty()) {
                appendTargetFilter(historySql, histParams, targets, "ish.site_id", "ish.item_id", companyPricing);
            } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
                historySql.append(" AND ish.site_id IN (:siteIds)");
                histParams.put("siteIds", siteIdsFilter);
            }
            if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
                historySql.append(" AND ish.item_id IN (:itemIds)");
                histParams.put("itemIds", itemIdsFilter);
            }

            // Dữ liệu migrate thường chỉ có ngày nghiệp vụ (00:00:00), còn create_date là
            // thời điểm migrate nên không thể dùng để quyết định GR hay GI xảy ra trước.
            // Trong cùng một ngày phải nạp toàn bộ chuyển động tăng trước chuyển động giảm;
            // nhờ đó phiếu xuất cuối ngày nhìn thấy đủ các phiếu nhập của chính ngày đó.
            historySql.append(" ORDER BY ish.item_site_id, "
                    + "CASE WHEN ih.trans_date IS NOT NULL AND ish.create_date > ih.trans_date + INTERVAL '1 day' "
                    + "THEN ish.create_date ELSE CAST(COALESCE(ih.trans_date, ish.create_date) AS date) END ASC, "
                    + "CASE "
                    + "WHEN (ih.transaction LIKE 'GR%' "
                    + "   OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GR','SR','ADJ-IN') "
                    + "   OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GR','SR','ADJ-IN')) "
                    + "  THEN CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL' THEN 1 ELSE 0 END "
                    + "WHEN (ih.transaction LIKE 'GI%' "
                    + "   OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GI','SI','ADJ-OUT') "
                    + "   OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GI','SI','ADJ-OUT','GI-RET')) "
                    + "  THEN CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL' THEN 0 ELSE 1 END "
                    + "WHEN UPPER(COALESCE(ish.command,'')) = 'INCREASE' THEN 0 ELSE 1 END ASC, "
                    + "CASE WHEN ih.trans_date IS NOT NULL AND ish.create_date > ih.trans_date + INTERVAL '1 day' "
                    + "THEN ish.create_date ELSE COALESCE(ih.trans_date, ish.create_date) END ASC, "
                    + "COALESCE(ih.create_date, ish.create_date) ASC, ih.id ASC, ish.id ASC");
            List<Map<String, Object>> histories = mdCatalog.enrichCatalogMaps(context,
                    jdbcTemplate.queryForList(historySql.toString(), histParams));

            Map<String, Long> headerCodeToIdMap = new HashMap<>();
            Map<Long, List<Map<String, Object>>> siteHistoryMap = new LinkedHashMap<>();
            for (Map<String, Object> hist : histories) {
                String hCode = getString(hist, "header_code");
                Long hId = getLong(hist, "inv_header_id");
                if (hCode != null && hId != null) {
                    headerCodeToIdMap.put(hCode, hId);
                }

                Long siteIdKey = getLong(hist, "item_site_id");
                if (siteIdKey != null) {
                    siteHistoryMap.computeIfAbsent(siteIdKey, k -> new ArrayList<>()).add(hist);
                }
            }

            String updateSiteSql = String.format("""
                    UPDATE %s
                    SET available = CASE WHEN :writeAvailable THEN :available ELSE available END,
                        average_cost = :averageCost,
                        last_cost = :lastCost,
                        standard_cost = :standardCost,
                        update_by = :updateBy,
                        modified_date = NOW(),
                        version = COALESCE(version, 0) + 1
                    WHERE id = :id
                    """, siteTable);

            String updateHistSql = String.format("""
                    UPDATE %s
                    SET available = CASE WHEN :writeAvailable THEN :available ELSE available END,
                        average_cost = :averageCost,
                        last_cost = :lastCost,
                        standard_cost = :standardCost,
                        command = :command,
                        old_data = :oldData,
                        transaction_ids = :transactionIds,
                        create_by = :createBy,
                        create_date = :createDate,
                        update_by = :updateBy,
                        modified_date = :modifiedDate,
                        version = COALESCE(version, 0) + 1
                    WHERE id = :id
                    """, historyTable);

            List<MapSqlParameterSource> siteRecalcUpdates = new ArrayList<>();
            List<MapSqlParameterSource> siteHistoryRecalcUpdates = new ArrayList<>();
            List<Map<String, Object>> previews = new ArrayList<>();
            Map<String, BigDecimal> replayedMovementCostMap = new HashMap<>();
            int totalProcessedRows = 0;
            int totalAvailabilityRepairs = 0;

            for (Map.Entry<Long, List<Map<String, Object>>> entry : siteHistoryMap.entrySet()) {
                Long siteIdKey = entry.getKey();
                List<Map<String, Object>> rows = entry.getValue();
                Set<Long> neutralTransferHeaderIds = findNeutralTransferHeaderIds(rows);

                BigDecimal onHand = BigDecimal.ZERO;
                BigDecimal runningTotalAmount = BigDecimal.ZERO;
                BigDecimal averageCost = BigDecimal.ZERO;
                BigDecimal lastCost = BigDecimal.ZERO;
                BigDecimal standardCost = BigDecimal.ZERO;

                String lastUpdateBy = requester;
                BigDecimal previousRecordedAvailable = BigDecimal.ZERO;
                BigDecimal recordedFinalAvailable = BigDecimal.ZERO;
                BigDecimal recordedFinalAverageCost = BigDecimal.ZERO;
                BigDecimal lastOutboundCost = null;
                List<Map<String, Object>> historyDifferences = new ArrayList<>();
                int historyDifferenceCount = 0;
                List<Map<String, Object>> replayErrors = new ArrayList<>();
                List<Map<String, Object>> availabilityRepairs = new ArrayList<>();
                int availabilityRepairCount = 0;
                boolean rebuildSiteAvailable = false;
                long lastHistoryCreateMillis = Long.MIN_VALUE;

                for (Map<String, Object> row : rows) {
                    Long histId = getLong(row, "id");
                    Long headerId = getLong(row, "inv_header_id");
                    String headerTx = getString(row, "header_transaction");
                    String headerTransType = getString(row, "header_trans_type");
                    String headerCode = getString(row, "header_code");
                    String headerRefCode = getString(row, "header_ref_code");
                    String headerRefType = getString(row, "header_ref_type");
                    BigDecimal qty = getBigDecimal(row, "quantity");
                    BigDecimal rawRecordedAvailable = getBigDecimal(row, "recorded_available");
                    boolean missingRecordedAvailable = rawRecordedAvailable == null;
                    BigDecimal rowRecordedAvailable = nvl(rawRecordedAvailable);
                    BigDecimal rowRecordedAverageCost = nvl(getBigDecimal(row, "recorded_average_cost"));
                    String cmd = getString(row, "command");

                    Boolean headerCanceled = getBoolean(row, "header_canceled");
                    boolean isHeaderCanceled = Boolean.TRUE.equals(headerCanceled);
                    boolean isDocCancel = REF_TYPE_DOC_CANCEL.equalsIgnoreCase(headerRefType);
                    boolean isAdjustment = isAdjustmentTransaction(headerTx, headerTransType);
                    boolean isGiReturn = isGiReturnTransaction(headerTx, headerTransType);
                    boolean isTransfer = isTransferTransaction(headerTx);
                    boolean isNeutralTransfer = isTransfer
                            && neutralTransferHeaderIds.contains(headerId);

                    List<Long> movementTransactionIds = parseTransactionIds(
                            row.get("ish_transaction_ids"));
                    if (movementTransactionIds.isEmpty()) {
                        movementTransactionIds = headerSiteTxIdsMap.getOrDefault(
                                headerId + "_" + siteIdKey, Collections.emptyList());
                    }

                    cmd = resolveMovementCommand(
                            cmd, headerTx, headerTransType,
                            isDocCancel || isHeaderCanceled);

                    // Xử lý kế thừa dữ liệu Audit
                    String origCreateBy = getString(row, "header_create_by");
                    if (origCreateBy == null || origCreateBy.isBlank()) origCreateBy = getString(row, "ish_create_by");
                    if (origCreateBy == null || origCreateBy.isBlank()) origCreateBy = "system";
                    if (migrateTarget) origCreateBy = "system";

                    Object origCreateDateObj = row.get("header_trans_date");
                    if (origCreateDateObj == null) origCreateDateObj = row.get("header_create_date");
                    if (origCreateDateObj == null) origCreateDateObj = row.get("ish_create_date");
                    if (origCreateDateObj == null) origCreateDateObj = new Date();
                    long preferredCreateMillis = origCreateDateObj instanceof Date createDate
                            ? createDate.getTime()
                            : System.currentTimeMillis();
                    long normalizedCreateMillis = lastHistoryCreateMillis == Long.MIN_VALUE
                            ? preferredCreateMillis
                            : Math.max(preferredCreateMillis, lastHistoryCreateMillis + 1);
                    lastHistoryCreateMillis = normalizedCreateMillis;
                    origCreateDateObj = new java.sql.Timestamp(normalizedCreateMillis);

                    String origUpdateBy = migrateTarget ? "system" : requester;

                    lastUpdateBy = origUpdateBy;

                    // TRANSFER V2 đã ghi một history theo từng inv_transaction. Không
                    // dùng tổng quantity của cả header cho từng dòng, nếu không phiếu
                    // có nhiều transaction cùng item/site sẽ bị nhân số lượng khi replay.
                    BigDecimal q = isTransfer
                            ? nvl(qty)
                            : txQuantityMap.getOrDefault(headerId + "_" + siteIdKey, nvl(qty));
                    if (isAdjustment) {
                        q = q.abs();
                    }

                    // Tra cứu đơn giá của giao dịch: nếu là phiếu hủy (DOCUMENT-CANCEL / ref_code) thì lấy đơn giá từ phiếu gốc
                    Long targetHeaderId = headerId;
                    if (isDocCancel && headerRefCode != null && headerCodeToIdMap.containsKey(headerRefCode)) {
                        targetHeaderId = headerCodeToIdMap.get(headerRefCode);
                    }
                    String costKey = targetHeaderId + "_" + siteIdKey;
                    BigDecimal itemCost;
                    if (isTransfer && movementTransactionIds.size() == 1) {
                        itemCost = transferCostByTransactionMap.get(
                                targetHeaderId + "_" + siteIdKey + "_"
                                        + movementTransactionIds.getFirst());
                        if (itemCost == null) itemCost = txCostMap.get(costKey);
                    } else {
                        itemCost = replayedMovementCostMap.getOrDefault(
                                costKey, txCostMap.get(costKey));
                    }
                    BigDecimal c = nvl(itemCost);
                    BigDecimal transactionAmount = txAmountMap.get(costKey);
                    // AUDIT có thể có nhiều nguồn kiểm kê trong một phiếu. History chỉ
                    // nhận lượng/tiền của transaction_ids của nó; tổng header là fallback
                    // cho history legacy không có liên kết từng transaction.
                    if (isAdjustment && !movementTransactionIds.isEmpty()) {
                        String movementPrefix = headerId + "_" + siteIdKey + "_";
                        if (movementTransactionIds.stream().distinct()
                                .allMatch(id -> adjustmentAmountByTransaction.containsKey(movementPrefix + id))) {
                            q = movementTransactionIds.stream().distinct()
                                    .map(id -> adjustmentQuantityByTransaction.get(movementPrefix + id))
                                    .reduce(BigDecimal.ZERO, BigDecimal::add).abs();
                            transactionAmount = movementTransactionIds.stream().distinct()
                                    .map(id -> adjustmentAmountByTransaction.get(movementPrefix + id))
                                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                            c = q.signum() > 0
                                    ? transactionAmount.abs().divide(q, MigrationConstants.DECIMAL_CONTEXT)
                                    : transactionAmount.abs();
                        }
                    }
                    if (isAdjustment && q.compareTo(BigDecimal.ZERO) == 0 && transactionAmount != null) {
                        c = transactionAmount.abs();
                    }

                    // Nguồn TRANSFER là một movement xuất: chỉ giảm số lượng/giá trị
                    // theo WAC hiện tại, tuyệt đối không tính lại averageCost nguồn.
                    // Khi hai vế nằm cùng pricing bucket, cả INCREASE và DECREASE dùng
                    // chính WAC đang chạy để movement trung hòa hoàn toàn.
                    boolean isTransferDecrease = isTransfer
                            && CMD_DECREASE.equalsIgnoreCase(cmd);
                    if (isNeutralTransfer || isTransferDecrease
                            || (CMD_DECREASE.equalsIgnoreCase(cmd) && !isDocCancel
                            && !isHeaderCanceled && !isAdjustment && !isGiReturn)) {
                        c = averageCost;
                    }
                    replayedMovementCostMap.put(headerId + "_" + siteIdKey, c);

                    Map<String, Object> oldSiteData = new HashMap<>();
                    oldSiteData.put("id", siteIdKey);
                    oldSiteData.put("available", previousRecordedAvailable);
                    oldSiteData.put("onHand", onHand);
                    oldSiteData.put("lastCost", lastCost);
                    oldSiteData.put("averageCost", averageCost);
                    oldSiteData.put("standardCost", standardCost);
                    String oldDataJson = toJson(oldSiteData);

                    // Xử lý danh sách transaction_ids cho bản ghi lịch sử
                    String origTxIds = getString(row, "ish_transaction_ids");
                    if (origTxIds == null || origTxIds.isBlank()) {
                        origTxIds = toJson(movementTransactionIds);
                    }

                    // Kiểm tra phiếu bị hủy hoặc phiếu hoàn hủy qua ref_code và ref_type = 'DOCUMENT-CANCEL'
                    // 1. Nếu phiếu Nhập GR bị HỦY (INCREASE) mà không có dòng hoàn giảm (DECREASE): bỏ qua dòng INCREASE đơn lẻ
                    if (isHeaderCanceled && !isDocCancel && CMD_INCREASE.equalsIgnoreCase(cmd)) {
                        boolean hasDecreasePair = rows.stream().anyMatch(r ->
                                CMD_DECREASE.equalsIgnoreCase(getString(r, "command"))
                                        && headerCode != null
                                        && headerCode.equals(getString(r, "header_ref_code")));

                        if (!hasDecreasePair) {
                            continue;
                        }
                    }

                    // 2. Nếu phiếu Xuất GI bị HỦY (DECREASE) mà không có dòng hoàn tăng (INCREASE): bỏ qua dòng DECREASE đơn lẻ
                    if (isHeaderCanceled && !isDocCancel && !CMD_INCREASE.equalsIgnoreCase(cmd)) {
                        boolean hasIncreasePair = rows.stream().anyMatch(r ->
                                CMD_INCREASE.equalsIgnoreCase(getString(r, "command"))
                                        && headerCode != null
                                        && headerCode.equals(getString(r, "header_ref_code")));

                        if (!hasIncreasePair) {
                            continue;
                        }
                    }

                    BigDecimal onHandBefore = onHand;
                    BigDecimal averageCostBefore = averageCost;
                    BigDecimal deltaAmount = isAdjustment && transactionAmount != null
                            ? transactionAmount.abs()
                            : q.multiply(c);
                    boolean isIssueDecrease = CMD_DECREASE.equalsIgnoreCase(cmd)
                            && isOutboundTransaction(headerTx, headerTransType)
                            && !isDocCancel && !isHeaderCanceled
                            && !isGiReturn && !isAdjustment;

                    WacCalculator.State replayState = new WacCalculator.State(
                            onHand, runningTotalAmount, averageCost);
                    try {
                        if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                            replayState = WacCalculator.increaseAmount(replayState, q, deltaAmount);
                        } else if (isIssueDecrease || isTransferDecrease) {
                            replayState = WacCalculator.decrease(replayState, q, averageCost);
                        } else {
                            replayState = WacCalculator.decreaseAmount(replayState, q, deltaAmount);
                        }
                        // Runtime TRANSFER giữ nguyên averageCost nguồn kể cả khi đã
                        // chuyển hết số lượng. WacCalculator mặc định đóng bucket về 0,
                        // nên migrate phải phục hồi snapshot giá của vế xuất tại đây.
                        if (isTransferDecrease
                                && replayState.quantity().compareTo(BigDecimal.ZERO) == 0) {
                            replayState = new WacCalculator.State(
                                    BigDecimal.ZERO, BigDecimal.ZERO, averageCostBefore);
                        }
                    } catch (IllegalArgumentException e) {
                        String errorMessage = "Invalid WAC movement: itemSiteId=" + siteIdKey
                                + ", historyId=" + histId + ", headerId=" + headerId
                                + ", command=" + cmd + ", quantity=" + q + ", unitCost=" + c
                                + ", reason=" + e.getMessage();
                        if (!isCheckOnly) throw new IllegalStateException(errorMessage, e);
                        Map<String, Object> replayError = new LinkedHashMap<>();
                        replayError.put("type", "INVALID_WAC_MOVEMENT");
                        replayError.put("message", errorMessage);
                        replayError.put("historyId", histId);
                        replayError.put("invHeaderId", headerId);
                        replayError.put("headerCode", headerCode);
                        replayError.put("transactionIds", origTxIds);
                        replayErrors.add(replayError);
                        continue;
                    }
                    onHand = replayState.quantity();
                    runningTotalAmount = replayState.amount();
                    averageCost = replayState.averageCost();

                    if (CMD_INCREASE.equalsIgnoreCase(cmd) && !isTransfer) { // GR nhập hoặc hủy GI
                        if (c.compareTo(BigDecimal.ZERO) > 0) {
                            lastCost = c;
                            standardCost = c;
                        }
                    }

                    if (onHand.compareTo(BigDecimal.ZERO) < 0) {
                        String errorMessage = String.format(
                                "Negative physical stock while replaying history: itemSiteId=%s, historyId=%s, headerId=%s, onHand=%s",
                                siteIdKey, histId, headerId, onHand);
                        if (!isCheckOnly) {
                            throw new IllegalStateException(errorMessage);
                        }
                        Map<String, Object> replayError = new LinkedHashMap<>();
                        replayError.put("type", "NEGATIVE_PHYSICAL_STOCK");
                        replayError.put("message", errorMessage);
                        replayError.put("historyId", histId);
                        replayError.put("invHeaderId", headerId);
                        replayError.put("headerCode", headerCode);
                        replayError.put("transactionIds", origTxIds);
                        replayError.put("onHand", onHand);
                        replayErrors.add(replayError);
                    }

                    // Tính toán lại giá vốn trung bình WAC dựa trên tổng tiền tồn kho lũy kế và tổng tồn khả dụng còn lại
                    // A GI history row must retain the WAC used for that outbound movement.
                    // The master may reset to zero after the movement when physical stock is exhausted.
                    BigDecimal historyAverageCost = isIssueDecrease || isTransferDecrease
                            ? averageCostBefore : averageCost;
                    if (isIssueDecrease) {
                        lastOutboundCost = c;
                    }

                    // V2 phải phản ánh kết quả replay, không giữ available âm đã lưu sai ở nguồn.
                    // Nếu chính timeline replay âm thì luồng đã dừng ở kiểm tra phía trên; vì vậy chỉ
                    // sửa khi số lưu cũ âm nhưng số dư tính lại đã được chứng minh là không âm.
                    boolean repairNegativeStoredAvailable = migrateTarget
                            && rowRecordedAvailable.compareTo(BigDecimal.ZERO) < 0
                            && onHand.compareTo(BigDecimal.ZERO) >= 0;
                    boolean initializeRebuiltAvailable = migrateTarget
                            && missingRecordedAvailable;
                    boolean writeReplayedAvailable = initializeRebuiltAvailable
                            || repairNegativeStoredAvailable;
                    rebuildSiteAvailable |= writeReplayedAvailable;
                    if (repairNegativeStoredAvailable) {
                        availabilityRepairCount++;
                        totalAvailabilityRepairs++;
                        if (maxDifferenceDetails == 0 || availabilityRepairs.size() < maxDifferenceDetails) {
                            Map<String, Object> repair = new LinkedHashMap<>();
                            repair.put("type", "NEGATIVE_STORED_AVAILABLE");
                            repair.put("historyId", histId);
                            repair.put("invHeaderId", headerId);
                            repair.put("headerCode", headerCode);
                            repair.put("headerRefCode", headerRefCode);
                            repair.put("availableRecorded", rowRecordedAvailable);
                            repair.put("availableReplayed", onHand);
                            repair.put("quantity", q);
                            repair.put("transactionIds", origTxIds);
                            availabilityRepairs.add(repair);
                        }
                    }

                    BigDecimal historyDifference = historyAverageCost.subtract(rowRecordedAverageCost);
                    if (historyDifference.abs().compareTo(differenceTolerance) > 0) {
                        historyDifferenceCount++;
                        if (maxDifferenceDetails == 0 || historyDifferences.size() < maxDifferenceDetails) {
                            Map<String, Object> detail = new LinkedHashMap<>();
                            detail.put("historyId", histId);
                            detail.put("itemSiteId", siteIdKey);
                            detail.put("itemId", getLong(row, "item_id"));
                            detail.put("itemCode", getString(row, "item_code"));
                            detail.put("itemName", getString(row, "item_name"));
                            detail.put("siteId", getLong(row, "site_id"));
                            detail.put("siteCode", getString(row, "site_code"));
                            detail.put("siteName", getString(row, "site_name"));
                            detail.put("invHeaderId", headerId);
                            detail.put("headerCode", headerCode);
                            detail.put("headerTransaction", headerTx);
                            detail.put("headerTransType", headerTransType);
                            detail.put("headerStatus", getLong(row, "header_status"));
                            detail.put("headerCanceled", isHeaderCanceled);
                            detail.put("headerRefType", headerRefType);
                            detail.put("headerRefCode", headerRefCode);
                            detail.put("headerTransDate", row.get("header_trans_date"));
                            detail.put("headerCreateDate", row.get("header_create_date"));
                            detail.put("command", cmd);
                            detail.put("quantity", q);
                            detail.put("onHandBefore", onHandBefore);
                            detail.put("onHandAfter", onHand);
                            detail.put("averageCostBeforeMovement", averageCostBefore);
                            detail.put("averageCostRecorded", rowRecordedAverageCost);
                            detail.put("averageCostReplayed", historyAverageCost);
                            detail.put("difference", historyDifference);
                            detail.put("transactionIds", origTxIds);
                            historyDifferences.add(detail);
                        }
                    }

                    if (histId != null) {
                        siteHistoryRecalcUpdates.add(new MapSqlParameterSource()
                                .addValue("id", histId)
                                .addValue("averageCost", historyAverageCost)
                                .addValue("lastCost", lastCost)
                                .addValue("standardCost", standardCost)
                                .addValue("writeAvailable", writeReplayedAvailable)
                                .addValue("available", onHand)
                                .addValue("command", cmd)
                                .addValue("oldData", oldDataJson)
                             .addValue("transactionIds", origTxIds)
                             .addValue("createBy", origCreateBy)
                             .addValue("createDate", origCreateDateObj)
                             .addValue("updateBy", origUpdateBy)
                             .addValue("modifiedDate", nextHistoryModifiedDate()));
                        totalProcessedRows++;

                        if (!isCheckOnly && siteHistoryRecalcUpdates.size() >= 1000) {
                            writeReplayBatch(historyTable, updateHistSql, siteHistoryRecalcUpdates,
                                    companyId, true, workspaceLocked);
                            siteHistoryRecalcUpdates.clear();
                        }
                    }

                    // History vừa dựng/được sửa tồn phải nối snapshot bằng số đã replay,
                    // không mang available null/âm từ nguồn sang old_data của dòng kế tiếp.
                    previousRecordedAvailable = writeReplayedAvailable ? onHand : rowRecordedAvailable;
                    recordedFinalAvailable = rowRecordedAvailable;
                    recordedFinalAverageCost = rowRecordedAverageCost;
                }

                siteRecalcUpdates.add(new MapSqlParameterSource()
                        .addValue("id", siteIdKey)
                        .addValue("writeAvailable", rebuildSiteAvailable)
                        .addValue("available", onHand)
                        .addValue("averageCost", averageCost)
                         .addValue("lastCost", lastCost)
                         .addValue("standardCost", standardCost)
                         .addValue("updateBy", lastUpdateBy));

                Map<String, Object> preview = new LinkedHashMap<>();
                preview.put("itemSiteId", siteIdKey);
                preview.put("itemId", rows.isEmpty() ? null : getLong(rows.get(rows.size() - 1), "item_id"));
                preview.put("itemCode", rows.isEmpty() ? null : getString(rows.get(rows.size() - 1), "item_code"));
                preview.put("itemName", rows.isEmpty() ? null : getString(rows.get(rows.size() - 1), "item_name"));
                preview.put("siteId", rows.isEmpty() ? null : getLong(rows.get(rows.size() - 1), "site_id"));
                preview.put("siteCode", rows.isEmpty() ? null : getString(rows.get(rows.size() - 1), "site_code"));
                preview.put("siteName", rows.isEmpty() ? null : getString(rows.get(rows.size() - 1), "site_name"));
                preview.put("onHandAfterReplay", onHand);
                preview.put("inventoryAmountAfterReplay", runningTotalAmount);
                preview.put("availablePreserved", recordedFinalAvailable);
                preview.put("averageCostBefore", recordedFinalAverageCost);
                preview.put("averageCostAfter", averageCost);
                preview.put("difference", averageCost.subtract(recordedFinalAverageCost));
                preview.put("lastOutboundCost", lastOutboundCost);
                preview.put("historyDifferenceCount", historyDifferenceCount);
                preview.put("historyDifferencesTruncated", maxDifferenceDetails > 0
                        && historyDifferenceCount > historyDifferences.size());
                preview.put("firstDifference", historyDifferences.isEmpty() ? null : historyDifferences.get(0));
                preview.put("historyDifferences", historyDifferences);
                preview.put("replayErrorCount", replayErrors.size());
                preview.put("replayErrors", replayErrors);
                preview.put("availabilityRepairCount", availabilityRepairCount);
                preview.put("availabilityRepairs", availabilityRepairs);
                previews.add(preview);

                if (!isCheckOnly && siteRecalcUpdates.size() >= 1000) {
                    writeReplayBatch(siteTable, updateSiteSql, siteRecalcUpdates, companyId, false, workspaceLocked);
                    siteRecalcUpdates.clear();
                }
            }

            // 3. Thực thi cập nhật nốt các phần dư còn lại
            if (!isCheckOnly) {
                if (!siteRecalcUpdates.isEmpty()) {
                    writeReplayBatch(siteTable, updateSiteSql, siteRecalcUpdates, companyId, false, workspaceLocked);
                    siteRecalcUpdates.clear();
                }

                if (!siteHistoryRecalcUpdates.isEmpty()) {
                    writeReplayBatch(historyTable, updateHistSql, siteHistoryRecalcUpdates,
                            companyId, true, workspaceLocked);
                    siteHistoryRecalcUpdates.clear();
                }
            }

            Map<String, Object> result = new HashMap<>();
            result.put("status", "success");
            result.put("checkOnly", isCheckOnly);
            result.put("targetSiteTable", siteTable);
            result.put("targetHistoryTable", historyTable);
            result.put("pricingScope", companyPricing ? "COMPANY" : "SITE");
            result.put("deactivatedOrphanRows", deactivatedOrphanRows);
            result.put("deactivatedDraftRows", deactivatedDraftRows);
            result.put("totalSitesProcessed", siteHistoryMap.size());
            result.put("totalHistoryRowsProcessed", totalProcessedRows);
            result.put("previews", previews);
            List<Map<String, Object>> validationErrors = previews.stream()
                    .flatMap(preview -> {
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> historyErrors = (List<Map<String, Object>>) preview
                                .getOrDefault("historyDifferences", Collections.emptyList());
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> replayErrors = (List<Map<String, Object>>) preview
                                .getOrDefault("replayErrors", Collections.emptyList());
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> availabilityRepairs = (List<Map<String, Object>>) preview
                                .getOrDefault("availabilityRepairs", Collections.emptyList());
                        return java.util.stream.Stream.concat(
                                java.util.stream.Stream.concat(historyErrors.stream(), replayErrors.stream()),
                                availabilityRepairs.stream());
                    })
                    .limit(maxDifferenceDetails == 0 ? Long.MAX_VALUE : maxDifferenceDetails)
                    .toList();
            result.put("totalValidationErrors", previews.stream()
                    .mapToInt(preview -> ((Number) preview.getOrDefault("historyDifferenceCount", 0)).intValue()
                            + ((Number) preview.getOrDefault("replayErrorCount", 0)).intValue()
                            + ((Number) preview.getOrDefault("availabilityRepairCount", 0)).intValue())
                    .sum());
            result.put("totalAvailabilityRepairs", totalAvailabilityRepairs);
            result.put("validationErrors", validationErrors);
            result.put("targetTable", migrateTarget ? "migrate" : "prod");
            result.put("workspaceValidation", validateWorkspace(context, request,
                    Set.of(InventoryV2RebuildService.ITEM_SITE)));
            result.put("message", isCheckOnly
                    ? "Dry run WAC recalculation completed successfully."
                    : "WAC recalculation, cancellation pairing, old data cleanup, and database updates completed successfully.");

            return result;
        } finally {
            syncLock.unlock();
            releaseValuationLock(distributedLock);
        }
    }

    // The business check remains read-only. A regular transaction is required so
    // the isolated V2 table structure can be bootstrapped on first use.
    @Transactional(rollbackFor = Exception.class)

    public Map<String, Object> checkDifferences(RequestContext context,
                                                   WacRecalculateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required for check-wac-differences operation.");
        }

        request.setCheck(true);
        if (Boolean.TRUE.equals(request.getRebuildFromHeader()) && inventoryV2RebuildService != null) {
            // Payload dựng từ header phải kiểm chính nguồn sẽ chạy thật, không kết luận từ workspace cũ/rỗng.
            return recalculateAll(context, request);
        }
        Map<String, Object> replayResult = recalculateHistory(context, request);
        if (!"success".equals(replayResult.get("status"))) {
            return replayResult;
        }
        BigDecimal tolerance = request.getDifferenceTolerance() == null
                ? DEFAULT_DIFFERENCE_TOLERANCE
                : request.getDifferenceTolerance().abs();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> previews = (List<Map<String, Object>>) replayResult
                .getOrDefault("previews", Collections.emptyList());
        List<Map<String, Object>> differences = previews.stream()
                .filter(preview -> {
                    BigDecimal masterDifference = nvl((BigDecimal) preview.get("difference"));
                    Number historyCount = (Number) preview.get("historyDifferenceCount");
                    Number replayErrorCount = (Number) preview.get("replayErrorCount");
                    Number availabilityRepairCount = (Number) preview.get("availabilityRepairCount");
                    return masterDifference.abs().compareTo(tolerance) > 0
                            || (historyCount != null && historyCount.intValue() > 0)
                            || (replayErrorCount != null && replayErrorCount.intValue() > 0)
                            || (availabilityRepairCount != null && availabilityRepairCount.intValue() > 0);
                })
                .toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "success");
        result.put("checkOnly", true);
        result.put("pricingScope", replayResult.get("pricingScope"));
        result.put("targetSiteTable", replayResult.get("targetSiteTable"));
        result.put("targetHistoryTable", replayResult.get("targetHistoryTable"));
        result.put("differenceTolerance", tolerance);
        result.put("totalItemSitesScanned", previews.size());
        result.put("totalItemSitesWithDifference", differences.size());
        result.put("totalHistoryRowsScanned", replayResult.get("totalHistoryRowsProcessed"));
        result.put("totalHistoryRowsWithDifference", differences.stream()
                .map(d -> (Number) d.get("historyDifferenceCount"))
                .filter(Objects::nonNull)
                .mapToInt(Number::intValue)
                .sum());
        result.put("totalReplayErrors", differences.stream()
                .map(d -> (Number) d.get("replayErrorCount"))
                .filter(Objects::nonNull)
                .mapToInt(Number::intValue)
                .sum());
        result.put("totalAvailabilityRepairs", replayResult.getOrDefault("totalAvailabilityRepairs", 0));
        String checkedHistoryTable = Objects.toString(replayResult.get("targetHistoryTable"));
        int storedNegativeDetailLimit = request.getMaxDifferenceDetails() == null
                || request.getMaxDifferenceDetails() <= 0 ? 100 : request.getMaxDifferenceDetails();
        Map<String, Object> storedNegativeParams = Map.of(
                "companyId", context.getCompanyId(), "detailLimit", storedNegativeDetailLimit);
        result.put("storedNegativeHistoryRows", jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + checkedHistoryTable
                        + " WHERE company_id=:companyId AND status=1 AND COALESCE(available,0)<0",
                storedNegativeParams, Integer.class));
        result.put("storedNegativeHistoryDetails", jdbcTemplate.queryForList("""
                SELECT h.id history_id,h.item_site_id,h.inv_header_id,h.command,h.quantity,h.available,
                       h.average_cost,h.transaction_ids,
                       COALESCE(ih.trans_date,h.create_date) movement_date,
                       ih.code header_code,ih.transaction header_transaction,ih.trans_type header_trans_type
                FROM %s h
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                WHERE h.company_id=:companyId AND h.status=1 AND COALESCE(h.available,0)<0
                ORDER BY COALESCE(ih.trans_date,h.create_date),h.id
                LIMIT :detailLimit
                """.formatted(checkedHistoryTable), storedNegativeParams));
        result.put("differences", differences);
        result.put("message", differences.isEmpty()
                ? "WAC check completed. No differences found."
                : "WAC check completed. Differences found; no database data was changed.");
        return result;
    }

    @Deprecated
    public Map<String, Object> recalculateGr(RequestContext context, WacRecalculateRequest request) {
        return recalculateHistory(context, request);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> recalculateGiCost(RequestContext context, WacRecalculateRequest request) {
        return recalculateGiCost(context, request, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> recalculateApprovedGiCost(RequestContext context, WacRecalculateRequest request) {
        return recalculateGiCost(context, request, true);
    }

    private Map<String, Object> recalculateGiCost(RequestContext context, WacRecalculateRequest request,
                                                  boolean approvedOnly) {
        return recalculateGiCost(context, request, approvedOnly, false);
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    private Map<String, Object> recalculateGiCost(RequestContext context, WacRecalculateRequest request,
                                                  boolean approvedOnly, boolean workspaceLocked) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required for sync-gi-cost operation.");
        }
        if (Boolean.TRUE.equals(request.getRebuildFromHeader())
                && inventoryV2RebuildService != null) {
            return recalculateAll(context, request);
        }
        request.normalizeTargetTable();
        if (!workspaceLocked) {
            lockWorkspaceForWrite(context, request);
        }

        boolean productionWritesEnabled = Boolean.TRUE.equals(request.getUseProd());
        // This step writes source transaction tables, so V2/default mode is always read-only here.
        boolean isCheckOnly = Boolean.TRUE.equals(request.getCheck()) || !productionWritesEnabled;
        List<Long> siteIdsFilter = request.getSiteIds() != null ? request.getSiteIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<Long> itemIdsFilter = request.getItemIds() != null ? request.getItemIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<ItemSiteTarget> targets = validateTargets(request.getTargets());

        String[] targetTables = resolveTables(request);
        String siteTable = targetTables[0];
        String historyTable = targetTables[1];

        if (!workspaceLocked && !checkTableExists(siteTable, !isCheckOnly)) {
            return buildTableNotFoundErrorResult(siteTable);
        }
        if (!workspaceLocked && !checkTableExists(historyTable, !isCheckOnly)) {
            return buildTableNotFoundErrorResult(historyTable);
        }
        boolean companyPricing = isCompanyPricing(context.getCompanyId());
        if (!isCheckOnly) {
            ensureMigrateDataSeeded(siteTable, historyTable, Boolean.TRUE.equals(request.getRebuildFromHeader()),
                    context.getCompanyId(), companyPricing, context.getRequester());
        }

        RLock distributedLock = workspaceLocked ? null : acquireValuationLock(context.getCompanyId());
        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            String requester = context.getRequester();
            String itemSiteJoin = companyPricing
                    ? "item_site.site_id = 0"
                    : "item_site.site_id = it.site_id";

            int updatedGiTransactions = 0;
            int updatedGiHeaders = 0;
            int updatedGiAccountingTransactions = 0;
            int affectedGiAccountingRows = 0;

            {
                // 1. Lấy giá trung bình mới nhất cho từng (site_id, item_id) từ bảng mục tiêu
                String siteCostSql = String.format("SELECT id, site_id, item_id, average_cost FROM %s WHERE company_id = :companyId", siteTable);
                List<Map<String, Object>> siteCosts = jdbcTemplate.queryForList(siteCostSql, Map.of("companyId", companyId));
                Map<String, BigDecimal> siteItemAvgCostMap = new HashMap<>();
                for (Map<String, Object> sc : siteCosts) {
                    Long sId = getLong(sc, "site_id");
                    Long iId = getLong(sc, "item_id");
                    BigDecimal avgC = getBigDecimal(sc, "average_cost");
                    if (sId != null && iId != null && avgC != null) {
                        siteItemAvgCostMap.put(sId + "_" + iId, avgC);
                    }
                }

                // Giá xuất của chứng từ đã duyệt phải là WAC tại thời điểm phát sinh,
                // không phải average_cost cuối kỳ đang nằm trên item_site.
                String historyCostSql = String.format("""
                    SELECT inv_header_id, site_id, item_id, average_cost
                    FROM %s
                    WHERE company_id = :companyId AND status = 1
                      AND command = :decrease AND inv_header_id IS NOT NULL
                    ORDER BY create_date ASC, id ASC
                    """, historyTable);
                List<Map<String, Object>> historyCosts = jdbcTemplate.queryForList(historyCostSql,
                        Map.of("companyId", companyId, "decrease", CMD_DECREASE));
                Map<String, BigDecimal> historicalGiCostMap = new HashMap<>();
                for (Map<String, Object> historyCost : historyCosts) {
                    Long headerId = getLong(historyCost, "inv_header_id");
                    Long siteId = getLong(historyCost, "site_id");
                    Long itemId = getLong(historyCost, "item_id");
                    BigDecimal cost = getBigDecimal(historyCost, "average_cost");
                    if (headerId != null && siteId != null && itemId != null && cost != null) {
                        historicalGiCostMap.put(headerId + "_" + siteId + "_" + itemId, cost);
                    }
                }

                // 2. Lấy các phiếu xuất thông thường đã duyệt/chờ duyệt. GI-RET
                // phải giữ giá gốc lô trả nên không được đồng bộ lại theo WAC ở đây.
                StringBuilder giTxSql = new StringBuilder("""
                    SELECT it.id, it.inv_header_id, it.site_id, it.item_id,
                           it.quantity AS transaction_quantity,
                           CASE
                               WHEN COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(item_site.unit), '') THEN it.quantity
                                    WHEN LOWER(it.base_unit)=LOWER(item_site.unit) AND it.base_quantity>0
                                    AND EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                    THEN it.base_quantity
                               WHEN direct_exchange.rate > 0 THEN it.quantity * direct_exchange.rate
                               WHEN reverse_exchange.rate > 0 THEN it.quantity / reverse_exchange.rate
                               ELSE NULL
                           END AS quantity,
                           it.unit_cost,it.total_amount current_total_amount,
                           it.cost_variance_amount current_cost_variance_amount,ih.status AS header_status,
                           COALESCE(it.pricing_method,item.pricing_method) AS pricing_method,
                           COALESCE((SELECT SUM(COALESCE(lt.quantity,0))
                                     FROM scm_inv_service.lot_transaction lt
                                     WHERE lt.company_id=it.company_id
                                       AND lt.inv_transaction_id=it.id AND lt.status<>0),0) AS lot_quantity,
                           COALESCE((SELECT SUM(COALESCE(lt.quantity,0)*COALESCE(lt.unit_cost,0))
                                     FROM scm_inv_service.lot_transaction lt
                                     WHERE lt.company_id=it.company_id
                                       AND lt.inv_transaction_id=it.id AND lt.status<>0),0) AS lot_amount,
                           COALESCE((SELECT SUM(COALESCE(lt.quantity,0)
                                                    * COALESCE(lt.unit_cost_at_time,lt.unit_cost,0))
                                     FROM scm_inv_service.lot_transaction lt
                                     WHERE lt.company_id=it.company_id
                                       AND lt.inv_transaction_id=it.id AND lt.status<>0),0)
                               AS lot_inventory_amount,
                           (SELECT COUNT(*) FROM scm_inv_service.lot_transaction lt
                            WHERE lt.company_id=it.company_id
                              AND lt.inv_transaction_id=it.id AND lt.status<>0) AS lot_count
                          ,(SELECT COUNT(*) FROM scm_inv_service.lot_transaction lt
                            WHERE lt.company_id=it.company_id AND lt.inv_transaction_id=it.id
                              AND lt.status<>0 AND lt.unit_cost IS NULL) AS null_lot_cost_count
                          ,(SELECT COUNT(*) FROM scm_inv_service.lot_transaction lt
                            WHERE lt.company_id=it.company_id AND lt.inv_transaction_id=it.id
                              AND lt.status<>0 AND lt.unit_cost<0) AS negative_lot_cost_count
                    FROM scm_inv_service.inv_transaction it
                    JOIN scm_inv_service.inv_header ih ON it.inv_header_id = ih.id
                    JOIN scm_inv_service.item item ON item.company_id=it.company_id AND item.id=it.item_id
                    JOIN %s item_site ON item_site.company_id = it.company_id
                        AND %s AND item_site.item_id = it.item_id
                    LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                        WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                          AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(item_site.unit)
                        ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                    LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                        WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                          AND LOWER(exchange.from_unit) = LOWER(item_site.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                        ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                    WHERE it.company_id = :companyId
                      AND it.status <> 0
                      AND (ih.transaction LIKE 'GI%%'
                        OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GI','SI')
                        OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GI','SI'))
                      AND UPPER(COALESCE(ih.transaction,'')) <> 'GI-RET'
                      AND UPPER(COALESCE(ih.trans_type,'')) <> 'GI-RET'
                      AND ih.status IN (1, 2)
                    """.formatted(siteTable, itemSiteJoin));

                Map<String, Object> giParams = new HashMap<>();
                giParams.put("companyId", companyId);
                if (approvedOnly) {
                    giTxSql.append(" AND ih.status=1");
                }
                if (!targets.isEmpty()) {
                    appendTargetFilter(giTxSql, giParams, targets, "it.site_id", "it.item_id", companyPricing);
                } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
                    giTxSql.append(" AND it.site_id IN (:siteIds)");
                    giParams.put("siteIds", siteIdsFilter);
                }
                if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
                    giTxSql.append(" AND it.item_id IN (:itemIds)");
                    giParams.put("itemIds", itemIdsFilter);
                }

                List<Map<String, Object>> giTxList = jdbcTemplate.queryForList(
                        InventoryUnitConversionSql.withEvidence(giTxSql.toString()), giParams);
                if (!productionWritesEnabled) {
                    // Chứng từ cũ có thể chưa có lot_transaction. Chỉ dùng history migrate đã được
                    // dựng và kiểm định để preview; bước này không tạo/sửa phân bổ nguồn.
                    List<Map<String, Object>> rebuilt = jdbcTemplate.queryForList("""
                            SELECT inv_transaction_id,COUNT(*) lot_count,SUM(quantity) lot_quantity,
                                   SUM(total_amount) lot_amount,SUM(total_amount) lot_inventory_amount,
                                   COUNT(*) FILTER (WHERE unit_cost IS NULL) null_lot_cost_count,
                                   COUNT(*) FILTER (WHERE unit_cost<0) negative_lot_cost_count
                            FROM scm_inv_service.migrate_lot_history
                            WHERE company_id=:companyId AND status=1 AND command='DECREASE'
                              AND old_data LIKE '{"inventoryRebuild":%'
                            GROUP BY inv_transaction_id
                            """, Map.of("companyId", companyId));
                    Map<Long, Map<String, Object>> rebuiltByTransaction = new HashMap<>();
                    for (Map<String, Object> row : rebuilt) {
                        rebuiltByTransaction.put(getLong(row, "inv_transaction_id"), row);
                    }
                    for (Map<String, Object> transaction : giTxList) {
                        if (nvl(getBigDecimal(transaction, "lot_count")).signum() == 0) {
                            Map<String, Object> allocation = rebuiltByTransaction.get(getLong(transaction, "id"));
                            if (allocation != null) {
                                transaction.putAll(allocation);
                            }
                        }
                    }
                }
                List<MapSqlParameterSource> invTxUpdates = new ArrayList<>();
                List<MapSqlParameterSource> lotTxUpdates = new ArrayList<>();
                List<MapSqlParameterSource> accountingUpdates = new ArrayList<>();
                Set<Long> affectedHeaderIds = new LinkedHashSet<>();
                Set<Long> affectedTransactionIds = new LinkedHashSet<>();

                for (Map<String, Object> giTx : giTxList) {
                    Long txId = getLong(giTx, "id");
                    Long hId = getLong(giTx, "inv_header_id");
                    Long sId = getLong(giTx, "site_id");
                    Long iId = getLong(giTx, "item_id");
                    BigDecimal qty = getBigDecimal(giTx, "quantity");
                    BigDecimal transactionQty = getBigDecimal(giTx, "transaction_quantity");
                    Long headerStatus = getLong(giTx, "header_status");
                    String pricingMethod = getString(giTx, "pricing_method");
                    BigDecimal lotQuantity = nvl(getBigDecimal(giTx, "lot_quantity"));
                    BigDecimal lotAmount = nvl(getBigDecimal(giTx, "lot_amount"));
                    BigDecimal lotInventoryAmount = nvl(getBigDecimal(giTx, "lot_inventory_amount"));
                    Long lotCount = getLong(giTx, "lot_count");
                    Long nullLotCostCount = getLong(giTx, "null_lot_cost_count");
                    Long negativeLotCostCount = getLong(giTx, "negative_lot_cost_count");

                    if (qty == null) {
                        throw new IllegalStateException("Missing unit conversion for GI transaction " + txId);
                    }

                    BigDecimal q = nvl(qty);
                    if (lotCount == null || lotCount == 0L) {
                        throw new IllegalStateException("GI transaction " + txId
                                + " has no active lot_transaction; export cost cannot be rebuilt safely");
                    }
                    if (lotQuantity.compareTo(q) != 0) {
                        throw new IllegalStateException("GI transaction " + txId + " base quantity=" + q
                                + " but active lot_transaction quantity=" + lotQuantity);
                    }

                    boolean averagePricing = ApplicationConstants.PricingMethod.isAverage(
                            Objects.toString(pricingMethod, ""));
                    if (pricingMethod == null || pricingMethod.isBlank()) {
                        throw new IllegalStateException("Missing pricing method for GI transaction " + txId
                                + ", item_id=" + iId);
                    }
                    if (negativeLotCostCount != null && negativeLotCostCount > 0L) {
                        throw new IllegalStateException("GI transaction " + txId + " has "
                                + negativeLotCostCount + " active lot_transaction row(s) with negative unit_cost");
                    }
                    BigDecimal totalAmt;
                    BigDecimal invUnitCost;
                    BigDecimal costVarianceAmount = null;
                    if (averagePricing) {
                        Long pricingSiteId = companyPricing ? 0L : sId;
                        String historyKey = hId + "_" + pricingSiteId + "_" + iId;
                        BigDecimal avgCost = historicalGiCostMap.get(historyKey);
                        if (avgCost == null && Objects.equals(headerStatus, 2L)) {
                            avgCost = siteItemAvgCostMap.get(pricingSiteId + "_" + iId);
                        }
                        if (avgCost == null) {
                            throw new IllegalStateException("Missing WAC at GI header/site/item "
                                    + hId + "/" + sId + "/" + iId + " for transaction " + txId);
                        }
                        totalAmt = q.multiply(avgCost);
                        invUnitCost = nvl(transactionQty).signum() == 0 ? BigDecimal.ZERO
                                : totalAmt.divide(transactionQty.abs(), MigrationConstants.DECIMAL_CONTEXT);
                        lotTxUpdates.add(new MapSqlParameterSource()
                                .addValue("invTransactionId", txId)
                                .addValue("companyId", companyId)
                                .addValue("unitCost", avgCost)
                                .addValue("unitCostAtTime", avgCost)
                                .addValue("updateBy", requester));
                    } else {
                        // LOT/FIFO/LIFO/FEFO: preserve each selected lot's own cost and roll it up.
                        if (nullLotCostCount != null && nullLotCostCount > 0L) {
                            throw new IllegalStateException("GI transaction " + txId + " has "
                                    + nullLotCostCount + " active lot_transaction row(s) without unit_cost");
                        }
                        totalAmt = lotAmount;
                        invUnitCost = nvl(transactionQty).signum() == 0 ? BigDecimal.ZERO
                                : totalAmt.divide(transactionQty.abs(), MigrationConstants.DECIMAL_CONTEXT);
                        if (ApplicationConstants.PricingMethod.isManualSpecificCost(pricingMethod)) {
                            costVarianceAmount = totalAmt.subtract(lotInventoryAmount);
                        }
                    }

                    if (approvedOnly && totalAmt.compareTo(nvl(getBigDecimal(giTx, "current_total_amount"))) == 0
                            && invUnitCost.compareTo(nvl(getBigDecimal(giTx, "unit_cost"))) == 0
                            && nvl(costVarianceAmount).compareTo(nvl(getBigDecimal(giTx, "current_cost_variance_amount"))) == 0) {
                        // Chỉ sửa phân bổ lô khi cần; không viết lại tiền/hạch toán của phiếu cũ đã đúng.
                        continue;
                    }
                    invTxUpdates.add(new MapSqlParameterSource()
                            .addValue("id", txId)
                            .addValue("unitCost", invUnitCost)
                            .addValue("totalAmount", totalAmt)
                            .addValue("costVarianceAmount", costVarianceAmount)
                            .addValue("updateBy", requester));

                    accountingUpdates.add(new MapSqlParameterSource()
                            .addValue("companyId", companyId)
                            .addValue("invTransactionId", txId)
                            .addValue("amount", totalAmt)
                            .addValue("updateBy", requester));

                    affectedHeaderIds.add(hId);
                    affectedTransactionIds.add(txId);
                    updatedGiTransactions++;
                }
                updatedGiAccountingTransactions = accountingUpdates.size();
                if (approvedOnly && productionWritesEnabled && !invTxUpdates.isEmpty()) {
                    validateResyncGiAccounting(companyId, invTxUpdates);
                }
                if (!affectedTransactionIds.isEmpty()) {
                    Integer accountingRowCount = jdbcTemplate.queryForObject("""
                            SELECT COUNT(*) FROM scm_inv_service.inv_accounting
                            WHERE company_id=:companyId AND status IN (1,2,5)
                              AND inv_transaction_id IN (:transactionIds)
                            """, Map.of("companyId", companyId,
                                    "transactionIds", affectedTransactionIds), Integer.class);
                    affectedGiAccountingRows = accountingRowCount == null ? 0 : accountingRowCount;
                }

                // 3. Cập nhật inv_transaction cho các phiếu xuất kho
                if (!isCheckOnly && !invTxUpdates.isEmpty()) {
                    String updateInvTxSql = """
                        UPDATE scm_inv_service.inv_transaction
                        SET unit_cost = :unitCost,
                            total_amount = :totalAmount,
                            cost_variance_amount = :costVarianceAmount,
                            update_by = :updateBy,
                            modified_date = NOW(),
                            version = COALESCE(version, 0) + 1
                        WHERE id = :id
                        """;
                    safeBatchUpdate(updateInvTxSql, invTxUpdates);
                }

                // 4. Cập nhật lot_transaction cho các phiếu xuất kho
                if (!isCheckOnly && !lotTxUpdates.isEmpty()) {
                    String updateLotTxSql = """
                        UPDATE scm_inv_service.lot_transaction
                        SET unit_cost = :unitCost,
                            unit_cost_at_time = :unitCostAtTime,
                            update_by = :updateBy,
                            modified_date = NOW(),
                            version = COALESCE(version, 0) + 1
                        WHERE company_id = :companyId AND inv_transaction_id = :invTransactionId
                          AND status <> 0
                        """;
                    safeBatchUpdate(updateLotTxSql, lotTxUpdates);
                }

                // 5. Tổng hợp và Cập nhật total_amount lên inv_header của các phiếu Xuất kho GI%
                // Keep debit/credit accounting rows aligned with each selected GI transaction.
                if (!isCheckOnly && !accountingUpdates.isEmpty()) {
                    String updateAccountingSql = """
                        UPDATE scm_inv_service.inv_accounting
                        SET amount = :amount,
                            update_by = :updateBy,
                            modified_date = NOW(),
                            version = COALESCE(version, 0) + 1
                        WHERE company_id = :companyId
                          AND inv_transaction_id = :invTransactionId
                          AND status IN (1, 2, 5)
                        """;
                    safeBatchUpdate(updateAccountingSql, accountingUpdates);
                }

                List<MapSqlParameterSource> headerUpdates = new ArrayList<>();
                for (Long affectedHeaderId : affectedHeaderIds) {
                    headerUpdates.add(new MapSqlParameterSource()
                            .addValue("id", affectedHeaderId)
                            .addValue("updateBy", requester));
                    updatedGiHeaders++;
                }

                if (!isCheckOnly && !headerUpdates.isEmpty()) {
                    String updateHeaderSql = """
                        UPDATE scm_inv_service.inv_header
                        SET total_amount = COALESCE((
                                SELECT SUM(COALESCE(it.total_amount, 0))
                                FROM scm_inv_service.inv_transaction it
                                WHERE it.inv_header_id = :id
                                  AND it.status <> 0
                            ), 0),
                            update_by = :updateBy,
                            modified_date = NOW(),
                            version = COALESCE(version, 0) + 1
                        WHERE id = :id
                        """;
                    safeBatchUpdate(updateHeaderSql, headerUpdates);
                }
            }

            Map<String, Object> result = new HashMap<>();
            result.put("status", "success");
            result.put("checkOnly", isCheckOnly);
            result.put("productionWritesEnabled", productionWritesEnabled);
            result.put("targetSiteTable", siteTable);
            result.put("pricingScope", companyPricing ? "COMPANY" : "SITE");
            result.put("updatedGiTransactions", updatedGiTransactions);
            result.put("updatedGiAccountingTransactions", updatedGiAccountingTransactions);
            result.put("affectedGiAccountingRows", affectedGiAccountingRows);
            result.put("updatedGiHeaders", updatedGiHeaders);
            result.put("targetTable", productionWritesEnabled ? "prod" : "migrate");
            result.put("workspaceValidation", validateWorkspace(context, request,
                    Set.of(InventoryV2RebuildService.ITEM_SITE)));
            result.put("message", isCheckOnly
                    ? (productionWritesEnabled
                        ? "Dry run GI export cost sync completed successfully."
                        : "GI export cost sync skipped because useProd is not true; production transaction tables were not changed.")
                    : "GI export cost sync for lot_transaction, inv_transaction, inv_accounting, and inv_header completed successfully.");

            return result;
        } finally {
            syncLock.unlock();
            releaseValuationLock(distributedLock);
        }
    }
    */
    private Map<String, Object> recalculateGiCost(RequestContext context, WacRecalculateRequest request,
                                                  boolean approvedOnly, boolean workspaceLocked) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required for sync-gi-cost operation.");
        }
        if (Boolean.TRUE.equals(request.getRebuildFromHeader())
                && inventoryV2RebuildService != null) {
            return recalculateAll(context, request);
        }
        request.normalizeTargetTable();
        String catalog = InventoryUnitConversionSql.loadCatalog(jdbcTemplate, mdCatalog, context);
        if (!workspaceLocked) {
            lockWorkspaceForWrite(context, request);
        }

        boolean productionWritesEnabled = Boolean.TRUE.equals(request.getUseProd());
        // This step writes source transaction tables, so V2/default mode is always read-only here.
        boolean isCheckOnly = Boolean.TRUE.equals(request.getCheck()) || !productionWritesEnabled;
        List<Long> siteIdsFilter = request.getSiteIds() != null ? request.getSiteIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<Long> itemIdsFilter = request.getItemIds() != null ? request.getItemIds().stream().filter(Objects::nonNull).toList() : Collections.emptyList();
        List<ItemSiteTarget> targets = validateTargets(request.getTargets());

        String[] targetTables = resolveTables(request);
        String siteTable = targetTables[0];
        String historyTable = targetTables[1];

        if (!workspaceLocked && !checkTableExists(siteTable, !isCheckOnly)) {
            return buildTableNotFoundErrorResult(siteTable);
        }
        if (!workspaceLocked && !checkTableExists(historyTable, !isCheckOnly)) {
            return buildTableNotFoundErrorResult(historyTable);
        }
        boolean companyPricing = isCompanyPricing(context.getCompanyId());
        if (!isCheckOnly) {
            ensureMigrateDataSeeded(siteTable, historyTable, Boolean.TRUE.equals(request.getRebuildFromHeader()),
                    context.getCompanyId(), companyPricing, context.getRequester(), catalog);
        }

        RLock distributedLock = workspaceLocked ? null : acquireValuationLock(context.getCompanyId());
        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            String requester = context.getRequester();
            String itemSiteJoin = companyPricing
                    ? "item_site.site_id = 0"
                    : "item_site.site_id = it.site_id";

            int updatedGiTransactions = 0;
            int updatedGiHeaders = 0;
            int updatedGiAccountingTransactions = 0;
            int affectedGiAccountingRows = 0;

            {
                // 1. Lấy giá trung bình mới nhất cho từng (site_id, item_id) từ bảng mục tiêu
                String siteCostSql = String.format("SELECT id, site_id, item_id, average_cost FROM %s WHERE company_id = :companyId", siteTable);
                List<Map<String, Object>> siteCosts = jdbcTemplate.queryForList(siteCostSql, Map.of("companyId", companyId));
                Map<String, BigDecimal> siteItemAvgCostMap = new HashMap<>();
                for (Map<String, Object> sc : siteCosts) {
                    Long sId = getLong(sc, "site_id");
                    Long iId = getLong(sc, "item_id");
                    BigDecimal avgC = getBigDecimal(sc, "average_cost");
                    if (sId != null && iId != null && avgC != null) {
                        siteItemAvgCostMap.put(sId + "_" + iId, avgC);
                    }
                }

                // Giá xuất của chứng từ đã duyệt phải là WAC tại thời điểm phát sinh,
                // không phải average_cost cuối kỳ đang nằm trên item_site.
                String historyCostSql = String.format("""
                    SELECT inv_header_id, site_id, item_id, average_cost
                    FROM %s
                    WHERE company_id = :companyId AND status = 1
                      AND command = :decrease AND inv_header_id IS NOT NULL
                    ORDER BY create_date ASC, id ASC
                    """, historyTable);
                List<Map<String, Object>> historyCosts = jdbcTemplate.queryForList(historyCostSql,
                        Map.of("companyId", companyId, "decrease", CMD_DECREASE));
                Map<String, BigDecimal> historicalGiCostMap = new HashMap<>();
                for (Map<String, Object> historyCost : historyCosts) {
                    Long headerId = getLong(historyCost, "inv_header_id");
                    Long siteId = getLong(historyCost, "site_id");
                    Long itemId = getLong(historyCost, "item_id");
                    BigDecimal cost = getBigDecimal(historyCost, "average_cost");
                    if (headerId != null && siteId != null && itemId != null && cost != null) {
                        historicalGiCostMap.put(headerId + "_" + siteId + "_" + itemId, cost);
                    }
                }

                // 2. Lấy các phiếu xuất thông thường đã duyệt/chờ duyệt. GI-RET
                // phải giữ giá gốc lô trả nên không được đồng bộ lại theo WAC ở đây.
                StringBuilder giTxSql = new StringBuilder("""
                    SELECT it.id, it.inv_header_id, it.site_id, it.item_id,
                           it.quantity AS transaction_quantity,
                           CASE
                               WHEN COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(item_site.unit), '') THEN it.quantity
                                    WHEN LOWER(it.base_unit)=LOWER(item_site.unit) AND it.base_quantity>0
                                    AND EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                    THEN it.base_quantity
                               WHEN direct_exchange.rate > 0 THEN it.quantity * direct_exchange.rate
                               WHEN reverse_exchange.rate > 0 THEN it.quantity / reverse_exchange.rate
                               ELSE NULL
                           END AS quantity,
                           it.unit_cost,it.total_amount current_total_amount,
                           it.cost_variance_amount current_cost_variance_amount,ih.status AS header_status,
                           COALESCE(it.pricing_method,item.pricing_method) AS pricing_method,
                           COALESCE((SELECT SUM(COALESCE(lt.quantity,0))
                                     FROM scm_inv_service.lot_transaction lt
                                     WHERE lt.company_id=it.company_id
                                       AND lt.inv_transaction_id=it.id AND lt.status<>0),0) AS lot_quantity,
                           COALESCE((SELECT SUM(COALESCE(lt.quantity,0)*COALESCE(lt.unit_cost,0))
                                     FROM scm_inv_service.lot_transaction lt
                                     WHERE lt.company_id=it.company_id
                                       AND lt.inv_transaction_id=it.id AND lt.status<>0),0) AS lot_amount,
                           COALESCE((SELECT SUM(COALESCE(lt.quantity,0)
                                                    * COALESCE(lt.unit_cost_at_time,lt.unit_cost,0))
                                     FROM scm_inv_service.lot_transaction lt
                                     WHERE lt.company_id=it.company_id
                                       AND lt.inv_transaction_id=it.id AND lt.status<>0),0)
                               AS lot_inventory_amount,
                           (SELECT COUNT(*) FROM scm_inv_service.lot_transaction lt
                            WHERE lt.company_id=it.company_id
                              AND lt.inv_transaction_id=it.id AND lt.status<>0) AS lot_count
                          ,(SELECT COUNT(*) FROM scm_inv_service.lot_transaction lt
                            WHERE lt.company_id=it.company_id AND lt.inv_transaction_id=it.id
                              AND lt.status<>0 AND lt.unit_cost IS NULL) AS null_lot_cost_count
                          ,(SELECT COUNT(*) FROM scm_inv_service.lot_transaction lt
                            WHERE lt.company_id=it.company_id AND lt.inv_transaction_id=it.id
                              AND lt.status<>0 AND lt.unit_cost<0) AS negative_lot_cost_count
                    FROM scm_inv_service.inv_transaction it
                    JOIN scm_inv_service.inv_header ih ON it.inv_header_id = ih.id
                    JOIN md_items item ON item.company_id=it.company_id AND item.id=it.item_id
                    JOIN %s item_site ON item_site.company_id = it.company_id
                        AND %s AND item_site.item_id = it.item_id
                    LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                        WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                          AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(item_site.unit)
                        ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                    LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                        WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                          AND LOWER(exchange.from_unit) = LOWER(item_site.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                        ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                    WHERE it.company_id = :companyId
                      AND it.status <> 0
                      AND (ih.transaction LIKE 'GI%%'
                        OR UPPER(COALESCE(ih.transaction,'')) IN ('INV-GI','SI')
                        OR UPPER(COALESCE(ih.trans_type,'')) IN ('INV-GI','SI'))
                      AND UPPER(COALESCE(ih.transaction,'')) <> 'GI-RET'
                      AND UPPER(COALESCE(ih.trans_type,'')) <> 'GI-RET'
                      AND ih.status IN (1, 2)
                    """.formatted(siteTable, itemSiteJoin));

                Map<String, Object> giParams = new HashMap<>();
                giParams.put("companyId", companyId);
                giParams.put("mdItems", catalog);
                if (approvedOnly) {
                    giTxSql.append(" AND ih.status=1");
                }
                if (!targets.isEmpty()) {
                    appendTargetFilter(giTxSql, giParams, targets, "it.site_id", "it.item_id", companyPricing);
                } else if (!companyPricing && !siteIdsFilter.isEmpty()) {
                    giTxSql.append(" AND it.site_id IN (:siteIds)");
                    giParams.put("siteIds", siteIdsFilter);
                }
                if (targets.isEmpty() && !itemIdsFilter.isEmpty()) {
                    giTxSql.append(" AND it.item_id IN (:itemIds)");
                    giParams.put("itemIds", itemIdsFilter);
                }

                List<Map<String, Object>> giTxList = jdbcTemplate.queryForList(
                        InventoryUnitConversionSql.withCatalogEvidence(giTxSql.toString()), giParams);
                if (!productionWritesEnabled) {
                    // Chứng từ cũ có thể chưa có lot_transaction. Chỉ dùng history migrate đã được
                    // dựng và kiểm định để preview; bước này không tạo/sửa phân bổ nguồn.
                    List<Map<String, Object>> rebuilt = jdbcTemplate.queryForList("""
                            SELECT inv_transaction_id,COUNT(*) lot_count,SUM(quantity) lot_quantity,
                                   SUM(total_amount) lot_amount,SUM(total_amount) lot_inventory_amount,
                                   COUNT(*) FILTER (WHERE unit_cost IS NULL) null_lot_cost_count,
                                   COUNT(*) FILTER (WHERE unit_cost<0) negative_lot_cost_count
                            FROM scm_inv_service.migrate_lot_history
                            WHERE company_id=:companyId AND status=1 AND command='DECREASE'
                              AND old_data LIKE '{"inventoryRebuild":%'
                            GROUP BY inv_transaction_id
                            """, Map.of("companyId", companyId));
                    Map<Long, Map<String, Object>> rebuiltByTransaction = new HashMap<>();
                    for (Map<String, Object> row : rebuilt) {
                        rebuiltByTransaction.put(getLong(row, "inv_transaction_id"), row);
                    }
                    for (Map<String, Object> transaction : giTxList) {
                        if (nvl(getBigDecimal(transaction, "lot_count")).signum() == 0) {
                            Map<String, Object> allocation = rebuiltByTransaction.get(getLong(transaction, "id"));
                            if (allocation != null) {
                                transaction.putAll(allocation);
                            }
                        }
                    }
                }
                List<MapSqlParameterSource> invTxUpdates = new ArrayList<>();
                List<MapSqlParameterSource> lotTxUpdates = new ArrayList<>();
                List<MapSqlParameterSource> accountingUpdates = new ArrayList<>();
                Set<Long> affectedHeaderIds = new LinkedHashSet<>();
                Set<Long> affectedTransactionIds = new LinkedHashSet<>();

                for (Map<String, Object> giTx : giTxList) {
                    Long txId = getLong(giTx, "id");
                    Long hId = getLong(giTx, "inv_header_id");
                    Long sId = getLong(giTx, "site_id");
                    Long iId = getLong(giTx, "item_id");
                    BigDecimal qty = getBigDecimal(giTx, "quantity");
                    BigDecimal transactionQty = getBigDecimal(giTx, "transaction_quantity");
                    Long headerStatus = getLong(giTx, "header_status");
                    String pricingMethod = getString(giTx, "pricing_method");
                    BigDecimal lotQuantity = nvl(getBigDecimal(giTx, "lot_quantity"));
                    BigDecimal lotAmount = nvl(getBigDecimal(giTx, "lot_amount"));
                    BigDecimal lotInventoryAmount = nvl(getBigDecimal(giTx, "lot_inventory_amount"));
                    Long lotCount = getLong(giTx, "lot_count");
                    Long nullLotCostCount = getLong(giTx, "null_lot_cost_count");
                    Long negativeLotCostCount = getLong(giTx, "negative_lot_cost_count");

                    if (qty == null) {
                        throw new IllegalStateException("Missing unit conversion for GI transaction " + txId);
                    }

                    BigDecimal q = nvl(qty);
                    if (lotCount == null || lotCount == 0L) {
                        throw new IllegalStateException("GI transaction " + txId
                                + " has no active lot_transaction; export cost cannot be rebuilt safely");
                    }
                    if (lotQuantity.compareTo(q) != 0) {
                        throw new IllegalStateException("GI transaction " + txId + " base quantity=" + q
                                + " but active lot_transaction quantity=" + lotQuantity);
                    }

                    boolean averagePricing = ApplicationConstants.PricingMethod.isAverage(
                            Objects.toString(pricingMethod, ""));
                    if (pricingMethod == null || pricingMethod.isBlank()) {
                        throw new IllegalStateException("Missing pricing method for GI transaction " + txId
                                + ", item_id=" + iId);
                    }
                    if (negativeLotCostCount != null && negativeLotCostCount > 0L) {
                        throw new IllegalStateException("GI transaction " + txId + " has "
                                + negativeLotCostCount + " active lot_transaction row(s) with negative unit_cost");
                    }
                    BigDecimal totalAmt;
                    BigDecimal invUnitCost;
                    BigDecimal costVarianceAmount = null;
                    if (averagePricing) {
                        Long pricingSiteId = companyPricing ? 0L : sId;
                        String historyKey = hId + "_" + pricingSiteId + "_" + iId;
                        BigDecimal avgCost = historicalGiCostMap.get(historyKey);
                        if (avgCost == null && Objects.equals(headerStatus, 2L)) {
                            avgCost = siteItemAvgCostMap.get(pricingSiteId + "_" + iId);
                        }
                        if (avgCost == null) {
                            throw new IllegalStateException("Missing WAC at GI header/site/item "
                                    + hId + "/" + sId + "/" + iId + " for transaction " + txId);
                        }
                        totalAmt = q.multiply(avgCost);
                        invUnitCost = nvl(transactionQty).signum() == 0 ? BigDecimal.ZERO
                                : totalAmt.divide(transactionQty.abs(), MigrationConstants.DECIMAL_CONTEXT);
                        lotTxUpdates.add(new MapSqlParameterSource()
                                .addValue("invTransactionId", txId)
                                .addValue("companyId", companyId)
                                .addValue("unitCost", avgCost)
                                .addValue("unitCostAtTime", avgCost)
                                .addValue("updateBy", requester));
                    } else {
                        // LOT/FIFO/LIFO/FEFO: preserve each selected lot's own cost and roll it up.
                        if (nullLotCostCount != null && nullLotCostCount > 0L) {
                            throw new IllegalStateException("GI transaction " + txId + " has "
                                    + nullLotCostCount + " active lot_transaction row(s) without unit_cost");
                        }
                        totalAmt = lotAmount;
                        invUnitCost = nvl(transactionQty).signum() == 0 ? BigDecimal.ZERO
                                : totalAmt.divide(transactionQty.abs(), MigrationConstants.DECIMAL_CONTEXT);
                        if (ApplicationConstants.PricingMethod.isManualSpecificCost(pricingMethod)) {
                            costVarianceAmount = totalAmt.subtract(lotInventoryAmount);
                        }
                    }

                    if (approvedOnly && totalAmt.compareTo(nvl(getBigDecimal(giTx, "current_total_amount"))) == 0
                            && invUnitCost.compareTo(nvl(getBigDecimal(giTx, "unit_cost"))) == 0
                            && nvl(costVarianceAmount).compareTo(nvl(getBigDecimal(giTx, "current_cost_variance_amount"))) == 0) {
                        // Chỉ sửa phân bổ lô khi cần; không viết lại tiền/hạch toán của phiếu cũ đã đúng.
                        continue;
                    }
                    invTxUpdates.add(new MapSqlParameterSource()
                            .addValue("id", txId)
                            .addValue("unitCost", invUnitCost)
                            .addValue("totalAmount", totalAmt)
                            .addValue("costVarianceAmount", costVarianceAmount)
                            .addValue("updateBy", requester));

                    accountingUpdates.add(new MapSqlParameterSource()
                            .addValue("companyId", companyId)
                            .addValue("invTransactionId", txId)
                            .addValue("amount", totalAmt)
                            .addValue("updateBy", requester));

                    affectedHeaderIds.add(hId);
                    affectedTransactionIds.add(txId);
                    updatedGiTransactions++;
                }
                updatedGiAccountingTransactions = accountingUpdates.size();
                if (approvedOnly && productionWritesEnabled && !invTxUpdates.isEmpty()) {
                    validateResyncGiAccounting(context, invTxUpdates);
                }
                if (!affectedTransactionIds.isEmpty()) {
                    Integer accountingRowCount = jdbcTemplate.queryForObject("""
                            SELECT COUNT(*) FROM scm_inv_service.inv_accounting
                            WHERE company_id=:companyId AND status IN (1,2,5)
                              AND inv_transaction_id IN (:transactionIds)
                            """, Map.of("companyId", companyId,
                                    "transactionIds", affectedTransactionIds), Integer.class);
                    affectedGiAccountingRows = accountingRowCount == null ? 0 : accountingRowCount;
                }

                // 3. Cập nhật inv_transaction cho các phiếu xuất kho
                if (!isCheckOnly && !invTxUpdates.isEmpty()) {
                    String updateInvTxSql = """
                        UPDATE scm_inv_service.inv_transaction
                        SET unit_cost = :unitCost,
                            total_amount = :totalAmount,
                            cost_variance_amount = :costVarianceAmount,
                            update_by = :updateBy,
                            modified_date = NOW(),
                            version = COALESCE(version, 0) + 1
                        WHERE id = :id
                        """;
                    safeBatchUpdate(updateInvTxSql, invTxUpdates);
                }

                // 4. Cập nhật lot_transaction cho các phiếu xuất kho
                if (!isCheckOnly && !lotTxUpdates.isEmpty()) {
                    String updateLotTxSql = """
                        UPDATE scm_inv_service.lot_transaction
                        SET unit_cost = :unitCost,
                            unit_cost_at_time = :unitCostAtTime,
                            update_by = :updateBy,
                            modified_date = NOW(),
                            version = COALESCE(version, 0) + 1
                        WHERE company_id = :companyId AND inv_transaction_id = :invTransactionId
                          AND status <> 0
                        """;
                    safeBatchUpdate(updateLotTxSql, lotTxUpdates);
                }

                // 5. Tổng hợp và Cập nhật total_amount lên inv_header của các phiếu Xuất kho GI%
                // Keep debit/credit accounting rows aligned with each selected GI transaction.
                if (!isCheckOnly && !accountingUpdates.isEmpty()) {
                    String updateAccountingSql = """
                        UPDATE scm_inv_service.inv_accounting
                        SET amount = :amount,
                            update_by = :updateBy,
                            modified_date = NOW(),
                            version = COALESCE(version, 0) + 1
                        WHERE company_id = :companyId
                          AND inv_transaction_id = :invTransactionId
                          AND status IN (1, 2, 5)
                        """;
                    safeBatchUpdate(updateAccountingSql, accountingUpdates);
                }

                List<MapSqlParameterSource> headerUpdates = new ArrayList<>();
                for (Long affectedHeaderId : affectedHeaderIds) {
                    headerUpdates.add(new MapSqlParameterSource()
                            .addValue("id", affectedHeaderId)
                            .addValue("updateBy", requester));
                    updatedGiHeaders++;
                }

                if (!isCheckOnly && !headerUpdates.isEmpty()) {
                    String updateHeaderSql = """
                        UPDATE scm_inv_service.inv_header
                        SET total_amount = COALESCE((
                                SELECT SUM(COALESCE(it.total_amount, 0))
                                FROM scm_inv_service.inv_transaction it
                                WHERE it.inv_header_id = :id
                                  AND it.status <> 0
                            ), 0),
                            update_by = :updateBy,
                            modified_date = NOW(),
                            version = COALESCE(version, 0) + 1
                        WHERE id = :id
                        """;
                    safeBatchUpdate(updateHeaderSql, headerUpdates);
                }
            }

            Map<String, Object> result = new HashMap<>();
            result.put("status", "success");
            result.put("checkOnly", isCheckOnly);
            result.put("productionWritesEnabled", productionWritesEnabled);
            result.put("targetSiteTable", siteTable);
            result.put("pricingScope", companyPricing ? "COMPANY" : "SITE");
            result.put("updatedGiTransactions", updatedGiTransactions);
            result.put("updatedGiAccountingTransactions", updatedGiAccountingTransactions);
            result.put("affectedGiAccountingRows", affectedGiAccountingRows);
            result.put("updatedGiHeaders", updatedGiHeaders);
            result.put("targetTable", productionWritesEnabled ? "prod" : "migrate");
            result.put("workspaceValidation", validateWorkspace(context, request,
                    Set.of(InventoryV2RebuildService.ITEM_SITE)));
            result.put("message", isCheckOnly
                    ? (productionWritesEnabled
                        ? "Dry run GI export cost sync completed successfully."
                        : "GI export cost sync skipped because useProd is not true; production transaction tables were not changed.")
                    : "GI export cost sync for lot_transaction, inv_transaction, inv_accounting, and inv_header completed successfully.");

            return result;
        } finally {
            syncLock.unlock();
            releaseValuationLock(distributedLock);
        }
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    private void validateResyncGiAccounting(Long companyId, List<MapSqlParameterSource> proposed) {
        Map<Long, Object> expectedAmounts = new HashMap<>();
        proposed.forEach(row -> expectedAmounts.put((Long) row.getValue("id"), row.getValue("totalAmount")));
        List<Map<String, Object>> invalid = jdbcTemplate.queryForList("""
                SELECT COUNT(*) OVER() total_count,t.id inv_transaction_id,h.code header_code,h.trans_date,i.code item_code,i.name item_name,
                       t.total_amount,COUNT(a.id) FILTER(WHERE a.status<>0) accounting_count,
                       COUNT(a.id) FILTER(WHERE a.status<>0 AND UPPER(a.type)='DEBIT') debit_count,
                       COUNT(a.id) FILTER(WHERE a.status<>0 AND UPPER(a.type)='CREDIT') credit_count,
                       MIN(a.amount) FILTER(WHERE a.status<>0 AND UPPER(a.type)='DEBIT') debit_amount,
                       MIN(a.amount) FILTER(WHERE a.status<>0 AND UPPER(a.type)='CREDIT') credit_amount
                FROM scm_inv_service.inv_transaction t
                JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
                JOIN scm_inv_service.item i ON i.company_id=t.company_id AND i.id=t.item_id
                LEFT JOIN scm_inv_service.inv_accounting a ON a.company_id=t.company_id AND a.inv_transaction_id=t.id
                WHERE t.company_id=:companyId AND t.id = ANY(CAST(:transactionIds AS bigint[]))
                GROUP BY t.id,h.code,h.trans_date,i.code,i.name,t.total_amount
                HAVING COUNT(a.id) FILTER(WHERE a.status<>0)<>2
                   OR COUNT(a.id) FILTER(WHERE a.status<>0 AND UPPER(a.type)='DEBIT')<>1
                   OR COUNT(a.id) FILTER(WHERE a.status<>0 AND UPPER(a.type)='CREDIT')<>1
                   OR COUNT(a.id) FILTER(WHERE a.status<>0 AND
                        (a.accounting IS NULL OR a.coa_id IS NULL OR a.sob_id IS NULL OR a.amount IS NULL))>0
                   OR MIN(a.amount) FILTER(WHERE a.status<>0 AND UPPER(a.type)='DEBIT') IS DISTINCT FROM t.total_amount
                   OR MIN(a.amount) FILTER(WHERE a.status<>0 AND UPPER(a.type)='CREDIT') IS DISTINCT FROM t.total_amount
                ORDER BY t.id LIMIT 1000
                """, Map.of("companyId", companyId,
                "transactionIds", InventoryResyncScope.bindIds(expectedAmounts.keySet())));
        if (!invalid.isEmpty()) {
            for (Map<String, Object> detail : invalid) {
                detail.put("expected_total_amount", expectedAmounts.get(getLong(detail, "inv_transaction_id")));
                detail.put("cause", "Phiếu xuất phía sau chưa có đủ cặp Nợ/Có cân đối hoặc thiếu tài khoản/COA/SOB. "
                        + "Vui lòng đối soát hạch toán trước khi tính lại giá vốn.");
            }
            long total = ((Number) invalid.getFirst().get("total_count")).longValue();
            throw new InventoryWorkspaceValidationException(Map.of("companyId", companyId, "readyToMerge", false,
                    "totalErrors", total, "issues", List.of(Map.of("table", "inv_accounting",
                    "totalRows", total, "truncated", total > invalid.size(), "details", invalid))));
        }
    }

    //* Resync đã giữ khóa company và sao lưu workspace; dựng toàn kỳ của đúng tập hàng, không lọc theo ngày sửa.
    @Transactional(rollbackFor = Exception.class)
    */
    private void validateResyncGiAccounting(RequestContext context, List<MapSqlParameterSource> proposed) {
        Long companyId = context.getCompanyId();
        Map<Long, Object> expectedAmounts = new HashMap<>();
        proposed.forEach(row -> expectedAmounts.put((Long) row.getValue("id"), row.getValue("totalAmount")));
        List<Map<String, Object>> invalid = mdCatalog.enrichCatalogMaps(context, jdbcTemplate.queryForList("""
                SELECT COUNT(*) OVER() total_count,t.id inv_transaction_id,h.code header_code,h.trans_date,t.item_id,
                       t.total_amount,COUNT(a.id) FILTER(WHERE a.status<>0) accounting_count,
                       COUNT(a.id) FILTER(WHERE a.status<>0 AND UPPER(a.type)='DEBIT') debit_count,
                       COUNT(a.id) FILTER(WHERE a.status<>0 AND UPPER(a.type)='CREDIT') credit_count,
                       MIN(a.amount) FILTER(WHERE a.status<>0 AND UPPER(a.type)='DEBIT') debit_amount,
                       MIN(a.amount) FILTER(WHERE a.status<>0 AND UPPER(a.type)='CREDIT') credit_amount
                FROM scm_inv_service.inv_transaction t
                JOIN scm_inv_service.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
                LEFT JOIN scm_inv_service.inv_accounting a ON a.company_id=t.company_id AND a.inv_transaction_id=t.id
                WHERE t.company_id=:companyId AND t.id = ANY(CAST(:transactionIds AS bigint[]))
                GROUP BY t.id,h.code,h.trans_date,t.item_id,t.total_amount
                HAVING COUNT(a.id) FILTER(WHERE a.status<>0)<>2
                   OR COUNT(a.id) FILTER(WHERE a.status<>0 AND UPPER(a.type)='DEBIT')<>1
                   OR COUNT(a.id) FILTER(WHERE a.status<>0 AND UPPER(a.type)='CREDIT')<>1
                   OR COUNT(a.id) FILTER(WHERE a.status<>0 AND
                        (a.accounting IS NULL OR a.coa_id IS NULL OR a.sob_id IS NULL OR a.amount IS NULL))>0
                   OR MIN(a.amount) FILTER(WHERE a.status<>0 AND UPPER(a.type)='DEBIT') IS DISTINCT FROM t.total_amount
                   OR MIN(a.amount) FILTER(WHERE a.status<>0 AND UPPER(a.type)='CREDIT') IS DISTINCT FROM t.total_amount
                ORDER BY t.id LIMIT 1000
                """, Map.of("companyId", companyId,
                "transactionIds", InventoryResyncScope.bindIds(expectedAmounts.keySet()))));
        if (!invalid.isEmpty()) {
            for (Map<String, Object> detail : invalid) {
                detail.put("expected_total_amount", expectedAmounts.get(getLong(detail, "inv_transaction_id")));
                detail.put("cause", "Phiếu xuất phía sau chưa có đủ cặp Nợ/Có cân đối hoặc thiếu tài khoản/COA/SOB. "
                        + "Vui lòng đối soát hạch toán trước khi tính lại giá vốn.");
            }
            long total = ((Number) invalid.getFirst().get("total_count")).longValue();
            throw new InventoryWorkspaceValidationException(Map.of("companyId", companyId, "readyToMerge", false,
                    "totalErrors", total, "issues", List.of(Map.of("table", "inv_accounting",
                    "totalRows", total, "truncated", total > invalid.size(), "details", invalid))));
        }
    }

    /** Resync đã giữ khóa company và sao lưu workspace; dựng toàn kỳ của đúng tập hàng, không lọc theo ngày sửa. */
    @Transactional(rollbackFor = Exception.class)

    public Map<String, Object> rebuildApprovedItems(RequestContext context, List<Long> itemIds) {
        WacRecalculateRequest request = WacRecalculateRequest.builder().itemIds(itemIds)
                .rebuildFromHeader(false).useProd(false).check(false).maxDifferenceDetails(1000).build();
        lockWorkspaceForWrite(context, request);
        RLock distributedLock = acquireValuationLock(context.getCompanyId());
        syncLock.lock();
        try {
            Map<String, Object> physical = inventoryV2RebuildService.rebuildApprovedItems(
                    context.getCompanyId(), context.getRequester(), itemIds);
            ensureMigrateDataSeeded("scm_inv_service.migrate_item_site",
                    "scm_inv_service.migrate_item_site_history", true, context.getCompanyId(),
                    isCompanyPricing(context.getCompanyId()), context.getRequester(), itemIds,
                    InventoryUnitConversionSql.loadCatalog(jdbcTemplate, mdCatalog, context));
            Long historyCount = jdbcTemplate.queryForObject("SELECT COUNT(*)"
                    + " FROM scm_inv_service.migrate_item_site_history WHERE company_id=:companyId",
                    Map.of("companyId", context.getCompanyId()), Long.class);
            // Gỡ phiếu cuối có thể làm workspace rỗng hợp lệ. Không seed ngược snapshot production vừa loại.
            Map<String, Object> history = historyCount != null && historyCount == 0
                    ? Map.of("status", "success", "emptyApprovedScope", true) : replayHistory(context, request);
            if ("error".equals(history.get("status"))) {
                throw new InventoryWorkspaceValidationException(Map.of(
                        "companyId", context.getCompanyId(), "readyToMerge", false, "totalErrors", 1,
                        "issues", List.of(Map.of("rule", "inventory_migrate_movement_invalid",
                                "table", "item_site_history", "totalRows", 1, "details", List.of(history)))));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("physicalInventoryV2", physical);
            result.put("itemSite", history);
            result.put("workspaceValidation", validateWorkspace(context, request,
                    Set.of(InventoryV2RebuildService.ITEM_SITE, InventoryV2RebuildService.ITEM_WAREHOUSE,
                            InventoryV2RebuildService.LOT)));
            return result;
        } finally {
            syncLock.unlock();
            releaseValuationLock(distributedLock);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> recalculateAll(RequestContext context, WacRecalculateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required for recalculate-all operation.");
        }
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new IllegalArgumentException("Cần chọn công ty hợp lệ trước khi chạy WAC.");
        }
        request.normalizeTargetTable();
        if (Boolean.TRUE.equals(request.getRebuildFromHeader()) && Boolean.TRUE.equals(request.getCheck())
                && inventoryV2RebuildService != null) {
            // DDL dùng transaction riêng trước savepoint; cả check/apply cùng dựng từ inv_header,
            // replay vật lý/tiền và validate. Check chỉ khác ở rollback, không đổi policy hoặc nới invariant.
            inventoryV2RebuildService.prepareWorkspace();
            Boolean originalCheck = request.getCheck();
            try {
                return WacWorkspaceTrial.execute(jdbcTemplate, () -> {
                    request.setCheck(false);
                    Map<String, Object> result = new LinkedHashMap<>(recalculateAll(context, request));
                    result.put("checkOnly", true);
                    result.put("checkMode", "FULL_REBUILD_ROLLBACK");
                    result.put("readyToRecalculate", true);
                    result.put("workspaceChangesCommitted", false);
                    result.put("message", "Đã dựng thử từ chứng từ, replay và kiểm đủ sáu bảng/giá toàn chuỗi như chạy thật. "
                            + "Toàn bộ dữ liệu thử đã rollback; chưa chốt workspace hoặc tiền chứng từ. "
                            + "Merge chỉ kiểm tính nguyên vẹn kế hoạch WAC, nguồn và khả năng ghi DB trước khi chuyển kết quả.");
                    return result;
                });
            } finally {
                request.setCheck(originalCheck);
            }
        }
        // Dựng vật lý theo page, sau đó replay WAC/tiền trong RAM; chỉ gom ghi ở cuối từng pha.
        // Khóa company giữ xuyên request để check/apply không nhìn hai snapshot xen kẽ của cùng công ty.
        lockWorkspaceForWrite(context, request);
        RLock distributedLock = acquireValuationLock(context.getCompanyId());
        syncLock.lock();
        try {
            Set<String> pairs = inventoryV2RebuildService == null
                    ? Set.of(InventoryV2RebuildService.ITEM_SITE)
                    : inventoryV2RebuildService.resolvePairs(request.getRebuildPairs());
            Set<String> physicalPairs = physicalPairsForRequest(pairs, request);
            Map<String, Object> physicalResult = inventoryV2RebuildService == null
                    ? Collections.emptyMap()
                    : physicalPairs.isEmpty() ? Collections.emptyMap()
                    : inventoryV2RebuildService.rebuild(
                            context.getCompanyId(), context.getRequester(), request, physicalPairs);

            Map<String, Object> historyResult = new LinkedHashMap<>();
            Map<String, Object> giResult = new LinkedHashMap<>();
            boolean workspacePrepared = inventoryV2RebuildService != null && !Boolean.TRUE.equals(request.getUseProd());
            if (pairs.contains(InventoryV2RebuildService.ITEM_SITE)) {
                Boolean rebuildFromHeader = request.getRebuildFromHeader();
                boolean itemSitePrepared = false;
                Object itemSiteBuild = physicalResult.get("itemSite");
                if (itemSiteBuild instanceof Map<?, ?> itemSiteMap) {
                    Number historyCount = itemSiteMap.get("histories") instanceof Number number ? number : null;
                    itemSitePrepared = Boolean.TRUE.equals(itemSiteMap.get("reusedExistingV2"))
                            || (historyCount != null && historyCount.longValue() > 0);
                }
                if (itemSitePrepared) {
                    request.setRebuildFromHeader(false);
                }
                try {
                    // Outer use case đã chuẩn bị schema, kiểm đơn vị và giữ khóa đến khi kết thúc transaction.
                    historyResult = replayHistory(context, request, workspacePrepared);
                    if ("error".equals(historyResult.get("status"))) {
                        throw new IllegalStateException(historyResult.toString());
                    }

                    // History đã dựng ở pha trước; không xóa/seed lại trong pha tính tiền GI.
                    // Giữ chung snapshot nguồn giữa dựng tồn và định giá để tránh tính hai lần.
                    request.setRebuildFromHeader(false);
                    giResult = recalculateGiCost(context, request, false, workspacePrepared);
                } finally {
                    request.setRebuildFromHeader(rebuildFromHeader);
                }
                if ("error".equals(giResult.get("status"))) {
                    throw new IllegalStateException(giResult.toString());
                }
            }

            Map<String, Object> combined = new HashMap<>(historyResult);
            combined.putAll(giResult);
            combined.put("status", "success");
            combined.put("checkOnly", Boolean.TRUE.equals(request.getCheck()));
            combined.put("productionWritesEnabled", Boolean.TRUE.equals(request.getUseProd()));
            combined.put("rebuildPairs", pairs);
            combined.put("months", request.getMonths() == null ? Collections.emptyList() : request.getMonths());
            combined.put("physicalInventoryV2", physicalResult);
            combined.put("targetTable", Boolean.TRUE.equals(request.getUseProd()) ? "prod" : "migrate");
            if (Boolean.TRUE.equals(request.getRebuildFromHeader()) && !Boolean.TRUE.equals(request.getCheck())
                    && !Boolean.TRUE.equals(request.getUseProd())) {
                combined.put("documentValuation", InventoryWorkspaceValuation.stage(jdbcTemplate, context));
            }
            combined.put("workspaceValidation", validateWorkspace(context, request, pairs));
            combined.put("message", Boolean.TRUE.equals(request.getCheck())
                    ? "Dry run full WAC recalculation & GI export cost sync completed successfully."
                    : "Full WAC recalculation and GI export cost sync completed successfully.");

            return combined;
        } finally {
            syncLock.unlock();
            releaseValuationLock(distributedLock);
        }
    }

    /**
     * Khóa phân tán dùng chung với WarehouseMonthlySummary. Không truyền lease time để
     * Redisson watchdog tự gia hạn khi batch chạy lâu hơn dự kiến.
     */
    private RLock acquireValuationLock(Long companyId) {
        if (redissonClient == null) {
            return null;
        }
        RLock lock = redissonClient.getLock("lock:inventory-valuation:company:" + companyId);
        try {
            if (!lock.tryLock(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException(
                        "Another inventory valuation process is running for company " + companyId);
            }
            return lock;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for inventory valuation lock", exception);
        }
    }

    private void releaseValuationLock(RLock lock) {
        if (lock != null && lock.isHeldByCurrentThread()) {
            lock.unlock();
        }
    }

    private Map<String, Object> validateWorkspace(RequestContext context, WacRecalculateRequest request,
                                                  Set<String> pairs) {
        if (Boolean.TRUE.equals(request.getUseProd())) {
            return Map.of("skipped", true);
        }
        if (!Boolean.TRUE.equals(request.getCheck()) && pairs.contains(InventoryV2RebuildService.ITEM_SITE)) {
            // History dựng từ header đã ở đơn vị gốc; bổ sung nhãn unit còn trống để có thể đối soát/merge.
            jdbcTemplate.update("""
                    UPDATE scm_inv_service.migrate_item_site_history h
                    SET unit=m.unit FROM scm_inv_service.migrate_item_site m
                    WHERE h.company_id=:companyId AND m.company_id=h.company_id AND m.id=h.item_site_id
                      AND NULLIF(TRIM(h.unit),'') IS NULL
                    """, Map.of("companyId", context.getCompanyId()));
        }
        InventoryWorkspaceValidator validator = new InventoryWorkspaceValidator(jdbcTemplate);
        Map<String, Object> report = validator.inspect(context.getCompanyId(), pairs,
                request.getMaxDifferenceDetails() == null ? 20 : request.getMaxDifferenceDetails(),
                request.getDifferenceTolerance(), rows -> mdCatalog.enrichCatalogMaps(context, rows));
        if (!Boolean.TRUE.equals(request.getCheck())) {
            validator.requireValid(report);
        }
        return report;
    }

    private void lockWorkspaceForWrite(RequestContext context, WacRecalculateRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new IllegalArgumentException("Cần chọn công ty hợp lệ trước khi chạy WAC.");
        }
        if (!Boolean.TRUE.equals(request.getUseProd()) && inventoryV2RebuildService != null) {
            inventoryV2RebuildService.prepareWorkspace();
        }
        if (!Boolean.TRUE.equals(request.getCheck())) {
            jdbcTemplate.queryForList("SELECT pg_advisory_xact_lock(:companyId)",
                    Map.of("companyId", context.getCompanyId()));
        }
        if (inventoryV2RebuildService != null) {
            inventoryV2RebuildService.validateTransactionUnits(context, request);
        }
    }

    private void sanitizeInstantParams(MapSqlParameterSource paramSource) {
        if (paramSource == null) return;
        for (String paramName : paramSource.getValues().keySet()) {
            Object value = paramSource.getValue(paramName);
            if (value instanceof java.time.Instant instant) {
                paramSource.addValue(paramName, java.sql.Timestamp.from(instant));
            }
        }
    }

    private boolean isPreparedPair(Object pairResult) {
        if (!(pairResult instanceof Map<?, ?> pairMap)) return false;
        if (Boolean.TRUE.equals(pairMap.get("reusedExistingV2"))) return true;
        return pairMap.get("histories") instanceof Number histories && histories.longValue() > 0;
    }

    private Set<String> physicalPairsForRequest(Set<String> pairs,
                                                WacRecalculateRequest request) {
        Set<String> physicalPairs = new LinkedHashSet<>(pairs);
        boolean rebuildItemSiteDirectlyFromHeaders = physicalPairs.contains(InventoryV2RebuildService.ITEM_SITE)
                && Boolean.TRUE.equals(request.getRebuildFromHeader())
                && !Boolean.TRUE.equals(request.getUseProd())
                && !Boolean.TRUE.equals(request.getCheck());
        if (rebuildItemSiteDirectlyFromHeaders) {
            // WacMigrationService owns the header-based ITEM_SITE rebuild. Letting the physical
            // copier run first would copy production history and then force rebuildFromHeader=false.
            physicalPairs.remove(InventoryV2RebuildService.ITEM_SITE);
        }
        return physicalPairs;
    }

    /** Full workspace ghi cả tập bằng một UPDATE; endpoint legacy giữ writer cũ và contract riêng. */
    private void writeReplayBatch(String table, String legacySql, List<MapSqlParameterSource> rows,
                                  Long companyId, boolean history, boolean workspaceLocked) {
        if (!workspaceLocked) {
            safeBatchUpdate(legacySql, rows);
            return;
        }
        if (!Set.of("scm_inv_service.migrate_item_site", "scm_inv_service.migrate_item_site_history").contains(table)) {
            throw new IllegalArgumentException("Unsupported replay workspace: " + table);
        }
        Map<String, String> fields = new LinkedHashMap<>(Map.of("id", "id", "available", "available",
                "average_cost", "averageCost", "last_cost", "lastCost", "standard_cost", "standardCost",
                "update_by", "updateBy"));
        if (history) {
            fields.putAll(Map.of("command", "command", "old_data", "oldData", "transaction_ids", "transactionIds",
                    "create_by", "createBy", "create_date", "createDate", "modified_date", "modifiedDate"));
        }
        List<Map<String, Object>> payload = new ArrayList<>(rows.size());
        for (MapSqlParameterSource source : rows) {
            Map<String, Object> row = new LinkedHashMap<>();
            fields.forEach((column, parameter) -> {
                Object value = source.getValue(parameter);
                row.put(column, value instanceof Date date
                        ? date.toInstant().toString() : value);
            });
            row.put("writeAvailable", source.getValue("writeAvailable"));
            payload.add(row);
        }
        String historyColumns = history ? ",command=p.command,old_data=p.old_data,transaction_ids=p.transaction_ids,"
                + "create_by=p.create_by,create_date=p.create_date,modified_date=p.modified_date"
                : ",modified_date=NOW()";
        String statement = "UPDATE " + table + " t SET available=CASE WHEN (raw->>'writeAvailable')::boolean"
                + " THEN p.available ELSE t.available END,average_cost=p.average_cost,last_cost=p.last_cost,"
                + "standard_cost=p.standard_cost,update_by=p.update_by,version=COALESCE(t.version,0)+1"
                + historyColumns + " FROM jsonb_array_elements(CAST(:rows AS jsonb)) raw"
                + " CROSS JOIN LATERAL jsonb_populate_record(NULL::" + table + ",raw) p"
                + " WHERE t.company_id=:companyId AND t.id=p.id";
        int updated = jdbcTemplate.update(statement, Map.of("companyId", companyId, "rows", toJson(payload)));
        if (updated != rows.size()) {
            throw new IllegalStateException(
                    "Số history/master WAC cập nhật không khớp; toàn bộ workspace phải rollback.");
        }
    }

    /** Gom tham số trong RAM, sau đó gửi JDBC batch tối đa 1000 row/lượt; không executeUpdate từng movement. */
    private void safeBatchUpdate(String sql, List<MapSqlParameterSource> parameterSources) {
        if (parameterSources.isEmpty()) {
            return;
        }

        for (MapSqlParameterSource paramSource : parameterSources) {
            sanitizeInstantParams(paramSource);
        }
        int batchSize = 1000;
        int total = parameterSources.size();
        for (int i = 0; i < total; i += batchSize) {
            List<MapSqlParameterSource> subList = parameterSources.subList(i, Math.min(i + batchSize, total));
            SqlParameterSource[] array = new SqlParameterSource[subList.size()];
            for (int j = 0; j < subList.size(); j++) {
                array[j] = subList.get(j);
            }
            jdbcTemplate.batchUpdate(sql, array);
        }
    }

    /**
     * Normalize JSON/JSONB transaction_ids so TRANSFER replay can use the exact
     * inv_transaction cost instead of a header-level blended cost.
     */
    private List<Long> parseTransactionIds(Object rawValue) {
        if (rawValue == null) return Collections.emptyList();
        Object value = rawValue;
        if (!(value instanceof Collection<?>)) {
            String json = value.toString().trim();
            if (json.isEmpty() || "null".equalsIgnoreCase(json)) {
                return Collections.emptyList();
            }
            try {
                value = objectMapper.readValue(json, Object.class);
            } catch (Exception exception) {
                throw new IllegalStateException(
                        "Invalid item_site_history.transaction_ids JSON: " + json, exception);
            }
        }
        if (!(value instanceof Collection<?> collection)) {
            throw new IllegalStateException(
                    "item_site_history.transaction_ids must be a JSON array: " + value);
        }
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (Object item : collection) {
            Long id;
            if (item instanceof Number number) {
                id = number.longValue();
            } else {
                try {
                    id = item == null ? null : Long.valueOf(item.toString());
                } catch (NumberFormatException ignored) {
                    id = null;
                }
            }
            if (id == null) {
                throw new IllegalStateException(
                        "Invalid inv_transaction id in item_site_history.transaction_ids: " + item);
            }
            ids.add(id);
        }
        return List.copyOf(ids);
    }

    private Long getLong(Map<String, Object> map, String key) {
        if (map == null) return null;
        Object val = map.get(key);
        if (val instanceof Number) return ((Number) val).longValue();
        if (val != null) {
            try {
                return Long.parseLong(val.toString());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private String getString(Map<String, Object> map, String key) {
        if (map == null) return null;
        Object val = map.get(key);
        return val != null ? val.toString() : null;
    }

    private BigDecimal getBigDecimal(Map<String, Object> map, String key) {
        if (map == null) return null;
        Object val = map.get(key);
        if (val instanceof BigDecimal bd) return bd;
        if (val instanceof Number num) return new BigDecimal(num.toString());
        if (val != null) {
            try {
                return new BigDecimal(val.toString());
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    private Boolean getBoolean(Map<String, Object> map, String key) {
        if (map == null) return null;
        Object val = map.get(key);
        if (val instanceof Boolean b) return b;
        if (val != null) return Boolean.parseBoolean(val.toString());
        return null;
    }

    private BigDecimal nvl(BigDecimal val) {
        return val != null ? val : BigDecimal.ZERO;
    }

    static boolean isTransferTransaction(String transaction) {
        if (transaction == null) return false;
        String normalized = transaction.trim().toUpperCase(Locale.ROOT);
        return normalized.equals(ApplicationConstants.TransactionType.TRANSFER.getValue())
                || normalized.startsWith(ApplicationConstants.TransactionType.TRANSFER.getValue() + "-");
    }

    static boolean isInboundTransaction(String transaction, String transType) {
        String normalizedTransaction = normalizeTransactionType(transaction);
        String normalizedTransType = normalizeTransactionType(transType);
        // GI-RET là trả hàng nhà cung cấp trong luồng hiện tại: xuất khỏi kho theo
        // giá gốc lô. Không dùng danh sách INBOUND_TYPES vì enum cũ xếp GI-RET vào nhập.
        if (isGiReturnTransaction(transaction, transType)) return false;
        return normalizedTransaction.equals(MigrationConstants.TransactionType.GR)
                || normalizedTransaction.startsWith("GR-")
                || normalizedTransaction.equals("INV-GR")
                || normalizedTransaction.equals("SR")
                || normalizedTransaction.equals("ADJ-IN")
                || normalizedTransType.equals(MigrationConstants.TransactionType.GR)
                || normalizedTransType.startsWith("GR-")
                || normalizedTransType.equals("INV-GR")
                || normalizedTransType.equals("SR")
                || normalizedTransType.equals("ADJ-IN");
    }

    static boolean isOutboundTransaction(String transaction, String transType) {
        String normalizedTransaction = normalizeTransactionType(transaction);
        String normalizedTransType = normalizeTransactionType(transType);
        return isGiReturnTransaction(transaction, transType)
                || normalizedTransaction.equals(MigrationConstants.TransactionType.GI)
                || normalizedTransaction.startsWith("GI-")
                || normalizedTransaction.equals("INV-GI")
                || normalizedTransaction.equals("SI")
                || normalizedTransaction.equals("ADJ-OUT")
                || normalizedTransType.equals(MigrationConstants.TransactionType.GI)
                || normalizedTransType.startsWith("GI-")
                || normalizedTransType.equals("INV-GI")
                || normalizedTransType.equals("SI")
                || normalizedTransType.equals("ADJ-OUT");
    }

    static boolean isAdjustmentTransaction(String transaction, String transType) {
        String normalizedTransaction = normalizeTransactionType(transaction);
        String normalizedTransType = normalizeTransactionType(transType);
        return normalizedTransaction.equals("ADJ")
                || normalizedTransaction.startsWith("ADJ-")
                || normalizedTransType.equals("ADJ")
                || normalizedTransType.startsWith("ADJ-");
    }

    static boolean isGiReturnTransaction(String transaction, String transType) {
        return "GI-RET".equals(normalizeTransactionType(transaction))
                || "GI-RET".equals(normalizeTransactionType(transType));
    }

    static String resolveMovementCommand(
            String storedCommand,
            String transaction,
            String transType,
            boolean reversed
    ) {
        String normalizedStoredCommand = normalizeTransactionType(storedCommand);
        if (CMD_INCREASE.equals(normalizedStoredCommand)
                || CMD_DECREASE.equals(normalizedStoredCommand)) {
            return normalizedStoredCommand;
        }

        String command;
        if (isInboundTransaction(transaction, transType)) {
            command = CMD_INCREASE;
        } else if (isOutboundTransaction(transaction, transType)) {
            command = CMD_DECREASE;
        } else {
            // Không đoán chiều của TRANSFER hoặc loại legacy chưa nhận diện khi
            // history không có command. Giữ fallback INCREASE tương thích dữ liệu cũ;
            // rebuild TRANSFER luôn tạo command từ lot SOURCE/TARGET.
            command = CMD_INCREASE;
        }
        if (!reversed) return command;
        return CMD_INCREASE.equals(command) ? CMD_DECREASE : CMD_INCREASE;
    }

    private static String normalizeTransactionType(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Một TRANSFER có cả INCREASE và DECREASE cân nhau trong cùng item_site là
     * điều chuyển nội bộ cùng pricing bucket. Replay phải giữ nguyên WAC bucket.
     */
    static Set<Long> findNeutralTransferHeaderIds(List<Map<String, Object>> rows) {
        Map<Long, TransferMovementBalance> balances = new HashMap<>();
        for (Map<String, Object> row : Optional.ofNullable(rows).orElse(List.of())) {
            Object headerIdValue = row.get("inv_header_id");
            if (!(headerIdValue instanceof Number number)
                    || !isTransferTransaction(Objects.toString(
                    row.get("header_transaction"), null))) {
                continue;
            }
            String command = Objects.toString(row.get("command"), "");
            BigDecimal quantity;
            try {
                quantity = row.get("quantity") == null
                        ? BigDecimal.ZERO
                        : new BigDecimal(row.get("quantity").toString()).abs();
            } catch (NumberFormatException ignored) {
                continue;
            }
            TransferMovementBalance balance = balances.computeIfAbsent(
                    number.longValue(), ignored -> new TransferMovementBalance());
            if (CMD_INCREASE.equalsIgnoreCase(command)) {
                balance.increase = balance.increase.add(quantity);
            } else if (CMD_DECREASE.equalsIgnoreCase(command)) {
                balance.decrease = balance.decrease.add(quantity);
            }
        }
        return balances.entrySet().stream()
                .filter(entry -> entry.getValue().increase.compareTo(BigDecimal.ZERO) > 0)
                .filter(entry -> entry.getValue().decrease.compareTo(BigDecimal.ZERO) > 0)
                .filter(entry -> entry.getValue().increase.compareTo(entry.getValue().decrease) == 0)
                .map(Map.Entry::getKey)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private static final class TransferMovementBalance {
        private BigDecimal increase = BigDecimal.ZERO;
        private BigDecimal decrease = BigDecimal.ZERO;
    }

    private List<ItemSiteTarget> validateTargets(List<ItemSiteTarget> targets) {
        if (targets == null || targets.isEmpty()) {
            return Collections.emptyList();
        }
        List<ItemSiteTarget> validTargets = targets.stream()
                .filter(Objects::nonNull)
                .toList();
        if (validTargets.size() != targets.size() || validTargets.stream()
                .anyMatch(target -> target.getItemId() == null || target.getSiteId() == null)) {
            throw new IllegalArgumentException("Each WAC target must contain both itemId and siteId.");
        }
        return validTargets;
    }

    private void appendTargetFilter(
            StringBuilder sql,
            Map<String, Object> params,
            List<ItemSiteTarget> targets,
            String siteColumn,
            String itemColumn,
            boolean companyPricing
    ) {
        List<String> predicates = new ArrayList<>();
        for (int index = 0; index < targets.size(); index++) {
            ItemSiteTarget target = targets.get(index);
            String itemParam = "targetItem" + index;
            params.put(itemParam, target.getItemId());
            if (companyPricing) {
                predicates.add(itemColumn + " = :" + itemParam);
            } else {
                String siteParam = "targetSite" + index;
                params.put(siteParam, target.getSiteId());
                predicates.add("(" + itemColumn + " = :" + itemParam
                        + " AND " + siteColumn + " = :" + siteParam + ")");
            }
        }
        sql.append(" AND (").append(String.join(" OR ", predicates)).append(")");
    }

    private boolean isCompanyPricing(Long companyId) {
        String sql = """
            SELECT UPPER(COALESCE(config::jsonb ->> 'type', 'COMPANY')) AS pricing_scope
            FROM scm_inv_service.config
            WHERE company_id = :companyId AND type = 'item_site' AND status = 1
            ORDER BY create_date DESC, id DESC
            LIMIT 1
            """;
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, Map.of("companyId", companyId));
        if (rows.isEmpty()) {
            return true;
        }
        return !"SITE".equalsIgnoreCase(getString(rows.get(0), "pricing_scope"));
    }

    private String[] resolveTables(WacRecalculateRequest request) {
        // Safety boundary: only the explicit boolean may select production tables.
        // targetTable is retained for backward-compatible payloads but cannot enable PROD.
        boolean useProd = Boolean.TRUE.equals(request.getUseProd());

        String siteTable = useProd ? "scm_inv_service.item_site" : "scm_inv_service.migrate_item_site";
        String historyTable = useProd ? "scm_inv_service.item_site_history" : "scm_inv_service.migrate_item_site_history";
        return new String[]{siteTable, historyTable};
    }

    private void ensureMigrateDataSeeded(String siteTable, String historyTable, boolean forceRebuild,
                                    Long companyId, boolean companyPricing, String requester, String catalog) {
        ensureMigrateDataSeeded(siteTable, historyTable, forceRebuild, companyId, companyPricing, requester, List.of(), catalog);
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    private void ensureMigrateDataSeeded(String siteTable, String historyTable, boolean forceRebuild,
                                        Long companyId, boolean companyPricing, String requester,
                                        List<Long> itemIds) {
        if ("scm_inv_service.migrate_item_site".equals(siteTable) && "scm_inv_service.migrate_item_site_history".equals(historyTable)) {
            try {
                Map<String, Object> seedParams = new HashMap<>();
                seedParams.put("companyId", companyId);
                seedParams.put("resyncItemIds", InventoryResyncScope.bindIds(itemIds));
                String itemScope = itemIds.isEmpty() ? "" : " AND it.item_id = ANY(CAST(:resyncItemIds AS bigint[])) ";
                String transferItemScope = itemIds.isEmpty() ? "" : " AND lt.item_id = ANY(CAST(:resyncItemIds AS bigint[])) ";
                String pricingSiteSql = companyPricing ? "CAST(0 AS bigint)" : "it.site_id";
                String seedSiteJoin = companyPricing ? "s.site_id = 0" : "s.site_id = it.site_id";
                Long migrateHistoryCount = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM scm_inv_service.migrate_item_site_history WHERE company_id = :companyId",
                        Map.of("companyId", companyId), Long.class);
                if (forceRebuild || migrateHistoryCount == null || migrateHistoryCount == 0) {
                    log.info("Khởi tạo lại bảng migrate từ toàn bộ chứng từ inv_header & inv_transaction đã duyệt (forceRebuild = {})...", forceRebuild);

                    if (forceRebuild) {
                        jdbcTemplate.update("DELETE FROM scm_inv_service.migrate_item_site_history WHERE company_id = :companyId", Map.of("companyId", companyId));
                        jdbcTemplate.update("DELETE FROM scm_inv_service.migrate_item_site WHERE company_id = :companyId", Map.of("companyId", companyId));
                    }

                    Long origHistoryCount = jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM scm_inv_service.item_site_history WHERE company_id = :companyId",
                            Map.of("companyId", companyId), Long.class);
                    boolean rebuildFromHeaders = forceRebuild
                            || origHistoryCount == null || origHistoryCount == 0;
                    if (!rebuildFromHeaders) {
                        jdbcTemplate.update("INSERT INTO scm_inv_service.migrate_item_site SELECT * FROM scm_inv_service.item_site WHERE company_id = :companyId ON CONFLICT DO NOTHING", Map.of("companyId", companyId));
                        jdbcTemplate.update("INSERT INTO scm_inv_service.migrate_item_site_history SELECT * FROM scm_inv_service.item_site_history WHERE company_id = :companyId ON CONFLICT DO NOTHING", Map.of("companyId", companyId));
                    } else {
                        // Master gốc luôn giữ nguyên ID trong migrate để có thể đối chiếu/migrate ngược.
                        // Candidate từ transaction phía dưới chỉ sinh thêm khi nguồn chưa có cặp đó.
                        if (!forceRebuild) {
                            jdbcTemplate.update("INSERT INTO scm_inv_service.migrate_item_site "
                                + "SELECT * FROM scm_inv_service.item_site WHERE company_id = :companyId "
                                + "ON CONFLICT DO NOTHING", Map.of("companyId", companyId));
                        }
                        // Tự động quét toàn bộ inv_header & inv_transaction đã duyệt (status = 1) để tái tạo sạch lại migrate từ đầu phiếu
                        String seedSiteCandidateSql = """
                            SELECT DISTINCT ON (it.company_id, %s, it.item_id)
                                   source_site.id AS source_id, it.company_id, %s AS site_id, it.item_id, item.unit
                            FROM scm_inv_service.inv_transaction it
                            JOIN scm_inv_service.inv_header ih ON it.inv_header_id = ih.id
                            JOIN scm_inv_service.item item ON item.id = it.item_id AND item.company_id = it.company_id
                            LEFT JOIN scm_inv_service.item_site source_site ON source_site.company_id=it.company_id
                              AND source_site.site_id=%s AND source_site.item_id=it.item_id
                            WHERE ih.status = 1 AND it.status <> 0 AND it.company_id = :companyId
                              AND it.site_id IS NOT NULL AND it.item_id IS NOT NULL
                              %s
                            ORDER BY it.company_id, %s, it.item_id, it.create_date, it.id
                            """.formatted(pricingSiteSql, pricingSiteSql, pricingSiteSql, itemScope, pricingSiteSql);
                        List<Map<String, Object>> siteCandidates = new ArrayList<>(
                                jdbcTemplate.queryForList(
                                        seedSiteCandidateSql, seedParams));
                        // TRANSFER V2 chỉ có site nguồn trên inv_transaction; site
                        // đích nằm ở lot_transaction TARGET. Nạp cả hai vế để rebuild
                        // không bỏ sót item_site đích khi master production chưa có.
                        String transferPricingSiteSql = companyPricing ? "CAST(0 AS bigint)" : "lt.site_id";
                        siteCandidates.addAll(jdbcTemplate.queryForList("""
                            SELECT DISTINCT ON (lt.company_id, %s, lt.item_id)
                                   source_site.id AS source_id, lt.company_id,
                                   %s AS site_id, lt.item_id, item.unit
                            FROM scm_inv_service.lot_transaction lt
                            JOIN scm_inv_service.inv_header ih
                              ON ih.company_id = lt.company_id AND ih.id = lt.inv_header_id
                            JOIN scm_inv_service.item item
                              ON item.id = lt.item_id AND item.company_id = lt.company_id
                            LEFT JOIN scm_inv_service.item_site source_site
                              ON source_site.company_id = lt.company_id
                             AND source_site.site_id = %s AND source_site.item_id = lt.item_id
                            WHERE ih.status = 1 AND lt.status <> 0
                              AND lt.company_id = :companyId
                              AND ih.transaction LIKE 'TRANSFER%%'
                              AND LOWER(COALESCE(lt.ref_type,'')) IN ('source','target')
                              AND lt.site_id IS NOT NULL AND lt.item_id IS NOT NULL
                              %s
                            ORDER BY lt.company_id, %s, lt.item_id, lt.create_date, lt.id
                            """.formatted(
                                transferPricingSiteSql, transferPricingSiteSql,
                                transferPricingSiteSql, transferItemScope, transferPricingSiteSql),
                                seedParams));
                        String insertSiteSql = """
                            INSERT INTO scm_inv_service.migrate_item_site
                                (id, company_id, site_id, item_id, unit, available, average_cost,
                                 status, create_by, create_date, update_by, modified_date)
                            VALUES (:id, :companyId, :siteId, :itemId, :unit, 0, 0, 1,
                                    'system', NOW(), :requester, NOW())
                            ON CONFLICT DO NOTHING
                            """;
                        // Receipt và hai vế transfer có thể cùng bucket COMPANY/SITE. DISTINCT riêng từng query
                        // chưa đủ; gom khóa trước sinh ID để không tạo nhiều item_site mới cho cùng một bucket.
                        Map<String, Map<String, Object>> distinctSites = new LinkedHashMap<>();
                        for (Map<String, Object> candidate : siteCandidates) {
                            String bucket = candidate.get("company_id") + ":" + candidate.get("site_id")
                                    + ":" + candidate.get("item_id");
                            distinctSites.putIfAbsent(bucket, candidate);
                        }
                        SqlParameterSource[] siteParams = distinctSites.values().stream()
                                .map(row -> new MapSqlParameterSource()
                                        .addValue("id", Optional.ofNullable(getLong(row, "source_id"))
                                                .orElseGet(() -> SnowflakeId.getInstance().nextId()))
                                        .addValue("companyId", getLong(row, "company_id"))
                                        .addValue("siteId", getLong(row, "site_id"))
                                        .addValue("itemId", getLong(row, "item_id"))
                                        .addValue("unit", getString(row, "unit"))
                                        .addValue("requester", requester))
                                .toArray(SqlParameterSource[]::new);
                        if (siteParams.length > 0) {
                            jdbcTemplate.batchUpdate(insertSiteSql, siteParams);
                        }

                        String missingConversionSql = """
                            SELECT COUNT(*)
                            FROM scm_inv_service.inv_transaction it
                            JOIN scm_inv_service.inv_header ih ON ih.id = it.inv_header_id
                            JOIN scm_inv_service.migrate_item_site s ON s.company_id = it.company_id
                                AND %s AND s.item_id = it.item_id
                            LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(s.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                            LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(s.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                            WHERE ih.status = 1 AND it.status <> 0 AND it.company_id = :companyId
                              AND COALESCE(LOWER(it.unit), '') <> COALESCE(LOWER(s.unit), '')
                              AND direct_exchange.rate IS NULL AND reverse_exchange.rate IS NULL
                                    AND NOT EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                            """.formatted(seedSiteJoin);
                        Long missingConversions = jdbcTemplate.queryForObject(
                                InventoryUnitConversionSql.withEvidence(missingConversionSql),
                                Map.of("companyId", companyId), Long.class);
                        if (missingConversions != null && missingConversions > 0) {
                            throw new IllegalStateException("Missing unit conversion for " + missingConversions
                                    + " inventory transaction(s) of company " + companyId);
                        }

                        String historyCandidateSql = """
                            SELECT
                                CASE WHEN source_history.source_count = 1
                                     THEN source_history.source_id END AS source_id,
                                it.company_id,
                                s.id AS item_site_id,
                                %s AS site_id,
                                it.item_id,
                                it.inv_header_id,
                                SUM(CASE
                                    WHEN COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(s.unit), '') THEN it.quantity
                                    WHEN LOWER(it.base_unit)=LOWER(s.unit) AND it.base_quantity>0
                                    AND EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                    THEN it.base_quantity
                                    WHEN direct_exchange.rate > 0 THEN it.quantity * direct_exchange.rate
                                    WHEN reverse_exchange.rate > 0 THEN it.quantity / reverse_exchange.rate
                                    ELSE NULL
                                END) AS quantity,
                                CASE
                                    WHEN ih.transaction LIKE 'GR%%'
                                      OR UPPER(COALESCE(ih.transaction, '')) IN ('INV-GR', 'SR', 'ADJ-IN')
                                      OR UPPER(COALESCE(ih.trans_type, '')) IN ('INV-GR', 'SR', 'ADJ-IN')
                                    THEN CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                                              THEN 'DECREASE' ELSE 'INCREASE' END
                                    WHEN ih.transaction LIKE 'GI%%'
                                      OR UPPER(COALESCE(ih.transaction, '')) IN ('INV-GI', 'SI', 'ADJ-OUT')
                                      OR UPPER(COALESCE(ih.trans_type, '')) IN ('INV-GI', 'SI', 'ADJ-OUT', 'GI-RET')
                                    THEN CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                                              THEN 'INCREASE' ELSE 'DECREASE' END
                                    ELSE 'INCREASE'
                                END AS command,
                                ih.transaction AS action,
                                COALESCE(ih.create_by, MIN(it.create_by), 'system') AS create_by,
                                COALESCE(ih.trans_date, ih.create_date, MIN(it.create_date), NOW()) AS create_date,
                                COALESCE(ih.update_by, ih.create_by, MIN(it.update_by), MIN(it.create_by), 'system') AS update_by,
                                '[' || STRING_AGG(it.id::text, ',' ORDER BY it.create_date, it.id) || ']' AS transaction_ids
                            FROM scm_inv_service.inv_transaction it
                            JOIN scm_inv_service.inv_header ih ON it.inv_header_id = ih.id
                            JOIN scm_inv_service.migrate_item_site s ON s.company_id = it.company_id AND %s AND s.item_id = it.item_id
                            LEFT JOIN LATERAL (
                                SELECT MIN(source.id) AS source_id, COUNT(*) AS source_count
                                FROM scm_inv_service.item_site_history source
                                WHERE source.company_id = it.company_id
                                  AND source.item_site_id = s.id
                                  AND source.inv_header_id = it.inv_header_id
                                  AND source.status = 1
                            ) source_history ON TRUE
                            LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(s.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                            LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(s.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                            WHERE ih.status = 1 AND it.status <> 0 AND it.company_id = :companyId
                              AND ih.transaction NOT LIKE 'TRANSFER%%'
                              AND (COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(s.unit), '')
                                   OR direct_exchange.rate > 0 OR reverse_exchange.rate > 0)
                            GROUP BY it.company_id, s.id, %s, it.item_id, it.inv_header_id,
                                     ih.transaction, ih.trans_type, ih.ref_type, ih.create_by, ih.trans_date, ih.create_date, ih.update_by,
                                     source_history.source_id, source_history.source_count
                            """.formatted(pricingSiteSql, seedSiteJoin, pricingSiteSql);
                        List<Map<String, Object>> historyCandidates = new ArrayList<>(
                                jdbcTemplate.queryForList(
                                        InventoryUnitConversionSql.withEvidence(historyCandidateSql),
                                        Map.of("companyId", companyId)));

                        // Rebuild TRANSFER từ lot_transaction thay vì inv_transaction:
                        // inv_transaction chỉ lưu nguồn, còn mỗi lot allocation mang
                        // đầy đủ SOURCE/TARGET và site thực tế. Gom các lot theo từng
                        // inv_transaction/ref_type: một transaction có thể có hàng trăm
                        // cặp lot nhưng vẫn chỉ tạo đúng một movement nguồn và một movement đích.
                        String transferHistoryPricingSiteSql = companyPricing ? "CAST(0 AS bigint)" : "lt.site_id";
                        String transferHistorySiteJoin = companyPricing
                                ? "s.site_id = 0" : "s.site_id = lt.site_id";
                        List<Map<String, Object>> transferHistoryCandidates = jdbcTemplate.queryForList("""
                            SELECT
                                CASE WHEN source_history.source_count = 1
                                     THEN source_history.source_id END AS source_id,
                                lt.company_id,
                                s.id AS item_site_id,
                                %s AS site_id,
                                lt.item_id,
                                lt.inv_header_id,
                                SUM(CASE
                                    -- TRANSFER V2 phân bổ lot bằng baseQuantity; unit trên
                                    -- lot_transaction có thể vẫn là unit người dùng chọn.
                                    -- Không được quy đổi lần hai khi rebuild.
                                    WHEN ih.transaction LIKE 'TRANSFER%%' THEN lt.quantity
                                    WHEN COALESCE(LOWER(lt.unit), '') = COALESCE(LOWER(s.unit), '') THEN lt.quantity
                                    WHEN direct_exchange.rate > 0 THEN lt.quantity * direct_exchange.rate
                                    WHEN reverse_exchange.rate > 0 THEN lt.quantity / reverse_exchange.rate
                                    ELSE NULL
                                END) AS quantity,
                                SUM(CASE WHEN ih.transaction NOT LIKE 'TRANSFER%%'
                                             AND COALESCE(LOWER(lt.unit), '') <> COALESCE(LOWER(s.unit), '')
                                             AND direct_exchange.rate IS NULL AND reverse_exchange.rate IS NULL
                                         THEN 1 ELSE 0 END) AS missing_conversion_count,
                                CASE WHEN LOWER(lt.ref_type) = 'source'
                                     THEN 'DECREASE' ELSE 'INCREASE' END AS command,
                                ih.transaction AS action,
                                COALESCE(ih.create_by, MIN(lt.create_by), 'system') AS create_by,
                                COALESCE(ih.trans_date, ih.create_date, MIN(lt.create_date), NOW()) AS create_date,
                                COALESCE(ih.update_by, ih.create_by, MIN(lt.update_by), MIN(lt.create_by), 'system') AS update_by,
                                (JSONB_AGG(DISTINCT lt.inv_transaction_id) FILTER
                                    (WHERE lt.inv_transaction_id IS NOT NULL))::text AS transaction_ids
                            FROM scm_inv_service.lot_transaction lt
                            JOIN scm_inv_service.inv_header ih
                              ON ih.company_id = lt.company_id AND ih.id = lt.inv_header_id
                            JOIN scm_inv_service.migrate_item_site s
                              ON s.company_id = lt.company_id AND %s AND s.item_id = lt.item_id
                            LEFT JOIN LATERAL (
                                SELECT MIN(source.id) AS source_id, COUNT(*) AS source_count
                                FROM scm_inv_service.item_site_history source
                                WHERE source.company_id = lt.company_id
                                  AND source.item_site_id = s.id
                                  AND source.inv_header_id = lt.inv_header_id
                                  AND source.status = 1
                                  AND UPPER(COALESCE(source.command,'')) =
                                      CASE WHEN LOWER(lt.ref_type) = 'source'
                                           THEN 'DECREASE' ELSE 'INCREASE' END
                            ) source_history ON TRUE
                            LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                                WHERE exchange.company_id = lt.company_id AND exchange.item_id = lt.item_id
                                  AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(lt.unit)
                                  AND LOWER(exchange.to_unit) = LOWER(s.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1
                            ) direct_exchange ON TRUE
                            LEFT JOIN LATERAL (SELECT rate FROM scm_inv_service.item_exchange exchange
                                WHERE exchange.company_id = lt.company_id AND exchange.item_id = lt.item_id
                                  AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(s.unit)
                                  AND LOWER(exchange.to_unit) = LOWER(lt.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1
                            ) reverse_exchange ON TRUE
                            WHERE ih.status = 1 AND lt.status <> 0 AND lt.company_id = :companyId
                              AND ih.transaction LIKE 'TRANSFER%%'
                              AND LOWER(COALESCE(lt.ref_type,'')) IN ('source','target')
                            GROUP BY lt.company_id, s.id, %s, lt.item_id, lt.inv_header_id,
                                     lt.inv_transaction_id,
                                     LOWER(lt.ref_type), ih.transaction, ih.create_by,
                                     ih.trans_date, ih.create_date, ih.update_by,
                                     source_history.source_id, source_history.source_count
                            """.formatted(
                                transferHistoryPricingSiteSql, transferHistorySiteJoin,
                                transferHistoryPricingSiteSql),
                                Map.of("companyId", companyId));
                        for (Map<String, Object> transferCandidate : transferHistoryCandidates) {
                            Long missingConversionCount = getLong(
                                    transferCandidate, "missing_conversion_count");
                            if (missingConversionCount != null && missingConversionCount > 0) {
                                throw new IllegalStateException(
                                        "Missing unit conversion for TRANSFER header/itemSite "
                                                + getLong(transferCandidate, "inv_header_id") + "/"
                                                + getLong(transferCandidate, "item_site_id"));
                            }
                        }
                        historyCandidates.addAll(transferHistoryCandidates);
                        String insertHistorySql = """
                            INSERT INTO scm_inv_service.migrate_item_site_history (
                                id, company_id, item_site_id, site_id, item_id, inv_header_id,
                                quantity, command, action, status, create_by, create_date,
                                update_by, modified_date, transaction_ids)
                            VALUES (:id, :companyId, :itemSiteId, :siteId, :itemId, :invHeaderId,
                                    :quantity, :command, :action, 1, :createBy, :createDate,
                                    :updateBy, :modifiedDate, :transactionIds)
                            ON CONFLICT DO NOTHING
                            """;
                        SqlParameterSource[] historyParams = historyCandidates.stream()
                                .map(row -> new MapSqlParameterSource()
                                        .addValue("id", Optional.ofNullable(getLong(row, "source_id"))
                                                .orElseGet(() -> SnowflakeId.getInstance().nextId()))
                                        .addValue("companyId", getLong(row, "company_id"))
                                        .addValue("itemSiteId", getLong(row, "item_site_id"))
                                        .addValue("siteId", getLong(row, "site_id"))
                                        .addValue("itemId", getLong(row, "item_id"))
                                        .addValue("invHeaderId", getLong(row, "inv_header_id"))
                                        .addValue("quantity", getBigDecimal(row, "quantity"))
                                        .addValue("command", getString(row, "command"))
                                        .addValue("action", getString(row, "action"))
                                        .addValue("createBy", getString(row, "create_by"))
                                        .addValue("createDate", row.get("create_date"))
                                        .addValue("updateBy", requester)
                                        .addValue("modifiedDate", nextHistoryModifiedDate())
                                        .addValue("transactionIds", getString(row, "transaction_ids")))
                                .toArray(SqlParameterSource[]::new);
                        if (historyParams.length > 0) {
                            jdbcTemplate.batchUpdate(insertHistorySql, historyParams);
                        }
                    }
                }
            } catch (Exception e) {
                throw new IllegalStateException("Failed to initialize WAC migrate data for company " + companyId, e);
            }
        }
    }
    */
    private void ensureMigrateDataSeeded(String siteTable, String historyTable, boolean forceRebuild,
                                        Long companyId, boolean companyPricing, String requester,
                                        List<Long> itemIds, String catalog) {
        if ("scm_inv_service.migrate_item_site".equals(siteTable) && "scm_inv_service.migrate_item_site_history".equals(historyTable)) {
            try {
                Map<String, Object> seedParams = new HashMap<>();
                seedParams.put("companyId", companyId);
                seedParams.put("mdItems", catalog);
                seedParams.put("resyncItemIds", InventoryResyncScope.bindIds(itemIds));
                String itemScope = itemIds.isEmpty() ? "" : " AND it.item_id = ANY(CAST(:resyncItemIds AS bigint[])) ";
                String transferItemScope = itemIds.isEmpty() ? "" : " AND lt.item_id = ANY(CAST(:resyncItemIds AS bigint[])) ";
                String pricingSiteSql = companyPricing ? "CAST(0 AS bigint)" : "it.site_id";
                String seedSiteJoin = companyPricing ? "s.site_id = 0" : "s.site_id = it.site_id";
                Long migrateHistoryCount = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM scm_inv_service.migrate_item_site_history WHERE company_id = :companyId",
                        Map.of("companyId", companyId), Long.class);
                if (forceRebuild || migrateHistoryCount == null || migrateHistoryCount == 0) {
                    log.info("Khởi tạo lại bảng migrate từ toàn bộ chứng từ inv_header & inv_transaction đã duyệt (forceRebuild = {})...", forceRebuild);

                    if (forceRebuild) {
                        jdbcTemplate.update("DELETE FROM scm_inv_service.migrate_item_site_history WHERE company_id = :companyId", Map.of("companyId", companyId));
                        jdbcTemplate.update("DELETE FROM scm_inv_service.migrate_item_site WHERE company_id = :companyId", Map.of("companyId", companyId));
                    }

                    Long origHistoryCount = jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM scm_inv_service.item_site_history WHERE company_id = :companyId",
                            Map.of("companyId", companyId), Long.class);
                    boolean rebuildFromHeaders = forceRebuild
                            || origHistoryCount == null || origHistoryCount == 0;
                    if (!rebuildFromHeaders) {
                        jdbcTemplate.update("INSERT INTO scm_inv_service.migrate_item_site SELECT * FROM scm_inv_service.item_site WHERE company_id = :companyId ON CONFLICT DO NOTHING", Map.of("companyId", companyId));
                        jdbcTemplate.update("INSERT INTO scm_inv_service.migrate_item_site_history SELECT * FROM scm_inv_service.item_site_history WHERE company_id = :companyId ON CONFLICT DO NOTHING", Map.of("companyId", companyId));
                    } else {
                        // Master gốc luôn giữ nguyên ID trong migrate để có thể đối chiếu/migrate ngược.
                        // Candidate từ transaction phía dưới chỉ sinh thêm khi nguồn chưa có cặp đó.
                        if (!forceRebuild) {
                            jdbcTemplate.update("INSERT INTO scm_inv_service.migrate_item_site "
                                + "SELECT * FROM scm_inv_service.item_site WHERE company_id = :companyId "
                                + "ON CONFLICT DO NOTHING", Map.of("companyId", companyId));
                        }
                        // Tự động quét toàn bộ inv_header & inv_transaction đã duyệt (status = 1) để tái tạo sạch lại migrate từ đầu phiếu
                        String seedSiteCandidateSql = """
                            SELECT DISTINCT ON (it.company_id, %s, it.item_id)
                                   source_site.id AS source_id, it.company_id, %s AS site_id, it.item_id, item.unit
                            FROM scm_inv_service.inv_transaction it
                            JOIN scm_inv_service.inv_header ih ON it.inv_header_id = ih.id
                            JOIN md_items item ON item.id = it.item_id AND item.company_id = it.company_id
                            LEFT JOIN scm_inv_service.item_site source_site ON source_site.company_id=it.company_id
                              AND source_site.site_id=%s AND source_site.item_id=it.item_id
                            WHERE ih.status = 1 AND it.status <> 0 AND it.company_id = :companyId
                              AND it.site_id IS NOT NULL AND it.item_id IS NOT NULL
                              %s
                            ORDER BY it.company_id, %s, it.item_id, it.create_date, it.id
                            """.formatted(pricingSiteSql, pricingSiteSql, pricingSiteSql, itemScope, pricingSiteSql);
                        List<Map<String, Object>> siteCandidates = new ArrayList<>(
                                jdbcTemplate.queryForList(
                                        InventoryUnitConversionSql.withCatalog(seedSiteCandidateSql), seedParams));
                        // TRANSFER V2 chỉ có site nguồn trên inv_transaction; site
                        // đích nằm ở lot_transaction TARGET. Nạp cả hai vế để rebuild
                        // không bỏ sót item_site đích khi master production chưa có.
                        String transferPricingSiteSql = companyPricing ? "CAST(0 AS bigint)" : "lt.site_id";
                        siteCandidates.addAll(jdbcTemplate.queryForList(InventoryUnitConversionSql.withCatalog("""
                            SELECT DISTINCT ON (lt.company_id, %s, lt.item_id)
                                   source_site.id AS source_id, lt.company_id,
                                   %s AS site_id, lt.item_id, item.unit
                            FROM scm_inv_service.lot_transaction lt
                            JOIN scm_inv_service.inv_header ih
                              ON ih.company_id = lt.company_id AND ih.id = lt.inv_header_id
                            JOIN md_items item
                              ON item.id = lt.item_id AND item.company_id = lt.company_id
                            LEFT JOIN scm_inv_service.item_site source_site
                              ON source_site.company_id = lt.company_id
                             AND source_site.site_id = %s AND source_site.item_id = lt.item_id
                            WHERE ih.status = 1 AND lt.status <> 0
                              AND lt.company_id = :companyId
                              AND ih.transaction LIKE 'TRANSFER%%'
                              AND LOWER(COALESCE(lt.ref_type,'')) IN ('source','target')
                              AND lt.site_id IS NOT NULL AND lt.item_id IS NOT NULL
                              %s
                            ORDER BY lt.company_id, %s, lt.item_id, lt.create_date, lt.id
                            """.formatted(
                                transferPricingSiteSql, transferPricingSiteSql,
                                transferPricingSiteSql, transferItemScope, transferPricingSiteSql)),
                                seedParams));
                        String insertSiteSql = """
                            INSERT INTO scm_inv_service.migrate_item_site
                                (id, company_id, site_id, item_id, unit, available, average_cost,
                                 status, create_by, create_date, update_by, modified_date)
                            VALUES (:id, :companyId, :siteId, :itemId, :unit, 0, 0, 1,
                                    'system', NOW(), :requester, NOW())
                            ON CONFLICT DO NOTHING
                            """;
                        // Receipt và hai vế transfer có thể cùng bucket COMPANY/SITE. DISTINCT riêng từng query
                        // chưa đủ; gom khóa trước sinh ID để không tạo nhiều item_site mới cho cùng một bucket.
                        Map<String, Map<String, Object>> distinctSites = new LinkedHashMap<>();
                        for (Map<String, Object> candidate : siteCandidates) {
                            String bucket = candidate.get("company_id") + ":" + candidate.get("site_id")
                                    + ":" + candidate.get("item_id");
                            distinctSites.putIfAbsent(bucket, candidate);
                        }
                        SqlParameterSource[] siteParams = distinctSites.values().stream()
                                .map(row -> new MapSqlParameterSource()
                                        .addValue("id", Optional.ofNullable(getLong(row, "source_id"))
                                                .orElseGet(() -> SnowflakeId.getInstance().nextId()))
                                        .addValue("companyId", getLong(row, "company_id"))
                                        .addValue("siteId", getLong(row, "site_id"))
                                        .addValue("itemId", getLong(row, "item_id"))
                                        .addValue("unit", getString(row, "unit"))
                                        .addValue("requester", requester))
                                .toArray(SqlParameterSource[]::new);
                        if (siteParams.length > 0) {
                            jdbcTemplate.batchUpdate(insertSiteSql, siteParams);
                        }

                        String missingConversionSql = """
                            SELECT COUNT(*)
                            FROM scm_inv_service.inv_transaction it
                            JOIN scm_inv_service.inv_header ih ON ih.id = it.inv_header_id
                            JOIN scm_inv_service.migrate_item_site s ON s.company_id = it.company_id
                                AND %s AND s.item_id = it.item_id
                            LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(s.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                            LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(s.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                            WHERE ih.status = 1 AND it.status <> 0 AND it.company_id = :companyId
                              AND COALESCE(LOWER(it.unit), '') <> COALESCE(LOWER(s.unit), '')
                              AND direct_exchange.rate IS NULL AND reverse_exchange.rate IS NULL
                                    AND NOT EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                            """.formatted(seedSiteJoin);
                        Long missingConversions = jdbcTemplate.queryForObject(
                                InventoryUnitConversionSql.withCatalogEvidence(missingConversionSql),
                                Map.of("companyId", companyId, "mdItems", catalog), Long.class);
                        if (missingConversions != null && missingConversions > 0) {
                            throw new IllegalStateException("Missing unit conversion for " + missingConversions
                                    + " inventory transaction(s) of company " + companyId);
                        }

                        String historyCandidateSql = """
                            SELECT
                                CASE WHEN source_history.source_count = 1
                                     THEN source_history.source_id END AS source_id,
                                it.company_id,
                                s.id AS item_site_id,
                                %s AS site_id,
                                it.item_id,
                                it.inv_header_id,
                                SUM(CASE
                                    WHEN COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(s.unit), '') THEN it.quantity
                                    WHEN LOWER(it.base_unit)=LOWER(s.unit) AND it.base_quantity>0
                                    AND EXISTS (SELECT 1 FROM inventory_unit_snapshots snap WHERE snap.id=it.id)
                                    THEN it.base_quantity
                                    WHEN direct_exchange.rate > 0 THEN it.quantity * direct_exchange.rate
                                    WHEN reverse_exchange.rate > 0 THEN it.quantity / reverse_exchange.rate
                                    ELSE NULL
                                END) AS quantity,
                                CASE
                                    WHEN ih.transaction LIKE 'GR%%'
                                      OR UPPER(COALESCE(ih.transaction, '')) IN ('INV-GR', 'SR', 'ADJ-IN')
                                      OR UPPER(COALESCE(ih.trans_type, '')) IN ('INV-GR', 'SR', 'ADJ-IN')
                                    THEN CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                                              THEN 'DECREASE' ELSE 'INCREASE' END
                                    WHEN ih.transaction LIKE 'GI%%'
                                      OR UPPER(COALESCE(ih.transaction, '')) IN ('INV-GI', 'SI', 'ADJ-OUT')
                                      OR UPPER(COALESCE(ih.trans_type, '')) IN ('INV-GI', 'SI', 'ADJ-OUT', 'GI-RET')
                                    THEN CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL'
                                              THEN 'INCREASE' ELSE 'DECREASE' END
                                    ELSE 'INCREASE'
                                END AS command,
                                ih.transaction AS action,
                                COALESCE(ih.create_by, MIN(it.create_by), 'system') AS create_by,
                                COALESCE(ih.trans_date, ih.create_date, MIN(it.create_date), NOW()) AS create_date,
                                COALESCE(ih.update_by, ih.create_by, MIN(it.update_by), MIN(it.create_by), 'system') AS update_by,
                                '[' || STRING_AGG(it.id::text, ',' ORDER BY it.create_date, it.id) || ']' AS transaction_ids
                            FROM scm_inv_service.inv_transaction it
                            JOIN scm_inv_service.inv_header ih ON it.inv_header_id = ih.id
                            JOIN scm_inv_service.migrate_item_site s ON s.company_id = it.company_id AND %s AND s.item_id = it.item_id
                            LEFT JOIN LATERAL (
                                SELECT MIN(source.id) AS source_id, COUNT(*) AS source_count
                                FROM scm_inv_service.item_site_history source
                                WHERE source.company_id = it.company_id
                                  AND source.item_site_id = s.id
                                  AND source.inv_header_id = it.inv_header_id
                                  AND source.status = 1
                            ) source_history ON TRUE
                            LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(it.unit) AND LOWER(exchange.to_unit) = LOWER(s.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) direct_exchange ON TRUE
                            LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                                WHERE exchange.company_id = it.company_id AND exchange.item_id = it.item_id AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(s.unit) AND LOWER(exchange.to_unit) = LOWER(it.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1) reverse_exchange ON TRUE
                            WHERE ih.status = 1 AND it.status <> 0 AND it.company_id = :companyId
                              AND ih.transaction NOT LIKE 'TRANSFER%%'
                              AND (COALESCE(LOWER(it.unit), '') = COALESCE(LOWER(s.unit), '')
                                   OR direct_exchange.rate > 0 OR reverse_exchange.rate > 0)
                            GROUP BY it.company_id, s.id, %s, it.item_id, it.inv_header_id,
                                     ih.transaction, ih.trans_type, ih.ref_type, ih.create_by, ih.trans_date, ih.create_date, ih.update_by,
                                     source_history.source_id, source_history.source_count
                            """.formatted(pricingSiteSql, seedSiteJoin, pricingSiteSql);
                        List<Map<String, Object>> historyCandidates = new ArrayList<>(
                                jdbcTemplate.queryForList(
                                        InventoryUnitConversionSql.withCatalogEvidence(historyCandidateSql),
                                        seedParams));

                        // Rebuild TRANSFER từ lot_transaction thay vì inv_transaction:
                        // inv_transaction chỉ lưu nguồn, còn mỗi lot allocation mang
                        // đầy đủ SOURCE/TARGET và site thực tế. Gom các lot theo từng
                        // inv_transaction/ref_type: một transaction có thể có hàng trăm
                        // cặp lot nhưng vẫn chỉ tạo đúng một movement nguồn và một movement đích.
                        String transferHistoryPricingSiteSql = companyPricing ? "CAST(0 AS bigint)" : "lt.site_id";
                        String transferHistorySiteJoin = companyPricing
                                ? "s.site_id = 0" : "s.site_id = lt.site_id";
                        List<Map<String, Object>> transferHistoryCandidates = jdbcTemplate.queryForList(InventoryUnitConversionSql.withCatalog("""
                            SELECT
                                CASE WHEN source_history.source_count = 1
                                     THEN source_history.source_id END AS source_id,
                                lt.company_id,
                                s.id AS item_site_id,
                                %s AS site_id,
                                lt.item_id,
                                lt.inv_header_id,
                                SUM(CASE
                                    -- TRANSFER V2 phân bổ lot bằng baseQuantity; unit trên
                                    -- lot_transaction có thể vẫn là unit người dùng chọn.
                                    -- Không được quy đổi lần hai khi rebuild.
                                    WHEN ih.transaction LIKE 'TRANSFER%%' THEN lt.quantity
                                    WHEN COALESCE(LOWER(lt.unit), '') = COALESCE(LOWER(s.unit), '') THEN lt.quantity
                                    WHEN direct_exchange.rate > 0 THEN lt.quantity * direct_exchange.rate
                                    WHEN reverse_exchange.rate > 0 THEN lt.quantity / reverse_exchange.rate
                                    ELSE NULL
                                END) AS quantity,
                                SUM(CASE WHEN ih.transaction NOT LIKE 'TRANSFER%%'
                                             AND COALESCE(LOWER(lt.unit), '') <> COALESCE(LOWER(s.unit), '')
                                             AND direct_exchange.rate IS NULL AND reverse_exchange.rate IS NULL
                                         THEN 1 ELSE 0 END) AS missing_conversion_count,
                                CASE WHEN LOWER(lt.ref_type) = 'source'
                                     THEN 'DECREASE' ELSE 'INCREASE' END AS command,
                                ih.transaction AS action,
                                COALESCE(ih.create_by, MIN(lt.create_by), 'system') AS create_by,
                                COALESCE(ih.trans_date, ih.create_date, MIN(lt.create_date), NOW()) AS create_date,
                                COALESCE(ih.update_by, ih.create_by, MIN(lt.update_by), MIN(lt.create_by), 'system') AS update_by,
                                (JSONB_AGG(DISTINCT lt.inv_transaction_id) FILTER
                                    (WHERE lt.inv_transaction_id IS NOT NULL))::text AS transaction_ids
                            FROM scm_inv_service.lot_transaction lt
                            JOIN scm_inv_service.inv_header ih
                              ON ih.company_id = lt.company_id AND ih.id = lt.inv_header_id
                            JOIN scm_inv_service.migrate_item_site s
                              ON s.company_id = lt.company_id AND %s AND s.item_id = lt.item_id
                            LEFT JOIN LATERAL (
                                SELECT MIN(source.id) AS source_id, COUNT(*) AS source_count
                                FROM scm_inv_service.item_site_history source
                                WHERE source.company_id = lt.company_id
                                  AND source.item_site_id = s.id
                                  AND source.inv_header_id = lt.inv_header_id
                                  AND source.status = 1
                                  AND UPPER(COALESCE(source.command,'')) =
                                      CASE WHEN LOWER(lt.ref_type) = 'source'
                                           THEN 'DECREASE' ELSE 'INCREASE' END
                            ) source_history ON TRUE
                            LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                                WHERE exchange.company_id = lt.company_id AND exchange.item_id = lt.item_id
                                  AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(lt.unit)
                                  AND LOWER(exchange.to_unit) = LOWER(s.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1
                            ) direct_exchange ON TRUE
                            LEFT JOIN LATERAL (SELECT rate FROM md_item_exchanges exchange
                                WHERE exchange.company_id = lt.company_id AND exchange.item_id = lt.item_id
                                  AND exchange.status = 1
                                  AND LOWER(exchange.from_unit) = LOWER(s.unit)
                                  AND LOWER(exchange.to_unit) = LOWER(lt.unit)
                                ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC LIMIT 1
                            ) reverse_exchange ON TRUE
                            WHERE ih.status = 1 AND lt.status <> 0 AND lt.company_id = :companyId
                              AND ih.transaction LIKE 'TRANSFER%%'
                              AND LOWER(COALESCE(lt.ref_type,'')) IN ('source','target')
                            GROUP BY lt.company_id, s.id, %s, lt.item_id, lt.inv_header_id,
                                     lt.inv_transaction_id,
                                     LOWER(lt.ref_type), ih.transaction, ih.create_by,
                                     ih.trans_date, ih.create_date, ih.update_by,
                                     source_history.source_id, source_history.source_count
                            """.formatted(
                                transferHistoryPricingSiteSql, transferHistorySiteJoin,
                                transferHistoryPricingSiteSql)),
                                seedParams);
                        for (Map<String, Object> transferCandidate : transferHistoryCandidates) {
                            Long missingConversionCount = getLong(
                                    transferCandidate, "missing_conversion_count");
                            if (missingConversionCount != null && missingConversionCount > 0) {
                                throw new IllegalStateException(
                                        "Missing unit conversion for TRANSFER header/itemSite "
                                                + getLong(transferCandidate, "inv_header_id") + "/"
                                                + getLong(transferCandidate, "item_site_id"));
                            }
                        }
                        historyCandidates.addAll(transferHistoryCandidates);
                        String insertHistorySql = """
                            INSERT INTO scm_inv_service.migrate_item_site_history (
                                id, company_id, item_site_id, site_id, item_id, inv_header_id,
                                quantity, command, action, status, create_by, create_date,
                                update_by, modified_date, transaction_ids)
                            VALUES (:id, :companyId, :itemSiteId, :siteId, :itemId, :invHeaderId,
                                    :quantity, :command, :action, 1, :createBy, :createDate,
                                    :updateBy, :modifiedDate, :transactionIds)
                            ON CONFLICT DO NOTHING
                            """;
                        SqlParameterSource[] historyParams = historyCandidates.stream()
                                .map(row -> new MapSqlParameterSource()
                                        .addValue("id", Optional.ofNullable(getLong(row, "source_id"))
                                                .orElseGet(() -> SnowflakeId.getInstance().nextId()))
                                        .addValue("companyId", getLong(row, "company_id"))
                                        .addValue("itemSiteId", getLong(row, "item_site_id"))
                                        .addValue("siteId", getLong(row, "site_id"))
                                        .addValue("itemId", getLong(row, "item_id"))
                                        .addValue("invHeaderId", getLong(row, "inv_header_id"))
                                        .addValue("quantity", getBigDecimal(row, "quantity"))
                                        .addValue("command", getString(row, "command"))
                                        .addValue("action", getString(row, "action"))
                                        .addValue("createBy", getString(row, "create_by"))
                                        .addValue("createDate", row.get("create_date"))
                                        .addValue("updateBy", requester)
                                        .addValue("modifiedDate", nextHistoryModifiedDate())
                                        .addValue("transactionIds", getString(row, "transaction_ids")))
                                .toArray(SqlParameterSource[]::new);
                        if (historyParams.length > 0) {
                            jdbcTemplate.batchUpdate(insertHistorySql, historyParams);
                        }
                    }
                }
            } catch (Exception e) {
                throw new IllegalStateException("Failed to initialize WAC migrate data for company " + companyId, e);
            }
        }
    }

    private boolean checkTableExists(String tableName, boolean allowCreate) {
        try {
            Boolean exists = jdbcTemplate.queryForObject(
                    "SELECT to_regclass(:tableName) IS NOT NULL",
                    Map.of("tableName", tableName), Boolean.class);
            if (Boolean.TRUE.equals(exists)) {
                return true;
            }
            if (allowCreate && tableName != null && tableName.startsWith("scm_inv_service.migrate_")) {
                if (inventoryV2RebuildService != null) {
                    inventoryV2RebuildService.ensureTable(tableName);
                } else if ("scm_inv_service.migrate_item_site".equals(tableName)) {
                    jdbcTemplate.update("CREATE TABLE IF NOT EXISTS scm_inv_service.migrate_item_site "
                            + "(LIKE scm_inv_service.item_site INCLUDING ALL)", Collections.emptyMap());
                } else if ("scm_inv_service.migrate_item_site_history".equals(tableName)) {
                    jdbcTemplate.update("CREATE TABLE IF NOT EXISTS scm_inv_service.migrate_item_site_history "
                            + "(LIKE scm_inv_service.item_site_history INCLUDING ALL)", Collections.emptyMap());
                }
                return true;
            }
            // Mockito-based unit tests written before the metadata probe return null;
            // retain the harmless legacy probe for that case only. PostgreSQL always
            // returns a non-null boolean from to_regclass(... ) IS NOT NULL.
            if (exists == null) {
                String checkSql = "SELECT 1 FROM " + tableName + " LIMIT 1";
                jdbcTemplate.queryForList(checkSql, Collections.emptyMap());
                return true;
            }
            return false;
        } catch (Exception e) {
            log.warn("Cannot verify or initialize table {}: {}", tableName, e.getMessage());
            return false;
        }
    }

    private Map<String, Object> buildTableNotFoundErrorResult(String missingTable) {
        Map<String, Object> errorResult = new LinkedHashMap<>();
        errorResult.put("status", "error");
        errorResult.put("errorCode", "TABLE_NOT_FOUND");
        errorResult.put("missingTable", missingTable);
        errorResult.put("message", "Lỗi: Bảng [" + missingTable + "] chưa tồn tại trong CSDL.");
        errorResult.put("sqlInstructions", """
                -- Vui lòng chạy các câu lệnh SQL dưới đây để tạo bảng migrate trước khi gọi API:
                CREATE TABLE scm_inv_service.migrate_item_site (LIKE scm_inv_service.item_site INCLUDING ALL);
                CREATE TABLE scm_inv_service.migrate_item_site_history (LIKE scm_inv_service.item_site_history INCLUDING ALL);

                -- (Tùy chọn) Copy dữ liệu hiện tại sang bảng migrate để thử nghiệm:
                INSERT INTO scm_inv_service.migrate_item_site SELECT * FROM scm_inv_service.item_site;
                INSERT INTO scm_inv_service.migrate_item_site_history SELECT * FROM scm_inv_service.item_site_history;
                """);
        return errorResult;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            log.error("Failed to serialize object to JSON: {}", e.getMessage(), e);
            return "{}";
        }
    }
}
