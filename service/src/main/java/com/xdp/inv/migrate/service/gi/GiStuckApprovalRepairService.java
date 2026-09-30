package com.xdp.inv.migrate.service.gi;

import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.integration.dto.GlSyncResult;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Khôi phục GI trực tiếp đã duyệt nhầm trạng thái RELEASED_FOR_PICKING nhưng chưa ghi sổ tồn. */
@Service
@RequiredArgsConstructor
public class GiStuckApprovalRepairService {
    private static final int MAX_BATCH = 100;
    private final NamedParameterJdbcTemplate jdbc;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;
    private final InvHeaderService invHeaderService;
    private final CalculationHandlerFactory calculationHandlerFactory;
    private final IntegrationService integrationService;

    public List<Map<String, Object>> check(RequestContext context, List<Long> ids) {
        validateIds(ids);
        return ids.stream().map(id -> inspect(context, id)).toList();
    }

    public List<Map<String, Object>> repair(RequestContext context, List<Long> ids) {
        validateIds(ids);
        List<Map<String, Object>> results = new ArrayList<>(ids.size());
        for (Long id : ids) {
            try {
                // Khóa theo chứng từ và các chiều tồn trước khi vào transaction. Bên trong
                // transaction vẫn phải khóa row và kiểm tra lại vì dữ liệu có thể đổi sau preview.
                Set<String> keys = lockKeys(context, id);
                Map<String, Object> result = redisLockService.executeMultiLock(
                        new ArrayList<>(keys),
                        () -> {
                            Map<String, Object> posting = transactionTemplate.execute(
                                    status -> repairLocked(context, id));
                            // Đồng bộ GL sau khi transaction ghi tồn đã commit, nhưng vẫn giữ
                            // Redis lock để hai lần gọi migrate không cùng gửi GL.
                            return posting != null && ("REPAIRED".equals(posting.get("state"))
                                    || "GL_RETRY".equals(posting.get("state")))
                                    ? syncGlAfterCommit(context, id, posting) : posting;
                        },
                        2, 100);
                results.add(result);
            } catch (RuntimeException exception) {
                // Một phiếu lỗi không khiến các phiếu còn lại trong batch bị bỏ qua.
                results.add(Map.of("headerId", id, "state", "BLOCKED",
                        "reason", String.valueOf(exception.getMessage())));
            }
        }
        return results;
    }

    private void validateIds(List<Long> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > MAX_BATCH
                || ids.stream().anyMatch(id -> id == null || id <= 0)
                || new LinkedHashSet<>(ids).size() != ids.size()) {
            throw new IllegalArgumentException("Cần 1-100 GI header ID dương và không trùng");
        }
    }

    private Map<String, Object> repairLocked(RequestContext context, Long id) {
        lockAffectedRows(context, id);
        Map<String, Object> before = inspect(context, id);
        if ("GL_RETRY".equals(before.get("state"))) return before;
        if (!"ELIGIBLE".equals(before.get("state"))) {
            return before;
        }

        // Handler GI nhận trạng thái trước duyệt là PENDING. Phiếu thật vẫn APPROVED:
        // chỉ truyền prevStatus mô phỏng để dùng lại đúng phép tính, không duyệt workflow lần hai.
        InvHeaderDTO header = invHeaderService.getById(context, id);
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
        AbstractCalculationHandler.SKIP_GL_SYNC.set(true);
        try {
            Map<String, Object> calculation = calculationHandlerFactory.calculate(
                    context, ApplicationConstants.TransactionType.GI.getValue(),
                    ApplicationConstants.STATUS_PENDING, header, true);
            if (calculation == null || !"success".equals(calculation.get("status"))) {
                throw new IllegalStateException("GI calculation did not succeed");
            }
        } finally {
            AbstractCalculationHandler.SKIP_GL_SYNC.remove();
        }
        Map<String, Object> afterPosting = inspectPosting(context, id);
        if (!Boolean.TRUE.equals(afterPosting.get("posted"))) {
            throw new IllegalStateException("GI calculation did not consume allocations and create all histories");
        }
        validatePostedBalances(context, id);

        // Phiếu cũ có thể đã sao chép khóa WMS vào dòng. Chỉ xóa các khóa định tuyến
        // sai, giữ nguyên dữ liệu khác, đặc biệt snapshot chính sách serial.
        jdbc.update("""
                UPDATE scm_inv_service.inv_transaction
                   SET data = (data::jsonb - 'wmsGiExecutionState'
                             - 'wmsExecutionMode' - 'wmsConfigSnapshot'
                             - 'wmsConfigVersion')::text,
                       update_by = :requester, modified_date = NOW()
                 WHERE company_id=:companyId AND inv_header_id=:headerId
                   AND data IS NOT NULL
                   AND (data::jsonb ->> 'wmsGiExecutionState' IS NOT NULL
                     OR data::jsonb ->> 'wmsExecutionMode' IS NOT NULL
                     OR data::jsonb ->> 'wmsConfigSnapshot' IS NOT NULL
                     OR data::jsonb ->> 'wmsConfigVersion' IS NOT NULL)
                """, Map.of("companyId", context.getCompanyId(), "headerId", id,
                "requester", context.getRequester()));

        // Xóa marker release sai để WMS không thể post lại; marker khôi phục giúp
        // lần chạy sau chỉ thử lại GL mà không trừ tồn thêm lần nữa.
        int changed = jdbc.update("""
                UPDATE scm_inv_service.inv_header
                   SET data = ((COALESCE(data::jsonb, '{}'::jsonb)
                               - 'wmsGiExecutionState' - 'wmsExecutionMode'
                               - 'wmsConfigSnapshot' - 'wmsConfigVersion')
                               || '{"giStuckApprovalRepaired":true}'::jsonb)::text,
                       update_by = :requester, modified_date = NOW()
                 WHERE company_id = :companyId AND id = :headerId
                   AND status = 1
                   AND data::jsonb ->> 'wmsGiExecutionState' = 'RELEASED_FOR_PICKING'
                """, Map.of("companyId", context.getCompanyId(), "headerId", id,
                "requester", context.getRequester()));
        if (changed != 1) {
            throw new IllegalStateException("GI execution marker changed during recovery");
        }
        return Map.of("headerId", id, "state", "REPAIRED",
                "posted", true);
    }

    private Map<String, Object> syncGlAfterCommit(
            RequestContext context, Long id, Map<String, Object> posting) {
        Map<String, Object> result = new LinkedHashMap<>(posting);
        try {
            // Đánh dấu trước khi publish: nếu kết quả sau đó không chắc chắn thì
            // IN_PROGRESS buộc người vận hành đối soát ERP, tránh gửi trùng.
            recordGlStatus(context, id, "IN_PROGRESS");
        } catch (RuntimeException exception) {
            result.put("state", "POSTED_GL_FAILED");
            result.put("glReason", "Could not reserve GL sync: " + exception.getMessage());
            return result;
        }
        try {
            GlSyncResult gl = integrationService.syncErpGL(context, id);
            result.put("glStatus", gl.status().name());
            if (gl.reason() != null) result.put("glReason", gl.reason());
            result.put("state", "REPAIRED_GL_" + gl.status().name());
            recordGlStatus(context, id, gl.status().name());
        } catch (RuntimeException exception) {
            result.put("glReason", String.valueOf(exception.getMessage()));
            if (exception instanceof BusinessException && !result.containsKey("glStatus")) {
                try {
                    // BusinessException từ bước kiểm tra trước publish: sửa dữ liệu
                    // kế toán rồi có thể gọi lại riêng GL.
                    recordGlStatus(context, id, "FAILED");
                    result.put("state", "POSTED_GL_FAILED");
                } catch (RuntimeException ignored) {
                    result.put("state", "POSTED_GL_OUTCOME_UNCERTAIN");
                }
            } else {
                // Lỗi hệ thống có thể xảy ra quanh thời điểm publish; giữ IN_PROGRESS
                // và yêu cầu đối soát ERP trước khi gửi lại để tránh chứng từ trùng.
                result.put("state", "POSTED_GL_OUTCOME_UNCERTAIN");
            }
        }
        return result;
    }

    private void recordGlStatus(RequestContext context, Long id, String glStatus) {
        int recorded = jdbc.update("""
                UPDATE scm_inv_service.inv_header
                   SET data = jsonb_set(COALESCE(data::jsonb, '{}'::jsonb),
                                        '{giStuckApprovalGlStatus}',
                                        to_jsonb(CAST(:glStatus AS text)))::text,
                       update_by = :requester, modified_date = NOW()
                 WHERE company_id=:companyId AND id=:headerId
                   AND data::jsonb ->> 'giStuckApprovalRepaired' = 'true'
                """, Map.of("companyId", context.getCompanyId(), "headerId", id,
                "glStatus", glStatus, "requester", context.getRequester()));
        if (recorded != 1) throw new IllegalStateException("Could not record GL sync outcome");
    }

    private void lockAffectedRows(RequestContext context, Long id) {
        // Cùng thứ tự khóa cho mọi phiếu: header -> item/site -> warehouse -> lot
        // -> allocation. Việc đọc và tính lại chỉ bắt đầu sau khi nắm đủ row lock.
        Map<String, Object> params = Map.of("companyId", context.getCompanyId(), "headerId", id);
        jdbc.queryForList("""
                SELECT id FROM scm_inv_service.inv_header
                 WHERE company_id=:companyId AND id=:headerId FOR UPDATE
                """, params);
        jdbc.queryForList("""
                SELECT id FROM scm_inv_service.item_site
                 WHERE company_id=:companyId AND item_id IN
                       (SELECT item_id FROM scm_inv_service.inv_transaction
                         WHERE company_id=:companyId AND inv_header_id=:headerId AND status<>0)
                   AND (site_id=0 OR (item_id, site_id) IN
                       (SELECT item_id, site_id FROM scm_inv_service.inv_transaction
                         WHERE company_id=:companyId AND inv_header_id=:headerId AND status<>0))
                 ORDER BY id FOR UPDATE
                """, params);
        jdbc.queryForList("""
                SELECT id FROM scm_inv_service.item_warehouse
                 WHERE company_id=:companyId AND id IN
                       (SELECT item_warehouse_id FROM scm_inv_service.item_warehouse_allocation
                         WHERE company_id=:companyId AND header_id=:headerId AND type='GI' AND status<>0)
                 ORDER BY id FOR UPDATE
                """, params);
        jdbc.queryForList("""
                SELECT id FROM scm_inv_service.lot_master
                 WHERE company_id=:companyId AND id IN
                       (SELECT lot_id FROM scm_inv_service.lot_transaction
                         WHERE company_id=:companyId AND inv_header_id=:headerId AND status<>0)
                 ORDER BY id FOR UPDATE
                """, params);
        jdbc.queryForList("""
                SELECT id FROM scm_inv_service.item_warehouse_allocation
                 WHERE company_id=:companyId AND header_id=:headerId AND type='GI' AND status<>0
                 ORDER BY id FOR UPDATE
                """, params);
    }

    private void validatePostedBalances(RequestContext context, Long id) {
        // Kiểm tra số dư thật sau phép tính nhưng trước commit. Bất kỳ master nào
        // âm hoặc lệch công thức available đều khiến toàn bộ phiếu rollback.
        long invalid = count("""
                SELECT (SELECT COUNT(DISTINCT w.id)
                          FROM scm_inv_service.item_warehouse w
                          JOIN scm_inv_service.item_warehouse_allocation a
                            ON a.company_id=w.company_id AND a.item_warehouse_id=w.id
                         WHERE a.company_id=:companyId AND a.header_id=:headerId AND a.type='GI'
                           AND (w.on_hand IS NULL OR w.available IS NULL
                             OR w.allocated IS NULL OR w.on_hand<0 OR w.available<0
                             OR w.allocated<0 OR COALESCE(w.allocated_gi,0)<0
                             OR COALESCE(w.allocated_so,0)<0
                             OR COALESCE(w.allocated_transfer,0)<0
                             OR w.available IS DISTINCT FROM w.on_hand-w.allocated))
                     + (SELECT COUNT(DISTINCT s.id)
                          FROM scm_inv_service.item_site s
                          JOIN scm_inv_service.inv_transaction tx
                            ON tx.company_id=s.company_id AND tx.item_id=s.item_id
                           AND (s.site_id=tx.site_id OR s.site_id=0)
                         WHERE tx.company_id=:companyId AND tx.inv_header_id=:headerId
                           AND (s.available IS NULL OR s.available<0))
                     + (SELECT COUNT(DISTINCT l.id)
                          FROM scm_inv_service.lot_master l
                          JOIN scm_inv_service.lot_transaction tx
                            ON tx.company_id=l.company_id AND tx.lot_id=l.id
                         WHERE tx.company_id=:companyId AND tx.inv_header_id=:headerId
                           AND (l.available IS NULL OR l.available<0))
                """, context, id);
        if (invalid > 0) {
            throw new IllegalStateException("GI would leave negative or inconsistent stock balances");
        }
    }

    private Set<String> lockKeys(RequestContext context, Long id) {
        Set<String> keys = new LinkedHashSet<>();
        keys.add(RedisLockService.LockKeyBuilder.wmsRequest(context.getCompanyId(), id));
        keys.add(RedisLockService.LockKeyBuilder.invHeader(context.getCompanyId(), id));
        for (Map<String, Object> line : rows("""
                SELECT item_id, site_id, warehouse_id, location_id
                  FROM scm_inv_service.inv_transaction
                 WHERE company_id=:companyId AND inv_header_id=:headerId AND status<>0
                """, context, id)) {
            Long item = number(line.get("item_id"));
            Long site = number(line.get("site_id"));
            Long warehouse = number(line.get("warehouse_id"));
            Long location = number(line.get("location_id"));
            if (item == null || site == null || warehouse == null) {
                throw new IllegalStateException("GI line lacks stock dimensions");
            }
            keys.add(RedisLockService.LockKeyBuilder.itemSite(context.getCompanyId(), item, site));
            keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(
                    context.getCompanyId(), item, site, warehouse, location));
        }
        for (Map<String, Object> lot : rows("""
                SELECT DISTINCT lot_id FROM scm_inv_service.lot_transaction
                 WHERE company_id=:companyId AND inv_header_id=:headerId
                   AND status<>0 AND lot_id IS NOT NULL
                """, context, id)) {
            keys.add(RedisLockService.LockKeyBuilder.lot(
                    context.getCompanyId(), number(lot.get("lot_id"))));
        }
        return keys;
    }

    private Map<String, Object> inspect(RequestContext context, Long id) {
        // Nhận diện bằng cả tham chiếu và dấu vết thực thi. Một marker trong data
        // không đủ để kết luận phiếu thuộc WMS hay được phép khôi phục.
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("headerId", id);
        List<Map<String, Object>> headers = rows("""
                SELECT id, code, status, transaction, request_source_type, ref_type,
                       ref_code, modified_date,
                       data::jsonb ->> 'wmsGiExecutionState' AS execution_state,
                       data::jsonb ->> 'wmsExecutionMode' AS execution_mode,
                       data::jsonb ->> 'giStuckApprovalRepaired' AS repaired_marker,
                       data::jsonb ->> 'giStuckApprovalGlStatus' AS gl_status
                  FROM scm_inv_service.inv_header
                 WHERE company_id=:companyId AND id=:headerId
                """, context, id);
        if (headers.size() != 1) return blocked(result, "GI header not found");
        Map<String, Object> h = headers.getFirst();
        result.put("code", h.get("code"));
        if (!"GI".equals(h.get("transaction")) || !Integer.valueOf(1).equals(h.get("status")))
            return blocked(result, "Not an approved GI");
        if ("true".equals(h.get("repaired_marker"))) {
            if (Boolean.TRUE.equals(inspectPosting(context, id).get("posted"))) {
                Object glStatus = h.get("gl_status");
                result.put("state", glStatus == null || "FAILED".equals(glStatus)
                        ? "GL_RETRY" : "IN_PROGRESS".equals(glStatus)
                        ? "GL_OUTCOME_UNCERTAIN" : "ALREADY_REPAIRED");
                if (h.get("gl_status") != null) result.put("glStatus", h.get("gl_status"));
                return result;
            }
            return blocked(result, "Recovery marker exists but inventory posting is incomplete");
        }
        if ("WMS_REQUEST".equals(h.get("request_source_type")))
            return blocked(result, "GI belongs to WMS request");
        if ("LOCAL_WMS".equalsIgnoreCase(String.valueOf(h.get("execution_mode")))
                || "EXTERNAL_WMS".equalsIgnoreCase(String.valueOf(h.get("execution_mode"))))
            return blocked(result, "GI explicitly selects WMS execution");
        if (!"RELEASED_FOR_PICKING".equals(h.get("execution_state")))
            return blocked(result, "GI is not in the erroneous release state");
        if ("REQ-GI".equalsIgnoreCase(String.valueOf(h.get("ref_type")))
                || "REQ_GI".equalsIgnoreCase(String.valueOf(h.get("ref_type"))))
            return blocked(result, "GI declares a WMS request reference");

        // ref_type hoặc request_source_type có thể thiếu trên dữ liệu lỗi cũ,
        // nên dò cả mã tham chiếu header và ID/mã tham chiếu của từng dòng.
        long wmsRefs = count("""
                SELECT COUNT(*) FROM scm_inv_service.wms_request_header r
                 WHERE r.company_id=:companyId AND r.type='REQ-GI'
                   AND r.code=(SELECT ref_code FROM scm_inv_service.inv_header
                               WHERE company_id=:companyId AND id=:headerId)
                """, context, id);
        wmsRefs += count("""
                SELECT COUNT(*) FROM scm_inv_service.inv_transaction tx
                  JOIN scm_inv_service.wms_request_line r
                    ON r.company_id=tx.company_id AND r.id=tx.ref_id
                  JOIN scm_inv_service.wms_request_header rh
                    ON rh.company_id=r.company_id AND rh.id=r.header_id
                 WHERE tx.company_id=:companyId AND tx.inv_header_id=:headerId
                   AND rh.type='REQ-GI'
                """, context, id);
        wmsRefs += count("""
                SELECT COUNT(*) FROM scm_inv_service.inv_transaction tx
                  JOIN scm_inv_service.wms_request_header rh
                    ON rh.company_id=tx.company_id
                   AND rh.code=tx.ref_header_code AND rh.type='REQ-GI'
                 WHERE tx.company_id=:companyId AND tx.inv_header_id=:headerId
                """, context, id);
        if (wmsRefs > 0) return blocked(result, "GI has a real REQ-GI reference");

        // Phiếu đã có task, execution, issue-link hoặc fulfillment thật phải
        // tiếp tục theo luồng WMS; migration này không được nhận nhầm.
        long wmsExecution = count("""
                SELECT (SELECT COUNT(*) FROM scm_inv_service.wms_task_line
                         WHERE company_id=:companyId AND ref_header_code=:code)
                     + (SELECT COUNT(*) FROM scm_inv_service.wms_picking_execution
                         WHERE company_id=:companyId AND inv_header_id=:headerId)
                     + (SELECT COUNT(*) FROM scm_inv_service.wms_picking_issue_link
                         WHERE company_id=:companyId AND inv_header_id=:headerId)
                     + (SELECT COUNT(*) FROM scm_inv_service.wms_request_fulfillment
                         WHERE company_id=:companyId AND inv_header_id=:headerId)
                """, context, id, String.valueOf(h.get("code")));
        if (wmsExecution > 0) return blocked(result, "GI has WMS execution or fulfillment data");

        List<Map<String, Object>> lines = rows("""
                SELECT id, item_id, site_id, warehouse_id, location_id, quantity
                  FROM scm_inv_service.inv_transaction
                 WHERE company_id=:companyId AND inv_header_id=:headerId AND status<>0
                """, context, id);
        if (lines.isEmpty()) return blocked(result, "GI has no active lines");
        long history = historyCount(context, id);
        if (history != 0) return blocked(result, "GI already has inventory history");

        List<Map<String, Object>> allocations = rows("""
                SELECT a.id, a.transaction_id, a.item_warehouse_id, a.state,
                       a.reserved_quantity, a.executed_quantity, a.remaining_quantity,
                       w.on_hand, w.available, w.allocated, w.allocated_gi,
                       w.allocated_so, w.allocated_transfer
                  FROM scm_inv_service.item_warehouse_allocation a
                  JOIN scm_inv_service.item_warehouse w
                    ON w.company_id=a.company_id AND w.id=a.item_warehouse_id
                 WHERE a.company_id=:companyId AND a.header_id=:headerId
                   AND a.type='GI' AND a.status<>0
                """, context, id);
        if (allocations.isEmpty()) return blocked(result, "GI has no active reservation");

        // Chỉ nhận reservation chưa tiêu thụ. Nếu đã xử lý một phần, gọi lại
        // GI calculation có thể trừ tồn trùng hoặc giải phóng quá số đang giữ.
        Map<Long, BigDecimal> heldByLine = new LinkedHashMap<>();
        Map<Long, BigDecimal> heldByWarehouse = new LinkedHashMap<>();
        Map<Long, Map<String, Object>> warehouseById = new LinkedHashMap<>();
        for (Map<String, Object> a : allocations) {
            BigDecimal reserved = decimal(a.get("reserved_quantity"));
            if (!"HOLD".equals(a.get("state"))
                    || decimal(a.get("executed_quantity")).signum() != 0
                    || reserved.signum() <= 0
                    || reserved.compareTo(decimal(a.get("remaining_quantity"))) != 0)
                return blocked(result, "GI reservation is partial or inconsistent");
            heldByLine.merge(number(a.get("transaction_id")), reserved, BigDecimal::add);
            Long warehouseId = number(a.get("item_warehouse_id"));
            if (warehouseId == null) return blocked(result, "GI reservation lacks warehouse master");
            heldByWarehouse.merge(warehouseId, reserved, BigDecimal::add);
            warehouseById.putIfAbsent(warehouseId, a);
        }
        // Không kiểm tra riêng từng allocation: nhiều dòng cùng bucket có thể
        // từng dòng đủ 5 nhưng tổng 10 vượt onHand/allocated hiện tại chỉ 8.
        for (Map.Entry<Long, BigDecimal> entry : heldByWarehouse.entrySet()) {
            Map<String, Object> warehouse = warehouseById.get(entry.getKey());
            BigDecimal held = entry.getValue();
            BigDecimal onHand = decimal(warehouse.get("on_hand"));
            BigDecimal allocated = decimal(warehouse.get("allocated"));
            if (onHand.compareTo(held) < 0
                    || decimal(warehouse.get("allocated_gi")).compareTo(held) < 0
                    || allocated.compareTo(held) < 0
                    || onHand.compareTo(allocated) < 0
                    || decimal(warehouse.get("available")).compareTo(
                            onHand.subtract(allocated)) != 0)
                return blocked(result, "Warehouse master disagrees with reservation");
        }
        if (heldByLine.size() != lines.size())
            return blocked(result, "GI lines and reservations do not match");
        for (Map<String, Object> line : lines) {
            Long lineId = number(line.get("id"));
            BigDecimal expected = lotQuantity(context, id, lineId);
            if (expected == null) return blocked(result, "GI line has no lot transactions");
            if (expected.compareTo(heldByLine.getOrDefault(lineId, BigDecimal.ZERO)) != 0)
                return blocked(result, "GI line quantity and reservation differ");
        }

        // Không chèn GI cũ vào giữa chuỗi movement đã ghi: old_data/history và
        // giá vốn của các phiếu sau đó cần được dựng lại theo thứ tự thời gian.
        long later = count("""
                SELECT COUNT(*) FROM scm_inv_service.item_warehouse_history hist
                  JOIN scm_inv_service.item_warehouse_allocation a
                    ON a.company_id=hist.company_id
                   AND a.item_warehouse_id=hist.item_warehouse_id
                 WHERE a.company_id=:companyId AND a.header_id=:headerId AND a.type='GI'
                   AND hist.status=1 AND hist.inv_header_id<>:headerId
                   AND hist.create_date > (SELECT modified_date FROM scm_inv_service.inv_header
                                           WHERE company_id=:companyId AND id=:headerId)
                """, context, id);
        if (later > 0) return blocked(result, "Later movements exist on the reserved stock");
        long laterSite = count("""
                SELECT COUNT(*) FROM scm_inv_service.item_site_history hist
                  JOIN scm_inv_service.inv_transaction tx
                    ON tx.company_id=hist.company_id
                   AND tx.item_id=hist.item_id AND tx.site_id=hist.site_id
                 WHERE tx.company_id=:companyId AND tx.inv_header_id=:headerId
                   AND hist.status=1 AND hist.inv_header_id<>:headerId
                   AND hist.create_date > (SELECT modified_date FROM scm_inv_service.inv_header
                                           WHERE company_id=:companyId AND id=:headerId)
                """, context, id);
        if (laterSite > 0) return blocked(result, "Later movements exist on the item/site cost balance");
        long laterLot = count("""
                SELECT COUNT(*) FROM scm_inv_service.lot_history hist
                  JOIN scm_inv_service.lot_transaction tx
                    ON tx.company_id=hist.company_id AND tx.lot_id=hist.lot_id
                 WHERE tx.company_id=:companyId AND tx.inv_header_id=:headerId
                   AND hist.status=1 AND hist.inv_header_id<>:headerId
                   AND hist.create_date > (SELECT modified_date FROM scm_inv_service.inv_header
                                           WHERE company_id=:companyId AND id=:headerId)
                """, context, id);
        if (laterLot > 0) return blocked(result, "Later movements exist on the GI lot");
        result.put("state", "ELIGIBLE");
        result.put("lineCount", lines.size());
        result.put("allocationCount", allocations.size());
        return result;
    }

    private Map<String, Object> inspectPosting(RequestContext context, Long id) {
        // Xác minh cả ba history và lượng HOLD còn lại trước khi commit marker.
        // Nếu thiếu một phần, exception ở caller sẽ rollback phép tính GI.
        long warehouseHistories = count("""
                SELECT COUNT(*) FROM scm_inv_service.item_warehouse_history
                 WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1
                """, context, id);
        long siteHistories = count("""
                SELECT COUNT(*) FROM scm_inv_service.item_site_history
                 WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1
                """, context, id);
        long lotHistories = count("""
                SELECT COUNT(*) FROM scm_inv_service.lot_history
                 WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1
                """, context, id);
        long lotLines = count("""
                SELECT COUNT(*) FROM scm_inv_service.lot_transaction
                 WHERE company_id=:companyId AND inv_header_id=:headerId AND status<>0
                """, context, id);
        long held = count("""
                SELECT COUNT(*) FROM scm_inv_service.item_warehouse_allocation
                 WHERE company_id=:companyId AND header_id=:headerId AND type='GI'
                   AND status<>0 AND state IN ('HOLD','CONFIRMED')
                   AND remaining_quantity>0
                """, context, id);
        return Map.of("posted", warehouseHistories > 0 && siteHistories > 0
                && lotHistories >= lotLines && held == 0);
    }

    private long historyCount(RequestContext context, Long id) {
        return count("""
                SELECT (SELECT COUNT(*) FROM scm_inv_service.item_warehouse_history
                         WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1)
                     + (SELECT COUNT(*) FROM scm_inv_service.item_site_history
                         WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1)
                     + (SELECT COUNT(*) FROM scm_inv_service.lot_history
                         WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1)
                """, context, id);
    }

    private BigDecimal lotQuantity(RequestContext context, Long id, Long lineId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT SUM(quantity) quantity, COUNT(*) row_count
                  FROM scm_inv_service.lot_transaction
                 WHERE company_id=:companyId AND inv_header_id=:headerId
                   AND inv_transaction_id=:lineId AND status<>0
                """, Map.of("companyId", context.getCompanyId(),
                "headerId", id, "lineId", lineId));
        return rows.isEmpty() || number(rows.getFirst().get("row_count")) == 0
                ? null : decimal(rows.getFirst().get("quantity"));
    }

    private long count(String sql, RequestContext context, Long id) {
        return count(sql, context, id, "");
    }

    private long count(String sql, RequestContext context, Long id, String code) {
        Long value = jdbc.queryForObject(sql, Map.of("companyId", context.getCompanyId(),
                "headerId", id, "code", code), Long.class);
        return value == null ? 0 : value;
    }

    private List<Map<String, Object>> rows(String sql, RequestContext context, Long id) {
        return jdbc.queryForList(sql, Map.of("companyId", context.getCompanyId(), "headerId", id));
    }

    private Map<String, Object> blocked(Map<String, Object> result, String reason) {
        result.put("state", "BLOCKED");
        result.put("reason", reason);
        return result;
    }

    private Long number(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private BigDecimal decimal(Object value) {
        return value instanceof BigDecimal number ? number : BigDecimal.ZERO;
    }
}
