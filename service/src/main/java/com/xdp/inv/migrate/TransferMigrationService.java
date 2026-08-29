package com.xdp.inv.migrate;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.*;

/**
 * Rollback kỹ thuật cho TRANSFER V2 đã phê duyệt.
 *
 * <p>Để không suy đoán số lượng/tiền, service chỉ rollback khi các movement
 * TRANSFER được chọn tạo thành phần đuôi liên tục trên toàn bộ item_site,
 * item_warehouse và lot_master bị tác động. Master cũ được phục hồi từ old_data
 * của history đầu tiên thuộc batch;
 * master đích do chính phiếu tạo được xóa. Nếu có giao dịch kho phát sinh sau
 * TRANSFER, rollback dừng và yêu cầu xử lý chứng từ phụ thuộc trước.</p>
 */
@Slf4j
@Service
public class TransferMigrationService {

    private static final Set<String> PERMITTED_KEYS = MigrationKeyPolicy.allowedKeys();
    private static final String SOURCE = "source";
    private static final String TARGET = "target";

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final RedisLockService redisLockService;
    private final IntegrationService integrationService;

    public TransferMigrationService(
            NamedParameterJdbcTemplate jdbcTemplate,
            RedisLockService redisLockService,
            IntegrationService integrationService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = new ObjectMapper();
        this.redisLockService = redisLockService;
        this.integrationService = integrationService;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rollbackTransfer(
            RequestContext context,
            MigrateRequest.RollbackTransferRequest request
    ) {
        validateRequest(request);
        List<String> codes = request.getCodes().stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(code -> !code.isBlank())
                .distinct()
                .toList();
        if (codes.isEmpty()) {
            throw new IllegalArgumentException("Danh sách mã phiếu TRANSFER không được rỗng");
        }

        Long companyId = context.getCompanyId();
        List<Map<String, Object>> headers = jdbcTemplate.queryForList("""
                SELECT id, code, transaction, status, canceled, data::text AS data_json
                FROM scm_inv_service.inv_header
                WHERE company_id=:companyId AND code IN (:codes)
                ORDER BY id
                """, Map.of("companyId", companyId, "codes", codes));
        validateHeaders(codes, headers);

        List<Long> headerIds = headers.stream()
                .map(row -> longValue(row.get("id"))).filter(Objects::nonNull).toList();
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("headerIds", headerIds);
        params.put("requester", context.getRequester());

        acquireSharedHeaderLocks(companyId, headerIds);
        // Header có thể đổi trạng thái trong lúc chờ Redis lock; luôn đọc
        // và validate lại snapshot sau khi đã giữ khóa dùng chung.
        headers = jdbcTemplate.queryForList("""
                SELECT id, code, transaction, status, canceled, data::text AS data_json
                FROM scm_inv_service.inv_header
                WHERE company_id=:companyId AND id IN (:headerIds)
                ORDER BY id
                """, params);
        validateHeaders(codes, headers);

        List<Long> allTransactionIds = jdbcTemplate.queryForList("""
                SELECT id FROM scm_inv_service.inv_transaction
                WHERE company_id=:companyId AND inv_header_id IN (:headerIds)
                ORDER BY id
                """, params, Long.class);
        List<Long> transactionIds = jdbcTemplate.queryForList("""
                SELECT id FROM scm_inv_service.inv_transaction
                WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status<>0
                ORDER BY id
                """, params, Long.class);
        if (transactionIds.isEmpty()) {
            throw new IllegalStateException("TRANSFER đã duyệt không có inv_transaction hiệu lực");
        }
        params.put("transactionIds", transactionIds);
        params.put("allTransactionIds", allTransactionIds);

        validatePairs(params);
        validateDocumentReferences(codes, headerIds, params);
        acquireSharedStockLocks(companyId, params);

        List<Map<String, Object>> siteHistories = loadHistories(
                "item_site_history", "item_site_id", params);
        List<Map<String, Object>> warehouseHistories = loadHistories(
                "item_warehouse_history", "item_warehouse_id", params);
        List<Map<String, Object>> lotHistories = loadHistories(
                "lot_history", "lot_id", params);
        if (siteHistories.isEmpty() || warehouseHistories.isEmpty() || lotHistories.isEmpty()) {
            throw new IllegalStateException(
                    "TRANSFER đã duyệt thiếu item_site/item_warehouse/lot history; không thể rollback an toàn");
        }

        validateLatestMovement("item_site_history", "item_site_id", siteHistories, params);
        validateLatestMovement("item_warehouse_history", "item_warehouse_id", warehouseHistories, params);
        validateLatestMovement("lot_history", "lot_id", lotHistories, params);
        validateDownstreamLotReferences(lotHistories, params);
        validateDownstreamAllocations(warehouseHistories, params);
        validateCurrentMasterSnapshots(params);

        Map<Long, RestoreSnapshot> sitePlans = buildRestorePlans(
                siteHistories, loadOtherHistoryParents(
                        "item_site_history", "item_site_id", siteHistories, params));
        Map<Long, RestoreSnapshot> warehousePlans = buildRestorePlans(
                warehouseHistories, loadOtherHistoryParents(
                        "item_warehouse_history", "item_warehouse_id", warehouseHistories, params));
        Map<Long, RestoreSnapshot> lotPlans = buildRestorePlans(
                lotHistories, loadOtherHistoryParents(
                        "lot_history", "lot_id", lotHistories, params));
        validateMasterRowsExist("item_site", sitePlans.keySet(), params);
        validateMasterRowsExist("item_warehouse", warehousePlans.keySet(), params);
        validateMasterRowsExist("lot_master", lotPlans.keySet(), params);

        boolean keepDocument = Boolean.TRUE.equals(request.getKeepDocument());
        Map<String, Object> preview = buildPreview(
                headers, transactionIds, allTransactionIds,
                sitePlans, warehousePlans, lotPlans, keepDocument);
        if (Boolean.TRUE.equals(request.getCheck())) {
            return preview;
        }

        deleteHistories(params);
        if (keepDocument) {
            prepareDocumentForReapproval(params);
        } else {
            deleteDocument(params);
        }

        restoreItemSites(sitePlans, companyId, context.getRequester());
        restoreItemWarehouses(warehousePlans, companyId, context.getRequester());
        restoreLots(lotPlans, companyId, context.getRequester());

        scheduleGlCancellation(context, headers);

        Map<String, Object> result = new LinkedHashMap<>(preview);
        result.put("checkOnly", false);
        result.put("status", "success");
        result.put("message", keepDocument
                ? "TRANSFER đã được hoàn tồn và đưa về nháp để phê duyệt lại"
                : "TRANSFER đã được hoàn tồn và xóa sạch chứng từ");
        return result;
    }

    private void validateRequest(MigrateRequest.RollbackTransferRequest request) {
        if (request == null) throw new IllegalArgumentException("Request body is required");
        if (request.getKey() == null || !PERMITTED_KEYS.contains(request.getKey().trim())) {
            throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
        }
        if (request.getCodes() == null) {
            throw new IllegalArgumentException("Danh sách mã phiếu TRANSFER là bắt buộc");
        }
    }

    private void validateHeaders(List<String> requestedCodes, List<Map<String, Object>> headers) {
        Set<String> foundCodes = new HashSet<>();
        for (Map<String, Object> header : headers) {
            String code = stringValue(header.get("code"));
            foundCodes.add(code);
            String transaction = stringValue(header.get("transaction"));
            Integer status = integerValue(header.get("status"));
            boolean canceled = Boolean.TRUE.equals(booleanValue(header.get("canceled")));
            if (!ApplicationConstants.TransactionType.TRANSFER.getValue().equalsIgnoreCase(transaction)) {
                throw new IllegalArgumentException("Chỉ hỗ trợ rollback TRANSFER V2; phiếu "
                        + code + " có transaction=" + transaction);
            }
            if (!Objects.equals(status, ApplicationConstants.STATUS_APPROVED)) {
                throw new IllegalArgumentException("Phiếu " + code
                        + " phải ở trạng thái đã duyệt status=1; hiện tại=" + status);
            }
            if (canceled) {
                throw new IllegalArgumentException("Không rollback phiếu TRANSFER đã đánh dấu canceled: " + code);
            }
        }
        List<String> missing = requestedCodes.stream().filter(code -> !foundCodes.contains(code)).toList();
        if (!missing.isEmpty()) throw new IllegalArgumentException("Không tìm thấy phiếu TRANSFER: " + missing);
    }

    private void validatePairs(Map<String, Object> params) {
        List<Map<String, Object>> invalid = jdbcTemplate.queryForList("""
                SELECT inv_header_id, inv_transaction_id, ref_code,
                       COUNT(*) FILTER (WHERE LOWER(COALESCE(ref_type,''))='source') AS source_rows,
                       COUNT(*) FILTER (WHERE LOWER(COALESCE(ref_type,''))='target') AS target_rows,
                       COALESCE(SUM(quantity) FILTER
                           (WHERE LOWER(COALESCE(ref_type,''))='source'),0) AS source_quantity,
                       COALESCE(SUM(quantity) FILTER
                           (WHERE LOWER(COALESCE(ref_type,''))='target'),0) AS target_quantity
                FROM scm_inv_service.lot_transaction
                WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status<>0
                GROUP BY inv_header_id, inv_transaction_id, ref_code
                HAVING COUNT(*) FILTER (WHERE LOWER(COALESCE(ref_type,''))='source')<>1
                    OR COUNT(*) FILTER (WHERE LOWER(COALESCE(ref_type,''))='target')<>1
                    OR COALESCE(SUM(quantity) FILTER
                         (WHERE LOWER(COALESCE(ref_type,''))='source'),0)
                       <> COALESCE(SUM(quantity) FILTER
                         (WHERE LOWER(COALESCE(ref_type,''))='target'),0)
                    OR COUNT(*) FILTER (WHERE LOWER(COALESCE(ref_type,'')) NOT IN ('source','target'))>0
                """, params);
        if (!invalid.isEmpty()) {
            throw new IllegalStateException("Cặp lot SOURCE/TARGET không hợp lệ: " + invalid);
        }
        Integer missingLots = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM scm_inv_service.lot_transaction
                WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status<>0
                  AND (lot_id IS NULL OR lot_id<=0 OR quantity IS NULL OR quantity<=0)
                """, params, Integer.class);
        if (missingLots != null && missingLots > 0) {
            throw new IllegalStateException("TRANSFER có " + missingLots
                    + " lot_transaction thiếu lot_id hoặc quantity hợp lệ");
        }
    }

    private void validateDocumentReferences(
            List<String> codes, List<Long> headerIds, Map<String, Object> params
    ) {
        Map<String, Object> refParams = new HashMap<>(params);
        refParams.put("codes", codes);
        List<String> references = jdbcTemplate.queryForList("""
                SELECT code FROM scm_inv_service.inv_header
                WHERE company_id=:companyId AND status IN (1,2)
                  AND id NOT IN (:headerIds) AND ref_code IN (:codes)
                UNION
                SELECT ih.code
                FROM scm_inv_service.inv_transaction tx
                JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id
                WHERE tx.company_id=:companyId AND tx.status<>0 AND ih.status IN (1,2)
                  AND tx.inv_header_id NOT IN (:headerIds) AND tx.ref_header_code IN (:codes)
                """, refParams, String.class);
        if (!references.isEmpty()) {
            throw new IllegalStateException("TRANSFER đang được chứng từ khác tham chiếu: " + references);
        }
    }

    private List<Map<String, Object>> loadHistories(
            String table, String parentColumn, Map<String, Object> params
    ) {
        requireHistoryTable(table, parentColumn);
        return jdbcTemplate.queryForList("""
                SELECT id, %s AS parent_id, quantity, command, old_data, create_date
                FROM scm_inv_service.%s
                WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status=1
                ORDER BY %s, create_date, id
                """.formatted(parentColumn, table, parentColumn), params);
    }

    private void validateLatestMovement(
            String table, String parentColumn, List<Map<String, Object>> histories,
            Map<String, Object> params
    ) {
        requireHistoryTable(table, parentColumn);
        Set<Long> parentIds = parentIds(histories);
        if (parentIds.isEmpty()) throw new IllegalStateException("History không có parent hợp lệ: " + table);
        Map<String, Object> queryParams = new HashMap<>(params);
        queryParams.put("parentIds", parentIds);
        String warehouseId = "item_site_history".equals(table)
                ? "NULL::bigint" : "h.warehouse_id";
        String locationId = "item_site_history".equals(table)
                ? "NULL::bigint" : "h.location_id";
        String lotId = "lot_history".equals(table)
                ? "h.lot_id" : "NULL::bigint";
        List<Map<String, Object>> later = jdbcTemplate.queryForList("""
                WITH rollback_boundary AS (
                    SELECT DISTINCT ON (%s) %s AS parent_id, create_date, id
                    FROM scm_inv_service.%s
                    WHERE company_id=:companyId
                      AND inv_header_id IN (:headerIds) AND status=1
                    ORDER BY %s, create_date, id
                )
                SELECT h.id AS history_id, h.inv_header_id,
                       ih.code AS header_code, ih.transaction AS header_transaction,
                       ih.status AS header_status, ih.trans_date,
                       h.command, h.quantity, h.available,
                       h.item_id, item.code AS item_code, item.name AS item_name,
                       h.site_id, site.code AS site_code, site.name AS site_name,
                       %s AS warehouse_id, warehouse.code AS warehouse_code,
                       warehouse.name AS warehouse_name,
                       %s AS location_id, location.code AS location_code,
                       location.name AS location_name,
                       %s AS lot_id, lot.code AS lot_code,
                       COUNT(*) OVER() AS total_later_movements
                FROM scm_inv_service.%s h
                JOIN rollback_boundary boundary ON boundary.parent_id=h.%s
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                LEFT JOIN scm_inv_service.item item
                  ON item.company_id=h.company_id AND item.id=h.item_id
                LEFT JOIN scm_inv_service.site site
                  ON site.company_id=h.company_id AND site.id=h.site_id
                LEFT JOIN scm_inv_service.warehouse warehouse
                  ON warehouse.company_id=h.company_id AND warehouse.id=%s
                LEFT JOIN scm_inv_service.warehouse_location location
                  ON location.company_id=h.company_id AND location.id=%s
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id=h.company_id AND lot.id=%s
                WHERE h.company_id=:companyId AND h.status=1
                  AND h.%s IN (:parentIds)
                  AND h.inv_header_id NOT IN (:headerIds)
                  AND (h.create_date>boundary.create_date
                       OR (h.create_date=boundary.create_date AND h.id>boundary.id))
                ORDER BY h.create_date, h.id
                LIMIT 100
                """.formatted(
                parentColumn, parentColumn, table, parentColumn,
                warehouseId, locationId, lotId, table, parentColumn,
                warehouseId, locationId, lotId, parentColumn), queryParams);
        if (!later.isEmpty()) {
            throw new IllegalStateException(buildDownstreamMovementMessage(table, later));
        }
    }

    private String buildDownstreamMovementMessage(
            String table, List<Map<String, Object>> movements
    ) {
        long total = Optional.ofNullable(longValue(
                movements.getFirst().get("total_later_movements")))
                .orElse((long) movements.size());
        StringBuilder message = new StringBuilder(
                "Không thể rollback TRANSFER: dữ liệu nguồn/đích đã được giao dịch phía sau sử dụng. ")
                .append("Bảng=").append(table)
                .append(", tổng movement=").append(total)
                .append(". Phải rollback các phiếu phụ thuộc trước.");
        for (Map<String, Object> row : movements) {
            message.append("\n- phiếu=").append(display(row.get("header_code")))
                    .append(" (id=").append(display(row.get("inv_header_id")))
                    .append(", loại=").append(display(row.get("header_transaction")))
                    .append(", status=").append(display(row.get("header_status"))).append(')')
                    .append(", historyId=").append(display(row.get("history_id")))
                    .append(", command=").append(display(row.get("command")))
                    .append(", số lượng=").append(display(row.get("quantity")))
                    .append(", tồn sau movement=").append(display(row.get("available")))
                    .append(", item=").append(displayCodeName(
                            row.get("item_code"), row.get("item_name"), row.get("item_id")))
                    .append(", site=").append(displayCodeName(
                            row.get("site_code"), row.get("site_name"), row.get("site_id")))
                    .append(", kho=").append(displayCodeName(
                            row.get("warehouse_code"), row.get("warehouse_name"),
                            row.get("warehouse_id")))
                    .append(", vị trí=").append(displayCodeName(
                            row.get("location_code"), row.get("location_name"),
                            row.get("location_id")))
                    .append(", lô=").append(displayCodeName(
                            row.get("lot_code"), null, row.get("lot_id")));
        }
        if (total > movements.size()) {
            message.append("\n- Còn ").append(total - movements.size())
                    .append(" movement khác; dry-run theo từng phiếu phụ thuộc để xem tiếp.");
        }
        return message.toString();
    }

    private String displayCodeName(Object code, Object name, Object id) {
        if (code == null && name == null && id == null) return "-";
        StringBuilder value = new StringBuilder(display(code));
        if (name != null) value.append('/').append(name);
        if (id != null) value.append(" (id=").append(id).append(')');
        return value.toString();
    }

    private String display(Object value) {
        return value == null ? "-" : value.toString();
    }

    /**
     * GI/SO chờ duyệt có thể giữ kho trực tiếp mà chưa sinh inventory history.
     * Nếu allocation được tạo/sửa sau TRANSFER thì hoàn old_data sẽ xóa nhầm
     * phần giữ chỗ, vì vậy phải chặn như một downstream movement.
     */
    private void validateDownstreamAllocations(
            List<Map<String, Object>> warehouseHistories,
            Map<String, Object> params
    ) {
        Set<Long> warehouseIds = parentIds(warehouseHistories);
        Map<String, Object> queryParams = new HashMap<>(params);
        queryParams.put("parentIds", warehouseIds);
        List<Map<String, Object>> allocations = jdbcTemplate.queryForList("""
                WITH rollback_boundary AS (
                    SELECT DISTINCT ON (item_warehouse_id)
                           item_warehouse_id, create_date
                    FROM scm_inv_service.item_warehouse_history
                    WHERE company_id=:companyId
                      AND inv_header_id IN (:headerIds) AND status=1
                    ORDER BY item_warehouse_id, create_date, id
                )
                SELECT allocation.id AS allocation_id, allocation.type,
                       allocation.header_id, allocation.transaction_id,
                       allocation.state, allocation.reserved_quantity,
                       allocation.executed_quantity, allocation.remaining_quantity,
                       allocation.item_warehouse_id,
                       allocation.item_id, item.code AS item_code, item.name AS item_name,
                       allocation.site_id, site.code AS site_code, site.name AS site_name,
                       allocation.warehouse_id, warehouse.code AS warehouse_code,
                       warehouse.name AS warehouse_name,
                       allocation.location_id, location.code AS location_code,
                       location.name AS location_name,
                       ih.code AS inv_header_code, ih.transaction AS inv_header_transaction,
                       COUNT(*) OVER() AS total_allocations
                FROM scm_inv_service.item_warehouse_allocation allocation
                JOIN rollback_boundary boundary
                  ON boundary.item_warehouse_id=allocation.item_warehouse_id
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=allocation.company_id AND ih.id=allocation.header_id
                LEFT JOIN scm_inv_service.item item
                  ON item.company_id=allocation.company_id AND item.id=allocation.item_id
                LEFT JOIN scm_inv_service.site site
                  ON site.company_id=allocation.company_id AND site.id=allocation.site_id
                LEFT JOIN scm_inv_service.warehouse warehouse
                  ON warehouse.company_id=allocation.company_id
                 AND warehouse.id=allocation.warehouse_id
                LEFT JOIN scm_inv_service.warehouse_location location
                  ON location.company_id=allocation.company_id
                 AND location.id=allocation.location_id
                WHERE allocation.company_id=:companyId
                  AND allocation.item_warehouse_id IN (:parentIds)
                  AND allocation.status<>0
                  AND UPPER(allocation.state) IN ('HOLD','CONFIRMED')
                  AND COALESCE(allocation.remaining_quantity,0)>0
                  AND GREATEST(allocation.create_date,
                               COALESCE(allocation.modified_date,allocation.create_date))
                      > boundary.create_date
                ORDER BY allocation.create_date, allocation.id
                LIMIT 100
                """, queryParams);
        if (allocations.isEmpty()) return;

        long total = Optional.ofNullable(longValue(
                allocations.getFirst().get("total_allocations")))
                .orElse((long) allocations.size());
        StringBuilder message = new StringBuilder(
                "Không thể rollback TRANSFER: tồn nguồn/đích đang được phiếu phía sau giữ chỗ. ")
                .append("Tổng allocation=").append(total)
                .append(". Phải hủy/release giữ chỗ trước.");
        for (Map<String, Object> row : allocations) {
            message.append("\n- allocationId=").append(display(row.get("allocation_id")))
                    .append(", loại=").append(display(row.get("type")))
                    .append(", state=").append(display(row.get("state")))
                    .append(", phiếu=").append(display(row.get("inv_header_code")))
                    .append(" (headerId=").append(display(row.get("header_id")))
                    .append(", transactionId=").append(display(row.get("transaction_id"))).append(')')
                    .append(", giữ ban đầu=").append(display(row.get("reserved_quantity")))
                    .append(", đã dùng=").append(display(row.get("executed_quantity")))
                    .append(", còn giữ=").append(display(row.get("remaining_quantity")))
                    .append(", item=").append(displayCodeName(
                            row.get("item_code"), row.get("item_name"), row.get("item_id")))
                    .append(", site=").append(displayCodeName(
                            row.get("site_code"), row.get("site_name"), row.get("site_id")))
                    .append(", kho=").append(displayCodeName(
                            row.get("warehouse_code"), row.get("warehouse_name"),
                            row.get("warehouse_id")))
                    .append(", vị trí=").append(displayCodeName(
                            row.get("location_code"), row.get("location_name"),
                            row.get("location_id")));
        }
        if (total > allocations.size()) {
            message.append("\n- Còn ").append(total - allocations.size())
                    .append(" allocation khác.");
        }
        throw new IllegalStateException(message.toString());
    }

    /**
     * Lớp chặn cuối cho các writer legacy/direct SQL không sinh history. Master
     * hiện tại phải đúng bằng trạng thái sau history cuối của batch TRANSFER;
     * nếu lệch thì tuyệt đối không được ghi đè bằng old_data.
     */
    private void validateCurrentMasterSnapshots(Map<String, Object> params) {
        validateCurrentMasterSnapshot("item_site", "item_site_history", "item_site_id", """
                master.available IS DISTINCT FROM latest.available
                OR master.last_cost IS DISTINCT FROM latest.last_cost
                OR master.average_cost IS DISTINCT FROM latest.average_cost
                OR master.standard_cost IS DISTINCT FROM latest.standard_cost
                """, """
                master.available AS current_available, latest.available AS expected_available,
                master.last_cost AS current_last_cost, latest.last_cost AS expected_last_cost,
                master.average_cost AS current_average_cost,
                latest.average_cost AS expected_average_cost,
                master.standard_cost AS current_standard_cost,
                latest.standard_cost AS expected_standard_cost
                """, params);
        validateCurrentMasterSnapshot(
                "item_warehouse", "item_warehouse_history", "item_warehouse_id", """
                master.available IS DISTINCT FROM latest.available
                OR master.on_hand IS DISTINCT FROM latest.on_hand
                OR master.allocated IS DISTINCT FROM latest.allocated
                OR master.allocated_so IS DISTINCT FROM latest.allocated_so
                OR master.allocated_gi IS DISTINCT FROM latest.allocated_gi
                """, """
                master.available AS current_available, latest.available AS expected_available,
                master.on_hand AS current_on_hand, latest.on_hand AS expected_on_hand,
                master.allocated AS current_allocated, latest.allocated AS expected_allocated,
                master.allocated_so AS current_allocated_so,
                latest.allocated_so AS expected_allocated_so,
                master.allocated_gi AS current_allocated_gi,
                latest.allocated_gi AS expected_allocated_gi
                """, params);
        validateCurrentMasterSnapshot("lot_master", "lot_history", "lot_id", """
                master.available IS DISTINCT FROM latest.available
                OR master.unit_cost IS DISTINCT FROM latest.unit_cost
                OR master.total_amount IS DISTINCT FROM latest.total_amount
                """, """
                master.available AS current_available, latest.available AS expected_available,
                master.unit_cost AS current_unit_cost, latest.unit_cost AS expected_unit_cost,
                master.total_amount AS current_total_amount,
                latest.total_amount AS expected_total_amount
                """, params);
    }

    /**
     * Phiếu nháp/chờ duyệt có thể đã chọn lot nhưng chưa sinh history. Không
     * chặn case này sẽ để lot_transaction mồ côi khi rollback xóa lot đích mới.
     */
    private void validateDownstreamLotReferences(
            List<Map<String, Object>> lotHistories,
            Map<String, Object> params
    ) {
        Set<Long> lotIds = parentIds(lotHistories);
        Map<String, Object> queryParams = new HashMap<>(params);
        queryParams.put("lotIds", lotIds);
        List<Map<String, Object>> references = jdbcTemplate.queryForList("""
                WITH rollback_boundary AS (
                    SELECT DISTINCT ON (lot_id) lot_id, create_date
                    FROM scm_inv_service.lot_history
                    WHERE company_id=:companyId
                      AND inv_header_id IN (:headerIds) AND status=1
                    ORDER BY lot_id, create_date, id
                )
                SELECT tx.id AS lot_transaction_id, tx.lot_id,
                       lot.code AS lot_code, tx.ref_type, tx.ref_code,
                       tx.quantity, tx.unit,
                       tx.inv_header_id, tx.inv_transaction_id,
                       ih.code AS header_code, ih.transaction AS header_transaction,
                       ih.status AS header_status,
                       item.code AS item_code, item.name AS item_name,
                       site.code AS site_code, site.name AS site_name,
                       warehouse.code AS warehouse_code, warehouse.name AS warehouse_name,
                       location.code AS location_code, location.name AS location_name,
                       COUNT(*) OVER() AS total_references
                FROM scm_inv_service.lot_transaction tx
                JOIN rollback_boundary boundary ON boundary.lot_id=tx.lot_id
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id=tx.company_id AND lot.id=tx.lot_id
                LEFT JOIN scm_inv_service.item item
                  ON item.company_id=tx.company_id AND item.id=tx.item_id
                LEFT JOIN scm_inv_service.site site
                  ON site.company_id=tx.company_id AND site.id=tx.site_id
                LEFT JOIN scm_inv_service.warehouse warehouse
                  ON warehouse.company_id=tx.company_id AND warehouse.id=tx.warehouse_id
                LEFT JOIN scm_inv_service.warehouse_location location
                  ON location.company_id=tx.company_id AND location.id=tx.location_id
                WHERE tx.company_id=:companyId AND tx.lot_id IN (:lotIds)
                  AND tx.inv_header_id NOT IN (:headerIds) AND tx.status<>0
                  AND GREATEST(tx.create_date,COALESCE(tx.modified_date,tx.create_date))
                      > boundary.create_date
                ORDER BY tx.create_date, tx.id
                LIMIT 100
                """, queryParams);
        if (references.isEmpty()) return;

        long total = Optional.ofNullable(longValue(
                references.getFirst().get("total_references")))
                .orElse((long) references.size());
        StringBuilder message = new StringBuilder(
                "Không thể rollback TRANSFER: lô nguồn/đích đã được phiếu phía sau chọn hoặc sử dụng. ")
                .append("Tổng lot_transaction tham chiếu=").append(total)
                .append(". Phải xóa/rollback các dòng phụ thuộc trước.");
        for (Map<String, Object> row : references) {
            message.append("\n- phiếu=").append(display(row.get("header_code")))
                    .append(" (id=").append(display(row.get("inv_header_id")))
                    .append(", loại=").append(display(row.get("header_transaction")))
                    .append(", status=").append(display(row.get("header_status"))).append(')')
                    .append(", transactionId=").append(display(row.get("inv_transaction_id")))
                    .append(", lotTransactionId=").append(display(row.get("lot_transaction_id")))
                    .append(", refType=").append(display(row.get("ref_type")))
                    .append(", refCode=").append(display(row.get("ref_code")))
                    .append(", lô=").append(displayCodeName(
                            row.get("lot_code"), null, row.get("lot_id")))
                    .append(", số lượng=").append(display(row.get("quantity")))
                    .append(' ').append(display(row.get("unit")))
                    .append(", item=").append(displayCodeName(
                            row.get("item_code"), row.get("item_name"), null))
                    .append(", site=").append(displayCodeName(
                            row.get("site_code"), row.get("site_name"), null))
                    .append(", kho=").append(displayCodeName(
                            row.get("warehouse_code"), row.get("warehouse_name"), null))
                    .append(", vị trí=").append(displayCodeName(
                            row.get("location_code"), row.get("location_name"), null));
        }
        if (total > references.size()) {
            message.append("\n- Còn ").append(total - references.size())
                    .append(" lot_transaction tham chiếu khác.");
        }
        throw new IllegalStateException(message.toString());
    }

    private void validateCurrentMasterSnapshot(
            String masterTable,
            String historyTable,
            String parentColumn,
            String mismatchCondition,
            String comparisonColumns,
            Map<String, Object> params
    ) {
        requireHistoryTable(historyTable, parentColumn);
        if (!Set.of("item_site", "item_warehouse", "lot_master").contains(masterTable)) {
            throw new IllegalArgumentException("Unsupported master table: " + masterTable);
        }
        List<Map<String, Object>> mismatches = jdbcTemplate.queryForList("""
                WITH latest_transfer AS (
                    SELECT DISTINCT ON (%s) *
                    FROM scm_inv_service.%s
                    WHERE company_id=:companyId
                      AND inv_header_id IN (:headerIds) AND status=1
                    ORDER BY %s, create_date DESC, id DESC
                )
                SELECT master.id AS parent_id, %s
                FROM scm_inv_service.%s master
                JOIN latest_transfer latest ON latest.%s=master.id
                WHERE master.company_id=:companyId AND (%s)
                LIMIT 100
                """.formatted(parentColumn, historyTable, parentColumn,
                comparisonColumns, masterTable, parentColumn, mismatchCondition), params);
        if (!mismatches.isEmpty()) {
            throw new IllegalStateException("Không thể rollback TRANSFER: trạng thái hiện tại của "
                    + masterTable + " đã lệch history cuối của phiếu; có writer/giao dịch phía sau "
                    + "không ghi history. Không được ghi đè old_data. Chi tiết=" + mismatches);
        }
    }

    private void validateMasterRowsExist(
            String table, Set<Long> ids, Map<String, Object> params
    ) {
        if (!Set.of("item_site", "item_warehouse", "lot_master").contains(table)) {
            throw new IllegalArgumentException("Unsupported master table: " + table);
        }
        if (ids.isEmpty()) {
            throw new IllegalStateException("Không có master cần hoàn nguyên trong " + table);
        }
        Map<String, Object> queryParams = new HashMap<>(params);
        queryParams.put("ids", ids);
        List<Long> existing = jdbcTemplate.queryForList(
                "SELECT id FROM scm_inv_service." + table
                        + " WHERE company_id=:companyId AND id IN (:ids)",
                queryParams, Long.class);
        Set<Long> missing = new LinkedHashSet<>(ids);
        missing.removeAll(existing);
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Thiếu master " + table
                    + " để hoàn nguyên an toàn: " + missing);
        }
    }

    private Set<Long> loadOtherHistoryParents(
            String table, String parentColumn, List<Map<String, Object>> histories,
            Map<String, Object> params
    ) {
        Set<Long> ids = parentIds(histories);
        Map<String, Object> queryParams = new HashMap<>(params);
        queryParams.put("parentIds", ids);
        return new HashSet<>(jdbcTemplate.queryForList("""
                SELECT DISTINCT %s
                FROM scm_inv_service.%s
                WHERE company_id=:companyId AND %s IN (:parentIds)
                  AND inv_header_id NOT IN (:headerIds)
                """.formatted(parentColumn, table, parentColumn), queryParams, Long.class));
    }

    Map<Long, RestoreSnapshot> buildRestorePlans(
            List<Map<String, Object>> histories, Set<Long> parentsWithOtherHistory
    ) {
        Map<Long, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        for (Map<String, Object> row : histories) {
            Long parentId = longValue(row.get("parent_id"));
            if (parentId != null) grouped.computeIfAbsent(parentId, ignored -> new ArrayList<>()).add(row);
        }
        Map<Long, RestoreSnapshot> result = new LinkedHashMap<>();
        grouped.forEach((parentId, rows) -> {
            Map<String, Object> oldData = parseOldData(rows.getFirst().get("old_data"));
            boolean createdByTransfer = oldData.isEmpty() && !parentsWithOtherHistory.contains(parentId);
            if (oldData.isEmpty() && !createdByTransfer) {
                throw new IllegalStateException("History của master " + parentId
                        + " thiếu old_data; không thể hoàn nguyên an toàn");
            }
            BigDecimal reverseQuantity = rows.stream().map(row -> {
                BigDecimal quantity = decimalValue(row.get("quantity"));
                return "DECREASE".equalsIgnoreCase(stringValue(row.get("command")))
                        ? quantity : quantity.negate();
            }).reduce(BigDecimal.ZERO, BigDecimal::add);
            result.put(parentId, new RestoreSnapshot(
                    parentId, Collections.unmodifiableMap(oldData), reverseQuantity,
                    createdByTransfer, rows.size()));
        });
        return result;
    }

    private void deleteHistories(Map<String, Object> params) {
        jdbcTemplate.update("""
                DELETE FROM scm_inv_service.item_site_history
                WHERE company_id=:companyId AND inv_header_id IN (:headerIds)
                """, params);
        jdbcTemplate.update("""
                DELETE FROM scm_inv_service.item_warehouse_history
                WHERE company_id=:companyId AND inv_header_id IN (:headerIds)
                """, params);
        jdbcTemplate.update("""
                DELETE FROM scm_inv_service.lot_history
                WHERE company_id=:companyId AND inv_header_id IN (:headerIds)
                """, params);
    }

    private void prepareDocumentForReapproval(Map<String, Object> params) {
        // Giữ nguyên invoice_no và data.erpGL* để còn dấu vết/retry hủy GL nếu
        // publish sau commit thất bại. Lần duyệt kế tiếp sẽ cập nhật reference GL mới.
        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_header
                SET status=5, update_by=:requester, modified_date=NOW(),
                    version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id IN (:headerIds)
                """, params);
        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_transaction
                SET status=1, update_by=:requester, modified_date=NOW(), version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id IN (:transactionIds)
                """, params);
        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_accounting
                SET status=5, update_by=:requester, modified_date=NOW(), version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND inv_transaction_id IN (:transactionIds)
                """, params);
        jdbcTemplate.update("""
                UPDATE scm_inv_service.lot_transaction
                SET status=5,
                    lot_id=CASE WHEN LOWER(COALESCE(ref_type,''))='target' THEN 0 ELSE lot_id END,
                    update_by=:requester, modified_date=NOW(), version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status<>0
                """, params);
    }

    private void deleteDocument(Map<String, Object> params) {
        jdbcTemplate.update("""
                DELETE FROM scm_inv_service.inv_accounting
                WHERE company_id=:companyId AND inv_transaction_id IN (:allTransactionIds)
                """, params);
        jdbcTemplate.update("""
                DELETE FROM scm_inv_service.lot_transaction
                WHERE company_id=:companyId AND inv_header_id IN (:headerIds)
                """, params);
        jdbcTemplate.update("""
                DELETE FROM scm_inv_service.inv_transaction
                WHERE company_id=:companyId AND id IN (:allTransactionIds)
                """, params);
        jdbcTemplate.update("""
                DELETE FROM scm_inv_service.inv_header
                WHERE company_id=:companyId AND id IN (:headerIds)
                """, params);
    }

    private void restoreItemSites(
            Map<Long, RestoreSnapshot> plans, Long companyId, String requester
    ) {
        deleteCreatedMasters("item_site", plans, companyId);
        List<MapSqlParameterSource> updates = plans.values().stream()
                .filter(plan -> !plan.createdByTransfer()).map(plan -> {
                    Map<String, Object> old = plan.oldData();
                    return new MapSqlParameterSource()
                            .addValue("id", plan.parentId())
                            .addValue("available", decimalOrNull(old.get("available")))
                            .addValue("lastCost", decimalOrNull(old.get("lastCost")))
                            .addValue("averageCost", decimalOrNull(old.get("averageCost")))
                            .addValue("standardCost", decimalOrNull(old.get("standardCost")))
                            .addValue("companyId", companyId)
                            .addValue("requester", requester);
                }).toList();
        batchUpdate("""
                UPDATE scm_inv_service.item_site
                SET available=:available, last_cost=:lastCost, average_cost=:averageCost,
                    standard_cost=:standardCost, update_by=:requester,
                    modified_date=NOW(), version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id=:id
                """, updates);
    }

    private void restoreItemWarehouses(
            Map<Long, RestoreSnapshot> plans, Long companyId, String requester
    ) {
        deleteCreatedMasters("item_warehouse", plans, companyId);
        List<MapSqlParameterSource> updates = plans.values().stream()
                .filter(plan -> !plan.createdByTransfer()).map(plan -> {
                    Map<String, Object> old = plan.oldData();
                    return new MapSqlParameterSource()
                            .addValue("id", plan.parentId())
                            .addValue("available", decimalOrNull(old.get("available")))
                            .addValue("onHand", decimalOrNull(old.get("onHand")))
                            .addValue("allocated", decimalOrNull(old.get("allocated")))
                            .addValue("allocatedSo", decimalOrNull(old.get("allocatedSo")))
                            .addValue("allocatedGi", decimalOrNull(old.get("allocatedGi")))
                            .addValue("companyId", companyId)
                            .addValue("requester", requester);
                }).toList();
        batchUpdate("""
                UPDATE scm_inv_service.item_warehouse
                SET available=:available, on_hand=:onHand, allocated=:allocated,
                    allocated_so=:allocatedSo, allocated_gi=:allocatedGi,
                    update_by=:requester, modified_date=NOW(), version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id=:id
                """, updates);
    }

    private void restoreLots(
            Map<Long, RestoreSnapshot> plans, Long companyId, String requester
    ) {
        deleteCreatedMasters("lot_master", plans, companyId);
        List<MapSqlParameterSource> updates = plans.values().stream()
                .filter(plan -> !plan.createdByTransfer()).map(plan -> {
                    Map<String, Object> old = plan.oldData();
                    BigDecimal available = decimalValue(old.get("available"));
                    BigDecimal unitCost = decimalValue(old.get("unitCost"));
                    BigDecimal totalAmount = decimalOrNull(old.get("totalAmount"));
                    if (totalAmount == null) totalAmount = available.multiply(unitCost);
                    return new MapSqlParameterSource()
                            .addValue("id", plan.parentId())
                            .addValue("available", available)
                            .addValue("reverseQuantity", plan.reverseQuantity())
                            .addValue("unitCost", unitCost)
                            .addValue("totalAmount", totalAmount)
                            .addValue("status", available.signum() == 0
                                    ? ApplicationConstants.STATUS_INACTIVE
                                    : ApplicationConstants.STATUS_ACTIVE)
                            .addValue("invHeaderId", longValue(old.get("invHeaderId")))
                            .addValue("invTransactionId", longValue(old.get("invTransactionId")))
                            .addValue("companyId", companyId)
                            .addValue("requester", requester);
                }).toList();
        batchUpdate("""
                UPDATE scm_inv_service.lot_master
                SET quantity=COALESCE(quantity,0)+:reverseQuantity,
                    available=:available, unit_cost=:unitCost, total_amount=:totalAmount,
                    status=:status, inv_header_id=:invHeaderId,
                    inv_transaction_id=:invTransactionId,
                    update_by=:requester, modified_date=NOW(), version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id=:id
                """, updates);
    }

    private void deleteCreatedMasters(
            String table, Map<Long, RestoreSnapshot> plans, Long companyId
    ) {
        if (!Set.of("item_site", "item_warehouse", "lot_master").contains(table)) {
            throw new IllegalArgumentException("Unsupported master table: " + table);
        }
        List<Long> ids = plans.values().stream().filter(RestoreSnapshot::createdByTransfer)
                .map(RestoreSnapshot::parentId).toList();
        if (!ids.isEmpty()) {
            jdbcTemplate.update("DELETE FROM scm_inv_service." + table
                            + " WHERE company_id=:companyId AND id IN (:ids)",
                    Map.of("companyId", companyId, "ids", ids));
        }
    }

    private void batchUpdate(String sql, List<MapSqlParameterSource> params) {
        if (!params.isEmpty()) {
            jdbcTemplate.batchUpdate(sql, params.toArray(SqlParameterSource[]::new));
        }
    }

    private Map<String, Object> buildPreview(
            List<Map<String, Object>> headers, List<Long> transactionIds,
            List<Long> allTransactionIds,
            Map<Long, RestoreSnapshot> sitePlans,
            Map<Long, RestoreSnapshot> warehousePlans,
            Map<Long, RestoreSnapshot> lotPlans,
            boolean keepDocument
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "success");
        result.put("checkOnly", true);
        result.put("mode", keepDocument ? "KEEP_FOR_REAPPROVAL" : "DELETE_DOCUMENT");
        result.put("codes", headers.stream().map(row -> stringValue(row.get("code"))).toList());
        result.put("headerIds", headers.stream().map(row -> longValue(row.get("id"))).toList());
        result.put("transactionIds", transactionIds);
        result.put("allTransactionIds", allTransactionIds);
        result.put("affectedItemSiteIds", sitePlans.keySet());
        result.put("affectedItemWarehouseIds", warehousePlans.keySet());
        result.put("affectedLotIds", lotPlans.keySet());
        result.put("createdItemSiteIdsToDelete", createdIds(sitePlans));
        result.put("createdItemWarehouseIdsToDelete", createdIds(warehousePlans));
        result.put("createdLotIdsToDelete", createdIds(lotPlans));
        result.put("glCancellationRequired", headers.stream()
                .anyMatch(header -> hasGlReference(parseOldData(header.get("data_json")))));
        result.put("message", "TRANSFER rollback validation completed; no data changed");
        return result;
    }

    private List<Long> createdIds(Map<Long, RestoreSnapshot> plans) {
        return plans.values().stream().filter(RestoreSnapshot::createdByTransfer)
                .map(RestoreSnapshot::parentId).toList();
    }

    private void scheduleGlCancellation(RequestContext context, List<Map<String, Object>> headers) {
        List<InvHeaderDTO> posted = headers.stream().<InvHeaderDTO>map(header -> {
            Map<String, Object> data = parseOldData(header.get("data_json"));
            if (!hasGlReference(data)) return null;
            return InvHeaderDTO.builder()
                    .id(longValue(header.get("id")))
                    .code(stringValue(header.get("code")))
                    .transaction(ApplicationConstants.TransactionType.TRANSFER.getValue())
                    .data(data).build();
        }).filter(Objects::nonNull).toList();
        if (posted.isEmpty()) return;
        Runnable cancel = () -> posted.forEach(header -> {
            try {
                integrationService.syncCancelErpGL(context, header);
            } catch (Exception exception) {
                log.error("TRANSFER rollback committed but ERP GL cancellation failed headerId={}",
                        header.getId(), exception);
            }
        });
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cancel.run();
                }
            });
        } else {
            cancel.run();
        }
    }

    private boolean hasGlReference(Map<String, Object> data) {
        return data.get("erpGLId") != null || data.get("erpGLCode") != null;
    }

    private Set<Long> parentIds(List<Map<String, Object>> histories) {
        Set<Long> ids = new LinkedHashSet<>();
        histories.forEach(row -> Optional.ofNullable(longValue(row.get("parent_id"))).ifPresent(ids::add));
        return ids;
    }

    private void requireHistoryTable(String table, String parentColumn) {
        Map<String, String> allowed = Map.of(
                "item_site_history", "item_site_id",
                "item_warehouse_history", "item_warehouse_id",
                "lot_history", "lot_id");
        if (!Objects.equals(allowed.get(table), parentColumn)) {
            throw new IllegalArgumentException("Unsupported history table/parent: " + table + "/" + parentColumn);
        }
    }

    private Map<String, Object> parseOldData(Object value) {
        if (value == null) return new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, item) -> result.put(String.valueOf(key), item));
            return result;
        }
        String json = value.toString();
        if (json.isBlank() || "null".equalsIgnoreCase(json)) return new LinkedHashMap<>();
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() { });
        } catch (Exception exception) {
            throw new IllegalStateException("old_data không phải JSON hợp lệ: " + json, exception);
        }
    }

    private void acquireSharedHeaderLocks(Long companyId, List<Long> headerIds) {
        redisLockService.acquireItemLocksUntilTransactionCompletion(headerIds.stream()
                .map(id -> RedisLockService.LockKeyBuilder.invHeader(companyId, id))
                .sorted()
                .toList());
    }

    /**
     * Dùng đúng namespace khóa của save/approve TRANSFER. Sau khi lấy khóa,
     * caller mới đọc history/master để snapshot không thể bị writer khác đổi
     * trong lúc transaction rollback đang chạy.
     */
    private void acquireSharedStockLocks(Long companyId, Map<String, Object> params) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT item.code AS item_code, site.code AS site_code,
                       warehouse.code AS warehouse_code, lot.code AS lot_code
                FROM scm_inv_service.lot_transaction tx
                JOIN scm_inv_service.item item
                  ON item.company_id=tx.company_id AND item.id=tx.item_id
                JOIN scm_inv_service.site site
                  ON site.company_id=tx.company_id AND site.id=tx.site_id
                JOIN scm_inv_service.warehouse warehouse
                  ON warehouse.company_id=tx.company_id AND warehouse.id=tx.warehouse_id
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id=tx.company_id AND lot.id=tx.lot_id
                WHERE tx.company_id=:companyId
                  AND tx.inv_header_id IN (:headerIds) AND tx.status<>0
                """, params);
        Set<String> keys = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            String itemCode = stringValue(row.get("item_code"));
            String siteCode = stringValue(row.get("site_code"));
            String warehouseCode = stringValue(row.get("warehouse_code"));
            String lotCode = stringValue(row.get("lot_code"));
            if (itemCode != null && siteCode != null) {
                keys.add(RedisLockService.LockKeyBuilder.itemSite(
                        companyId, itemCode, siteCode));
                if (warehouseCode != null) {
                    keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(
                            companyId, itemCode, siteCode, warehouseCode));
                }
            }
            if (lotCode != null) {
                keys.add(RedisLockService.LockKeyBuilder.lot(companyId, lotCode));
            }
        }
        if (keys.isEmpty()) {
            throw new IllegalStateException(
                    "Không dựng được Redis stock lock cho TRANSFER rollback");
        }
        redisLockService.acquireItemLocksUntilTransactionCompletion(
                keys.stream().sorted().toList());
    }

    private Long longValue(Object value) {
        if (value instanceof Number number) return number.longValue();
        if (value == null) return null;
        try { return Long.valueOf(value.toString()); } catch (NumberFormatException ignored) { return null; }
    }

    private Integer integerValue(Object value) {
        if (value instanceof Number number) return number.intValue();
        if (value == null) return null;
        try { return Integer.valueOf(value.toString()); } catch (NumberFormatException ignored) { return null; }
    }

    private Boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) return bool;
        return value == null ? null : Boolean.valueOf(value.toString());
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private BigDecimal decimalValue(Object value) {
        BigDecimal decimal = decimalOrNull(value);
        return decimal == null ? BigDecimal.ZERO : decimal;
    }

    private BigDecimal decimalOrNull(Object value) {
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof Number number) return new BigDecimal(number.toString());
        if (value == null) return null;
        try { return new BigDecimal(value.toString()); } catch (NumberFormatException ignored) { return null; }
    }

    record RestoreSnapshot(
            Long parentId,
            Map<String, Object> oldData,
            BigDecimal reverseQuantity,
            boolean createdByTransfer,
            int historyRows
    ) { }
}
