
package com.xdp.inv.migrate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.handler.sync_calculation.common.WacCalculator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
 * Dịch vụ điều chỉnh số lượng và đơn giá của phiếu nhập kho (GR) đã phê duyệt.
 *
 * Nghiệp vụ chính:
 * 1. Nhận yêu cầu điều chỉnh các dòng giao dịch của phiếu GR (inv_header, status = 1 hoặc 2).
 * 2. Xác thực lô hàng (nếu có) xem đã được tiêu thụ bởi các phiếu xuất/điều chuyển khác chưa
 *    (GI, TRN, TRANSFER, ADJ).
 *    Nếu lô đã bị dùng, hệ thống sẽ chặn đứng và trả về danh sách phiếu đang tiêu thụ lô đó.
 * 3. Thực hiện cập nhật trực tiếp dữ liệu mới vào các bảng giao dịch, hạch toán và lịch sử trực tiếp:
 *    - inv_transaction, lot_history, lot_transaction, item_warehouse_history, ref_usage, inv_accounting, inv_header.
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

    @Value("${migrate.po-schema:scm_po_service}")
    private String poSchema;

    @Autowired
    public GrMigrationService(NamedParameterJdbcTemplate jdbcTemplate, PoReceivingBalanceService poReceivingBalanceService) {
        this.jdbcTemplate = jdbcTemplate;
        this.poReceivingBalanceService = poReceivingBalanceService;
    }

    public List<Map<String, Object>> scanUsedLots(RequestContext context, MigrateRequest.ScanUsedLotsRequest request) {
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
    public List<Map<String, Object>> rollbackGrData(RequestContext context, MigrateRequest.RollbackGrRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required for rollback-gr operation.");
        }

        List<String> codes = request.getCodes() != null 
                ? request.getCodes().stream().filter(c -> c != null && !c.isBlank()).map(String::trim).toList() 
                : Collections.emptyList();

        if (codes.isEmpty()) {
            throw new IllegalArgumentException("Danh sách mã phiếu (codes) không được rỗng.");
        }

        boolean keepHeader = Boolean.TRUE.equals(request.getKeepHeader());
        boolean isCheckOnly = Boolean.TRUE.equals(request.getCheck());

        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            String requester = context.getRequester();

            // 1. Tìm thông tin inv_header trong DB và kiểm tra các ràng buộc nội tại
            String headerSql = "SELECT id, code, status, trans_date, application, transaction, canceled FROM scm_inv_service.inv_header WHERE company_id = :companyId AND code IN (:codes)";
            List<Map<String, Object>> headers = jdbcTemplate.queryForList(headerSql, Map.of("companyId", companyId, "codes", codes));

            Map<String, Long> codeToHeaderId = new HashMap<>();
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
            Map<Long, List<String>> lotToGrCodes = new HashMap<>();
            if (!rollbackHeaderIds.isEmpty()) {
                String txSql = "SELECT id, lot_id, ref_header_code FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)";
                List<Map<String, Object>> txs = jdbcTemplate.queryForList(txSql, Map.of("companyId", companyId, "rollbackHeaderIds", rollbackHeaderIds));
                for (Map<String, Object> tx : txs) {
                    Long txId = getLong(tx, "id");
                    Long lotId = getLong(tx, "lot_id");
                    String grCode = getString(tx, "ref_header_code");
                    if (txId != null) {
                        rollbackTxIds.add(txId);
                    }
                    if (lotId != null && lotId > 0 && grCode != null) {
                        lotToGrCodes.computeIfAbsent(lotId, k -> new ArrayList<>()).add(grCode);
                    }
                }
            }

            // Chặn rollback nếu lot đã được bất kỳ phiếu xuất/điều chuyển nào tiêu thụ.
            Map<String, List<String>> grCodeToErrors = new HashMap<>();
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

                if (keepHeader) {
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
    public Map<String, Object> adjustGrData(RequestContext context, MigrateRequest.AdjustGrRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }

        String code = request.getCode();
        if (code == null || code.trim().isEmpty()) {
            throw new IllegalArgumentException("Voucher code is required");
        }

        List<MigrateRequest.AdjustGrRequest.AdjustItem> itemsVal = request.getItems();
        if (itemsVal == null || itemsVal.isEmpty()) {
            throw new IllegalArgumentException("Items list is required for adjustment");
        }

        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            String requester = context.getRequester();

            // 1. Query inv_header
            String headerSql = "SELECT ih.id, ih.code, ih.status, (SELECT it.site_id FROM scm_inv_service.inv_transaction it WHERE it.inv_header_id = ih.id LIMIT 1) AS site_id, ih.trans_date, ih.application FROM scm_inv_service.inv_header ih WHERE ih.company_id = :companyId AND ih.code = :code LIMIT 1";
            List<Map<String, Object>> headers = jdbcTemplate.queryForList(headerSql, Map.of("companyId", companyId, "code", code));
            if (headers.isEmpty()) {
                throw new IllegalArgumentException("Không tìm thấy phiếu inv_header với mã: " + code);
            }
            Map<String, Object> header = headers.getFirst();
            Long invHeaderId = getLong(header, "id");
            Integer status = getInteger(header, "status");
            Long siteId = getLong(header, "site_id");
            String application = getString(header, "application");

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

            List<MapSqlParameterSource> txUpdates = new ArrayList<>();
            List<MapSqlParameterSource> accUpdates = new ArrayList<>();
            List<MapSqlParameterSource> lotHistoryUpdates = new ArrayList<>();
            List<MapSqlParameterSource> lotTxUpdates = new ArrayList<>();
            List<MapSqlParameterSource> whHistoryUpdates = new ArrayList<>();
            List<MapSqlParameterSource> refUsageUpdates = new ArrayList<>();

            List<MapSqlParameterSource> poTxUpdates = new ArrayList<>();
            List<Long> poTxDeletions = new ArrayList<>();
            BigDecimal poTotalAmountDiff = BigDecimal.ZERO;
            String refHeaderCode = null;

            List<Long> txDeletions = new ArrayList<>();
            List<Long> accDeletions = new ArrayList<>();
            List<Long> lotHistoryDeletions = new ArrayList<>();
            List<Long> lotTxDeletions = new ArrayList<>();

            List<Long> whHistoryDeletions = new ArrayList<>();
            List<Long> refUsageDeletions = new ArrayList<>();

            Set<Long> affectedWhIds = new HashSet<>();
            Set<Long> affectedSiteIds = new HashSet<>();
            Set<Long> affectedLotIds = new HashSet<>();

            List<String> validationErrors = new ArrayList<>();
            BigDecimal totalAmountDiff = BigDecimal.ZERO;

            for (MigrateRequest.AdjustGrRequest.AdjustItem adjItem : itemsVal) {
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
                BigDecimal oldActualTotal = nvl(oldQty).multiply(nvl(oldActualCost));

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
                    totalAmountDiff = totalAmountDiff.subtract(nvl(oldTotal));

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

                    refUsageDeletions.add(finalTxId);

                    if ("scm_po_service".equalsIgnoreCase(application)) {
                        Long refId = getLong(tx, "ref_id");
                        String txRefHeaderCode = getString(tx, "ref_header_code");
                        if (refId != null && refId > 0) {
                            poTxDeletions.add(refId);
                        }
                        if (txRefHeaderCode != null) {
                            refHeaderCode = txRefHeaderCode;
                        }
                        poTotalAmountDiff = poTotalAmountDiff.subtract(oldActualTotal);
                    }
                } else {
                    BigDecimal newQty = adjItem.getNewQuantity() != null ? BigDecimal.valueOf(adjItem.getNewQuantity()) : oldQty;
                    BigDecimal newActualCost = adjItem.getNewUnitCost() != null
                            ? BigDecimal.valueOf(adjItem.getNewUnitCost()) : oldActualCost;

                    if (nvl(newQty).compareTo(BigDecimal.ZERO) <= 0) {
                        validationErrors.add("Số lượng mới phải lớn hơn 0 cho item " + finalItemId);
                        continue;
                    }

                    BigDecimal valuationUnitCost = MigrationPricingUtils.valuationUnitCost(
                            getString(tx, "pricing_method"), getBigDecimal(tx, "standard_cost"),
                            newActualCost, finalItemId);
                    BigDecimal actualTotal = nvl(newQty).multiply(nvl(newActualCost));
                    totalAmountDiff = totalAmountDiff.add(actualTotal.subtract(nvl(oldTotal)));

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

                    refUsageUpdates.add(new MapSqlParameterSource()
                            .addValue("invTransactionId", finalTxId)
                            .addValue("quantity", newQty)
                            .addValue("requester", requester));

                    if ("scm_po_service".equalsIgnoreCase(application)) {
                        Long refId = getLong(tx, "ref_id");
                        String txRefHeaderCode = getString(tx, "ref_header_code");
                        if (refId != null && refId > 0) {
                            poTxUpdates.add(new MapSqlParameterSource()
                                    .addValue("id", refId)
                                    .addValue("quantity", newQty)
                                    .addValue("unitCost", newActualCost)
                                    .addValue("totalAmount", actualTotal));
                        }
                        if (txRefHeaderCode != null) {
                            refHeaderCode = txRefHeaderCode;
                        }
                        poTotalAmountDiff = poTotalAmountDiff.add(actualTotal.subtract(oldActualTotal));
                    }
                }
            }

            if (!validationErrors.isEmpty()) {
                throw new RuntimeException("Lỗi xác thực khi điều chỉnh phiếu: " + validationErrors);
            }

            // Execute deletions
            if (!txDeletions.isEmpty()) {
                jdbcTemplate.update("DELETE FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND id IN (:ids)", Map.of("companyId", companyId, "ids", txDeletions));
            }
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
            if (!refUsageDeletions.isEmpty()) {
                jdbcTemplate.update("DELETE FROM " + poSchema + ".ref_usage WHERE company_id = :companyId AND target_trans_id IN (:ids)", Map.of("companyId", companyId, "ids", refUsageDeletions));
            }

            // Execute updates
            if (!txUpdates.isEmpty()) {
                String updateTxSql = "UPDATE scm_inv_service.inv_transaction SET quantity = :quantity, base_quantity = :quantity, unit_cost = :unitCost, standard_cost = :standardCost, total_amount = :totalAmount, update_by = :requester, modified_date = NOW() WHERE id = :id";
                safeBatchUpdate(updateTxSql, txUpdates);
            }

            if (!accUpdates.isEmpty()) {
                String updateAccSql = "UPDATE scm_inv_service.inv_accounting SET amount = :amount, update_by = :requester, modified_date = NOW() WHERE inv_transaction_id = :invTransactionId";
                safeBatchUpdate(updateAccSql, accUpdates);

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

            if (!refUsageUpdates.isEmpty()) {
                String updateRefUsageSql = "UPDATE " + poSchema + ".ref_usage SET quantity = :quantity, base_quantity = :quantity, update_by = :requester, modified_date = NOW() WHERE target_trans_id = :invTransactionId";
                safeBatchUpdate(updateRefUsageSql, refUsageUpdates);
            }

            if (totalAmountDiff.compareTo(BigDecimal.ZERO) != 0) {
                String updateHeaderSql = "UPDATE scm_inv_service.inv_header SET total_amount = total_amount + :diff, update_by = :requester, modified_date = NOW() WHERE id = :id";
                jdbcTemplate.update(updateHeaderSql, Map.of("diff", totalAmountDiff, "requester", requester, "id", invHeaderId));
            }

            Set<Long> affectedPoTxIds = new HashSet<>();
            if ("scm_po_service".equalsIgnoreCase(application)) {
                Set<Long> grTxIds = new HashSet<>();
                grTxIds.addAll(poTxDeletions);
                for (MapSqlParameterSource updateParams : poTxUpdates) {
                    grTxIds.add((Long) updateParams.getValue("id"));
                }
                if (!grTxIds.isEmpty()) {
                    String queryPoTxIdsSql = "SELECT DISTINCT ref_id FROM " + poSchema + ".gr_transaction WHERE company_id = :companyId AND id IN (:ids) AND ref_id IS NOT NULL";
                    List<Long> poTxIds = jdbcTemplate.queryForList(queryPoTxIdsSql, Map.of("companyId", companyId, "ids", grTxIds), Long.class);
                    affectedPoTxIds.addAll(poTxIds);
                }

                if (!poTxDeletions.isEmpty()) {
                    jdbcTemplate.update("DELETE FROM " + poSchema + ".gr_transaction WHERE company_id = :companyId AND id IN (:ids)",
                            Map.of("companyId", companyId, "ids", poTxDeletions));
                }
                if (!poTxUpdates.isEmpty()) {
                    String updatePoTxSql = "UPDATE " + poSchema + ".gr_transaction SET quantity = :quantity, unit_cost = :unitCost, final_unit_cost = :unitCost, total_amount = :totalAmount, total_amount_after_tax = :totalAmount, modified_date = NOW(), update_by = :requester WHERE id = :id";
                    safeBatchUpdate(updatePoTxSql, poTxUpdates);
                }
                if (poTotalAmountDiff.compareTo(BigDecimal.ZERO) != 0 && refHeaderCode != null) {
                    String updatePoHeaderSql = "UPDATE " + poSchema + ".gr_header SET total_amount = total_amount + :diff, total_amount_after_tax = total_amount_after_tax + :diff, modified_date = NOW(), update_by = :requester WHERE company_id = :companyId AND code = :code";
                    jdbcTemplate.update(updatePoHeaderSql, Map.of(
                            "diff", poTotalAmountDiff,
                            "requester", requester,
                            "companyId", companyId,
                            "code", refHeaderCode
                    ));
                }
            }

            // Direct update to item_site_history for the adjusted voucher and affected sites
            if (!affectedSiteIds.isEmpty()) {
                String sumTxSql = """
                        SELECT tx.inv_header_id, is_table.id AS item_site_id,
                               SUM(COALESCE(tx.base_quantity, tx.quantity)) AS total_qty,
                               SUM(%s) AS total_amount
                        FROM scm_inv_service.inv_transaction tx
                        JOIN scm_inv_service.item_site is_table ON tx.company_id = is_table.company_id
                            AND tx.site_id = is_table.site_id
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
                    String queryHist = "SELECT id, quantity, command FROM scm_inv_service.item_warehouse_history WHERE item_warehouse_id = :iwId AND status = 1 ORDER BY id ASC";
                    List<Map<String, Object>> whHists = jdbcTemplate.queryForList(queryHist, Map.of("iwId", iwId));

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

                    String updateWhSql = "UPDATE scm_inv_service.item_warehouse SET on_hand = :onHand, available = :available - allocated, update_by = :requester, modified_date = NOW() WHERE id = :id";
                    jdbcTemplate.update(updateWhSql, Map.of("onHand", runningOnHand, "available", runningAvailable, "requester", requester, "id", iwId));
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

            // 5.3 Recalculate Lot Master and Lot History running available balance
            if (!affectedLotIds.isEmpty()) {
                for (Long lotId : affectedLotIds) {
                    String lotHistQuery = "SELECT id, quantity, command, unit_cost, total_amount FROM scm_inv_service.lot_history WHERE lot_id = :lotId AND status = 1 ORDER BY id ASC";
                    List<Map<String, Object>> lotHists = jdbcTemplate.queryForList(lotHistQuery, Map.of("lotId", lotId));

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
                            WHERE id = :id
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
                            WHERE id = :id
                            """;

                    }
                    jdbcTemplate.update(updateLotMasterSql, lotMasterParams);
                }
            }

            if ("scm_po_service".equalsIgnoreCase(application)) {
                if (!affectedPoTxIds.isEmpty()) {
                    poReceivingBalanceService.syncFromPoTransactionIds(context, affectedPoTxIds);
                }
                poReceivingBalanceService.syncFromGrHeaderCodes(context, Set.of(code));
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
            result.put(itemSiteId, MigrationPricingUtils.requireStandardCost(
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
