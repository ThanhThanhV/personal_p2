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

    private final NamedParameterJdbcTemplate jdbc;
    private final InvHeaderWriter headerWriter;
    private final RedisLockService locks;

    private record Plan(RevalueRows rows, InventoryRevalueCalculator.Calculation calculation,
                        Set<Long> items, String sourceDigest) {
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
        Plan plan = valuation.calculateWorkspacePlan(context, items);
        for (ObjectNode history : plan.rows().all("lot_history")) {
            ObjectNode old = object(history.get("old_data"));
            if (old.path("inventoryRebuild").isObject()) {
                ((ObjectNode) old.get("inventoryRebuild")).put("valuationEngine", InventoryRevalueCalculator.ENGINE);
                plan.rows().json("lot_history", history, "old_data", old);
            }
        }
        // Chốt đúng nguồn calculator vừa dùng; dưới fence chỉ so bằng chứng và ghi batch, không tính lại.
        valuation.publicationFence();
        InventoryRevalueRepository repository = InventoryRevalueRepository.recovery(jdbc, null);
        RevalueRows current = repository.workspaceSnapshot(context.getCompanyId(), items, true);
        if (!plan.sourceDigest().equals(InventoryWacPublicationPlan.sourceFingerprint(current))) {
            throw error("WAC_SOURCE_CHANGED", "inventory", null,
                    "Nguồn thay đổi trong lúc WAC tính toán. Đã rollback bản dựng; vui lòng chạy lại WAC.");
        }
        repository.writeWorkspace(context, plan.rows().changes());
        RevalueRows snapshot = InventoryRevalueRepository.recovery(jdbc, null)
                .workspaceSnapshot(context.getCompanyId(), items, true);
        Map<String, Object> summary = Map.of("engine", InventoryRevalueCalculator.ENGINE,
                "movements", plan.calculation().movements(), "monthHorizon", valuation.monthHorizon(),
                "periodicPricing", periodicPricing(plan));
        ObjectNode publication = InventoryWacPublicationPlan.create(context.getCompanyId(), items,
                plan.sourceChanges(), snapshot, summary);
        InventoryWacPublicationPlan.save(jdbc, context.getCompanyId(), items, publication, false);
        return Map.of("engine", InventoryRevalueCalculator.ENGINE, "movements", plan.calculation().movements(),
                "sourceWritesEnabled", false, "documentMoneyAppliedAtMerge", true,
                "planDigest", text(publication, "planDigest"), "moneyPlanPrepared", true,
                "periodicPricing", periodicPricing(plan),
                "message", "WAC đã tính và chốt tồn, giá, kế toán và checkpoint tháng. Merge chỉ chuyển kế hoạch đã chốt. "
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
        Set<Long> items = selectedItems(context, itemIds);
        ObjectNode plan = loadPrepared(context, items);
        InventoryRevalueRepository repository = InventoryRevalueRepository.recovery(jdbc, headerWriter);
        RevalueRows snapshot = InventoryWacPublicationPlan.validate(jdbc, context.getCompanyId(), items, plan, false);

        long trialId = SnowflakeId.getInstance().nextId();
        List<RevalueRows.Change> changes = InventoryWacPublicationPlan.changes(plan, snapshot);
        try {
            repository.trialWrite(context, changes,
                    () -> InventoryWacPublicationPlan.validate(jdbc, context.getCompanyId(), items, plan, false),
                    () -> repository.audit(context, trialId, "check-workspace-merge:" + trialId,
                    text(plan, "planDigest"), text(plan, "snapshotDigest"), JSON.createObjectNode().put("operation", "CHECK_MERGE"),
                    JSON.createObjectNode().put("status", "CHECKED"), changes));
        } catch (DataAccessException failure) {
            throw mergeWriteFailure(changes, failure);
        }
        return result(plan, changes.size(), false);
    }

    public String prepareApply(RequestContext context, List<Long> itemIds) {
        Set<Long> items = selectedItems(context, itemIds);
        ObjectNode plan = loadPrepared(context, items);
        InventoryWacPublicationPlan.validate(jdbc, context.getCompanyId(), items, plan, false);
        return text(plan, "planDigest");
    }

    private ObjectNode loadPrepared(RequestContext context, Set<Long> items) {
        ObjectNode plan = InventoryWacPublicationPlan.load(jdbc, context.getCompanyId(), items);
        if (!InventoryRevalueRepository.recovery(jdbc, headerWriter).auditReady()) {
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
    public Map<String, Object> apply(RequestContext context, List<Long> itemIds, String checkedPlan) {
        Set<Long> items = selectedItems(context, itemIds);
        ObjectNode plan = loadPrepared(context, items);
        if (!text(plan, "planDigest").equals(checkedPlan)) {
            throw error("WAC_PLAN_STALE", "migrate", null, "Bản WAC đã được thay thế trong lúc merge; chưa chốt dữ liệu.");
        }
        RevalueRows snapshot = InventoryWacPublicationPlan.validate(jdbc, context.getCompanyId(), items, plan, true);
        List<RevalueRows.Change> changes = InventoryWacPublicationPlan.changes(plan, snapshot);
        if ("APPLIED".equals(text(plan, "state"))) {
            return result(plan, 0, true);
        }
        InventoryRevalueRepository repository = InventoryRevalueRepository.recovery(jdbc, headerWriter);
        if (!changes.isEmpty()) {
            long runId = SnowflakeId.getInstance().nextId();
            ObjectNode request = JSON.createObjectNode().put("operation", "MERGE_RECOVERED_INVENTORY")
                    .put("reason", "Đồng bộ giá, tổng phiếu và kế toán sau WAC phục hồi từ chứng từ đã duyệt");
            request.set("itemIds", JSON.valueToTree(items));
            String digest = digest(JSON.valueToTree(changes.stream().map(change -> Map.of("table", change.table(),
                    "id", change.id(), "before", change.before(), "fields", change.fields())).toList()).toString());
            try {
                repository.audit(context, runId, "workspace-merge:" + runId, digest,
                        text(plan, "planDigest"), request,
                        JSON.createObjectNode().put("status", "APPLIED").put("glStatus", "DEFERRED"), changes);
                repository.write(context, changes);
            } catch (DataAccessException failure) {
                throw mergeWriteFailure(changes, failure);
            }
        }
        refreshSourceProof(context, items);
        plan.put("state", "APPLIED");
        RevalueRows after = repository.publishedWorkspaceProof(context.getCompanyId(), items);
        plan.put("appliedProofFormat", 1);
        plan.put("appliedDigest", InventoryWacPublicationPlan.fingerprint(after, Map.of()));
        InventoryWacPublicationPlan.save(jdbc, context.getCompanyId(), items, plan, true);
        return result(plan, changes.size(), true);
    }

    private Set<Long> selectedItems(RequestContext context, List<Long> itemIds) {
        return itemIds.isEmpty() ? workspaceItems(context) : Set.copyOf(itemIds);
    }

    private static Map<String, Object> result(ObjectNode plan, int changedRows, boolean applied) {
        Map<String, Object> result = new LinkedHashMap<>(RevalueRows.fields((ObjectNode) plan.path("summary")));
        result.put("readyToMerge", true);
        result.put("applied", applied);
        result.put("changedRows", changedRows);
        result.put("documentChanges", changedRows);
        result.put("planDigest", text(plan, "planDigest"));
        result.put("recalculatedAtMerge", false);
        result.put("glStatus", "DEFERRED");
        return result;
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

    private String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 không khả dụng", failure);
        }
    }

    private Plan calculateWorkspacePlan(RequestContext context, Set<Long> items) {
        if (items.isEmpty()) {
            throw error("WORKSPACE_EMPTY", "migrate_lot_master", null, "Workspace chưa có nguồn để định giá; dựng WAC toàn kỳ trước.");
        }
        RevalueRows snapshot = InventoryRevalueRepository.recovery(jdbc, headerWriter)
                .workspaceSnapshot(context.getCompanyId(), items, true);
        String watermark = InventoryWacPublicationPlan.sourceFingerprint(snapshot);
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
        InventoryRevalueCalculator.Calculation calculation = calculator.calculateWacPlan(request);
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

    private String monthHorizon() {
        return LocalDate.now(ZONE).withDayOfMonth(1).toString();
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
