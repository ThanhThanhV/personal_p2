package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest.Document;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest.Line;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueResult;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueResult.Difference;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueResult.SourceReconciliation;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.inventory.InventoryResyncLockService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static com.xdp.inv.migrate.service.revalue.RevalueRows.JSON;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.error;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.id;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.number;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.text;

/**
 * Use case check/apply dùng chung kế hoạch; chỉ điểm publish sau fence mới có quyền ghi tiền.
 */
@Service
@RequiredArgsConstructor
@RegisterReflectionForBinding({InventoryRevalueResult.class, Difference.class, SourceReconciliation.class})
public class InventoryRevalueService {

    private static final int SUMMARY_ITEM_BATCH_SIZE = 16;

    private final InventoryRevalueRepository repository;
    private final InventoryResyncLockService stockLocks;
    private final RedisLockService locks;
    private final RevaluePeriodGuard periods;
    private final RevalueSourcePolicy sources;

    /**
     * Đường checkpoint của job tháng: chỉ nhóm đã revalue mới dùng ledger movement.
     * Nếu nguồn/giá vốn đã lệch thì dừng và yêu cầu operator check, không reprice ngầm trong job báo cáo.
     */
    @Transactional(rollbackFor = Exception.class)
    public Set<Long> refreshProtectedSummaries(RequestContext context) {
        valuationLock(context);
        repository.lockCompany(context.getCompanyId());
        Set<Long> protectedItems = repository.protectedItems(context.getCompanyId());
        if (protectedItems.isEmpty()) {
            return Set.of();
        }
        List<Long> orderedItems = protectedItems.stream().sorted().toList();
        // Hàng hóa độc lập về valuation. Giới hạn snapshot mỗi nhóm, giữ khóa công ty
        // và cùng transaction cho toàn bộ lượt. Nhóm sau lỗi sẽ rollback cả nhóm trước.
        for (int offset = 0; offset < orderedItems.size(); offset += SUMMARY_ITEM_BATCH_SIZE) {
            refreshProtectedSummaryBatch(context, Set.copyOf(orderedItems.subList(offset,
                    Math.min(offset + SUMMARY_ITEM_BATCH_SIZE, orderedItems.size()))));
        }
        return Set.copyOf(protectedItems);
    }

    private void refreshProtectedSummaryBatch(RequestContext context, Set<Long> protectedItems) {
        RevalueRows snapshot = repository.snapshot(context.getCompanyId(), protectedItems);
        locks.acquireItemLocksUntilTransactionCompletion(snapshot.all("inv_header").stream().map(header ->
                RedisLockService.LockKeyBuilder.invHeader(context.getCompanyId(), id(header))).sorted().toList());
        Map<Long, String> items =
                snapshot.all("item").stream().collect(Collectors.toMap(RevalueRows::id, row -> text(row, "code")));
        stockLocks.acquire(context, items);
        snapshot = repository.snapshot(context.getCompanyId(), protectedItems);
        RevalueRows source = snapshot;
        ObjectNode root =
                source.all("inv_transaction").stream().filter(line -> protectedItems.contains(number(line, "item_id")))
                        .filter(line -> number(line, "status") != 0 &&
                                number(snapshotHeader(source, line), "status") == 1)
                        .filter(line -> !snapshotHeader(source, line).path("canceled").asBoolean(false))
                        .findFirst().orElseThrow(() ->
                                error("PROJECTION_SOURCE", "inv_transaction", null,
                                        "Nhóm đã revalue không còn nguồn đã duyệt để dựng checkpoint."));
        InventoryRevalueRequest request = new InventoryRevalueRequest();
        Document document = new Document();
        document.setCode(text(snapshot.get("inv_header", number(root, "inv_header_id")), "code"));
        document.setAction("REPLAY_DERIVED_COST");
        Line line = new Line();
        line.setTransactionId(id(root));
        document.setItems(List.of(line));
        request.setDocuments(List.of(document));
        ObjectNode semantic = JSON.createObjectNode().put("operation", "refresh-protected-summary");
        String originalDigest = sourceDigest(snapshot, semantic);
        // Job báo cáo giữ snapshot giá AVERAGE_PERIOD như lúc WAC/merge; không chốt lại giá kỳ.
        // Calculator vẫn đối soát lịch sử/tiền, phía dưới chỉ cho phép ghi warehouse_monthly_summary.
        new InventoryRevalueCalculator(snapshot, protectedItems).calculateRecoveredDocuments(request);
        List<RevalueRows.Change> changes = snapshot.changes();
        for (RevalueRows.Change change : changes) {
            boolean moneyChange = !"warehouse_monthly_summary".equals(change.table())
                    && (!"inv_transaction".equals(change.table()) || change.fields().size() != 1 ||
                    !change.fields().has("data"));
            if (moneyChange) {
                throw error("REVALUE_REQUIRED", change.table(), change.before(),
                        "Nguồn/giá lịch sử của hàng đã revalue có chênh lệch. Chạy inventory/revalue check trước; "
                                + "job tháng không được tự sửa lại giá chứng từ.");
            }
        }
        repository.publicationFence();
        if (!originalDigest.equals(
                sourceDigest(repository.sourceProof(context.getCompanyId(), protectedItems), semantic))) {
            throw error("PLAN_STALE", "warehouse_monthly_summary", null,
                    "Nguồn thay đổi khi dựng checkpoint; chạy lại job sau khi writer hoàn tất.");
        }
        repository.write(context,
                changes.stream().filter(change -> "warehouse_monthly_summary".equals(change.table())).toList());
    }

    private ObjectNode snapshotHeader(RevalueRows snapshot, ObjectNode line) {
        return snapshot.find("inv_header", number(line, "inv_header_id"));
    }

    /**
     * Sau commit ghi sổ: chỉ tính lại từ chứng từ thật, giữ lượng nguồn và snapshot giá kỳ.
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> replayBackdated(RequestContext context, long logId, Set<Long> itemIds,
                                               boolean refreshSummaries) {
        if (itemIds.isEmpty() || itemIds.stream().anyMatch(item -> item == null || item <= 0)) {
            throw new IllegalArgumentException("Thiếu nhóm hàng cần tính lại lịch sử");
        }
        valuationLock(context);
        repository.lockCompany(context.getCompanyId());
        RevalueRows snapshot = repository.snapshot(context.getCompanyId(), itemIds);
        // Kỳ có thể được chốt trong lúc job đang chờ, kể cả khi hàng mới chưa có dòng tổng hợp riêng.
        LocalDate currentMonth = LocalDate.now(InventoryRevalueCalculator.ZONE).withDayOfMonth(1);
        boolean rebuildSummaries =
                refreshSummaries || repository.hasClosedSummary(context.getCompanyId(), currentMonth);
        ObjectNode command = JSON.createObjectNode().put("operation", "BACKDATED_POSTING")
                .put("logId", logId).put("refreshSummaries", rebuildSummaries);
        String before = sourceDigest(snapshot, command);
        InventoryRevalueCalculator.Calculation result =
                new InventoryRevalueCalculator(snapshot, itemIds).calculateBackdated(rebuildSummaries);
        List<RevalueRows.Change> changes = snapshot.changes();
        Set<Long> glHeaders = new HashSet<>();
        for (RevalueRows.Change change : changes) {
            if ("inv_header".equals(change.table())) {
                glHeaders.add(change.id());
            } else if ("inv_transaction".equals(change.table()) && change.fields().has("total_amount")) {
                glHeaders.add(number(change.before(), "inv_header_id"));
            } else if ("inv_accounting".equals(change.table())) {
                ObjectNode line = snapshot.get("inv_transaction", number(change.before(), "inv_transaction_id"));
                glHeaders.add(number(line, "inv_header_id"));
            }
        }
        RevalueRows completed = snapshot;
        List<String> glDocuments =
                glHeaders.stream().map(headerId -> text(completed.get("inv_header", headerId), "code"))
                        .sorted().toList();
        Map<String, Object> outcome = Map.of("movements", result.movements(), "changedRows", changes.size(),
                "refreshSummaries", rebuildSummaries, "glStatus", glDocuments.isEmpty() ? "NOT_REQUIRED" : "DEFERRED",
                "glDocuments", glDocuments, "glMessage", glDocuments.isEmpty()
                        ? "Giá trị hạch toán phiếu không đổi."
                        : "Đã cập nhật kế toán Kho; cần đồng bộ lại GL bên ERP cho các phiếu được liệt kê.");
        if (!repository.auditReady()) {
            throw error("AUDIT_SCHEMA_MISSING", "inventory_revaluation_run", null,
                    "Thiếu bảng audit định giá lại. Cần triển khai Flyway trước khi chạy lại lịch sử.");
        }
        // Tính toán từ snapshot trước. Chỉ giữ khóa writer ở chặng đối chiếu lại và ghi batch.
        Map<Long, String> items = snapshot.all("item").stream()
                .filter(item -> itemIds.contains(id(item)))
                .collect(Collectors.toMap(RevalueRows::id, item -> text(item, "code")));
        List<String> publishKeys = new ArrayList<>(stockLocks.keys(context, items));
        snapshot.all("inv_header").forEach(header ->
                publishKeys.add(RedisLockService.LockKeyBuilder.invHeader(context.getCompanyId(), id(header))));
        repository.limitBackdatedPublicationTime();
        locks.tryItemLocksUntilTransactionCompletion(publishKeys);
        repository.publicationFence();
        if (!before.equals(sourceDigest(repository.sourceProof(context.getCompanyId(), itemIds), command))
                || !rebuildSummaries && repository.hasClosedSummary(context.getCompanyId(), currentMonth)) {
            throw error("PLAN_STALE", "inventory", null,
                    "Có giao dịch mới trong lúc tính lại. Toàn bộ thay đổi được hoàn tác; chạy lại yêu cầu.");
        }
        repository.audit(context, SnowflakeId.getInstance().nextId(), "backdate:" + logId,
                digest(command.toString()), before, command, JSON.valueToTree(outcome), changes);
        repository.write(context, changes, true);
        return outcome;
    }


    @Transactional(rollbackFor = Exception.class)
    public InventoryRevalueResult revalue(RequestContext context, InventoryRevalueRequest request) {
        validate(context, request);
        boolean check = !Boolean.FALSE.equals(request.getCheck());
        ObjectNode semanticRequest = semanticRequest(request);
        String payloadDigest = digest(semanticRequest.toString());
        try {
            valuationLock(context);
            repository.lockCompany(context.getCompanyId());
            boolean auditReady = repository.auditReady();
            if (!check) {
                if (!auditReady) {
                    throw error("AUDIT_SCHEMA_MISSING", "inventory_revaluation_run", null,
                            "Chưa có bảng inventory_revaluation_run/inventory_revaluation_change. "
                                    + "Triển khai Flyway V20261030_04 trước khi ghi; check không tự tạo schema.");
                }
                ObjectNode previous = repository.applied(context.getCompanyId(), request.getRequestId());
                if (previous != null) {
                    if (!payloadDigest.equals(text(previous, "payload_digest"))) {
                        throw error("REQUEST_ID_CONFLICT", "inventory_revaluation_run", null,
                                "requestId đã dùng cho nội dung khác. Giữ nguyên payload khi retry hoặc dùng requestId mới.");
                    }
                    return JSON.convertValue(previous.get("result"), InventoryRevalueResult.class);
                }
            }
            List<String> codes = request.getDocuments().stream().map(Document::getCode).toList();
            List<ObjectNode> rootLines = repository.roots(context.getCompanyId(), codes);
            Set<Long> selected = request.getDocuments().stream().flatMap(d -> d.getItems().stream())
                    .map(Line::getTransactionId).collect(Collectors.toSet());
            Map<Long, String> items = new LinkedHashMap<>();
            for (ObjectNode line : rootLines) {
                if (selected.contains(id(line))) {
                    items.put(number(line, "item_id"), null);
                }
            }
            if (items.isEmpty()) {
                throw error("ROOT_NOT_FOUND", "inv_transaction", null,
                        "Không tìm thấy dòng được chọn trong các mã phiếu của công ty. Kiểm lại code/transactionId.");
            }
            RevalueRows snapshot = repository.snapshot(context.getCompanyId(), items.keySet());
            // Header trước stock lock như các writer hiện hữu; key được gom/sắp trước một lần acquire.
            List<String> headerKeys = snapshot.all("inv_header").stream().map(h ->
                    RedisLockService.LockKeyBuilder.invHeader(context.getCompanyId(), id(h))).sorted().toList();
            locks.acquireItemLocksUntilTransactionCompletion(headerKeys);
            for (ObjectNode item : snapshot.all("item")) {
                items.put(id(item), text(item, "code"));
            }
            stockLocks.acquire(context, items);
            snapshot = repository.snapshot(context.getCompanyId(), items.keySet());
            ObjectNode sourceProof = sources.describe(context, request, snapshot);
            ObjectNode planInput = semanticRequest.deepCopy();
            planInput.set("sourceProof", sourceProof);
            String planDigest = fingerprint(snapshot, planInput);
            if (!check && !planDigest.equals(request.getExpectedPlanDigest())) {
                throw error("PLAN_STALE", "inventory", null,
                        "Nguồn đã thay đổi sau check (phiếu/giá/trạng thái/lô/cấu hình/checkpoint). "
                                + "Chưa ghi dữ liệu; chạy check lại để nhận digest và version mới.");
            }
            InventoryRevalueCalculator.Calculation calculation =
                    new InventoryRevalueCalculator(snapshot, items.keySet())
                            .calculate(request);
            periods.validate(context, calculation.dates());
            List<RevalueRows.Change> changes = snapshot.changes();
            Map<String, Long> counts = changes.stream().collect(Collectors.groupingBy(RevalueRows.Change::table,
                    LinkedHashMap::new, Collectors.counting()));
            List<Difference> details = changes.stream().limit(300).map(this::difference).toList();
            List<SourceReconciliation> externalSources = new ArrayList<>();
            for (JsonNode notice : sourceProof.path("externalSources")) {
                externalSources.add(JSON.convertValue(notice, SourceReconciliation.class));
            }
            String message = check ? "Đã kiểm tra toàn chuỗi. Chưa ghi dữ liệu; dùng digest/version này khi apply."
                    : "Đã cập nhật và đối soát giá chứng từ, tồn/lịch sử và kế toán Kho. GL để xử lý sau.";
            if (check && !auditReady) {
                message += " Chưa thể apply: cần Flyway V20261030_04 tạo hai bảng audit; sau đó check lại.";
            }
            InventoryRevalueResult result = new InventoryRevalueResult(check ? "CHECKED" : "APPLIED", message,
                    context.getCompanyId(), InventoryRevalueCalculator.ENGINE, auditReady, planDigest,
                    calculation.pricingScope(), calculation.earliest().toString(), calculation.roots(),
                    items.keySet().stream().sorted().toList(), calculation.movements(), counts, details,
                    changes.size() > 300, calculation.valuationBridge(), List.copyOf(externalSources), "DEFERRED");
            if (check) {
                if (auditReady) {
                    long trialId = SnowflakeId.getInstance().nextId();
                    repository.trialWrite(context, changes, () -> {
                        RevalueRows latest = repository.snapshot(context.getCompanyId(), items.keySet());
                        if (!fingerprint(latest, planInput).equals(planDigest)) {
                            throw error("PLAN_STALE", "inventory", null,
                                    "Nguồn đổi trong lúc check; toàn bộ ghi thử đã rollback. Chạy check lại.");
                        }
                    }, () -> repository.audit(context, trialId, "CHECK-" + trialId, payloadDigest, planDigest,
                            semanticRequest, JSON.valueToTree(result), changes));
                }
                return result;
            }
            // Không giữ fence SQL khi tính WAC/gọi MD. Dưới fence đọc lại đủ nguồn để bắt INSERT phantom.
            repository.publicationFence();
            RevalueRows latest = repository.snapshot(context.getCompanyId(), items.keySet());
            if (!fingerprint(latest, planInput).equals(planDigest)) {
                throw error("PLAN_STALE", "inventory", null,
                        "Có writer thay dữ liệu trong lúc lập kế hoạch. Đã dừng trước ghi; chạy check lại.");
            }
            long runId = SnowflakeId.getInstance().nextId();
            repository.audit(context, runId, request.getRequestId(), payloadDigest, planDigest,
                    semanticRequest, JSON.valueToTree(result), changes);
            repository.write(context, changes);
            return result;
        } catch (DataAccessException failure) {
            throw databaseFailure(failure);
        }
    }

    private RuntimeException databaseFailure(DataAccessException failure) {
        Throwable cause = failure;
        while (!(cause instanceof SQLException) && cause.getCause() != null) {
            cause = cause.getCause();
        }
        String state = cause instanceof SQLException sql ? sql.getSQLState() : "";
        String reason = switch (state == null ? "" : state) {
            case "55P03", "40P01", "40001" -> "Có writer/khóa đồng thời. Chờ thao tác đó hoàn tất rồi check lại.";
            case "23505" -> "Trùng định danh hoặc checkpoint/audit đã tồn tại. Đối soát dữ liệu trước khi check lại.";
            case "23503", "23514", "23502" -> "Dữ liệu không thỏa ràng buộc tham chiếu/giá trị bắt buộc của schema. "
                    + "Cần đối soát schema và nguồn; không bỏ ràng buộc để chạy tiếp.";
            case "42P01", "42703" ->
                    "Thiếu bảng/cột hoặc partition phục vụ ghi dữ liệu. Kiểm tra Flyway và partition trước khi check lại.";
            default ->
                    "Schema, trigger hoặc ràng buộc DB từ chối ghi. Đối soát log vận hành theo requestId trước khi thử lại.";
        };
        // Chỉ phân loại SQLSTATE cho người dùng; giữ nguyên cause cho vận hành, không trả SQL/thông tin kết nối.
        return error("DATABASE_CONFLICT", "inventory", null,
                "DB chưa chấp nhận kế hoạch. " + reason + " Toàn bộ thay đổi đã rollback.", failure);
    }

    private void validate(RequestContext context, InventoryRevalueRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0
                || request == null || !MigrationKeyPolicy.isAllowed(request.getKey())) {
            throw error("REQUEST_UNAUTHORIZED", "request", null, "Thiếu company hoặc migration key hợp lệ.");
        }
        if (request.getReason() == null || request.getReason().isBlank() || request.getReason().length() > 2000) {
            throw error("REASON_REQUIRED", "request", null, "Lý do phải có từ 1 đến 2000 ký tự.");
        }
        if (request.getDocuments() == null || request.getDocuments().isEmpty() || request.getDocuments().size() > 20) {
            throw error("DOCUMENT_LIMIT", "request", null, "Chọn từ 1 đến 20 phiếu trong một kế hoạch.");
        }
        Set<String> codes = new HashSet<>();
        Set<Long> transactions = new HashSet<>();
        for (Document document : request.getDocuments()) {
            if (document == null || document.getCode() == null || document.getCode().isBlank()
                    || !codes.add(document.getCode()) || document.getItems() == null || document.getItems().isEmpty()) {
                throw error("ROOT_DUPLICATE_OR_EMPTY", "request", null,
                        "Mã phiếu trống/trùng hoặc chưa chọn dòng cần xử lý.");
            }
            for (Line line : document.getItems()) {
                if (line == null || line.getTransactionId() == null || line.getTransactionId() <= 0
                        || !transactions.add(line.getTransactionId())) {
                    throw error("LINE_DUPLICATE_OR_EMPTY", "request", null,
                            "transactionId phải dương và không trùng toàn request.");
                }
            }
        }
        if (transactions.size() > 200) {
            throw error("LINE_LIMIT", "request", null, "Tối đa 200 dòng giá trong một request.");
        }
        if (Boolean.FALSE.equals(request.getCheck()) && (request.getRequestId() == null
                || !request.getRequestId().matches("[A-Za-z0-9._:-]{1,100}")
                || request.getExpectedPlanDigest() == null ||
                !request.getExpectedPlanDigest().matches("[a-f0-9]{64}"))) {
            throw error("CHECK_REQUIRED", "request", null,
                    "Ghi thật yêu cầu requestId (1-100 chữ/số ._:-) và expectedPlanDigest nhận từ check gần nhất.");
        }
    }

    private void valuationLock(RequestContext context) {
        // Cùng tên RLock mà WAC/job tháng đang giữ xuyên dải tháng. Lấy Redis trước advisory SQL
        // để không tạo chu kỳ: job giữ Redis chờ PG trong khi command giữ PG chờ Redis.
        locks.acquireItemLocksUntilTransactionCompletion(
                List.of("lock:inventory-valuation:company:" + context.getCompanyId()));
    }

    private ObjectNode semanticRequest(InventoryRevalueRequest request) {
        ObjectNode result = JSON.createObjectNode().put("reason", request.getReason());
        ArrayNode documents = result.putArray("documents");
        for (Document document : request.getDocuments().stream().sorted(Comparator.comparing(Document::getCode))
                .toList()) {
            ObjectNode target =
                    documents.addObject().put("code", document.getCode()).put("action", document.getAction());
            ArrayNode lines = target.putArray("items");
            for (Line line : document.getItems().stream().sorted(Comparator.comparing(Line::getTransactionId))
                    .toList()) {
                ObjectNode entry = lines.addObject().put("transactionId", line.getTransactionId());
                if (line.getNewUnitCost() != null) {
                    entry.put("newUnitCost", line.getNewUnitCost().stripTrailingZeros().toPlainString());
                }
            }
        }
        return result;
    }

    private String fingerprint(RevalueRows snapshot, ObjectNode request) {
        return fingerprint(snapshot, request, false);
    }

    private String sourceDigest(RevalueRows snapshot, ObjectNode request) {
        return fingerprint(snapshot, request, true);
    }

    private String fingerprint(RevalueRows snapshot, ObjectNode request, boolean useSourceDigest) {
        MessageDigest hasher = sha256();
        hasher.update(InventoryRevalueCalculator.ENGINE.getBytes(StandardCharsets.UTF_8));
        hasher.update(LocalDate.now(InventoryRevalueCalculator.ZONE).withDayOfMonth(1)
                .toString().getBytes(StandardCharsets.UTF_8));
        hasher.update(request.toString().getBytes(StandardCharsets.UTF_8));
        for (String table : new TreeSet<>(List.of("item", "item_exchange", "config", "inv_header", "inv_transaction",
                "lot_transaction", "inv_accounting", "lot_master", "lot_history", "item_site", "item_site_history",
                "item_warehouse", "item_warehouse_history", "warehouse_monthly_summary"))) {
            hasher.update(table.getBytes(StandardCharsets.UTF_8));
            for (ObjectNode row : snapshot.all(table).stream().sorted(Comparator.comparingLong(RevalueRows::id))
                    .toList()) {
                // Hash tăng dần, không nhân đôi toàn bộ snapshot bằng StringBuilder trong heap.
                if (useSourceDigest && row.hasNonNull("_source_digest")) {
                    hasher.update(Long.toString(id(row)).getBytes(StandardCharsets.UTF_8));
                    hasher.update(text(row, "_source_digest").getBytes(StandardCharsets.UTF_8));
                } else {
                    hasher.update(row.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
        }
        return HexFormat.of().formatHex(hasher.digest());
    }

    private Difference difference(RevalueRows.Change change) {
        ObjectNode before = JSON.createObjectNode();
        change.fields().fieldNames().forEachRemaining(field -> before.set(field, change.before().has(field)
                ? change.before().get(field) : JSON.nullNode()));
        return new Difference(change.table(), change.id(), RevalueRows.fields(before),
                RevalueRows.fields(change.fields()));
    }

    private String digest(String source) {
        return HexFormat.of().formatHex(sha256().digest(source.getBytes(StandardCharsets.UTF_8)));
    }

    private MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 không khả dụng", impossible);
        }
    }
}
