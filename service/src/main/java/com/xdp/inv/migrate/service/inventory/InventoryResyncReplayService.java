package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;
import com.xdp.inv.migrate.service.wac.WacMigrationService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Phục hồi tồn theo chứng từ đã duyệt; preview rollback cả dữ liệu thử, command ghi chỉ sau khi đối soát đủ sáu bảng. */
@Service
@RequiredArgsConstructor
public class InventoryResyncReplayService {
    private static final List<String> TABLES = List.of("migrate_item_site", "migrate_item_warehouse", "migrate_lot_master",
            "migrate_item_site_history", "migrate_item_warehouse_history", "migrate_lot_history");

    private final NamedParameterJdbcTemplate jdbc;
    private final DataSource dataSource;
    private final InventoryV2RebuildService rebuild;
    private final WacMigrationService wac;
    private final InventoryV2MergeService merge;
    private final MdInventoryCatalog mdCatalog;

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> replay(RequestContext context, List<Long> itemIds,
                                     boolean checkOnly, Runnable stageSourceChanges) {
        return replay(context, itemIds, checkOnly, stageSourceChanges, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> replayRollback(RequestContext context, List<Long> itemIds,
                                             boolean checkOnly, Runnable stageSourceChanges) {
        return replay(context, itemIds, checkOnly, stageSourceChanges, true);
    }

    private Map<String, Object> replay(RequestContext context, List<Long> itemIds,
                                      boolean checkOnly, Runnable stageSourceChanges, boolean rollback) {
        if (itemIds == null || itemIds.isEmpty()) {
            return Map.of("skipped", true, "reason", "Không có hàng hóa thuộc phiếu GR-PO tự động đã duyệt.");
        }
        rebuild.prepareWorkspace();
        Map<String, Object> params = Map.of("companyId", context.getCompanyId(),
                "resyncItemIds", InventoryResyncScope.bindIds(itemIds));
        // Cùng thứ tự khóa company/header với WAC; đọc nguồn dưới khóa trước khi lập lại toàn chuỗi.
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:companyId)", params);
        jdbc.queryForList("""
                SELECT h.id FROM scm_inv_service.inv_header h
                WHERE h.company_id=:companyId AND h.status=1 AND EXISTS (
                  SELECT 1 FROM scm_inv_service.inv_transaction t
                  WHERE t.company_id=h.company_id AND t.inv_header_id=h.id AND t.status<>0
                    AND t.item_id = ANY(CAST(:resyncItemIds AS bigint[])))
                  OR h.company_id=:companyId AND h.status=1 AND EXISTS (
                    SELECT 1 FROM scm_inv_service.lot_transaction lt
                    WHERE lt.company_id=h.company_id AND lt.inv_header_id=h.id AND lt.status<>0
                      AND lt.item_id = ANY(CAST(:resyncItemIds AS bigint[]))) ORDER BY h.id FOR UPDATE
                """, params);
        for (String table : List.of("inv_transaction", "lot_transaction")) {
            jdbc.queryForList("SELECT id FROM scm_inv_service." + table
                    + " WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[]))"
                    + " AND status<>0 ORDER BY id FOR UPDATE", params);
        }
        for (String table : List.of("item_site", "item_warehouse", "lot_master")) {
            jdbc.queryForList("SELECT id FROM scm_inv_service." + table
                    + " WHERE company_id=:companyId AND item_id = ANY(CAST(:resyncItemIds AS bigint[]))"
                    + " ORDER BY id FOR UPDATE", params);
        }
        Connection connection = DataSourceUtils.getConnection(dataSource);
        Savepoint savepoint = null;
        String phase = "inv_transaction / lot_transaction";
        try {
            if (connection.getAutoCommit()) {
                throw new IllegalStateException("Resync tồn kho phải chạy trong transaction; chưa có dữ liệu được sửa.");
            }
            savepoint = connection.setSavepoint();
            backupWorkspace(params);
            stageSourceChanges.run();
            phase = "item_site / item_warehouse / lot_master và history";
            Map<String, Object> replay = wac.rebuildApprovedItems(context, itemIds);
            reserveNewLotCodes(context, params);
            Map<String, Object> plan = merge.mergeApprovedItems(context, itemIds, true, rollback);
            if (!Boolean.TRUE.equals(plan.get("readyToMerge"))) {
                Map<String, Object> validation = new LinkedHashMap<>();
                if (plan.get("workspaceValidation") instanceof Map<?, ?> report) {
                    report.forEach((key, value) -> validation.put(key.toString(), value));
                }
                throw new InventoryWorkspaceValidationException(validation);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("itemIds", itemIds);
            result.put("replayAllPeriods", true);
            result.put("rebuild", replay);
            result.put("mergePlan", plan);
            result.put("newInventoryRows", plan.get("totalInserted"));
            result.put("recomputedInventoryRows", plan.get("totalUpdated"));
            // Cả preview phải kiểm đủ bước giá vốn/hạch toán phía sau; mọi ghi thử vẫn nằm sau savepoint.
            result.put("merge", merge.mergeApprovedItems(context, itemIds, false, rollback));
            phase = "item_site_history / inv_transaction / lot_transaction / inv_accounting";
            WacRecalculateRequest costs = WacRecalculateRequest.builder().itemIds(itemIds)
                    .useProd(true).check(false).rebuildFromHeader(false).maxDifferenceDetails(1000).build();
            Map<String, Object> downstream = wac.recalculateApprovedGiCost(context, costs);
            if ("error".equals(downstream.get("status"))) {
                throw new InventoryWorkspaceValidationException(Map.of("companyId", context.getCompanyId(),
                        "readyToMerge", false, "totalErrors", 1, "issues", List.of(Map.of(
                        "rule", "inventory_migrate_movement_invalid", "table", "inv_accounting",
                        "totalRows", 1, "details", List.of(downstream)))));
            }
            result.put("downstreamCosts", downstream);
            // Giá xuất vừa đổi là đầu vào của giá trị lô; dựng lại lần cuối để sáu bảng cùng phản ánh nguồn mới.
            result.put("finalRebuild", wac.rebuildApprovedItems(context, itemIds));
            new InventoryHistorySnapshots(jdbc).refresh(context.getCompanyId());
            result.put("finalMerge", merge.mergeApprovedItems(context, itemIds, false, rollback));
            if (checkOnly) {
                connection.rollback(savepoint);
            } else {
                restoreWorkspace(params);
            }
            connection.releaseSavepoint(savepoint);
            savepoint = null;
            return result;
        } catch (RuntimeException | SQLException exception) {
            if (savepoint != null) {
                try {
                    connection.rollback(savepoint);
                } catch (SQLException rollbackFailure) {
                    exception.addSuppressed(rollbackFailure);
                }
            }
            Map<String, Object> report = exception instanceof InventoryWorkspaceValidationException validation
                    ? validation.getReport() : Map.of("companyId", context.getCompanyId(), "readyToMerge", false,
                    "totalErrors", 1, "issues", List.of(Map.of("table", phase, "totalRows", 1,
                    "details", List.of(Map.of("message", exception instanceof DataAccessException
                            || exception instanceof SQLException
                            ? databaseFailure(exception)
                            : String.valueOf(exception.getMessage()))))));
            InventoryWorkspaceValidationException failure = InventoryResyncErrors.from(report,
                    rollback ? "inventory_migrate.rollback" : "gr_po.resync");
            failure.initCause(exception);
            throw failure;
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private void backupWorkspace(Map<String, Object> params) {
        for (String table : TABLES) {
            jdbc.update("CREATE TEMP TABLE grpo_resync_backup_" + table
                    + " ON COMMIT DROP AS SELECT * FROM scm_inv_service." + table
                    + " WHERE company_id=:companyId", params);
        }
    }

    private String databaseFailure(Exception exception) {
        Throwable cause = exception;
        while (cause != null && !(cause instanceof SQLException)) {
            cause = cause.getCause();
        }
        String state = cause instanceof SQLException sql ? sql.getSQLState() : "unknown";
        String reason = switch (String.valueOf(state)) {
            case "55P03", "40P01" -> "Đang có giao dịch khác giữ khóa dữ liệu Kho. Vui lòng đợi giao dịch đó hoàn tất rồi thử lại.";
            case "23505" -> "Có mã hoặc định danh tồn bị trùng. Chưa ghi thay đổi; vui lòng chạy check=true để đối soát lại.";
            default -> "Cơ sở dữ liệu chưa chấp nhận dữ liệu phục hồi. Vui lòng đối soát ràng buộc và kiểu cột của nguồn kiểm tra.";
        };
        return reason + " (SQLSTATE=" + state + ")";
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    private void reserveNewLotCodes(Map<String, Object> params) {
        Long newLots = jdbc.queryForObject("""
                SELECT COUNT(*) FROM scm_inv_service.migrate_lot_master m
                WHERE m.company_id=:companyId AND m.type='AUTO' AND NOT EXISTS (
                  SELECT 1 FROM scm_inv_service.lot_master old WHERE old.id=m.id)
                """, params, Long.class);
        if (newLots == null || newLots == 0) {
            return;
        }
        // Chỉ phục hồi AUTO master mới cần khóa bảng: runtime không có unique constraint cho mã lô MANUAL dùng chung.
        // Khóa master/catalog trước đọc MAX để chặn race với writer khác; không chờ vô hạn.
        String previousTimeout = jdbc.queryForObject("SELECT current_setting('lock_timeout')", params, String.class);
        jdbc.queryForObject("SELECT set_config('lock_timeout','5s',true)", params, String.class);
        jdbc.update("LOCK TABLE scm_inv_service.lot_master,scm_inv_service.lot_catalog"
                + " IN SHARE ROW EXCLUSIVE MODE", params);
        jdbc.queryForObject("SELECT set_config('lock_timeout',:timeout,true)", Map.of("timeout", previousTimeout),
                String.class);
        jdbc.update("""
                WITH candidates AS (
                  -- Giữ nguyên tiền tố ngày transDate của mã vừa dựng, kể cả khi cấp lại số do cạnh tranh.
                  SELECT m.id,m.item_id,m.code,REGEXP_REPLACE(m.code,'[0-9]{8}$','') prefix
                  FROM scm_inv_service.migrate_lot_master m
                  WHERE m.company_id=:companyId AND m.type='AUTO' AND NOT EXISTS (
                    SELECT 1 FROM scm_inv_service.lot_master old WHERE old.id=m.id)
                ), conflicts AS (
                  SELECT c.* FROM candidates c WHERE EXISTS (
                    SELECT 1 FROM scm_inv_service.lot_master old
                    WHERE old.company_id=:companyId AND UPPER(old.code)=UPPER(c.code) AND old.id<>c.id)
                    OR EXISTS (SELECT 1 FROM scm_inv_service.migrate_lot_master other
                      WHERE other.company_id=:companyId AND UPPER(other.code)=UPPER(c.code) AND other.id<>c.id)
                    OR EXISTS (SELECT 1 FROM scm_inv_service.lot_catalog catalog
                      WHERE catalog.company_id=:companyId AND UPPER(catalog.code)=UPPER(c.code))
                ), codes AS (
                  SELECT code FROM scm_inv_service.lot_master WHERE company_id=:companyId
                  UNION SELECT code FROM scm_inv_service.migrate_lot_master WHERE company_id=:companyId
                  UNION SELECT code FROM scm_inv_service.lot_catalog WHERE company_id=:companyId
                ), maxima AS (
                  SELECT UPPER(c.prefix) prefix,MAX(CASE WHEN SUBSTRING(old.code FROM LENGTH(c.prefix)+1) ~ '^[0-9]{1,8}$'
                    THEN CAST(SUBSTRING(old.code FROM LENGTH(c.prefix)+1) AS bigint) ELSE 0 END) last_number
                  FROM conflicts c LEFT JOIN codes old ON UPPER(LEFT(old.code,LENGTH(c.prefix)))=UPPER(c.prefix)
                  GROUP BY UPPER(c.prefix)
                ), replacements AS (
                  SELECT c.id,c.prefix,COALESCE(m.last_number,0)+ROW_NUMBER()
                    OVER(PARTITION BY UPPER(c.prefix) ORDER BY c.id) next_number
                  FROM conflicts c JOIN maxima m ON m.prefix=UPPER(c.prefix)
                )
                UPDATE scm_inv_service.migrate_lot_master target
                SET code=r.prefix||LPAD(r.next_number::text,8,'0') FROM replacements r
                WHERE target.company_id=:companyId AND target.id=r.id AND r.next_number<=99999999
                """, params);
        List<Map<String, Object>> collisions = jdbc.queryForList("""
                SELECT m.id,m.code,m.item_id,i.code item_code,i.name item_name FROM scm_inv_service.migrate_lot_master m
                JOIN scm_inv_service.item i ON i.company_id=m.company_id AND i.id=m.item_id
                WHERE m.company_id=:companyId AND m.type='AUTO' AND NOT EXISTS (
                  SELECT 1 FROM scm_inv_service.lot_master own WHERE own.id=m.id)
                  AND (EXISTS (SELECT 1 FROM scm_inv_service.lot_master old
                    WHERE old.company_id=m.company_id AND UPPER(old.code)=UPPER(m.code) AND old.id<>m.id)
                    OR EXISTS (SELECT 1 FROM scm_inv_service.migrate_lot_master other
                      WHERE other.company_id=m.company_id AND UPPER(other.code)=UPPER(m.code) AND other.id<>m.id)
                    OR EXISTS (SELECT 1 FROM scm_inv_service.lot_catalog catalog
                      WHERE catalog.company_id=m.company_id AND UPPER(catalog.code)=UPPER(m.code)))
                ORDER BY m.id LIMIT 1000
                """, params);
        if (!collisions.isEmpty()) {
            throw new InventoryWorkspaceValidationException(Map.of("companyId", params.get("companyId"),
                    "readyToMerge", false, "totalErrors", collisions.size(), "issues", List.of(Map.of(
                    "table", "lot_master", "rule", "Mã lô AUTO bị trùng hoặc đã hết dải số 8 chữ số",
                    "totalRows", collisions.size(), "details", collisions))));
        }
    }
    */
    private void reserveNewLotCodes(RequestContext context, Map<String, Object> sourceParams) {
        Map<String, Object> params = new LinkedHashMap<>(sourceParams);
        Long newLots = jdbc.queryForObject("""
                SELECT COUNT(*) FROM scm_inv_service.migrate_lot_master m
                WHERE m.company_id=:companyId AND m.type='AUTO' AND NOT EXISTS (
                  SELECT 1 FROM scm_inv_service.lot_master old WHERE old.id=m.id)
                """, params, Long.class);
        if (newLots == null || newLots == 0) {
            return;
        }
        params.put("mdItems", InventoryUnitConversionSql.loadCatalog(jdbc, mdCatalog, context, false));
        // Chỉ phục hồi AUTO master mới cần khóa bảng: runtime không có unique constraint cho mã lô MANUAL dùng chung.
        // Khóa master/catalog trước đọc MAX để chặn race với writer khác; không chờ vô hạn.
        String previousTimeout = jdbc.queryForObject("SELECT current_setting('lock_timeout')", params, String.class);
        jdbc.queryForObject("SELECT set_config('lock_timeout','5s',true)", params, String.class);
        jdbc.update("LOCK TABLE scm_inv_service.lot_master,scm_inv_service.lot_catalog"
                + " IN SHARE ROW EXCLUSIVE MODE", params);
        jdbc.queryForObject("SELECT set_config('lock_timeout',:timeout,true)", Map.of("timeout", previousTimeout),
                String.class);
        jdbc.update(InventoryUnitConversionSql.withCatalog("""
                WITH candidates AS (
                  -- Giữ nguyên tiền tố ngày transDate của mã vừa dựng khi cấp lại số do cạnh tranh.
                  SELECT m.id,m.item_id,m.code,REGEXP_REPLACE(m.code,'[0-9]{8}$','') prefix
                  FROM scm_inv_service.migrate_lot_master m
                  WHERE m.company_id=:companyId AND m.type='AUTO' AND NOT EXISTS (
                    SELECT 1 FROM scm_inv_service.lot_master old WHERE old.id=m.id)
                ), conflicts AS (
                  SELECT c.* FROM candidates c WHERE EXISTS (
                    SELECT 1 FROM scm_inv_service.lot_master old
                    WHERE old.company_id=:companyId AND UPPER(old.code)=UPPER(c.code) AND old.id<>c.id)
                    OR EXISTS (SELECT 1 FROM scm_inv_service.migrate_lot_master other
                      WHERE other.company_id=:companyId AND UPPER(other.code)=UPPER(c.code) AND other.id<>c.id)
                    OR EXISTS (SELECT 1 FROM scm_inv_service.lot_catalog catalog
                      WHERE catalog.company_id=:companyId AND UPPER(catalog.code)=UPPER(c.code))
                ), codes AS (
                  SELECT code FROM scm_inv_service.lot_master WHERE company_id=:companyId
                  UNION SELECT code FROM scm_inv_service.migrate_lot_master WHERE company_id=:companyId
                  UNION SELECT code FROM scm_inv_service.lot_catalog WHERE company_id=:companyId
                ), maxima AS (
                  SELECT UPPER(c.prefix) prefix,MAX(CASE WHEN SUBSTRING(old.code FROM LENGTH(c.prefix)+1) ~ '^[0-9]{1,8}$'
                    THEN CAST(SUBSTRING(old.code FROM LENGTH(c.prefix)+1) AS bigint) ELSE 0 END) last_number
                  FROM conflicts c LEFT JOIN codes old ON UPPER(LEFT(old.code,LENGTH(c.prefix)))=UPPER(c.prefix)
                  GROUP BY UPPER(c.prefix)
                ), replacements AS (
                  SELECT c.id,c.prefix,COALESCE(m.last_number,0)+ROW_NUMBER()
                    OVER(PARTITION BY UPPER(c.prefix) ORDER BY c.id) next_number
                  FROM conflicts c JOIN maxima m ON m.prefix=UPPER(c.prefix)
                )
                UPDATE scm_inv_service.migrate_lot_master target
                SET code=r.prefix||LPAD(r.next_number::text,8,'0') FROM replacements r
                WHERE target.company_id=:companyId AND target.id=r.id AND r.next_number<=99999999
                """), params);
        List<Map<String, Object>> collisions = mdCatalog.enrichCatalogMaps(context, jdbc.queryForList("""
                SELECT m.id,m.code,m.item_id FROM scm_inv_service.migrate_lot_master m
                WHERE m.company_id=:companyId AND m.type='AUTO' AND NOT EXISTS (
                  SELECT 1 FROM scm_inv_service.lot_master own WHERE own.id=m.id)
                  AND (EXISTS (SELECT 1 FROM scm_inv_service.lot_master old
                    WHERE old.company_id=m.company_id AND UPPER(old.code)=UPPER(m.code) AND old.id<>m.id)
                    OR EXISTS (SELECT 1 FROM scm_inv_service.migrate_lot_master other
                      WHERE other.company_id=m.company_id AND UPPER(other.code)=UPPER(m.code) AND other.id<>m.id)
                    OR EXISTS (SELECT 1 FROM scm_inv_service.lot_catalog catalog
                      WHERE catalog.company_id=m.company_id AND UPPER(catalog.code)=UPPER(m.code)))
                ORDER BY m.id LIMIT 1000
                """, params));
        if (!collisions.isEmpty()) {
            throw new InventoryWorkspaceValidationException(Map.of("companyId", params.get("companyId"),
                    "readyToMerge", false, "totalErrors", collisions.size(), "issues", List.of(Map.of(
                    "table", "lot_master", "rule", "Mã lô AUTO bị trùng hoặc đã hết dải số 8 chữ số",
                    "totalRows", collisions.size(), "details", collisions))));
        }
    }

    private void restoreWorkspace(Map<String, Object> params) {
        for (String table : TABLES.reversed()) {
            jdbc.update("DELETE FROM scm_inv_service." + table + " WHERE company_id=:companyId", params);
        }
        for (String table : TABLES) {
            jdbc.update("INSERT INTO scm_inv_service." + table
                    + " SELECT * FROM pg_temp.grpo_resync_backup_" + table, params);
            jdbc.update("DROP TABLE pg_temp.grpo_resync_backup_" + table, params);
        }
    }
}
