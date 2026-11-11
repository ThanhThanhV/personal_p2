package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest.Document;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest.Line;
import com.xdp.inv.migrate.service.inventory.InventoryResyncScope;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.xdp.inv.migrate.service.revalue.RevalueRows.JSON;
import static com.xdp.inv.migrate.service.revalue.InventoryRevalueCalculator.ZONE;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.error;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.id;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.number;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.object;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.text;

/**
 * Cầu nối WAC phục hồi và cùng calculator của revalue. Dựng chỉ ghi giá workspace;
 * merge mới chốt tiền nguồn, tổng phiếu và Nợ/Có trong transaction cùng sáu bảng tồn.
 */
@Service
@RequiredArgsConstructor
public class InventoryWorkspaceValuation {

    // Whitelist cố định để lọc patch trong RAM, không tạo lại Set theo từng row của chuỗi lớn.
    private static final Set<String> SOURCE_TABLES = Set.of("inv_transaction", "lot_transaction",
            "inv_accounting", "inv_header", "warehouse_monthly_summary");
    private static final Set<String> WORKSPACE_TABLES = Set.of("item_site", "item_site_history",
            "lot_master", "lot_history", "item_warehouse_history");

    private final NamedParameterJdbcTemplate jdbc;
    private final InvHeaderWriter headerWriter;
    private final RedisLockService locks;

    private record Plan(RevalueRows rows, InventoryRevalueCalculator.Calculation calculation,
                        Set<Long> items, String watermark) {
        List<RevalueRows.Change> sourceChanges() {
            return rows.changes().stream().filter(change -> change.id() > 0 && SOURCE_TABLES.contains(change.table()))
                    .toList();
        }
    }

    /** WAC đã giữ khóa company/workspace; factory chỉ dùng để tính/ghi workspace, không có quyền ghi header. */
    public static Map<String, Object> stage(NamedParameterJdbcTemplate jdbc, RequestContext context) {
        InventoryWorkspaceValuation valuation = new InventoryWorkspaceValuation(jdbc, null, null);
        Set<Long> items = valuation.workspaceItems(context);
        if (items.isEmpty()) {
            // Khởi tạo schema/no-op company chưa có nguồn: không giả vờ đã có kế hoạch giá để merge.
            // Guard nguồn rỗng của merge vẫn chặn việc xóa bảng chuẩn ngoài ý định.
            return Map.of("skipped", true, "emptyWorkspace", true, "sourceWritesEnabled", false,
                    "documentMoneyAppliedAtMerge", false);
        }

        // Chỉ tính/đánh dấu trong RAM trước; writeWorkspace cuối pha ghi một CTE cho năm bảng được phép.
        Plan plan = valuation.plan(context, List.copyOf(items), false);
        for (ObjectNode history : plan.rows().all("lot_history")) {
            ObjectNode old = object(history.get("old_data"));
            if (old.path("inventoryRebuild").isObject()) {
                ((ObjectNode) old.get("inventoryRebuild")).put("valuationEngine", InventoryRevalueCalculator.ENGINE);
                plan.rows().json("lot_history", history, "old_data", old);
            }
        }
        InventoryRevalueRepository.recovery(jdbc, null).writeWorkspace(context, plan.rows().changes());
        return Map.of("engine", InventoryRevalueCalculator.ENGINE, "movements", plan.calculation().movements(),
                "sourceWritesEnabled", false, "documentMoneyAppliedAtMerge", true,
                "periodicPricing", periodicPricing(plan),
                "message", "Đã phục hồi tồn/WAC toàn chuỗi trong migrate; merge chốt tiền các phương pháp hỗ trợ. "
                        + "AVERAGE_PERIOD giữ giá phiếu hiện có; merge đồng bộ Nợ/Có theo tiền phiếu, "
                        + "chốt giá kỳ bằng pipeline riêng.");
    }

    public void lockCompany(RequestContext context) {
        locks.acquireItemLocksUntilTransactionCompletion(List.of("lock:inventory-valuation:company:" + context.getCompanyId()));
    }

    public void lockDatabaseCompany(RequestContext context) {
        InventoryRevalueRepository.recovery(jdbc, headerWriter).lockCompany(context.getCompanyId());
    }

    /** Ghi thử tiền/audit trong savepoint và rollback; không commit thay đổi bảng chuẩn. */
    public Map<String, Object> inspect(RequestContext context, List<Long> itemIds) {
        String horizon = monthHorizon();
        InventoryRevalueRepository repository = InventoryRevalueRepository.recovery(jdbc, headerWriter);
        Plan plan = validateMergePlan(context, itemIds, repository);

        long trialId = SnowflakeId.getInstance().nextId();
        List<RevalueRows.Change> changes = plan.sourceChanges();
        try {
            repository.trialWrite(context, changes, () -> {
                RevalueRows latest = repository.workspaceSnapshot(context.getCompanyId(), plan.items(), true);
                if (!plan.watermark().equals(fingerprint(latest))) {
                    throw error("WORKSPACE_SOURCE_CHANGED", "inventory", null,
                            "Nguồn/workspace thay đổi trong lúc check merge. Chưa commit; dựng/check lại theo nguồn mới.");
                }
            }, () -> repository.audit(context, trialId, "check-workspace-merge:" + trialId,
                    plan.watermark(), plan.watermark(), JSON.createObjectNode().put("operation", "CHECK_MERGE"),
                    JSON.createObjectNode().put("status", "CHECKED"), changes));
        } catch (DataAccessException failure) {
            throw mergeWriteFailure(changes, failure);
        }
        return Map.of("readyToMerge", true, "movements", plan.calculation().movements(),
                "documentChanges", changes.size(), "monthHorizon", horizon, "glStatus", "DEFERRED",
                "periodicPricing", periodicPricing(plan));
    }

    public String prepareApply(RequestContext context, List<Long> itemIds) {
        String horizon = monthHorizon();
        validateMergePlan(context, itemIds, InventoryRevalueRepository.recovery(jdbc, headerWriter));
        // Apply dùng writer thật trong outer transaction. Ràng buộc DB lỗi sẽ rollback cả lần merge.
        requireHorizon(horizon);
        return horizon;
    }

    private Plan validateMergePlan(RequestContext context, List<Long> itemIds, InventoryRevalueRepository repository) {
        Plan plan = plan(context, itemIds, true);
        requireCurrentWorkspace(plan);
        if (!repository.auditReady()) {
            throw error("AUDIT_SCHEMA_MISSING", "inventory_revaluation_run", null,
                    "Cần triển khai Flyway V20261030_04 trước khi merge kế hoạch giá; chưa ghi bảng chuẩn.");
        }
        return plan;
    }

    public void publicationFence() {
        InventoryRevalueRepository.recovery(jdbc, headerWriter).publicationFence();
        jdbc.update("""
                LOCK TABLE scm_inv_service.migrate_item_site,scm_inv_service.migrate_item_site_history,
                  scm_inv_service.migrate_item_warehouse,scm_inv_service.migrate_item_warehouse_history,
                  scm_inv_service.migrate_lot_master,scm_inv_service.migrate_lot_history
                IN SHARE ROW EXCLUSIVE MODE NOWAIT
                """, Map.of());
    }

    /** Sau upsert và nối lotId, đọc lại version thật; không dùng version trước bước nối ID để ghi tiền. */
    public Map<String, Object> apply(RequestContext context, List<Long> itemIds, String checkedHorizon) {
        requireHorizon(checkedHorizon);
        Plan plan = plan(context, itemIds, true);
        requireHorizon(checkedHorizon);
        requireCurrentWorkspace(plan);
        List<RevalueRows.Change> changes = plan.sourceChanges();
        InventoryRevalueRepository repository = InventoryRevalueRepository.recovery(jdbc, headerWriter);
        if (!changes.isEmpty()) {
            long runId = SnowflakeId.getInstance().nextId();
            ObjectNode request = JSON.createObjectNode().put("operation", "MERGE_RECOVERED_INVENTORY")
                    .put("reason", "Đồng bộ giá, tổng phiếu và kế toán sau WAC phục hồi từ chứng từ đã duyệt");
            request.set("itemIds", JSON.valueToTree(plan.items()));
            String digest = digest(JSON.valueToTree(changes.stream().map(change -> Map.of("table", change.table(),
                    "id", change.id(), "before", change.before(), "fields", change.fields())).toList()).toString());
            try {
                repository.audit(context, runId, "workspace-merge:" + runId, digest,
                        plan.watermark(), request,
                        JSON.createObjectNode().put("status", "APPLIED").put("glStatus", "DEFERRED"), changes);
                repository.write(context, changes);
            } catch (DataAccessException failure) {
                throw mergeWriteFailure(changes, failure);
            }
        }
        refreshSourceProof(context, plan.items());
        return Map.of("applied", true, "changedRows", changes.size(), "glStatus", "DEFERRED",
                "periodicPricing", periodicPricing(plan));
    }

    private static InventoryWorkspaceValidationException mergeWriteFailure(
            List<RevalueRows.Change> changes, DataAccessException failure) {
        Throwable cause = failure.getMostSpecificCause();
        String sqlState = cause instanceof SQLException sql && sql.getSQLState() != null
                ? " SQLSTATE=" + sql.getSQLState() + "." : "";
        List<String> tables = changes.stream().map(RevalueRows.Change::table).distinct().sorted().toList();
        return error("MERGE_DATABASE_WRITE", "inventory", null,
                "DB từ chối ghi tiền hoặc audit khi merge." + sqlState
                        + " Các bảng dữ liệu trong kế hoạch=" + tables
                        + ". Kiểm tra schema audit, partition tháng và ràng buộc dữ liệu. Thay đổi được rollback.", failure);
    }

    private void requireCurrentWorkspace(Plan plan) {
        for (RevalueRows.Change change : plan.rows().changes()) {
            if (WORKSPACE_TABLES.contains(change.table())) {
                throw error("WORKSPACE_VALUATION_STALE", "migrate_" + change.table(), change.before(),
                        "Giá/history workspace không còn khớp phép replay chứng từ hiện tại. Chạy lại WAC dựng toàn kỳ "
                                + "rồi check merge; không áp tiền chứng từ lên snapshot tồn cũ.");
            }
        }
    }

    private String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 không khả dụng", failure);
        }
    }

    private Plan plan(RequestContext context, List<Long> selectedItems, boolean reconcileDocuments) {
        Set<Long> items = selectedItems.isEmpty() ? workspaceItems(context) : Set.copyOf(selectedItems);
        if (items.isEmpty()) {
            throw error("WORKSPACE_EMPTY", "migrate_lot_master", null, "Workspace chưa có nguồn để định giá; dựng WAC toàn kỳ trước.");
        }
        RevalueRows snapshot = InventoryRevalueRepository.recovery(jdbc, headerWriter)
                .workspaceSnapshot(context.getCompanyId(), items, reconcileDocuments);
        String watermark = fingerprint(snapshot);
        // Fingerprint chụp nguồn DB thật trước adapter RAM; không dùng view đã chuẩn hóa làm before-image audit.
        InventoryRecoveryEvidence.prepare(snapshot, true);

        ObjectNode root = snapshot.all("inv_transaction").stream()
                .filter(row -> items.contains(number(row, "item_id")) && number(row, "status") != 0)
                .filter(row -> number(snapshot.find("inv_header", number(row, "inv_header_id")), "status") == 1)
                .filter(row -> !snapshot.get("inv_header", number(row, "inv_header_id")).path("canceled").asBoolean())
                .findFirst().orElseThrow(() -> error("RECOVERY_SOURCE_MISSING", "inv_transaction", null,
                        "Không có dòng đã duyệt còn hiệu lực để đối soát giá. Cần kiểm chứng từ nguồn."));
        Line line = new Line();
        line.setTransactionId(id(root));
        Document document = new Document();
        document.setCode(text(snapshot.get("inv_header", number(root, "inv_header_id")), "code"));
        document.setAction("REPLAY_DERIVED_COST");
        document.setItems(List.of(line));
        InventoryRevalueRequest request = new InventoryRevalueRequest();
        request.setDocuments(List.of(document));
        InventoryRevalueCalculator calculator = new InventoryRevalueCalculator(snapshot, items);
        InventoryRevalueCalculator.Calculation calculation = reconcileDocuments ? calculator.calculateRecoveredDocuments(request)
                : calculator.calculateRecovery(request);
        return new Plan(snapshot, calculation, items, watermark);
    }

    private static Map<String, Object> periodicPricing(Plan plan) {
        long lines = plan.rows().all("inv_transaction").stream()
                .filter(line -> plan.items().contains(number(line, "item_id")) && number(line, "status") != 0)
                .filter(line -> number(plan.rows().find("inv_header", number(line, "inv_header_id")), "status") == 1)
                .filter(line -> "AVERAGE_PERIOD".equalsIgnoreCase(text(line, "pricing_method"))).count();
        return Map.of("status", lines == 0 ? "NOT_APPLICABLE" : "PRESERVED_PENDING_PERIOD_RUN",
                "lines", lines, "recalculatedPeriodPrices", false,
                "message", "Giữ nguyên unitCost/totalAmount của phiếu và giá lot_transaction AVERAGE_PERIOD; "
                        + "merge đối soát Nợ/Có theo tiền phiếu. "
                        + "Chỉ phục hồi layer/tồn/WAC; không thay thế lần tính/chốt giá kỳ.");
    }

    private String fingerprint(RevalueRows snapshot) {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            hash.update(InventoryRevalueCalculator.ENGINE.getBytes(StandardCharsets.UTF_8));
            hash.update(monthHorizon().getBytes(StandardCharsets.UTF_8));
            for (String table : List.of("item", "item_exchange", "config", "inv_header", "inv_transaction",
                    "lot_transaction", "inv_accounting", "item_site", "item_site_history", "item_warehouse",
                    "item_warehouse_history", "lot_master", "lot_history", "warehouse_monthly_summary")) {
                hash.update(table.getBytes(StandardCharsets.UTF_8));
                for (ObjectNode row : snapshot.all(table).stream().sorted(Comparator.comparingLong(RevalueRows::id)).toList()) {
                    hash.update(row.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
            return HexFormat.of().formatHex(hash.digest());
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 không khả dụng", failure);
        }
    }

    private String monthHorizon() {
        return LocalDate.now(ZONE).withDayOfMonth(1).toString();
    }

    private void requireHorizon(String checkedHorizon) {
        // Không mở rộng phạm vi checkpoint khi request băng qua đầu tháng; cần dựng/check lại kế hoạch.
        if (!monthHorizon().equals(checkedHorizon)) {
            throw error("MERGE_MONTH_CHANGED", "warehouse_monthly_summary", null,
                    "Tháng báo cáo đã đổi trong lúc merge. Toàn bộ thao tác rollback; chạy check lại phạm vi tháng mới.");
        }
    }

    private Set<Long> workspaceItems(RequestContext context) {
        return Set.copyOf(jdbc.queryForList("""
                SELECT DISTINCT item_id FROM scm_inv_service.migrate_lot_master
                WHERE company_id=:companyId AND item_id IS NOT NULL
                """, Map.of("companyId", context.getCompanyId()), Long.class));
    }

    private void refreshSourceProof(RequestContext context, Collection<Long> itemIds) {
        /* Ghi revision đã merge vào provenance bằng một CTE cho mọi link. Giữ bản build đầu để truy vết,
         * cập nhật proof hiện tại ở cả migrate/production để retry không nhầm writer của chính merge là stale. */
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("companyId", context.getCompanyId());
        params.put("itemIds", InventoryResyncScope.bindIds(itemIds));
        jdbc.update("""
                WITH sources AS (
                  SELECT 'INV_TRANSACTION' source_table,id,inv_header_id,lot_id,version,unit_cost,
                         total_amount,NULL::numeric inventory_cost
                  FROM scm_inv_service.inv_transaction WHERE company_id=:companyId
                  UNION ALL SELECT 'LOT_TRANSACTION',id,inv_header_id,lot_id,version,unit_cost,NULL,unit_cost_at_time
                  FROM scm_inv_service.lot_transaction WHERE company_id=:companyId
                ), proofs AS (
                  SELECT h.id,jsonb_set(h.old_data::jsonb,'{inventoryRebuild,links}',jsonb_agg(
                    link || jsonb_build_object('sourceAtBuild',COALESCE(link->'sourceAtBuild',link),
                      'originalLotId',s.lot_id,'version',s.version,'unitCost',s.unit_cost,
                      'inventoryCost',s.inventory_cost,'totalAmount',s.total_amount,'headerVersion',header.version)
                    ORDER BY entry.ordinality))::text old_data
                  FROM scm_inv_service.migrate_lot_history h
                  CROSS JOIN LATERAL jsonb_array_elements(h.old_data::jsonb->'inventoryRebuild'->'links')
                    WITH ORDINALITY entry(link,ordinality)
                  JOIN sources s ON s.source_table=link->>'sourceTable' AND s.id=(link->>'sourceId')::bigint
                  JOIN scm_inv_service.inv_header header ON header.company_id=h.company_id AND header.id=s.inv_header_id
                  WHERE h.company_id=:companyId AND h.item_id=ANY(CAST(:itemIds AS bigint[]))
                    AND h.old_data LIKE '%"inventoryRebuild":%'
                  GROUP BY h.id,h.old_data
                ), workspace AS (
                  UPDATE scm_inv_service.migrate_lot_history h SET old_data=p.old_data
                  FROM proofs p WHERE h.company_id=:companyId AND h.id=p.id RETURNING h.id,h.old_data
                )
                UPDATE scm_inv_service.lot_history h SET old_data=w.old_data
                FROM workspace w WHERE h.company_id=:companyId AND h.id=w.id
                """, params);
    }
}
