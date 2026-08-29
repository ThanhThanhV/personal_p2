
package com.xdp.inv.migrate.service.gr;

import com.xdp.inv.migrate.dto.gr.GrAdjustRowRequest;
import com.xdp.inv.migrate.dto.gr.GrAdjustRequest;
import com.xdp.inv.migrate.dto.gr.GrRollbackRequest;
import com.xdp.inv.migrate.dto.gr.GrUsedLotScanRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoCheckRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoAdjustRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoResyncRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoRollbackRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoSyncRequest;

import com.xdp.inv.migrate.service.grpo.GrPoMigrationService;
import com.xdp.inv.migrate.service.support.MigrationPricingSupport;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.handler.sync_calculation.common.WacCalculator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import com.xdp.inv.service.PoReceivingBalanceService;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Facade migration chung cho toàn bộ nghiệp vụ nhập kho GR, bao gồm GR nội bộ và GR-PO.
 * Các API check/sync/resync/adjust/rollback đi qua lớp này; phần tích hợp nguồn PO được
 * ủy quyền cho GrPoMigrationService, còn thuật toán điều chỉnh/replay dùng chung nằm tại đây.
 *
 * Nghiệp vụ chính:
 * 1. Nhận yêu cầu điều chỉnh các dòng giao dịch của phiếu GR (inv_header, status = 1 hoặc 2).
 * 2. Xác thực lô hàng (nếu có) xem đã được tiêu thụ bởi các phiếu xuất/điều chuyển khác chưa
 *    (GI, TRN, TRANSFER, ADJ).
 *    Nếu lô đã bị dùng, hệ thống sẽ chặn đứng và trả về danh sách phiếu đang tiêu thụ lô đó.
 * 3. Thực hiện cập nhật trực tiếp dữ liệu mới vào các bảng giao dịch, hạch toán và lịch sử trực tiếp:
 *    - inv_transaction, lot_history, lot_transaction, item_warehouse_history, inv_accounting, inv_header.
 * 4. Đồng bộ số liệu lịch sử item_site_history của phiếu gốc bằng cách gộp số lượng và tính lại giá vốn trung bình của phiếu đó.
 * 5. Chạy lại tuần tự lũy kế (Sequential Recalculation) theo dòng lịch sử (id ASC):
 *    - item_warehouse_history & item_warehouse: Tính lại running available, running on-hand và old_data cho tất cả các phiếu liên quan phía sau.
 *    - item_site_history & item_site: Tính lại giá trị trung bình lũy tiến (Weighted Average Cost) di động và tồn khả dụng tại site cho các phiếu phía sau.
 *    - lot_history & lot_master: Tính lại tồn khả dụng lũy kế của lô và cập nhật thông tin đơn giá/thành tiền của lô master.
 *
 * Concurrency: Sử dụng ReentrantLock (syncLock) để đảm bảo tuần tự hóa các tiến trình sửa kho.
 * Transaction: Tất cả cập nhật được bao bọc trong Transaction cơ sở dữ liệu.
 */
@Slf4j
@Service
public class GrMigrationService {

    private static final String CMD_INCREASE = "INCREASE";
    // total_amount luôn là giá trị thực tế, không phụ thuộc phương pháp tính giá.
    static final String WAC_TRANSACTION_AMOUNT_SQL = "COALESCE(tx.total_amount, 0)";
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ReentrantLock syncLock = new ReentrantLock();
    private final PoReceivingBalanceService poReceivingBalanceService;

    /**
     * Provider phá vòng phụ thuộc có chủ đích:
     * GrMigrationService là facade chung của toàn bộ GR, còn GrPoMigrationService
     * là adapter chuyên đọc nguồn PO và tái tạo chứng từ INV từ nguồn đã được sửa trước.
     */
    @Autowired
    private ObjectProvider<GrPoMigrationService> grPoMigrationServiceProvider;

    @Autowired
    public GrMigrationService(NamedParameterJdbcTemplate jdbcTemplate, PoReceivingBalanceService poReceivingBalanceService) {
        this.jdbcTemplate = jdbcTemplate;
        this.poReceivingBalanceService = poReceivingBalanceService;
    }

    private GrPoMigrationService grPoMigrationService() {
        GrPoMigrationService service = grPoMigrationServiceProvider.getIfAvailable();
        if (service == null) {
            throw new IllegalStateException("GR-PO migration adapter is not available");
        }
        return service;
    }

    // ===== Facade chung cho GR; GR-PO được route sang adapter nguồn PO =====

    public List<Map<String, Object>> check(RequestContext context, GrPoCheckRequest request) {
        return grPoMigrationService().check(context, request);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> sync(RequestContext context, GrPoSyncRequest request) {
        return grPoMigrationService().sync(context, request);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> resync(RequestContext context, GrPoResyncRequest request) {
        return grPoMigrationService().resync(context, request);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> adjust(RequestContext context, GrAdjustRequest request) {
        if (request != null && isGrPoVoucher(context.getCompanyId(), request.getCode())) {
            return grPoMigrationService().adjust(context, request);
        }
        return adjustInternalGr(context, request);
    }

    /** Chuyển DTO GR-PO độc lập về contract nội bộ cũ trước khi route nghiệp vụ. */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> adjust(RequestContext context, GrPoAdjustRequest request) {
        if (request == null) {
            return adjust(context, (GrAdjustRequest) null);
        }
        GrAdjustRequest internalRequest = GrAdjustRequest.builder()
                .code(request.getCode())
                .key(request.getKey())
                .items(request.getItems() == null ? null : request.getItems().stream()
                        .map(item -> GrAdjustRowRequest.builder()
                                .transactionId(item.getTransactionId())
                                .sourceTransactionId(item.getSourceTransactionId())
                                .itemId(item.getItemId())
                                .warehouseId(item.getWarehouseId())
                                .newQuantity(item.getNewQuantity())
                                .newUnitCost(item.getNewUnitCost())
                                .delete(item.getDelete())
                                .build())
                        .toList())
                .build();
        return adjust(context, internalRequest);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> rollback(
            RequestContext context, GrPoRollbackRequest request
    ) {
        return grPoMigrationService().rollback(context, request);
    }

    /** Route một request rollback GR chung, kể cả khi danh sách trộn GR nội bộ và GR-PO. */
    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> rollback(
            RequestContext context, GrRollbackRequest request
    ) {
        if (request == null || request.getCodes() == null || request.getCodes().isEmpty()) {
            return rollbackInternalGr(context, request);
        }
        Set<String> poCodes = findGrPoVoucherCodes(context.getCompanyId(), request.getCodes());
        List<String> internalCodes = request.getCodes().stream()
                .filter(Objects::nonNull).filter(code -> !poCodes.contains(code)).toList();
        List<Map<String, Object>> result = new ArrayList<>();
        if (!internalCodes.isEmpty()) {
            result.addAll(rollbackInternalGr(context, GrRollbackRequest.builder()
                    .codes(internalCodes).key(request.getKey()).keepDocument(request.getKeepDocument())
                    .check(request.getCheck()).build()));
        }
        if (!poCodes.isEmpty()) {
            result.addAll(grPoMigrationService().rollback(context, GrPoRollbackRequest.builder()
                    .codes(new ArrayList<>(poCodes)).key(request.getKey())
                    .keepDocument(Boolean.TRUE.equals(request.getKeepDocument()))
                    .check(request.getCheck()).build()));
        }
        return result;
    }

    private boolean isGrPoVoucher(Long companyId, String code) {
        return code != null && findGrPoVoucherCodes(companyId, List.of(code)).contains(code);
    }

    private Set<String> findGrPoVoucherCodes(Long companyId, Collection<String> codes) {
        if (companyId == null || codes == null || codes.isEmpty()) return Collections.emptySet();
        return new LinkedHashSet<>(jdbcTemplate.queryForList("""
                SELECT code
                FROM scm_inv_service.inv_header
                WHERE company_id = :companyId AND code IN (:codes)
                  AND (LOWER(REPLACE(COALESCE(application, ''), '_', '-')) = 'scm-po-service'
                       OR UPPER(COALESCE(trans_type, '')) = 'GR-PO'
                       OR UPPER(COALESCE(transaction, '')) = 'GR-PO')
                """, Map.of("companyId", companyId, "codes", codes), String.class));
    }

    public List<Map<String, Object>> scanUsedLots(RequestContext context, GrUsedLotScanRequest request) {
        Long companyId = context.getCompanyId();
        String lotCode = request != null ? request.getLotCode() : null;
        String itemCode = request != null ? request.getItemCode() : null;
        String headerCode = request != null ? request.getHeaderCode() : null;

        StringBuilder sql = new StringBuilder("""
                SELECT DISTINCT ih.id AS header_id, ih.code AS header_code,
                       ih.transaction AS header_transaction, ih.status AS header_status,
                       ih.trans_date AS header_trans_date, lt.lot_id, lm.code AS lot_code,
                       item.code AS item_code, lm.item_id
                FROM scm_inv_service.inv_header ih
                JOIN scm_inv_service.lot_transaction lt
                  ON lt.company_id = ih.company_id AND lt.inv_header_id = ih.id
                LEFT JOIN scm_inv_service.inv_transaction it
                  ON it.company_id = lt.company_id AND it.id = lt.inv_transaction_id
                JOIN scm_inv_service.lot_master lm
                  ON lm.company_id = lt.company_id AND lm.id = lt.lot_id
                LEFT JOIN scm_inv_service.item item
                  ON item.company_id = lm.company_id AND item.id = lm.item_id
                WHERE ih.company_id = :companyId
                  AND ih.transaction IN ('GI', 'ADJ', 'ADJ-IN', 'ADJ-OUT', 'TRN', 'TRANSFER')
                  AND ih.status IN (1, 2)
                  AND (it.id IS NULL OR it.status <> 0)
                  AND lt.status <> 0
                """);

        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);

        if (lotCode != null && !lotCode.trim().isEmpty()) {
            sql.append(" AND UPPER(lm.code) LIKE :lotCode");
            params.put("lotCode", "%" + lotCode.trim().toUpperCase() + "%");
        }

        if (itemCode != null && !itemCode.trim().isEmpty()) {
            sql.append(" AND UPPER(item.code) LIKE :itemCode");
            params.put("itemCode", "%" + itemCode.trim().toUpperCase() + "%");
        }
        if (headerCode != null && !headerCode.trim().isEmpty()) {
            sql.append(" AND UPPER(ih.code) LIKE :headerCode");
            params.put("headerCode", "%" + headerCode.trim().toUpperCase() + "%");
        }

        sql.append(" ORDER BY ih.trans_date DESC, ih.code ASC LIMIT 200");

        return jdbcTemplate.queryForList(sql.toString(), params);
    }

    @Transactional(rollbackFor = Exception.class)
    List<Map<String, Object>> rollbackInternalGr(RequestContext context, GrRollbackRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required for rollback-gr operation.");
        }

        List<String> codes = request.getCodes() != null 
                ? request.getCodes().stream().filter(c -> c != null && !c.isBlank()).map(String::trim).toList() 
                : Collections.emptyList();

        if (codes.isEmpty()) {
            throw new IllegalArgumentException("Danh sách mã phiếu (codes) không được rỗng.");
        }

        boolean keepDocument = Boolean.TRUE.equals(request.getKeepDocument());
        boolean isCheckOnly = Boolean.TRUE.equals(request.getCheck());

        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            String requester = context.getRequester();

            // 1. Tìm thông tin inv_header trong DB và kiểm tra các ràng buộc nội tại
            String headerSql = "SELECT id, code, status, trans_date, application, transaction, canceled FROM scm_inv_service.inv_header WHERE company_id = :companyId AND code IN (:codes)";
            List<Map<String, Object>> headers = jdbcTemplate.queryForList(headerSql, Map.of("companyId", companyId, "codes", codes));

            Map<String, Long> codeToHeaderId = new HashMap<>();
            Map<Long, String> headerIdToCode = new HashMap<>();
            List<Long> rollbackHeaderIds = new ArrayList<>();
            List<String> foundCodes = new ArrayList<>();

            for (Map<String, Object> h : headers) {
                String code = getString(h, "code");
                Long id = getLong(h, "id");
                String app = getString(h, "application");
                String transType = getString(h, "transaction");
                Boolean isCanceled = getBoolean(h, "canceled");
                Long status = getLong(h, "status");

                if (code == null || id == null) continue;

                // 1.1 Ràng buộc application: Chỉ cho phép phiếu thuộc app kho nội tại (application IS NULL, RỖNG, 'scm-inv-service' hoặc 'scm_inv_service')
                if (app != null && !app.isBlank()) {
                    String normalizedApp = app.trim().replace("_", "-");
                    if (!"scm-inv-service".equalsIgnoreCase(normalizedApp)) {
                        throw new IllegalArgumentException(String.format(
                                "Phiếu nhập kho [%s] không thuộc quản lý nội tại của hệ thống kho (application = '%s'). Vui lòng xử lý qua phân hệ tương ứng.",
                                code, app
                        ));
                    }
                }

                // 1.2 Ràng buộc transaction: Không cho phép rollback trực tiếp phiếu loại GR-PO qua API kho nội tại
                if (transType != null && "GR-PO".equalsIgnoreCase(transType.trim())) {
                    throw new IllegalArgumentException(String.format(
                            "Phiếu nhập kho [%s] có loại giao dịch GR-PO, không được phép rollback qua API kho nội tại. Vui lòng sử dụng API rollback GR-PO tương ứng.",
                            code
                    ));
                }

                // 1.3 Ràng buộc canceled: Phiếu đã ở trạng thái hủy (canceled = true hoặc status = 4) không thể rollback
                if (Boolean.TRUE.equals(isCanceled) || (status != null && status == 4L)) {
                    throw new IllegalArgumentException(String.format(
                            "Phiếu nhập kho [%s] đã ở trạng thái hủy (canceled = true), không được phép rollback.",
                            code
                    ));
                }

                codeToHeaderId.put(code, id);
                headerIdToCode.put(id, code);
                rollbackHeaderIds.add(id);
                foundCodes.add(code);
            }

            if (foundCodes.isEmpty()) {
                throw new IllegalArgumentException("Không tìm thấy phiếu nhập kho phù hợp với danh sách mã: " + codes);
            }

            // 1.4 Ràng buộc tham chiếu: Kiểm tra phiếu có đang bị tham chiếu ở các chứng từ khác qua ref_code / ref_header_code không
            String refCheckSql = """
                    SELECT ref_code FROM scm_inv_service.inv_header
                    WHERE company_id = :companyId AND ref_code IN (:codes) AND status IN (1, 2)
                      AND id NOT IN (:rollbackHeaderIds)
                    UNION
                    SELECT ref_header_code AS ref_code FROM scm_inv_service.inv_transaction
                    WHERE company_id = :companyId AND ref_header_code IN (:codes) AND status = 1
                      AND inv_header_id NOT IN (:rollbackHeaderIds)
                    """;
            List<String> referencedCodes = jdbcTemplate.queryForList(refCheckSql, Map.of(
                    "companyId", companyId,
                    "codes", foundCodes,
                    "rollbackHeaderIds", rollbackHeaderIds
            ), String.class);

            if (!referencedCodes.isEmpty()) {
                throw new IllegalArgumentException(String.format(
                        "Phiếu nhập kho %s đang bị tham chiếu bởi các chứng từ khác (trường ref_code/ref_header_code). Không được phép rollback.",
                        referencedCodes
                ));
            }

            // 2. Tìm chi tiết giao dịch để lấy lot_id
            List<Long> rollbackTxIds = new ArrayList<>();
            Map<Long, String> txIdToGrCode = new HashMap<>();
            Map<Long, List<String>> lotToGrCodes = new HashMap<>();
            Map<String, List<String>> grCodeToErrors = new HashMap<>();
            if (!rollbackHeaderIds.isEmpty()) {
                String txSql = """
                        SELECT id, inv_header_id, lot_id, ref_header_code
                        FROM scm_inv_service.inv_transaction
                        WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)
                        """;
                List<Map<String, Object>> txs = jdbcTemplate.queryForList(txSql, Map.of("companyId", companyId, "rollbackHeaderIds", rollbackHeaderIds));
                for (Map<String, Object> tx : txs) {
                    Long txId = getLong(tx, "id");
                    Long lotId = getLong(tx, "lot_id");
                    String grCode = headerIdToCode.get(getLong(tx, "inv_header_id"));
                    if (grCode == null) grCode = getString(tx, "ref_header_code");
                    if (txId != null) {
                        rollbackTxIds.add(txId);
                        if (grCode != null) txIdToGrCode.put(txId, grCode);
                    }
                    if (lotId != null && lotId > 0 && grCode != null) {
                        lotToGrCodes.computeIfAbsent(lotId, k -> new ArrayList<>()).add(grCode);
                    }
                }
            }

            // Không chỉ lot: mọi movement phía sau trên cùng chuỗi item/site đều làm thay đổi
            // tồn hoặc WAC. Chặn cả nhập, xuất, điều chỉnh tăng/giảm và điều chuyển.
            Map<Long, List<String>> downstreamByTransaction = findUnsafeDownstreamMovements(
                    companyId, rollbackTxIds);
            downstreamByTransaction.forEach((transactionId, errors) -> {
                String grCode = txIdToGrCode.get(transactionId);
                if (grCode != null) {
                    grCodeToErrors.computeIfAbsent(grCode, ignored -> new ArrayList<>()).addAll(errors);
                }
            });
            findInvalidAccountingPairs(companyId, rollbackTxIds).forEach((transactionId, errors) -> {
                String grCode = txIdToGrCode.get(transactionId);
                if (grCode != null) {
                    grCodeToErrors.computeIfAbsent(grCode, ignored -> new ArrayList<>()).addAll(errors);
                }
            });

            // Chặn rollback nếu lot đã được bất kỳ phiếu xuất/điều chuyển nào tiêu thụ.
            if (!lotToGrCodes.isEmpty() && !rollbackHeaderIds.isEmpty()) {
                var checkSql = """
                        SELECT lt.lot_id, lm.code as lot_code, ih.code as doc_code, ih.transaction as doc_type,
                               lt.item_id, lt.site_id, lt.warehouse_id, lt.location_id, lt.quantity, lt.unit
                        FROM scm_inv_service.lot_transaction lt
                        JOIN scm_inv_service.inv_header ih
                          ON ih.company_id = lt.company_id AND ih.id = lt.inv_header_id
                        LEFT JOIN scm_inv_service.inv_transaction it
                          ON it.company_id = lt.company_id AND it.id = lt.inv_transaction_id
                        JOIN scm_inv_service.lot_master lm
                          ON lm.company_id = lt.company_id AND lm.id = lt.lot_id
                        WHERE lt.company_id = :companyId
                          AND lt.lot_id IN (:lotIds)
                          AND lt.status <> 0
                          AND (it.id IS NULL OR it.status <> 0)
                          AND ih.status IN (1, 2)
                          AND ih.transaction IN ('GI', 'TRN', 'TRANSFER', 'ADJ', 'ADJ-IN', 'ADJ-OUT')
                          AND ih.id NOT IN (:rollbackHeaderIds)
                        """;

                Map<String, Object> checkParams = new HashMap<>();
                checkParams.put("companyId", companyId);
                checkParams.put("lotIds", lotToGrCodes.keySet());
                checkParams.put("rollbackHeaderIds", rollbackHeaderIds);

                List<Map<String, Object>> usages = jdbcTemplate.queryForList(checkSql, checkParams);
                for (Map<String, Object> use : usages) {
                    Long lotId = getLong(use, "lot_id");
                    String lotCode = getString(use, "lot_code");
                    String docCode = getString(use, "doc_code");
                    String docType = getString(use, "doc_type");
                    Long itemId = getLong(use, "item_id");
                    Long siteId = getLong(use, "site_id");
                    Long whId = getLong(use, "warehouse_id");
                    Long locId = getLong(use, "location_id");
                    Double qty = getDouble(use, "quantity");
                    String unit = getString(use, "unit");

                    String errMsg = String.format("Lot [%s] đang được sử dụng ở phiếu [%s] (loại: %s) - item_id: %s, site_id: %s, warehouse_id: %s, location_id: %s, số lượng: %s %s",
                            lotCode, docCode, docType, itemId, siteId, whId, locId, qty, unit);

                    List<String> grCodes = lotToGrCodes.get(lotId);
                    if (grCodes != null) {
                        for (String gc : grCodes) {
                            grCodeToErrors.computeIfAbsent(gc, k -> new ArrayList<>()).add(errMsg);
                        }
                    }
                }
            }

            // 4. Báo cáo kết quả kiểm tra cho từng mã phiếu
            List<Map<String, Object>> results = new ArrayList<>();
            List<String> allErrors = new ArrayList<>();

            for (String code : codes) {
                Map<String, Object> res = new HashMap<>();
                res.put("code", code);

                if (!codeToHeaderId.containsKey(code)) {
                    res.put("status", "error");
                    res.put("message", "Không tìm thấy chứng từ trong kho (inv_header)");
                    results.add(res);
                    continue;
                }

                List<String> errs = grCodeToErrors.get(code);
                if (errs != null && !errs.isEmpty()) {
                    res.put("status", "error");
                    res.put("errors", errs);
                    allErrors.addAll(errs);
                } else {
                    res.put("status", "success");
                    res.put("message", "Hợp lệ để rollback");
                }
                results.add(res);
            }

            // Nếu chỉ kiểm tra (Dry run), trả về kết quả ngay
            if (isCheckOnly) {
                return results;
            }

            // Nếu có lỗi lô hàng đang bị sử dụng ở các phiếu khác, chặn lại không cho rollback
            if (!allErrors.isEmpty()) {
                throw new RuntimeException("Rollback failed due to validation errors. Details: " + allErrors);
            }

            if (!rollbackHeaderIds.isEmpty()) {
                // 5. Tìm các ID bị ảnh hưởng trước khi xóa lịch sử
                String whHistSql = "SELECT DISTINCT item_warehouse_id FROM scm_inv_service.item_warehouse_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)";
                List<Long> affectedWhIds = jdbcTemplate.queryForList(whHistSql, Map.of("companyId", companyId, "rollbackHeaderIds", rollbackHeaderIds), Long.class);

                String siteHistSql = "SELECT DISTINCT item_site_id FROM scm_inv_service.item_site_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)";
                List<Long> affectedSiteIds = jdbcTemplate.queryForList(siteHistSql, Map.of("companyId", companyId, "rollbackHeaderIds", rollbackHeaderIds), Long.class);

                String lotHistSql = "SELECT DISTINCT lot_id FROM scm_inv_service.lot_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)";
                List<Long> affectedLotIds = jdbcTemplate.queryForList(lotHistSql, Map.of("companyId", companyId, "rollbackHeaderIds", rollbackHeaderIds), Long.class);

                // 6. Tiến hành xóa dữ liệu lịch sử và cập nhật trạng thái/xóa phiếu
                Map<String, Object> params = new HashMap<>();
                params.put("companyId", companyId);
                params.put("rollbackHeaderIds", rollbackHeaderIds);
                params.put("rollbackTxIds", rollbackTxIds);
                params.put("requester", requester);

                // Xóa lịch sử kho
                jdbcTemplate.update("DELETE FROM scm_inv_service.item_warehouse_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)", params);
                jdbcTemplate.update("DELETE FROM scm_inv_service.item_site_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)", params);
                jdbcTemplate.update("DELETE FROM scm_inv_service.lot_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)", params);

                if (!rollbackTxIds.isEmpty()) {
                    jdbcTemplate.update("DELETE FROM scm_inv_service.lot_transaction WHERE company_id = :companyId AND inv_transaction_id IN (:rollbackTxIds)", params);
                }

                if (keepDocument) {
                    // Nếu giữ lại thông tin đầu phiếu: GIỮ LẠI inv_header, inv_transaction và inv_accounting, chỉ chuyển trạng thái inv_header về 5 (Nháp)
                    jdbcTemplate.update("UPDATE scm_inv_service.inv_header SET status = 5, update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND id IN (:rollbackHeaderIds)", params);
                } else {
                    // Nếu không giữ: xóa toàn bộ inv_accounting, inv_transaction và inv_header
                    if (!rollbackTxIds.isEmpty()) {
                        jdbcTemplate.update("DELETE FROM scm_inv_service.inv_accounting WHERE company_id = :companyId AND inv_transaction_id IN (:rollbackTxIds)", params);
                    }
                    jdbcTemplate.update("DELETE FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)", params);
                    jdbcTemplate.update("DELETE FROM scm_inv_service.inv_header WHERE company_id = :companyId AND id IN (:rollbackHeaderIds)", params);
                }

                // 7. Cập nhật lại số liệu tồn kho & tính toán lại toàn bộ lịch sử còn lại cho các bảng gốc
                // 7.1 Cập nhật Item Warehouse & Item Warehouse History (Sequential Recalculation)
                if (!affectedWhIds.isEmpty()) {
                    String queryHist = "SELECT id, item_warehouse_id, quantity, command FROM scm_inv_service.item_warehouse_history WHERE item_warehouse_id IN (:iwIds) AND status = 1 ORDER BY item_warehouse_id, id ASC";
                    List<Map<String, Object>> whHists = jdbcTemplate.queryForList(queryHist, Map.of("iwIds", affectedWhIds));

                    Map<Long, List<Map<String, Object>>> whHistMap = new LinkedHashMap<>();
                    for (Map<String, Object> hist : whHists) {
                        Long iwId = getLong(hist, "item_warehouse_id");
                        if (iwId != null) {
                            whHistMap.computeIfAbsent(iwId, k -> new ArrayList<>()).add(hist);
                        }
                    }

                    List<MapSqlParameterSource> whHistUpdates = new ArrayList<>();
                    List<MapSqlParameterSource> whMasterUpdates = new ArrayList<>();

                    for (Long iwId : affectedWhIds) {
                        List<Map<String, Object>> rows = whHistMap.getOrDefault(iwId, Collections.emptyList());

                        BigDecimal runningAvailable = BigDecimal.ZERO;
                        BigDecimal runningOnHand = BigDecimal.ZERO;

                        for (Map<String, Object> hist : rows) {
                            Long histId = getLong(hist, "id");
                            BigDecimal qty = getBigDecimal(hist, "quantity");
                            String cmd = getString(hist, "command");

                            BigDecimal q = nvl(qty);

                            Map<String, Object> oldWhData = new HashMap<>();
                            oldWhData.put("id", iwId);
                            oldWhData.put("available", runningAvailable);
                            oldWhData.put("onHand", runningOnHand);
                            oldWhData.put("allocated", BigDecimal.ZERO);
                            oldWhData.put("allocatedSo", BigDecimal.ZERO);
                            oldWhData.put("allocatedGi", BigDecimal.ZERO);
                            oldWhData.put("quantityPo", BigDecimal.ZERO);
                            oldWhData.put("quantityPp", BigDecimal.ZERO);
                            String oldDataJson = toJson(oldWhData);

                            if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                                runningAvailable = runningAvailable.add(q);
                                runningOnHand = runningOnHand.add(q);
                            } else {
                                runningAvailable = runningAvailable.subtract(q);
                                runningOnHand = runningOnHand.subtract(q);
                            }

                            if (runningAvailable.compareTo(BigDecimal.ZERO) < 0 || runningOnHand.compareTo(BigDecimal.ZERO) < 0) {
                                throw new IllegalArgumentException(String.format(
                                        "Không thể thu hồi phiếu nhập GR %s do tồn kho tại vị trí (item_warehouse_id: %s) bị âm sau khi thu hồi (OnHand: %s, Available: %s). Đã phát sinh các chứng từ xuất/điều chuyển phía sau.",
                                        foundCodes, iwId, runningOnHand, runningAvailable
                                ));
                            }

                            whHistUpdates.add(new MapSqlParameterSource()
                                    .addValue("id", histId)
                                    .addValue("available", runningAvailable)
                                    .addValue("onHand", runningOnHand)
                                    .addValue("oldData", oldDataJson));
                        }

                        whMasterUpdates.add(new MapSqlParameterSource()
                                .addValue("id", iwId)
                                .addValue("onHand", runningOnHand)
                                .addValue("available", runningAvailable)
                                .addValue("requester", requester));
                    }

                    if (!whHistUpdates.isEmpty()) {
                        String updateWhHistRunSql = "UPDATE scm_inv_service.item_warehouse_history SET available = :available, on_hand = :onHand, old_data = :oldData, modified_date = NOW() WHERE id = :id";
                        safeBatchUpdate(updateWhHistRunSql, whHistUpdates);
                    }

                    if (!whMasterUpdates.isEmpty()) {
                        String updateWhSql = "UPDATE scm_inv_service.item_warehouse SET on_hand = :onHand, available = :available - allocated, update_by = :requester, modified_date = NOW() WHERE id = :id";
                        safeBatchUpdate(updateWhSql, whMasterUpdates);
                    }
                }

                // 7.2 Cập nhật Lot Master & Lot History (Sequential Recalculation)
                if (!affectedLotIds.isEmpty()) {
                    var bulkDeleteLotSql = """
                            DELETE FROM scm_inv_service.lot_master lm
                            WHERE lm.id IN (:lotIds)
                              AND NOT EXISTS (
                                  SELECT 1 FROM scm_inv_service.lot_history lh
                                  WHERE lh.lot_id = lm.id AND lh.status = 1
                              )
                            """;
                    jdbcTemplate.update(bulkDeleteLotSql, Map.of("lotIds", affectedLotIds));

                    String activeLotSql = "SELECT id FROM scm_inv_service.lot_master WHERE id IN (:lotIds)";
                    List<Long> activeLotIds = jdbcTemplate.queryForList(activeLotSql, Map.of("lotIds", affectedLotIds), Long.class);

                    if (!activeLotIds.isEmpty()) {
                        String lotHistQuery = "SELECT id, lot_id, quantity, command FROM scm_inv_service.lot_history WHERE lot_id IN (:lotIds) AND status = 1 ORDER BY lot_id, id ASC";
                        List<Map<String, Object>> lotHists = jdbcTemplate.queryForList(lotHistQuery, Map.of("lotIds", activeLotIds));

                        Map<Long, List<Map<String, Object>>> lotHistMap = new LinkedHashMap<>();
                        for (Map<String, Object> hist : lotHists) {
                            Long lotId = getLong(hist, "lot_id");
                            if (lotId != null) {
                                lotHistMap.computeIfAbsent(lotId, k -> new ArrayList<>()).add(hist);
                            }
                        }

                        List<MapSqlParameterSource> lotHistUpdates = new ArrayList<>();
                        List<MapSqlParameterSource> lotMasterUpdates = new ArrayList<>();

                        for (Long lotId : activeLotIds) {
                            List<Map<String, Object>> rows = lotHistMap.getOrDefault(lotId, Collections.emptyList());

                            BigDecimal runningAvailable = BigDecimal.ZERO;
                            BigDecimal runningTotalQty = BigDecimal.ZERO;

                            for (Map<String, Object> hist : rows) {
                                Long histId = getLong(hist, "id");
                                BigDecimal qty = getBigDecimal(hist, "quantity");
                                String cmd = getString(hist, "command");

                                BigDecimal q = nvl(qty);
                                if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                                    runningAvailable = runningAvailable.add(q);
                                    runningTotalQty = runningTotalQty.add(q);
                                } else {
                                    runningAvailable = runningAvailable.subtract(q);
                                    runningTotalQty = runningTotalQty.subtract(q);
                                }

                                lotHistUpdates.add(new MapSqlParameterSource()
                                        .addValue("id", histId)
                                        .addValue("available", runningAvailable));
                            }

                            lotMasterUpdates.add(new MapSqlParameterSource()
                                    .addValue("id", lotId)
                                    .addValue("quantity", runningTotalQty)
                                    .addValue("available", runningAvailable)
                                    .addValue("requester", requester));
                        }

                        if (!lotHistUpdates.isEmpty()) {
                            String updateLotHistRunSql = "UPDATE scm_inv_service.lot_history SET available = :available, modified_date = NOW() WHERE id = :id";
                            safeBatchUpdate(updateLotHistRunSql, lotHistUpdates);
                        }

                        if (!lotMasterUpdates.isEmpty()) {
                            String updateLotMasterSql = "UPDATE scm_inv_service.lot_master SET quantity = :quantity, available = :available, update_by = :requester, modified_date = NOW() WHERE id = :id";
                            safeBatchUpdate(updateLotMasterSql, lotMasterUpdates);
                        }
                    }
                }

                // 7.3 Cập nhật Item Site & Tính toán lại Đơn giá bình quân di động (WAC) theo trình tự lịch sử còn lại
                if (!affectedSiteIds.isEmpty()) {
                    String txSummarySql = """
                            SELECT tx.inv_header_id, is_table.id AS item_site_id,
                                   SUM(COALESCE(tx.base_quantity, tx.quantity)) AS total_qty,
                                   SUM(%s) AS total_amount
                            FROM scm_inv_service.inv_transaction tx
                            JOIN scm_inv_service.item_site is_table ON tx.company_id = is_table.company_id
                                AND tx.site_id = is_table.site_id
                                AND tx.item_id = is_table.item_id
                                AND (LOWER(COALESCE(tx.base_unit, tx.unit)) = LOWER(is_table.unit) OR (COALESCE(tx.base_unit, tx.unit) IS NULL AND is_table.unit IS NULL))
                            WHERE tx.company_id = :companyId AND tx.status <> 0 AND is_table.id IN (:siteIds)
                            GROUP BY tx.inv_header_id, is_table.id
                            """.formatted(WAC_TRANSACTION_AMOUNT_SQL);
                    List<Map<String, Object>> txSummaries = jdbcTemplate.queryForList(txSummarySql, Map.of("companyId", companyId, "siteIds", affectedSiteIds));

                    Map<String, BigDecimal> txCostMap = new HashMap<>();
                    for (Map<String, Object> sumRow : txSummaries) {
                        Long headerId = getLong(sumRow, "inv_header_id");
                        Long siteIdKey = getLong(sumRow, "item_site_id");
                        BigDecimal totalQty = getBigDecimal(sumRow, "total_qty");
                        BigDecimal totalAmount = getBigDecimal(sumRow, "total_amount");

                        BigDecimal qty = nvl(totalQty);
                        BigDecimal amt = nvl(totalAmount);
                        BigDecimal weightedCost = qty.compareTo(BigDecimal.ZERO) > 0 ? amt.divide(qty, java.math.MathContext.DECIMAL128) : BigDecimal.ZERO;

                        if (headerId != null && siteIdKey != null) {
                            txCostMap.put(headerId + "_" + siteIdKey, weightedCost);
                        }
                    }

                    String querySql = """
                            SELECT h.id,h.item_site_id,h.inv_header_id,h.quantity,h.command,
                                   ih.transaction AS header_transaction,ih.trans_type AS header_trans_type
                            FROM scm_inv_service.item_site_history h
                            JOIN scm_inv_service.inv_header ih
                              ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                            WHERE h.company_id=:companyId AND h.item_site_id IN (:siteIds)
                              AND h.status=1 AND ih.status=1
                            ORDER BY h.item_site_id,COALESCE(ih.trans_date,h.trans_date,h.create_date),h.id
                            """;
                    List<Map<String, Object>> histories = jdbcTemplate.queryForList(querySql, Map.of("companyId", companyId, "siteIds", affectedSiteIds));

                    Map<Long, List<Map<String, Object>>> historyMap = new LinkedHashMap<>();
                    for (Map<String, Object> hist : histories) {
                        Long siteIdKey = getLong(hist, "item_site_id");
                        if (siteIdKey != null) {
                            historyMap.computeIfAbsent(siteIdKey, k -> new ArrayList<>()).add(hist);
                        }
                    }

                    List<MapSqlParameterSource> siteRecalcUpdates = new ArrayList<>();
                    List<MapSqlParameterSource> siteHistoryRecalcUpdates = new ArrayList<>();
                    Map<Long, BigDecimal> configuredStandardCosts =
                            loadConfiguredStandardCosts(companyId, affectedSiteIds);

                    for (Long siteIdKey : affectedSiteIds) {
                        List<Map<String, Object>> rows = historyMap.getOrDefault(siteIdKey, Collections.emptyList());

                        BigDecimal available = BigDecimal.ZERO;
                        BigDecimal averageCost = BigDecimal.ZERO;
                        BigDecimal runningTotalAmount = BigDecimal.ZERO;
                        BigDecimal lastCost = BigDecimal.ZERO;
                        boolean standardCostMethod = configuredStandardCosts.containsKey(siteIdKey);
                        BigDecimal standardCost = configuredStandardCosts.getOrDefault(siteIdKey, BigDecimal.ZERO);

                        for (Map<String, Object> row : rows) {
                            Long histId = getLong(row, "id");
                            Long headerId = getLong(row, "inv_header_id");
                            BigDecimal qty = getBigDecimal(row, "quantity");
                            String cmd = getString(row, "command");
                            String headerTransaction = getString(row, "header_transaction");
                            String headerTransType = getString(row, "header_trans_type");

                            BigDecimal q = nvl(qty);
                            String costKey = headerId + "_" + siteIdKey;
                            BigDecimal itemCost = txCostMap.get(costKey);
                            BigDecimal c = nvl(itemCost);

                            Map<String, Object> oldSiteData = new HashMap<>();
                            oldSiteData.put("id", siteIdKey);
                            oldSiteData.put("available", available);
                            oldSiteData.put("lastCost", lastCost);
                            oldSiteData.put("averageCost", averageCost);
                            oldSiteData.put("standardCost", standardCost);
                            String oldDataJson = toJson(oldSiteData);

                            WacCalculator.State state = new WacCalculator.State(
                                    available, runningTotalAmount, averageCost);
                            if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                                state = WacCalculator.increase(state, q, c);
                                lastCost = c;
                                if (!standardCostMethod) {
                                    standardCost = c;
                                }
                            } else {
                                BigDecimal outboundCost = headerTransaction != null && headerTransaction.startsWith("GI")
                                        && !"GI-RET".equalsIgnoreCase(headerTransType)
                                        ? averageCost : c;
                                state = WacCalculator.decrease(state, q, outboundCost);
                            }
                            available = state.quantity();
                            runningTotalAmount = state.amount();
                            averageCost = state.averageCost();

                            if (histId != null) {
                                siteHistoryRecalcUpdates.add(new MapSqlParameterSource()
                                        .addValue("id", histId)
                                        .addValue("available", available)
                                        .addValue("averageCost", averageCost)
                                        .addValue("lastCost", lastCost)
                                        .addValue("standardCost", standardCost)
                                        .addValue("oldData", oldDataJson));
                            }
                        }

                        siteRecalcUpdates.add(new MapSqlParameterSource()
                                .addValue("id", siteIdKey)
                                .addValue("available", available)
                                .addValue("averageCost", averageCost)
                                .addValue("lastCost", lastCost)
                                .addValue("standardCost", standardCost)
                                .addValue("requester", requester));
                    }

                    if (!siteRecalcUpdates.isEmpty()) {
                        String updateSiteSql = """
                                UPDATE scm_inv_service.item_site
                                SET available = :available,
                                    average_cost = :averageCost,
                                    last_cost = :lastCost,
                                    standard_cost = :standardCost,
                                    update_by = :requester,
                                    modified_date = NOW()
                                WHERE id = :id
                                """;
                        safeBatchUpdate(updateSiteSql, siteRecalcUpdates);
                    }

                    if (!siteHistoryRecalcUpdates.isEmpty()) {
                        String updateHistSql = """
                                UPDATE scm_inv_service.item_site_history
                                SET available = :available,
                                    average_cost = :averageCost,
                                    last_cost = :lastCost,
                                    standard_cost = :standardCost,
                                    old_data = :oldData,
                                    modified_date = NOW()
                                WHERE id = :id
                                """;
                        safeBatchUpdate(updateHistSql, siteHistoryRecalcUpdates);
                    }
                }

                // 8. Cập nhật cân đối cho PO nếu có phiếu liên quan PO
                if (!foundCodes.isEmpty()) {
                    poReceivingBalanceService.syncFromGrHeaderCodes(context, new HashSet<>(foundCodes));
                }
            }

            return results;

        } finally {
            syncLock.unlock();
        }
    }

    private Double getDouble(Map<String, Object> map, String key) {
        if (map == null) return null;
        Object val = map.get(key);
        if (val instanceof Number) return ((Number) val).doubleValue();
        if (val != null) {
            try {
                return Double.parseDouble(val.toString());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    @Transactional(rollbackFor = Exception.class)
    Map<String, Object> adjustInternalGr(RequestContext context, GrAdjustRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }

        String code = request.getCode();
        if (code == null || code.trim().isEmpty()) {
            throw new IllegalArgumentException("Voucher code is required");
        }

        List<GrAdjustRowRequest> itemsVal = request.getItems();
        if (itemsVal == null || itemsVal.isEmpty()) {
            throw new IllegalArgumentException("Items list is required for adjustment");
        }

        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            String requester = context.getRequester();

            // 1. Query inv_header
            String headerSql = """
                    SELECT ih.id, ih.code, ih.status,
                           (SELECT it.site_id
                            FROM scm_inv_service.inv_transaction it
                            WHERE it.company_id = ih.company_id AND it.inv_header_id = ih.id
                            LIMIT 1) AS site_id,
                           ih.trans_date, ih.application, ih.transaction, ih.trans_type
                    FROM scm_inv_service.inv_header ih
                    WHERE ih.company_id = :companyId AND ih.code = :code
                    LIMIT 1
                    """;
            List<Map<String, Object>> headers = jdbcTemplate.queryForList(headerSql, Map.of("companyId", companyId, "code", code));
            if (headers.isEmpty()) {
                throw new IllegalArgumentException("Không tìm thấy phiếu inv_header với mã: " + code);
            }
            Map<String, Object> header = headers.getFirst();
            Long invHeaderId = getLong(header, "id");
            Integer status = getInteger(header, "status");
            Long siteId = getLong(header, "site_id");
            String application = getString(header, "application");

            // GR-PO lay PO lam nguon su that. INV chi doi chieu va tai tao ban nhap tu
            // du lieu PO da duoc cap nhat truoc; tuyet doi khong sua nguoc PO tu payload INV.
            if (isPoApplication(application)
                    || "GR-PO".equalsIgnoreCase(getString(header, "transaction"))
                    || "GR-PO".equalsIgnoreCase(getString(header, "trans_type"))) {
                throw new IllegalArgumentException(String.format(
                        "Phiếu GR-PO [%s] phải được điều chỉnh nguồn PO trước, sau đó xử lý qua API adjust GR-PO; không được điều chỉnh trực tiếp từ dữ liệu INV.",
                        code));
            }

            if (status != 1 && status != 2) {
                throw new IllegalArgumentException("Phiếu có trạng thái không hợp lệ để điều chỉnh (chỉ cho phép trạng thái đã duyệt 1 hoặc 2)");
            }

            // 2. Query all inv_transactions under this header
            String txSql = """
                    SELECT it.id, it.item_id, it.warehouse_id, it.quantity, it.unit_cost,
                           it.total_amount, it.lot_id, it.ref_id, it.ref_header_code,
                           COALESCE(it.pricing_method, item.pricing_method) AS pricing_method,
                           item.standard_cost,
                           COALESCE((
                               SELECT SUM(ABS(lt.quantity) * COALESCE(lt.unit_cost_at_time, lt.unit_cost, 0))
                                      / NULLIF(SUM(ABS(lt.quantity)), 0)
                               FROM scm_inv_service.lot_transaction lt
                               WHERE lt.company_id = it.company_id
                                 AND lt.inv_transaction_id = it.id AND lt.status <> 0
                           ), lot.unit_cost, it.unit_cost) AS actual_unit_cost
                    FROM scm_inv_service.inv_transaction it
                    JOIN scm_inv_service.item item
                      ON item.company_id = it.company_id AND item.id = it.item_id
                    LEFT JOIN scm_inv_service.lot_master lot
                      ON lot.company_id = it.company_id AND lot.id = it.lot_id
                    WHERE it.company_id = :companyId AND it.inv_header_id = :invHeaderId
                    """;
            List<Map<String, Object>> existingTxs = jdbcTemplate.queryForList(txSql, Map.of("companyId", companyId, "invHeaderId", invHeaderId));

            // Map existing transactions by itemId + "_" + warehouseId and by id
            Map<String, Map<String, Object>> txMap = new HashMap<>();
            for (Map<String, Object> tx : existingTxs) {
                Long itemId = getLong(tx, "item_id");
                Long whId = getLong(tx, "warehouse_id");
                txMap.put(itemId + "_" + whId, tx);
                txMap.put(String.valueOf(getLong(tx, "id")), tx);
            }

            Set<Long> requestedTransactionIds = new LinkedHashSet<>();
            for (GrAdjustRowRequest item : itemsVal) {
                if (item == null) continue;
                Map<String, Object> transaction = item.getTransactionId() == null
                        ? txMap.get(item.getItemId() + "_" + item.getWarehouseId())
                        : txMap.get(String.valueOf(item.getTransactionId()));
                Long transactionId = getLong(transaction, "id");
                if (transactionId != null) requestedTransactionIds.add(transactionId);
            }
            Map<Long, List<String>> downstreamMovements = findUnsafeDownstreamMovements(
                    companyId, requestedTransactionIds);
            if (!downstreamMovements.isEmpty()) {
                throw new IllegalStateException("Không thể điều chỉnh phiếu GR nội bộ [" + code
                        + "] vì dữ liệu tồn đã có biến động phía sau: " + downstreamMovements);
            }
            Map<Long, List<String>> accountingErrors = findInvalidAccountingPairs(
                    companyId, requestedTransactionIds);
            if (!accountingErrors.isEmpty()) {
                throw new IllegalStateException("Không thể điều chỉnh phiếu GR nội bộ [" + code
                        + "] vì cặp hạch toán không hợp lệ: " + accountingErrors);
            }

            List<MapSqlParameterSource> txUpdates = new ArrayList<>();
            List<MapSqlParameterSource> accUpdates = new ArrayList<>();
            List<MapSqlParameterSource> lotHistoryUpdates = new ArrayList<>();
            List<MapSqlParameterSource> lotTxUpdates = new ArrayList<>();
            List<MapSqlParameterSource> whHistoryUpdates = new ArrayList<>();
            List<Long> txDeletions = new ArrayList<>();
            List<Long> accDeletions = new ArrayList<>();
            List<Long> lotHistoryDeletions = new ArrayList<>();
            List<Long> lotTxDeletions = new ArrayList<>();

            List<Long> whHistoryDeletions = new ArrayList<>();
            Set<Long> affectedWhIds = new HashSet<>();
            Set<Long> affectedSiteIds = new HashSet<>();
            Set<Long> affectedLotIds = new HashSet<>();

            List<String> validationErrors = new ArrayList<>();
            for (GrAdjustRowRequest adjItem : itemsVal) {
                if (adjItem == null) continue;

                Long itemId = adjItem.getItemId();
                Long whId = adjItem.getWarehouseId();
                Long txId = adjItem.getTransactionId();

                boolean isDelete = adjItem.getDelete() != null && adjItem.getDelete();

                Map<String, Object> tx = null;
                if (txId != null) {
                    tx = txMap.get(String.valueOf(txId));
                } else if (itemId != null && whId != null) {
                    tx = txMap.get(itemId + "_" + whId);
                }

                if (tx == null) {
                    validationErrors.add("Không tìm thấy dòng giao dịch trong phiếu cho item " + itemId + " và kho " + whId);
                    continue;
                }

                Long finalTxId = getLong(tx, "id");
                Long finalItemId = getLong(tx, "item_id");
                Long finalWhId = getLong(tx, "warehouse_id");
                Long lotId = getLong(tx, "lot_id");
                BigDecimal oldQty = getBigDecimal(tx, "quantity");
                BigDecimal oldCost = getBigDecimal(tx, "unit_cost");
                BigDecimal oldTotal = getBigDecimal(tx, "total_amount");
                BigDecimal oldActualCost = getBigDecimal(tx, "actual_unit_cost");
                // Check lot usage before adjusting or deleting
                if (lotId != null && lotId > 0) {
                    var lotCheckSql = """
                            SELECT lt.lot_id, lm.code as lot_code, ih.code as doc_code, ih.transaction as doc_type,
                                   lt.item_id, lt.site_id, lt.warehouse_id, lt.location_id, lt.quantity, lt.unit
                            FROM scm_inv_service.lot_transaction lt
                            JOIN scm_inv_service.inv_header ih
                              ON ih.company_id = lt.company_id AND ih.id = lt.inv_header_id
                            LEFT JOIN scm_inv_service.inv_transaction it
                              ON it.company_id = lt.company_id AND it.id = lt.inv_transaction_id
                            JOIN scm_inv_service.lot_master lm
                              ON lm.company_id = lt.company_id AND lm.id = lt.lot_id
                            WHERE lt.company_id = :companyId
                              AND lt.lot_id = :lotId
                              AND lt.status <> 0
                              AND (it.id IS NULL OR it.status <> 0)
                              AND ih.status IN (1, 2)
                              AND ih.transaction IN ('GI', 'TRN', 'TRANSFER', 'ADJ', 'ADJ-IN', 'ADJ-OUT')
                              AND ih.id != :currentHeaderId
                            """;

                    List<Map<String, Object>> usages = jdbcTemplate.queryForList(lotCheckSql, Map.of(
                            "companyId", companyId,
                            "lotId", lotId,
                            "currentHeaderId", invHeaderId
                    ));

                    if (!usages.isEmpty()) {
                        for (Map<String, Object> use : usages) {
                            String lotCode = getString(use, "lot_code");
                            String docCode = getString(use, "doc_code");
                            String docType = getString(use, "doc_type");
                            validationErrors.add(String.format("Lô [%s] của mặt hàng [ID: %d] đã bị dùng ở phiếu [%s] (loại: %s). Không thể sửa đổi/xóa dòng này!",
                                    lotCode, finalItemId, docCode, docType));
                        }
                        continue;
                    }
                }

                if (isDelete) {
                    txDeletions.add(finalTxId);
                    accDeletions.add(finalTxId);

                    if (lotId != null && lotId > 0) {

                        lotHistoryDeletions.add(finalTxId);
                        lotTxDeletions.add(finalTxId);
                        affectedLotIds.add(lotId);
                    }

                    String whHistSql = "SELECT id, item_warehouse_id FROM scm_inv_service.item_warehouse_history WHERE company_id = :companyId AND inv_transaction_id = :txId LIMIT 1";
                    List<Map<String, Object>> whHistRows = jdbcTemplate.queryForList(whHistSql, Map.of("companyId", companyId, "txId", finalTxId));
                    if (!whHistRows.isEmpty()) {
                        Long whHistId = getLong(whHistRows.getFirst(), "id");
                        Long iwId = getLong(whHistRows.getFirst(), "item_warehouse_id");

                        whHistoryDeletions.add(whHistId);
                        if (iwId != null) {
                            affectedWhIds.add(iwId);
                        }
                    }

                    String siteConfigType = getSiteConfigType(companyId);
                    Long mappedSiteId = "COMPANY".equalsIgnoreCase(siteConfigType) ? 0L : siteId;

                    String siteSql = "SELECT id FROM scm_inv_service.item_site WHERE company_id = :companyId AND site_id = :siteId AND item_id = :itemId LIMIT 1";
                    List<Long> siteIds = jdbcTemplate.queryForList(siteSql, Map.of("companyId", companyId, "siteId", mappedSiteId, "itemId", finalItemId), Long.class);
                    if (!siteIds.isEmpty()) {
                        affectedSiteIds.add(siteIds.getFirst());
                    }

                } else {
                    BigDecimal newQty = adjItem.getNewQuantity() != null ? BigDecimal.valueOf(adjItem.getNewQuantity()) : oldQty;
                    BigDecimal newActualCost = adjItem.getNewUnitCost() != null
                            ? BigDecimal.valueOf(adjItem.getNewUnitCost()) : oldActualCost;

                    if (nvl(newQty).compareTo(BigDecimal.ZERO) <= 0) {
                        validationErrors.add("Số lượng mới phải lớn hơn 0 cho item " + finalItemId);
                        continue;
                    }

                    BigDecimal valuationUnitCost = MigrationPricingSupport.valuationUnitCost(
                            getString(tx, "pricing_method"), getBigDecimal(tx, "standard_cost"),
                            newActualCost, finalItemId);
                    BigDecimal actualTotal = nvl(newQty).multiply(nvl(newActualCost));
                    txUpdates.add(new MapSqlParameterSource()
                            .addValue("id", finalTxId)
                            .addValue("quantity", newQty)
                            .addValue("unitCost", newActualCost)
                            .addValue("standardCost", valuationUnitCost)
                            .addValue("totalAmount", actualTotal)
                            .addValue("requester", requester));

                    accUpdates.add(new MapSqlParameterSource()
                            .addValue("invTransactionId", finalTxId)
                            // GL luôn nhận đúng giá thực tế đang lưu tại inv_transaction.total_amount.
                            .addValue("amount", actualTotal)
                            .addValue("requester", requester));

                    if (lotId != null && lotId > 0) {
                        lotHistoryUpdates.add(new MapSqlParameterSource()
                                .addValue("invTransactionId", finalTxId)
                                .addValue("quantity", newQty)
                                .addValue("unitCost", newActualCost)
                                .addValue("totalAmount", actualTotal)
                                .addValue("requester", requester));

                        lotTxUpdates.add(new MapSqlParameterSource()
                                .addValue("invTransactionId", finalTxId)
                                .addValue("quantity", newQty)
                                .addValue("unitCost", newActualCost)
                                .addValue("standardCost", valuationUnitCost)
                                .addValue("actualUnitCost", newActualCost)
                                .addValue("requester", requester));

                        affectedLotIds.add(lotId);
                    }

                    String whHistSql = "SELECT id, item_warehouse_id FROM scm_inv_service.item_warehouse_history WHERE company_id = :companyId AND inv_transaction_id = :txId LIMIT 1";

                    List<Map<String, Object>> whHistRows = jdbcTemplate.queryForList(whHistSql, Map.of("companyId", companyId, "txId", finalTxId));
                    if (!whHistRows.isEmpty()) {
                        Long whHistId = getLong(whHistRows.getFirst(), "id");
                        Long iwId = getLong(whHistRows.getFirst(), "item_warehouse_id");

                        whHistoryUpdates.add(new MapSqlParameterSource()
                                .addValue("id", whHistId)
                                .addValue("quantity", newQty)
                                .addValue("requester", requester));

                        if (iwId != null) {
                            affectedWhIds.add(iwId);
                        }
                    }

                    String siteConfigType = getSiteConfigType(companyId);
                    Long mappedSiteId = "COMPANY".equalsIgnoreCase(siteConfigType) ? 0L : siteId;

                    String siteSql = "SELECT id FROM scm_inv_service.item_site WHERE company_id = :companyId AND site_id = :siteId AND item_id = :itemId LIMIT 1";
                    List<Long> siteIds = jdbcTemplate.queryForList(siteSql, Map.of("companyId", companyId, "siteId", mappedSiteId, "itemId", finalItemId), Long.class);
                    if (!siteIds.isEmpty()) {
                        affectedSiteIds.add(siteIds.getFirst());
                    }

                }
            }

            if (!validationErrors.isEmpty()) {
                throw new RuntimeException("Lỗi xác thực khi điều chỉnh phiếu: " + validationErrors);
            }

            // Execute deletions
            if (!accDeletions.isEmpty()) {
                jdbcTemplate.update("DELETE FROM scm_inv_service.inv_accounting WHERE company_id = :companyId AND inv_transaction_id IN (:ids)", Map.of("companyId", companyId, "ids", accDeletions));
            }
            if (!lotHistoryDeletions.isEmpty()) {
                jdbcTemplate.update("DELETE FROM scm_inv_service.lot_history WHERE company_id = :companyId AND inv_transaction_id IN (:ids)", Map.of("companyId", companyId, "ids", lotHistoryDeletions));
            }
            if (!lotTxDeletions.isEmpty()) {
                jdbcTemplate.update("DELETE FROM scm_inv_service.lot_transaction WHERE company_id = :companyId AND inv_transaction_id IN (:ids)", Map.of("companyId", companyId, "ids", lotTxDeletions));
            }
            if (!whHistoryDeletions.isEmpty()) {
                jdbcTemplate.update("DELETE FROM scm_inv_service.item_warehouse_history WHERE company_id = :companyId AND id IN (:ids)", Map.of("companyId", companyId, "ids", whHistoryDeletions));
            }
            if (!affectedLotIds.isEmpty() && !txDeletions.isEmpty()) {
                Map<String, Object> lotDeleteParams = Map.of("companyId", companyId,
                        "lotIds", affectedLotIds, "transactionIds", txDeletions,
                        "requester", requester);
                jdbcTemplate.update("""
                        DELETE FROM scm_inv_service.lot_master lot
                        WHERE lot.company_id = :companyId AND lot.id IN (:lotIds)
                          AND lot.inv_transaction_id IN (:transactionIds)
                          AND NOT EXISTS (
                              SELECT 1 FROM scm_inv_service.lot_history history
                              WHERE history.company_id = lot.company_id
                                AND history.lot_id = lot.id AND history.status = 1
                          )
                        """, lotDeleteParams);
                jdbcTemplate.update("""
                        WITH source AS (
                            SELECT DISTINCT ON (history.lot_id)
                                   history.lot_id, history.inv_header_id, history.inv_transaction_id
                            FROM scm_inv_service.lot_history history
                            LEFT JOIN scm_inv_service.inv_header history_header
                              ON history_header.company_id = history.company_id
                             AND history_header.id = history.inv_header_id
                            WHERE history.company_id = :companyId
                              AND history.lot_id IN (:lotIds) AND history.status = 1
                              AND UPPER(history.command) = 'INCREASE'
                            ORDER BY history.lot_id,
                                     COALESCE(history.trans_date, history_header.trans_date,
                                              history.create_date), history.inv_header_id, history.id
                        )
                        UPDATE scm_inv_service.lot_master lot
                        SET inv_header_id = source.inv_header_id,
                            inv_transaction_id = source.inv_transaction_id,
                            update_by = :requester, modified_date = NOW()
                        FROM source
                        WHERE lot.company_id = :companyId AND lot.id IN (:lotIds)
                          AND lot.inv_transaction_id IN (:transactionIds)
                          AND source.lot_id = lot.id
                        """, lotDeleteParams);
            }
            if (!txDeletions.isEmpty()) {
                jdbcTemplate.update("DELETE FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND id IN (:ids)", Map.of("companyId", companyId, "ids", txDeletions));
            }

            // Execute updates
            if (!txUpdates.isEmpty()) {
                String updateTxSql = "UPDATE scm_inv_service.inv_transaction SET quantity = :quantity, base_quantity = :quantity, unit_cost = :unitCost, standard_cost = :standardCost, total_amount = :totalAmount, update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND id = :id";
                safeBatchUpdate(updateTxSql, txUpdates.stream().map(p -> p.addValue("companyId", companyId)).toList());
            }

            if (!accUpdates.isEmpty()) {
                String updateAccSql = "UPDATE scm_inv_service.inv_accounting SET amount = :amount, update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND inv_transaction_id = :invTransactionId AND status <> 0";
                safeBatchUpdate(updateAccSql, accUpdates.stream().map(p -> p.addValue("companyId", companyId)).toList());

            }

            if (!lotHistoryUpdates.isEmpty()) {
                String updateLotHistSql = "UPDATE scm_inv_service.lot_history SET quantity = :quantity, unit_cost = :unitCost, total_amount = :totalAmount, update_by = :requester, modified_date = NOW() WHERE inv_transaction_id = :invTransactionId";
                safeBatchUpdate(updateLotHistSql, lotHistoryUpdates);
            }

            if (!lotTxUpdates.isEmpty()) {
                String updateLotTxSql = """
                        UPDATE scm_inv_service.lot_transaction lt
                        SET inv_header_id = it.inv_header_id,
                            lot_id = COALESCE(it.lot_id, lt.lot_id),
                            item_id = it.item_id,
                            site_id = it.site_id,
                            warehouse_id = it.warehouse_id,
                            location_id = COALESCE(it.location_id, lt.location_id),
                            location_type = COALESCE(it.location_type, lt.location_type),
                            quantity = COALESCE(it.base_quantity, it.quantity),
                            unit = COALESCE(it.base_unit, it.unit, item.unit),
                            unit_cost = :unitCost,
                            standard_cost = :standardCost,
                            unit_cost_at_time = :actualUnitCost,
                            trans_code = header.trans_code,
                            update_by = :requester, modified_date = NOW()
                        FROM scm_inv_service.inv_transaction it
                        JOIN scm_inv_service.inv_header header
                          ON header.company_id = it.company_id AND header.id = it.inv_header_id
                        JOIN scm_inv_service.item item
                          ON item.id = it.item_id AND item.company_id = it.company_id
                        WHERE lt.company_id = :companyId
                          AND lt.inv_transaction_id = it.id
                          AND it.id = :invTransactionId
                        """;
                safeBatchUpdate(updateLotTxSql, lotTxUpdates.stream()
                        .map(params -> params.addValue("companyId", companyId))
                        .toList());
            }

            if (!whHistoryUpdates.isEmpty()) {
                String updateWhHistSql = "UPDATE scm_inv_service.item_warehouse_history SET quantity = :quantity, update_by = :requester, modified_date = NOW() WHERE id = :id";
                safeBatchUpdate(updateWhHistSql, whHistoryUpdates);
            }

            // Luôn tổng hợp lại từ dòng còn hiệu lực, không cộng chênh lệch vào số cũ vì số cũ có thể đã lệch.
            jdbcTemplate.update("""
                    UPDATE scm_inv_service.inv_header ih
                    SET total_amount = COALESCE((
                            SELECT SUM(it.total_amount)
                            FROM scm_inv_service.inv_transaction it
                            WHERE it.company_id = ih.company_id
                              AND it.inv_header_id = ih.id AND it.status <> 0
                        ), 0),
                        update_by = :requester, modified_date = NOW()
                    WHERE ih.company_id = :companyId AND ih.id = :headerId
                    """, Map.of("companyId", companyId, "headerId", invHeaderId,
                    "requester", requester));

            // Direct update to item_site_history for the adjusted voucher and affected sites
            if (!affectedSiteIds.isEmpty()) {
                String sumTxSql = """
                        SELECT tx.inv_header_id, is_table.id AS item_site_id,
                               SUM(COALESCE(tx.base_quantity, tx.quantity)) AS total_qty,
                               SUM(%s) AS total_amount
                        FROM scm_inv_service.inv_transaction tx
                        JOIN scm_inv_service.item_site is_table ON tx.company_id = is_table.company_id
                            AND (is_table.site_id = 0 OR tx.site_id = is_table.site_id)
                            AND tx.item_id = is_table.item_id
                            AND (LOWER(COALESCE(tx.base_unit, tx.unit)) = LOWER(is_table.unit) OR (COALESCE(tx.base_unit, tx.unit) IS NULL AND is_table.unit IS NULL))
                        WHERE tx.company_id = :companyId AND tx.status <> 0 AND tx.inv_header_id = :invHeaderId AND is_table.id IN (:siteIds)
                        GROUP BY tx.inv_header_id, is_table.id
                        """.formatted(WAC_TRANSACTION_AMOUNT_SQL);
                List<Map<String, Object>> sums = jdbcTemplate.queryForList(sumTxSql, Map.of(
                        "companyId", companyId,
                        "invHeaderId", invHeaderId,
                        "siteIds", affectedSiteIds
                ));

                List<MapSqlParameterSource> siteHistDirectUpdates = new ArrayList<>();

                List<MapSqlParameterSource> siteHistDirectDeletions = new ArrayList<>();
                Set<Long> sumsSiteIds = new HashSet<>();

                for (Map<String, Object> sumRow : sums) {
                    Long siteIdKey = getLong(sumRow, "item_site_id");
                    sumsSiteIds.add(siteIdKey);
                    BigDecimal totalQty = getBigDecimal(sumRow, "total_qty");
                    BigDecimal totalAmount = getBigDecimal(sumRow, "total_amount");

                    BigDecimal qty = nvl(totalQty);
                    BigDecimal amt = nvl(totalAmount);
                    BigDecimal cost = qty.compareTo(BigDecimal.ZERO) > 0 ? amt.divide(qty, java.math.MathContext.DECIMAL128) : BigDecimal.ZERO;

                    siteHistDirectUpdates.add(new MapSqlParameterSource()
                            .addValue("invHeaderId", invHeaderId)
                            .addValue("itemSiteId", siteIdKey)
                            .addValue("quantity", qty)
                            .addValue("lastCost", cost));
                }

                for (Long siteIdKey : affectedSiteIds) {
                    if (!sumsSiteIds.contains(siteIdKey)) {
                        siteHistDirectDeletions.add(new MapSqlParameterSource()
                                .addValue("invHeaderId", invHeaderId)
                                .addValue("itemSiteId", siteIdKey));
                    }
                }

                if (!siteHistDirectUpdates.isEmpty()) {
                    String updateSiteHistDirectSql = """
                            UPDATE scm_inv_service.item_site_history
                            SET quantity = :quantity,
                                last_cost = :lastCost,
                                modified_date = NOW()
                            WHERE inv_header_id = :invHeaderId
                              AND item_site_id = :itemSiteId
                              AND status = 1
                            """;
                    safeBatchUpdate(updateSiteHistDirectSql, siteHistDirectUpdates);
                }

                if (!siteHistDirectDeletions.isEmpty()) {
                    String deleteSiteHistDirectSql = """
                            DELETE FROM scm_inv_service.item_site_history
                            WHERE inv_header_id = :invHeaderId
                              AND item_site_id = :itemSiteId
                            """;
                    safeBatchUpdate(deleteSiteHistDirectSql, siteHistDirectDeletions);
                }
            }

            // 5. Sequential Recalculations

            // 5.1 Recalculate Item Warehouse running balances and final quantities
            if (!affectedWhIds.isEmpty()) {
                for (Long iwId : affectedWhIds) {
                    String queryHist = """
                            SELECT h.id, h.quantity, h.command, h.allocated, h.allocated_so, h.allocated_gi
                            FROM scm_inv_service.item_warehouse_history h
                            LEFT JOIN scm_inv_service.inv_header ih
                              ON ih.company_id = h.company_id AND ih.id = h.inv_header_id
                            WHERE h.company_id = :companyId AND h.item_warehouse_id = :iwId AND h.status = 1
                            ORDER BY COALESCE(h.trans_date, ih.trans_date, h.create_date), h.inv_header_id, h.id
                            """;
                    List<Map<String, Object>> whHists = jdbcTemplate.queryForList(queryHist,
                            Map.of("companyId", companyId, "iwId", iwId));

                    BigDecimal runningAvailable = BigDecimal.ZERO;
                    BigDecimal runningOnHand = BigDecimal.ZERO;
                    List<MapSqlParameterSource> whHistUpdates = new ArrayList<>();

                    for (Map<String, Object> hist : whHists) {
                        Long histId = getLong(hist, "id");
                        BigDecimal qty = getBigDecimal(hist, "quantity");
                        String cmd = getString(hist, "command");

                        BigDecimal q = nvl(qty);

                        // Capture oldData state before applying current transaction
                        Map<String, Object> oldWhData = new HashMap<>();
                        oldWhData.put("id", iwId);
                        oldWhData.put("available", runningAvailable);
                        oldWhData.put("onHand", runningOnHand);
                        oldWhData.put("allocated", nvl(getBigDecimal(hist, "allocated")));
                        oldWhData.put("allocatedSo", nvl(getBigDecimal(hist, "allocated_so")));
                        oldWhData.put("allocatedGi", nvl(getBigDecimal(hist, "allocated_gi")));
                        oldWhData.put("quantityPo", BigDecimal.ZERO);
                        oldWhData.put("quantityPp", BigDecimal.ZERO);

                        String oldDataJson = toJson(oldWhData);

                        if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                            runningAvailable = runningAvailable.add(q);
                            runningOnHand = runningOnHand.add(q);
                        } else {
                            runningAvailable = runningAvailable.subtract(q);
                            runningOnHand = runningOnHand.subtract(q);
                        }

                        whHistUpdates.add(new MapSqlParameterSource()
                                .addValue("id", histId)
                                .addValue("available", runningAvailable)
                                .addValue("onHand", runningOnHand)
                                .addValue("oldData", oldDataJson));
                    }

                    if (!whHistUpdates.isEmpty()) {
                        String updateWhHistRunSql = "UPDATE scm_inv_service.item_warehouse_history SET available = :available, on_hand = :onHand, old_data = :oldData, modified_date = NOW() WHERE id = :id";
                        safeBatchUpdate(updateWhHistRunSql, whHistUpdates);
                    }

                    String updateWhSql = "UPDATE scm_inv_service.item_warehouse SET on_hand = :onHand, available = :available - COALESCE(allocated, 0), update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND id = :id";
                    jdbcTemplate.update(updateWhSql, Map.of("companyId", companyId, "onHand", runningOnHand,
                            "available", runningAvailable, "requester", requester, "id", iwId));
                }
            }

            // 5.2 Recalculate Item Site Average Cost (Weighted Average)
            if (!affectedSiteIds.isEmpty()) {
                String txSummarySql = """
                        SELECT tx.inv_header_id, is_table.id AS item_site_id,
                               SUM(COALESCE(tx.base_quantity, tx.quantity)) AS total_qty,
                               SUM(%s) AS total_amount
                        FROM scm_inv_service.inv_transaction tx
                        JOIN scm_inv_service.item_site is_table ON tx.company_id = is_table.company_id
                            AND (is_table.site_id = 0 OR tx.site_id = is_table.site_id)
                            AND tx.item_id = is_table.item_id
                            AND (LOWER(COALESCE(tx.base_unit, tx.unit)) = LOWER(is_table.unit) OR (COALESCE(tx.base_unit, tx.unit) IS NULL AND is_table.unit IS NULL))
                        WHERE tx.company_id = :companyId AND tx.status <> 0 AND is_table.id IN (:siteIds)
                        GROUP BY tx.inv_header_id, is_table.id
                        """.formatted(WAC_TRANSACTION_AMOUNT_SQL);
                List<Map<String, Object>> txSummaries = jdbcTemplate.queryForList(txSummarySql, Map.of("companyId", companyId, "siteIds", affectedSiteIds));

                Map<String, BigDecimal> txCostMap = new HashMap<>();
                for (Map<String, Object> sumRow : txSummaries) {
                    Long headerId = getLong(sumRow, "inv_header_id");
                    Long siteIdKey = getLong(sumRow, "item_site_id");
                    BigDecimal totalQty = getBigDecimal(sumRow, "total_qty");
                    BigDecimal totalAmount = getBigDecimal(sumRow, "total_amount");

                    BigDecimal qty = nvl(totalQty);
                    BigDecimal amt = nvl(totalAmount);
                    BigDecimal weightedCost = qty.compareTo(BigDecimal.ZERO) > 0 ? amt.divide(qty, java.math.MathContext.DECIMAL128) : BigDecimal.ZERO;

                    if (headerId != null && siteIdKey != null) {
                        txCostMap.put(headerId + "_" + siteIdKey, weightedCost);
                    }
                }

                String querySql = """
                        SELECT h.id,h.item_site_id,h.inv_header_id,h.quantity,h.command,
                               ih.transaction AS header_transaction,ih.trans_type AS header_trans_type
                        FROM scm_inv_service.item_site_history h
                        JOIN scm_inv_service.inv_header ih
                          ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                        WHERE h.company_id=:companyId AND h.item_site_id IN (:siteIds)
                          AND h.status=1 AND ih.status=1
                        ORDER BY h.item_site_id,COALESCE(ih.trans_date,h.trans_date,h.create_date),h.id
                        """;
                List<Map<String, Object>> histories = jdbcTemplate.queryForList(querySql, Map.of("companyId", companyId, "siteIds", affectedSiteIds));

                Map<Long, List<Map<String, Object>>> historyMap = new LinkedHashMap<>();
                for (Map<String, Object> hist : histories) {
                    Long siteIdKey = getLong(hist, "item_site_id");
                    if (siteIdKey != null) {
                        historyMap.computeIfAbsent(siteIdKey, k -> new ArrayList<>()).add(hist);
                    }
                }

                    List<MapSqlParameterSource> siteRecalcUpdates = new ArrayList<>();
                    List<MapSqlParameterSource> siteHistoryRecalcUpdates = new ArrayList<>();
                    Map<Long, BigDecimal> configuredStandardCosts =
                            loadConfiguredStandardCosts(companyId, affectedSiteIds);

                for (Long siteIdKey : affectedSiteIds) {
                    List<Map<String, Object>> rows = historyMap.getOrDefault(siteIdKey, Collections.emptyList());

                    BigDecimal available = BigDecimal.ZERO;
                    BigDecimal averageCost = BigDecimal.ZERO;
                    BigDecimal runningTotalAmount = BigDecimal.ZERO;
                    BigDecimal lastCost = BigDecimal.ZERO;
                        boolean standardCostMethod = configuredStandardCosts.containsKey(siteIdKey);
                        BigDecimal standardCost = configuredStandardCosts.getOrDefault(siteIdKey, BigDecimal.ZERO);

                    for (Map<String, Object> row : rows) {
                        Long histId = getLong(row, "id");
                        Long headerId = getLong(row, "inv_header_id");
                        BigDecimal qty = getBigDecimal(row, "quantity");
                        String cmd = getString(row, "command");
                        String headerTransaction = getString(row, "header_transaction");
                        String headerTransType = getString(row, "header_trans_type");

                        BigDecimal q = nvl(qty);
                        String costKey = headerId + "_" + siteIdKey;
                        BigDecimal itemCost = txCostMap.get(costKey);
                        BigDecimal c = nvl(itemCost);

                        Map<String, Object> oldSiteData = new HashMap<>();
                        oldSiteData.put("id", siteIdKey);
                        oldSiteData.put("available", available);
                        oldSiteData.put("lastCost", lastCost);
                        oldSiteData.put("averageCost", averageCost);
                        oldSiteData.put("standardCost", standardCost);
                        String oldDataJson = toJson(oldSiteData);

                        WacCalculator.State state = new WacCalculator.State(
                                available, runningTotalAmount, averageCost);
                        if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                            state = WacCalculator.increase(state, q, c);
                            lastCost = c;
                            if (!standardCostMethod) {
                                standardCost = c;
                            }
                        } else {
                            BigDecimal outboundCost = headerTransaction != null && headerTransaction.startsWith("GI")
                                    && !"GI-RET".equalsIgnoreCase(headerTransType)
                                    ? averageCost : c;
                            state = WacCalculator.decrease(state, q, outboundCost);
                        }
                        available = state.quantity();
                        runningTotalAmount = state.amount();
                        averageCost = state.averageCost();

                        if (histId != null) {
                            siteHistoryRecalcUpdates.add(new MapSqlParameterSource()
                                    .addValue("id", histId)
                                    .addValue("available", available)
                                    .addValue("averageCost", averageCost)
                                    .addValue("lastCost", lastCost)
                                    .addValue("standardCost", standardCost)
                                    .addValue("oldData", oldDataJson));
                        }
                    }

                    siteRecalcUpdates.add(new MapSqlParameterSource()
                            .addValue("id", siteIdKey)
                            .addValue("available", available)
                            .addValue("averageCost", averageCost)
                            .addValue("lastCost", lastCost)
                            .addValue("standardCost", standardCost)
                            .addValue("requester", requester));
                }

                if (!siteRecalcUpdates.isEmpty()) {
                    String updateSiteSql = """
                            UPDATE scm_inv_service.item_site
                            SET available = :available,
                                average_cost = :averageCost,
                                last_cost = :lastCost,
                                standard_cost = :standardCost,
                                update_by = :requester,
                                modified_date = NOW()
                            WHERE id = :id
                            """;
                    safeBatchUpdate(updateSiteSql, siteRecalcUpdates);
                }

                if (!siteHistoryRecalcUpdates.isEmpty()) {
                    String updateHistSql = """
                            UPDATE scm_inv_service.item_site_history
                            SET available = :available,
                                average_cost = :averageCost,
                                last_cost = :lastCost,
                                standard_cost = :standardCost,
                                old_data = :oldData,
                                modified_date = NOW()
                            WHERE id = :id
                            """;
                    safeBatchUpdate(updateHistSql, siteHistoryRecalcUpdates);
                }
            }

            // 5.3 Recalculate Lot Master and Lot History running available balance
            if (!affectedLotIds.isEmpty()) {
                for (Long lotId : affectedLotIds) {
                    String lotHistQuery = """
                            SELECT h.id, h.quantity, h.command, h.unit_cost, h.total_amount
                            FROM scm_inv_service.lot_history h
                            LEFT JOIN scm_inv_service.inv_header ih
                              ON ih.company_id = h.company_id AND ih.id = h.inv_header_id
                            WHERE h.company_id = :companyId AND h.lot_id = :lotId AND h.status = 1
                            ORDER BY COALESCE(h.trans_date, ih.trans_date, h.create_date), h.inv_header_id, h.id
                            """;
                    List<Map<String, Object>> lotHists = jdbcTemplate.queryForList(lotHistQuery,
                            Map.of("companyId", companyId, "lotId", lotId));

                    BigDecimal runningAvailable = BigDecimal.ZERO;
                    BigDecimal totalQty = BigDecimal.ZERO;
                    BigDecimal creationCost = null;
                    BigDecimal creationTotalAmount = null;
                    List<MapSqlParameterSource> lotHistUpdatesBatch = new ArrayList<>();

                    for (Map<String, Object> hist : lotHists) {
                        Long histId = getLong(hist, "id");
                        BigDecimal qty = getBigDecimal(hist, "quantity");
                        String cmd = getString(hist, "command");

                        BigDecimal q = nvl(qty);
                        if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                            runningAvailable = runningAvailable.add(q);
                            totalQty = totalQty.add(q);

                            if (creationCost == null) {
                                creationCost = getBigDecimal(hist, "unit_cost");
                                BigDecimal totAmtObj = getBigDecimal(hist, "total_amount");
                                creationTotalAmount = totAmtObj != null ? totAmtObj : (q.multiply(nvl(creationCost)));
                            }
                        } else {
                            runningAvailable = runningAvailable.subtract(q);
                            totalQty = totalQty.subtract(q);
                        }

                        lotHistUpdatesBatch.add(new MapSqlParameterSource()
                                .addValue("id", histId)
                                .addValue("available", runningAvailable));
                    }

                    if (!lotHistUpdatesBatch.isEmpty()) {
                        String updateLotHistRunSql = "UPDATE scm_inv_service.lot_history SET available = :available, modified_date = NOW() WHERE id = :id";
                        safeBatchUpdate(updateLotHistRunSql, lotHistUpdatesBatch);
                    }

                    String updateLotMasterSql;
                    Map<String, Object> lotMasterParams = new HashMap<>();
                    lotMasterParams.put("id", lotId);
                    lotMasterParams.put("quantity", totalQty);
                    lotMasterParams.put("available", runningAvailable);
                    lotMasterParams.put("requester", requester);

                    if (creationCost != null) {
                        updateLotMasterSql = """
                            UPDATE scm_inv_service.lot_master
                            SET quantity = :quantity,
                                available = :available,
                                unit_cost = :unitCost,
                                total_amount = :totalAmount,
                                update_by = :requester,
                                modified_date = NOW()
                            WHERE company_id = :companyId AND id = :id
                            """;
                        lotMasterParams.put("unitCost", creationCost);
                        lotMasterParams.put("totalAmount", creationTotalAmount);
                    } else {
                        updateLotMasterSql = """
                            UPDATE scm_inv_service.lot_master
                            SET quantity = :quantity,
                                available = :available,
                                update_by = :requester,
                                modified_date = NOW()
                            WHERE company_id = :companyId AND id = :id
                            """;

                    }
                    lotMasterParams.put("companyId", companyId);
                    jdbcTemplate.update(updateLotMasterSql, lotMasterParams);
                }
            }

            Map<String, Object> result = new HashMap<>();
            result.put("status", "success");
            result.put("message", "Adjusted GR voucher " + code + " successfully. Stocks, lot balances, and average costs recalculated.");
            result.put("affectedItemsCount", itemsVal.size());
            return result;

        } finally {
            syncLock.unlock();
        }
    }

    /**
     * Hàng rào an toàn cho GR nội bộ. Một movement phía sau cùng item/site (kể cả kho khác)
     * đã nằm trong chuỗi tồn/WAC sau GR, nên adjust/rollback phiếu gốc sẽ làm sai số và tiền.
     */
    Map<Long, List<String>> findUnsafeDownstreamMovements(
            Long companyId, Collection<Long> sourceTransactionIds
    ) {
        if (sourceTransactionIds == null || sourceTransactionIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                WITH source AS (
                    SELECT it.id AS source_transaction_id, it.item_id, it.site_id,
                           ih.id AS source_header_id,
                           COALESCE(ih.trans_date, ih.document_date, ih.create_date) AS source_date
                    FROM scm_inv_service.inv_transaction it
                    JOIN scm_inv_service.inv_header ih
                      ON ih.company_id = it.company_id AND ih.id = it.inv_header_id
                    WHERE it.company_id = :companyId AND it.id IN (:transactionIds)
                ), source_site AS (
                    SELECT source.*, item_site.id AS item_site_id
                    FROM source
                    JOIN scm_inv_service.item_site item_site
                      ON item_site.company_id = :companyId AND item_site.item_id = source.item_id
                     AND (item_site.site_id = source.site_id OR item_site.site_id = 0)
                )
                SELECT DISTINCT source_site.source_transaction_id,
                       later_header.code AS document_code,
                       later_header.transaction AS document_type,
                       COALESCE(later_header.trans_date, later_header.document_date,
                                later_header.create_date) AS movement_date,
                       later_history.command, later_history.quantity,
                       later_history.item_id, later_history.item_site_id,
                       later_transaction.warehouse_id, later_transaction.location_id
                FROM source_site
                JOIN scm_inv_service.item_site_history later_history
                  ON later_history.company_id = :companyId
                 AND later_history.item_site_id = source_site.item_site_id
                 AND later_history.status = 1
                JOIN scm_inv_service.inv_header later_header
                  ON later_header.company_id = later_history.company_id
                 AND later_header.id = later_history.inv_header_id
                 AND later_header.status = 1
                LEFT JOIN scm_inv_service.inv_transaction later_transaction
                  ON later_transaction.company_id = later_history.company_id
                 AND later_transaction.id = later_history.inv_transaction_id
                 AND later_transaction.status <> 0
                WHERE later_header.id <> source_site.source_header_id
                  AND (COALESCE(later_header.trans_date, later_header.document_date,
                                later_header.create_date), later_header.id, later_history.id)
                      > (source_site.source_date, source_site.source_header_id, 0)
                ORDER BY source_site.source_transaction_id, movement_date, document_code
                """, Map.of("companyId", companyId, "transactionIds", sourceTransactionIds));
        Map<Long, List<String>> result = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Long sourceTransactionId = getLong(row, "source_transaction_id");
            String detail = "phiếu [" + getString(row, "document_code") + "] (loại="
                    + getString(row, "document_type") + ", ngày=" + row.get("movement_date")
                    + ", item=" + getLong(row, "item_id") + ", itemSite="
                    + getLong(row, "item_site_id") + ", kho=" + getLong(row, "warehouse_id")
                    + ", vị trí=" + getLong(row, "location_id") + ", biến động="
                    + getString(row, "command") + ", số lượng="
                    + getBigDecimal(row, "quantity") + ")";
            result.computeIfAbsent(sourceTransactionId, ignored -> new ArrayList<>()).add(detail);
        }
        return result;
    }

    Map<Long, List<String>> findInvalidAccountingPairs(
            Long companyId, Collection<Long> transactionIds
    ) {
        if (transactionIds == null || transactionIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT it.id AS inv_transaction_id, it.total_amount,
                       COUNT(ia.id) FILTER (WHERE ia.status <> 0) AS accounting_count,
                       COUNT(ia.id) FILTER (WHERE ia.status <> 0 AND UPPER(ia.type) = 'DEBIT') AS debit_count,
                       COUNT(ia.id) FILTER (WHERE ia.status <> 0 AND UPPER(ia.type) = 'CREDIT') AS credit_count,
                       MIN(ia.amount) FILTER (WHERE ia.status <> 0 AND UPPER(ia.type) = 'DEBIT') AS debit_amount,
                       MIN(ia.amount) FILTER (WHERE ia.status <> 0 AND UPPER(ia.type) = 'CREDIT') AS credit_amount,
                       COUNT(ia.id) FILTER (WHERE ia.status <> 0 AND
                           (ia.accounting IS NULL OR ia.coa_id IS NULL OR ia.sob_id IS NULL)) AS invalid_account_count
                FROM scm_inv_service.inv_transaction it
                LEFT JOIN scm_inv_service.inv_accounting ia
                  ON ia.company_id = it.company_id AND ia.inv_transaction_id = it.id
                WHERE it.company_id = :companyId AND it.id IN (:transactionIds)
                GROUP BY it.id, it.total_amount
                HAVING COUNT(ia.id) FILTER (WHERE ia.status <> 0) <> 2
                    OR COUNT(ia.id) FILTER (WHERE ia.status <> 0 AND UPPER(ia.type) = 'DEBIT') <> 1
                    OR COUNT(ia.id) FILTER (WHERE ia.status <> 0 AND UPPER(ia.type) = 'CREDIT') <> 1
                    OR COUNT(ia.id) FILTER (WHERE ia.status <> 0 AND
                       (ia.accounting IS NULL OR ia.coa_id IS NULL OR ia.sob_id IS NULL)) > 0
                    OR MIN(ia.amount) FILTER (WHERE ia.status <> 0 AND UPPER(ia.type) = 'DEBIT')
                       IS DISTINCT FROM it.total_amount
                    OR MIN(ia.amount) FILTER (WHERE ia.status <> 0 AND UPPER(ia.type) = 'CREDIT')
                       IS DISTINCT FROM it.total_amount
                """, Map.of("companyId", companyId, "transactionIds", transactionIds));
        Map<Long, List<String>> result = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Long transactionId = getLong(row, "inv_transaction_id");
            String detail = "giao dịch " + transactionId + " phải có đúng 1 DEBIT và 1 CREDIT, "
                    + "đủ tài khoản/COA/SOB và cùng bằng total_amount; hiện tại transaction="
                    + getBigDecimal(row, "total_amount") + ", debit="
                    + getBigDecimal(row, "debit_amount") + ", credit="
                    + getBigDecimal(row, "credit_amount") + ", số dòng="
                    + getInteger(row, "accounting_count");
            result.computeIfAbsent(transactionId, ignored -> new ArrayList<>()).add(detail);
        }
        return result;
    }

    private void safeBatchUpdate(String sql, List<MapSqlParameterSource> parameterSources) {
        if (parameterSources.isEmpty()) return;
        SqlParameterSource[] emptyArray = new SqlParameterSource[0];
        int batchSize = 1000;
        int total = parameterSources.size();
        for (int i = 0; i < total; i += batchSize) {
            List<MapSqlParameterSource> subList = parameterSources.subList(i, Math.min(i + batchSize, total));
            jdbcTemplate.batchUpdate(sql, subList.toArray(emptyArray));
        }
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

    private boolean isPoApplication(String application) {
        if (application == null) {
            return false;
        }
        String normalized = application.trim().replace('_', '-');
        return "scm-po-service".equalsIgnoreCase(normalized);
    }

    private BigDecimal getBigDecimal(Map<String, Object> map, String key) {
        if (map == null) return null;
        Object val = map.get(key);
        if (val instanceof BigDecimal) return (BigDecimal) val;
        if (val instanceof Number) return new BigDecimal(val.toString());
        if (val != null) {
            try {
                return new BigDecimal(val.toString());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private Map<Long, BigDecimal> loadConfiguredStandardCosts(Long companyId, Collection<Long> itemSiteIds) {
        if (itemSiteIds == null || itemSiteIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT site.id AS item_site_id, item.pricing_method, item.standard_cost
                FROM scm_inv_service.item_site site
                JOIN scm_inv_service.item item
                  ON item.company_id = site.company_id AND item.id = site.item_id
                WHERE site.company_id = :companyId AND site.id IN (:siteIds)
                """, Map.of("companyId", companyId, "siteIds", itemSiteIds));
        Map<Long, BigDecimal> result = new HashMap<>();
        for (Map<String, Object> row : rows) {
            if (!ApplicationConstants.PricingMethod.isStandardCost(getString(row, "pricing_method"))) {
                continue;
            }
            Long itemSiteId = getLong(row, "item_site_id");
            BigDecimal standardCost = getBigDecimal(row, "standard_cost");
            result.put(itemSiteId, MigrationPricingSupport.requireStandardCost(
                    standardCost, "itemSiteId", itemSiteId));
        }
        return result;
    }

    private BigDecimal nvl(BigDecimal val) {
        return val == null ? BigDecimal.ZERO : val;
    }

    private Integer getInteger(Map<String, Object> map, String key) {
        if (map == null) return null;
        Object val = map.get(key);
        if (val instanceof Number) return ((Number) val).intValue();
        if (val != null) {
            try {
                return Integer.parseInt(val.toString());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;

    }

    private String getSiteConfigType(Long companyId) {
        try {
            String sql = "SELECT config FROM scm_inv_service.config WHERE company_id = :companyId AND type = 'item_site' LIMIT 1";
            Map<String, Object> params = new HashMap<>();
            params.put("companyId", companyId);
            List<String> configs = jdbcTemplate.queryForList(sql, params, String.class);
            if (!configs.isEmpty()) {
                String jsonStr = configs.getFirst();
                if (jsonStr != null && jsonStr.toUpperCase().contains("COMPANY")) {
                    return "COMPANY";
                }
            }
        } catch (Exception e) {
            log.warn("Failed to read site config from DB: {}", e.getMessage());
        }
        return "SITE";
    }

    private Boolean getBoolean(Map<String, Object> map, String key) {
        if (map == null) return null;
        Object val = map.get(key);
        if (val instanceof Boolean) return (Boolean) val;
        if (val != null) {
            return "true".equalsIgnoreCase(val.toString()) || "1".equals(val.toString());
        }
        return null;
    }

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private String toJson(Object obj) {
        if (obj == null) return null;
        try {
            return OBJECT_MAPPER.writeValueAsString(obj);
        } catch (Exception e) {
            log.warn("Failed to serialize to JSON: {}", e.getMessage());
            return null;
        }
    }
}
