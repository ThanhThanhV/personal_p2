package com.xdp.inv.migrate.service.expiry;

import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverIssue;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverRequest;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverResponse;
import com.xdp.inv.migrate.dto.expiry.ExpiryCutoverSchemaIssue;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverPlanner.Action;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverPlanner.ItemPlan;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverPlanner.ReceiptPlan;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.HistoryMatch;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.ItemRow;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.Policy;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cutover HSD theo company, mỗi request một transaction/batch có giới hạn.
 *
 * <p>Writer nghiệp vụ phải được dừng và cache được làm mới trước khi mở lại.
 * Advisory lock chỉ tuần tự các API cutover, không thay cho maintenance window.
 * REPEATABLE_READ và khóa theo tập bảo vệ plan; xung đột/timeout/lỗi ghi rollback cả
 * batch, caller retry đúng checkpoint cũ. Không gọi HTTP/Kafka hoặc lưu từng dòng.</p>
 */
@Service
@RequiredArgsConstructor
public class ExpiryCutoverMigrationService {

    private final ExpiryCutoverRepository repository;
    private final ExpiryCutoverSchemaService schemaService;
    private final ExpiryCutoverPlanner planner = new ExpiryCutoverPlanner();

    @Transactional(isolation = Isolation.REPEATABLE_READ, timeout = 60, rollbackFor = Exception.class)
    public ExpiryCutoverResponse sync(RequestContext context, ExpiryCutoverRequest request) {
        validate(context, request);
        long companyId = context.getCompanyId();
        boolean check = !Boolean.FALSE.equals(request.getCheck());
        if (!check) {
            schemaService.acquireForBackfill();
        }
        List<ExpiryCutoverSchemaIssue> schemaIssues = schemaService.inspect();
        if (!schemaIssues.isEmpty()) {
            // Chưa đọc MAX/id/data khi schema thiếu: trả lỗi có cấu trúc, giữ nguyên checkpoint.
            return ExpiryCutoverResponse.builder().companyId(companyId).check(check).blocked(true)
                    .schemaReady(false).schemaIssues(schemaIssues)
                    .itemThroughId(request.getItemThroughId() == null ? 0L : request.getItemThroughId())
                    .transactionThroughId(request.getTransactionThroughId() == null ? 0L : request.getTransactionThroughId())
                    .nextItemAfterId(request.getItemAfterId()).nextTransactionAfterId(request.getTransactionAfterId())
                    .actions(Map.of()).issues(List.of())
                    .continuation("Schema chưa sẵn sàng. Chạy API /schema trước; chưa chụp throughId, chưa quét/ghi dữ liệu.")
                    .build();
        }
        if (!check && !repository.acquire(companyId)) {
            throw new BusinessException(ValidationCode.lot_master_expiry_migration_busy);
        }
        long[] highWater = request.getItemThroughId() == null || request.getTransactionThroughId() == null
                ? repository.highWater(companyId) : new long[]{request.getItemThroughId(), request.getTransactionThroughId()};
        long itemThrough = request.getItemThroughId() == null ? highWater[0] : request.getItemThroughId();
        long transactionThrough = request.getTransactionThroughId() == null ? highWater[1] : request.getTransactionThroughId();
        if (itemThrough < request.getItemAfterId() || transactionThrough < request.getTransactionAfterId()) {
            throw new BusinessException(ValidationCode.request_invalid);
        }
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("cid", companyId)
                .addValue("itemAfter", request.getItemAfterId()).addValue("itemThrough", itemThrough)
                .addValue("transactionAfter", request.getTransactionAfterId()).addValue("transactionThrough", transactionThrough)
                .addValue("batchSize", request.getBatchSize());
        List<ItemRow> items = repository.items(params, !check);
        Map<Long, Policy> latest = repository.latestPolicies(companyId, items.stream().map(ItemRow::id).toList());
        List<ItemPlan> itemPlans = items.stream().map(row -> planner.item(row, latest.get(row.id()))).toList();

        List<Long> transactionIds = repository.transactionIds(params);
        if (!check) {
            repository.lockReceipts(companyId, transactionIds);
        }
        List<ReceiptPlan> inspected = repository.receipts(companyId, transactionIds).stream().map(planner::receipt).toList();
        List<Map<String, Object>> candidates = inspected.stream()
                .filter(plan -> plan.action() == Action.RESTORE_SNAPSHOT_VERSION).map(ReceiptPlan::matchPayload).toList();
        Map<Long, HistoryMatch> matches = candidates.isEmpty() ? Map.of()
                : repository.matchingPolicies(companyId, planner.json(candidates));
        List<ReceiptPlan> receiptPlans = inspected.stream().map(plan -> plan.action() == Action.RESTORE_SNAPSHOT_VERSION
                ? planner.restore(plan, matches.get(plan.row().id())) : plan).toList();
        Set<Long> collisions = new HashSet<>(repository.historyCollisions(itemPlans.stream()
                .filter(plan -> plan.action() == Action.CREATE_CURRENT_HISTORY).map(plan -> plan.row().id()).toList()));

        // Chỉ xử lý bộ nhớ trong vòng lặp: thu thập lỗi/counter trước mọi câu ghi.
        List<ExpiryCutoverIssue> issues = new ArrayList<>();
        Map<String, Integer> actions = new LinkedHashMap<>();
        int blocked = 0;
        int warnings = 0;
        for (ItemPlan plan : itemPlans) {
            Action action = collisions.contains(plan.row().id()) ? Action.BLOCK_HISTORY_ID_COLLISION : plan.action();
            count(actions, "ITEM", action);
            if (action.blocking()) {
                blocked++;
                addIssue(issues, request.getIssueLimit(), "ITEM", plan.row().id(), action);
            }
        }
        for (ReceiptPlan plan : receiptPlans) {
            count(actions, "GR", plan.action());
            if (plan.action().blocking()) {
                blocked++;
            }
            if (plan.action() == Action.REPORT_HEADER_REFERENCE) {
                warnings++;
            }
            if (plan.action().blocking() || plan.action() == Action.REPORT_HEADER_REFERENCE) {
                addIssue(issues, request.getIssueLimit(), "GR", plan.row().id(), plan.action());
            }
        }

        int updatedItems = 0;
        int insertedHistories = 0;
        int updatedSnapshots = 0;
        if (!check && blocked == 0) {
            List<Map<String, Object>> changedItems = itemPlans.stream().filter(ItemPlan::changed).map(ItemPlan::payload).toList();
            List<Map<String, Object>> missingHistories = itemPlans.stream()
                    .filter(plan -> plan.action() == Action.CREATE_CURRENT_HISTORY).map(ItemPlan::payload).toList();
            List<Map<String, Object>> snapshots = receiptPlans.stream()
                    .filter(plan -> plan.action() == Action.LEGACY_SNAPSHOT || plan.action() == Action.RESTORE_SNAPSHOT_VERSION)
                    .map(ReceiptPlan::payload).toList();
            if (!changedItems.isEmpty()) {
                updatedItems = repository.updateItems(companyId, planner.json(changedItems));
            }
            if (!missingHistories.isEmpty()) {
                insertedHistories = repository.insertHistories(companyId, planner.json(missingHistories),
                        context.getRequester() == null ? "migration" : context.getRequester());
            }
            if (!snapshots.isEmpty()) {
                updatedSnapshots = repository.updateSnapshots(companyId, planner.json(snapshots));
            }
            if (updatedItems != changedItems.size() || insertedHistories != missingHistories.size()
                    || updatedSnapshots != snapshots.size()) {
                // Không trả thành công khi guard tenant/status/data loại mất một dòng trong tập ghi.
                throw new BusinessException(ValidationCode.lot_master_expiry_migration_write_changed);
            }
        }
        boolean stopped = !check && blocked > 0;
        long nextItem = stopped || items.isEmpty() ? request.getItemAfterId() : items.getLast().id();
        long nextTransaction = stopped || transactionIds.isEmpty()
                ? request.getTransactionAfterId() : transactionIds.getLast();
        boolean completed = !stopped && (items.size() < request.getBatchSize() || nextItem >= itemThrough)
                && (transactionIds.size() < request.getBatchSize() || nextTransaction >= transactionThrough);
        String continuation = stopped ? "Sửa các dòng bị chặn theo căn cứ, chạy lại đúng checkpoint; batch chưa ghi."
                : completed ? "Đã hết phạm vi. Tổng hợp lỗi của tất cả batch; sau khi ghi, check lại từ hai cursor 0."
                : "Giữ hai throughId, dùng hai nextAfterId làm afterId cho batch tiếp; check không phải cursor đã ghi.";
        return ExpiryCutoverResponse.builder().companyId(companyId).check(check).blocked(blocked > 0).completed(completed)
                .schemaReady(true).schemaIssues(List.of())
                .itemThroughId(itemThrough).transactionThroughId(transactionThrough)
                .nextItemAfterId(nextItem).nextTransactionAfterId(nextTransaction)
                .scannedItems(items.size()).scannedTransactions(transactionIds.size())
                .blockedRows(blocked).warningRows(warnings).updatedItems(updatedItems)
                .insertedHistories(insertedHistories).updatedSnapshots(updatedSnapshots)
                .actions(Map.copyOf(actions)).issues(List.copyOf(issues)).issuesTruncated(blocked + warnings > issues.size())
                .continuation(continuation).build();
    }

    private void validate(RequestContext context, ExpiryCutoverRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0 || request == null
                || request.getItemAfterId() == null || request.getItemAfterId() < 0
                || request.getTransactionAfterId() == null || request.getTransactionAfterId() < 0
                || (request.getItemThroughId() != null && request.getItemThroughId() < request.getItemAfterId())
                || (request.getTransactionThroughId() != null && request.getTransactionThroughId() < request.getTransactionAfterId())
                || request.getBatchSize() == null || request.getBatchSize() < 1 || request.getBatchSize() > 5000
                || request.getIssueLimit() == null || request.getIssueLimit() < 1 || request.getIssueLimit() > 500
                || (Boolean.FALSE.equals(request.getCheck()) && !Boolean.TRUE.equals(request.getWritesPausedConfirmed()))
                || (request.getItemAfterId() > 0 && request.getItemThroughId() == null)
                || (request.getTransactionAfterId() > 0 && request.getTransactionThroughId() == null)) {
            throw new BusinessException(ValidationCode.request_invalid);
        }
    }

    private static void count(Map<String, Integer> counters, String type, Action action) {
        counters.merge(type + ":" + action.name(), 1, Integer::sum);
    }

    private static void addIssue(List<ExpiryCutoverIssue> issues, int limit, String type, long id, Action action) {
        if (issues.size() < limit) {
            issues.add(new ExpiryCutoverIssue(type, id, action.name(), action.blocking(), action.message));
        }
    }
}
