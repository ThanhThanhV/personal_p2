package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.migrate.constant.MigrationConstants;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.utils.MessageContext;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Rollback nguồn rồi replay toàn kỳ của tập hàng; preview và ghi thật dùng cùng một kế hoạch. */
@Service
@RequiredArgsConstructor
public class InventoryRollbackService {
    public enum Kind {
        GR, GR_PO, ANY_GR
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final RedisLockService locks;
    private final InventoryResyncLockService stockLocks;
    private final InventoryResyncReplayService replay;
    private final MdInventoryCatalog mdCatalog;

    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> rollback(RequestContext context, List<String> requestedCodes,
                                             Kind kind, boolean checkOnly, boolean keepDocument) {
        return rollback(context, requestedCodes, kind, checkOnly, keepDocument, () -> { });
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> rollback(RequestContext context, List<String> requestedCodes,
                                             Kind kind, boolean checkOnly, boolean keepDocument,
                                             Runnable beforeWrite) {
        try {
            return execute(context, requestedCodes, kind, checkOnly, keepDocument, beforeWrite);
        } catch (DataAccessException exception) {
            InventoryWorkspaceValidationException failure = failure(context, "inventory", List.of(Map.of(
                    "message", MessageContext.getMessage("inventory_migrate.rollback.database_failed"))));
            failure.initCause(exception);
            throw failure;
        }
    }

    private List<Map<String, Object>> execute(RequestContext context, List<String> requestedCodes,
                                              Kind kind, boolean checkOnly, boolean keepDocument,
                                              Runnable beforeWrite) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new IllegalArgumentException("Cần chọn công ty hợp lệ trước khi rollback Kho.");
        }
        List<String> codes = requestedCodes == null ? List.of() : requestedCodes.stream()
                .filter(code -> code != null && !code.isBlank()).map(String::trim).distinct().toList();
        if (codes.isEmpty()) {
            throw failure(context, "inv_header", List.of(Map.of("message",
                    MessageContext.getMessage("inventory_migrate.rollback.codes_required"))));
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("companyId", context.getCompanyId());
        params.put("codes", codes);
        params.put("requester", context.getRequester());
        List<Map<String, Object>> headers = loadHeaders(params);
        Set<String> missing = new LinkedHashSet<>(codes);
        List<String> headerKeys = new ArrayList<>();
        List<Long> headerIds = new ArrayList<>();
        for (Map<String, Object> header : headers) {
            missing.remove(header.get("code"));
            Long id = ((Number) header.get("id")).longValue();
            headerIds.add(id);
            headerKeys.add(RedisLockService.LockKeyBuilder.invHeader(context.getCompanyId(), id));
        }
        if (!missing.isEmpty()) {
            throw failure(context, "inv_header", missing.stream().map(code -> Map.<String, Object>of(
                    "header_code", code, "message", MessageContext.getMessage(
                            "inventory_migrate.rollback.not_found"))).toList());
        }
        locks.acquireItemLocksUntilTransactionCompletion(headerKeys);
        // Luôn đọc lại dưới khóa; không dùng status/ngày từ trước lúc chờ writer.
        headers = loadHeaders(params);
        for (Map<String, Object> header : headers) {
            validateHeader(context, header, kind);
        }
        params.put("headerIds", headerIds);
        List<Map<String, Object>> references = jdbc.queryForList("""
                SELECT DISTINCT h.code header_code,h.trans_date,'inv_header / inv_transaction' source_table
                FROM scm_inv_service.inv_header h
                LEFT JOIN scm_inv_service.inv_transaction t
                  ON t.company_id=h.company_id AND t.inv_header_id=h.id AND t.status<>0
                WHERE h.company_id=:companyId AND h.id NOT IN (:headerIds) AND h.status IN (1,2,3,5)
                  AND (h.ref_code IN (:codes) OR t.ref_header_code IN (:codes))
                ORDER BY h.trans_date,h.code LIMIT 1000
                """, params);
        if (!references.isEmpty()) {
            throw failure(context, "inv_header / inv_transaction", references.stream().map(row -> {
                Map<String, Object> detail = new LinkedHashMap<>(row);
                detail.put("message", MessageContext.getMessage("inventory_migrate.rollback.reference"));
                return detail;
            }).toList());
        }
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
        List<Map<String, Object>> items = jdbc.queryForList("""
                WITH affected AS (
                  SELECT item_id FROM scm_inv_service.inv_transaction
                    WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status<>0
                  UNION SELECT item_id FROM scm_inv_service.lot_transaction
                    WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status<>0
                )
                SELECT a.item_id,i.code FROM affected a LEFT JOIN scm_inv_service.item i
                  ON i.company_id=:companyId AND i.id=a.item_id ORDER BY a.item_id
                """, params);
    */
        List<Map<String, Object>> items = mdCatalog.enrichCatalogMaps(context, jdbc.queryForList("""
                WITH affected AS (
                  SELECT item_id FROM scm_inv_service.inv_transaction
                    WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status<>0
                  UNION SELECT item_id FROM scm_inv_service.lot_transaction
                    WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status<>0
                )
                SELECT a.item_id FROM affected a ORDER BY a.item_id
                """, params));
        if (items.isEmpty() || items.stream().anyMatch(row -> row.get("item_id") == null || row.get("item_code") == null)) {
            throw failure(context, "inv_transaction / lot_transaction", List.of(Map.of(
                    "header_code", String.join(", ", codes), "message", MessageContext.getMessage(
                            "inventory_migrate.rollback.source_required"))));
        }
        Map<Long, String> itemCodes = new LinkedHashMap<>();
        for (Map<String, Object> item : items) {
            itemCodes.put(((Number) item.get("item_id")).longValue(), item.get("item_code").toString());
        }
        stockLocks.acquire(context, itemCodes);
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:companyId)", params);
        headers = jdbc.queryForList("""
                SELECT id,code,status,trans_date,application,transaction,trans_type,ref_type,canceled,data
                FROM scm_inv_service.inv_header WHERE company_id=:companyId AND id IN (:headerIds)
                ORDER BY id FOR UPDATE
                """, params);
        for (Map<String, Object> header : headers) {
            validateHeader(context, header, kind);
        }
        // Không lọc tháng: tồn và giá của tháng 7/8 cùng hàng vẫn phụ thuộc phiếu tháng 6 bị gỡ.
        List<Long> itemIds = new ArrayList<>(itemCodes.keySet());
        Map<String, Object> calculation = replay.replayRollback(context, itemIds,
                true, () -> stage(params, keepDocument));
        if (!checkOnly) {
            // Chỉ gỡ usage PO sau khi tính thử thành công; callback bù vẫn thuộc outer transaction.
            beforeWrite.run();
            calculation = replay.replayRollback(context, itemIds, false, () -> stage(params, keepDocument));
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> header : headers) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("code", header.get("code"));
            row.put("invHeaderId", header.get("id"));
            row.put("status", "success");
            row.put("checkOnly", checkOnly);
            row.put("keepDocument", keepDocument);
            row.put("mode", MigrationConstants.RollbackMode.of(keepDocument));
            row.put("targetStatus", keepDocument ? 5 : null);
            row.put("readyForReapproval", keepDocument);
            row.put("replayAllPeriods", true);
            if (result.isEmpty()) {
                // Một kế hoạch chung cho batch, không nhân bản report lớn theo từng đầu phiếu.
                row.put("inventoryReplay", calculation);
            }
            row.put("message", MessageContext.getMessage(checkOnly
                    ? "inventory_migrate.rollback.checked" : "inventory_migrate.rollback.completed"));
            result.add(row);
        }
        return result;
    }

    private List<Map<String, Object>> loadHeaders(Map<String, Object> params) {
        return jdbc.queryForList("""
                SELECT id,code,status,trans_date,application,transaction,trans_type,ref_type,canceled,data
                FROM scm_inv_service.inv_header WHERE company_id=:companyId AND code IN (:codes)
                ORDER BY id
                """, params);
    }

    private void validateHeader(RequestContext context, Map<String, Object> header, Kind kind) {
        boolean po = MigrationConstants.TransactionType.GR_PO.equals(header.get("trans_type"));
        String application = String.valueOf(header.getOrDefault("application", ""));
        boolean internal = header.get("application") == null || application.isBlank()
                || MigrationConstants.Application.INV_SERVICE.equalsIgnoreCase(application.replace('_', '-'));
        if (!MigrationConstants.TransactionType.GR.equals(header.get("transaction"))
                || kind == Kind.GR && (po || !internal)
                || kind == Kind.GR_PO && !po || kind == Kind.ANY_GR && !po && !internal
                || !(header.get("status") instanceof Number status) || status.intValue() != 1
                || Boolean.TRUE.equals(header.get("canceled")) || header.get("trans_date") == null
                || MigrationConstants.ReferenceType.DOCUMENT_CANCEL.equals(header.get("ref_type"))) {
            Map<String, Object> detail = new LinkedHashMap<>(header);
            detail.remove("data");
            detail.put("header_code", header.get("code"));
            detail.put("message", MessageContext.getMessage("inventory_migrate.rollback.header_invalid"));
            throw failure(context, "inv_header", List.of(detail));
        }
    }

    private void stage(Map<String, Object> params, boolean keepDocument) {
        // Nguồn đã gỡ khỏi status=1 trước replay; mọi ghi thử và ghi thật nằm trong cùng savepoint/transaction.
        jdbc.update("""
                UPDATE scm_inv_service.inv_header SET status=5,update_by=:requester,modified_date=NOW(),
                  version=COALESCE(version,0)+1 WHERE company_id=:companyId AND id IN (:headerIds)
                """, params);
        for (String table : List.of("item_site_history", "item_warehouse_history", "lot_history")) {
            jdbc.update("DELETE FROM scm_inv_service." + table
                    + " WHERE company_id=:companyId AND inv_header_id IN (:headerIds)", params);
        }
        // GR chỉ giữ đầu phiếu/dòng/hạch toán khi về nháp; lần duyệt sau sinh lại thực thi lô.
        jdbc.update("DELETE FROM scm_inv_service.lot_transaction"
                + " WHERE company_id=:companyId AND inv_header_id IN (:headerIds)", params);
        if (keepDocument) {
            jdbc.update("""
                    UPDATE scm_inv_service.inv_transaction SET lot_id=NULL,status=1,update_by=:requester,
                      modified_date=NOW(),version=COALESCE(version,0)+1
                    WHERE company_id=:companyId AND inv_header_id IN (:headerIds)
                    """, params);
        } else {
            jdbc.update("""
                    DELETE FROM scm_inv_service.inv_accounting WHERE company_id=:companyId
                      AND inv_transaction_id IN (SELECT id FROM scm_inv_service.inv_transaction
                        WHERE company_id=:companyId AND inv_header_id IN (:headerIds))
                    """, params);
            jdbc.update("DELETE FROM scm_inv_service.inv_transaction"
                    + " WHERE company_id=:companyId AND inv_header_id IN (:headerIds)", params);
            jdbc.update("DELETE FROM scm_inv_service.inv_header"
                    + " WHERE company_id=:companyId AND id IN (:headerIds)", params);
        }
    }

    private InventoryWorkspaceValidationException failure(RequestContext context, String table,
                                                          List<Map<String, Object>> details) {
        return InventoryResyncErrors.from(Map.of("companyId", context.getCompanyId(), "operation", "rollback",
                "readyToMerge", false, "totalErrors", details.size(), "issues", List.of(Map.of(
                        "table", table, "rule", "inventory_migrate_rollback_invalid", "totalRows", details.size(),
                        "truncated", details.size() == 1000, "details", details))), "inventory_migrate.rollback");
    }
}
