
package com.xdp.inv.migrate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.dto.RequestContext;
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
 * 2. Xác thực lô hàng (nếu có) xem đã được tiêu thụ bởi các phiếu xuất/điều chuyển khác chưa (GI, TRN, ADJ).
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

        StringBuilder sql = new StringBuilder(
            "SELECT DISTINCT ih.id AS header_id, ih.code AS header_code, ih.transaction AS header_transaction, " +
            "ih.status AS header_status, ih.trans_date AS header_trans_date, " +
            "lt.lot_id, lm.code AS lot_code, item.code AS item_code, lm.item_id " +
            "FROM scm_inv_service.inv_header ih " +
            "JOIN scm_inv_service.inv_transaction it ON ih.id = it.inv_header_id " +
            "JOIN scm_inv_service.lot_transaction lt ON it.id = lt.inv_transaction_id " +
            "JOIN scm_inv_service.lot_master lm ON lt.lot_id = lm.id " +
            "LEFT JOIN scm_inv_service.item item ON item.id = lm.item_id " +
            "WHERE ih.company_id = :companyId " +
            "AND ih.transaction IN ('GI', 'ADJ', 'ADJ-IN', 'ADJ-OUT', 'TRN') " +
            "AND ih.status IN (1, 2)"
        );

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
            String txSql = "SELECT id, item_id, warehouse_id, quantity, unit_cost, total_amount, lot_id, ref_id, ref_header_code FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId";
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

                // Check lot usage before adjusting or deleting
                if (lotId != null && lotId > 0) {
                    var lotCheckSql = """
                            SELECT lt.lot_id, lm.code as lot_code, ih.code as doc_code, ih.transaction as doc_type,
                                   it.item_id, it.site_id, it.warehouse_id, it.location_id, it.quantity, it.unit
                            FROM scm_inv_service.lot_transaction lt
                            JOIN scm_inv_service.inv_transaction it ON lt.inv_transaction_id = it.id
                            JOIN scm_inv_service.inv_header ih ON it.inv_header_id = ih.id
                            JOIN scm_inv_service.lot_master lm ON lt.lot_id = lm.id
                            WHERE lt.company_id = :companyId
                              AND lt.lot_id = :lotId
                              AND ih.status IN (1, 2)
                              AND ih.transaction IN ('GI', 'TRN', 'ADJ', 'ADJ-IN', 'ADJ-OUT')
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
                        poTotalAmountDiff = poTotalAmountDiff.subtract(nvl(oldTotal));
                    }
                } else {
                    BigDecimal newQty = adjItem.getNewQuantity() != null ? BigDecimal.valueOf(adjItem.getNewQuantity()) : oldQty;
                    BigDecimal newCost = adjItem.getNewUnitCost() != null ? BigDecimal.valueOf(adjItem.getNewUnitCost()) : oldCost;

                    if (nvl(newQty).compareTo(BigDecimal.ZERO) <= 0) {
                        validationErrors.add("Số lượng mới phải lớn hơn 0 cho item " + finalItemId);
                        continue;
                    }

                    BigDecimal newTotal = nvl(newQty).multiply(nvl(newCost));
                    totalAmountDiff = totalAmountDiff.add(newTotal.subtract(nvl(oldTotal)));

                    txUpdates.add(new MapSqlParameterSource()
                            .addValue("id", finalTxId)
                            .addValue("quantity", newQty)
                            .addValue("unitCost", newCost)
                            .addValue("totalAmount", newTotal)
                            .addValue("requester", requester));

                    accUpdates.add(new MapSqlParameterSource()
                            .addValue("invTransactionId", finalTxId)
                            .addValue("amount", newTotal)
                            .addValue("requester", requester));

                    if (lotId != null && lotId > 0) {
                        lotHistoryUpdates.add(new MapSqlParameterSource()
                                .addValue("invTransactionId", finalTxId)
                                .addValue("quantity", newQty)
                                .addValue("unitCost", newCost)
                                .addValue("totalAmount", newTotal)
                                .addValue("requester", requester));

                        lotTxUpdates.add(new MapSqlParameterSource()
                                .addValue("invTransactionId", finalTxId)
                                .addValue("quantity", newQty)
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
                                    .addValue("unitCost", newCost)
                                    .addValue("totalAmount", newTotal));
                        }
                        if (txRefHeaderCode != null) {
                            refHeaderCode = txRefHeaderCode;
                        }
                        poTotalAmountDiff = poTotalAmountDiff.add(newTotal.subtract(nvl(oldTotal)));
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
                String updateTxSql = "UPDATE scm_inv_service.inv_transaction SET quantity = :quantity, unit_cost = :unitCost, total_amount = :totalAmount, update_by = :requester, modified_date = NOW() WHERE id = :id";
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
                String updateLotTxSql = "UPDATE scm_inv_service.lot_transaction SET quantity = :quantity, update_by = :requester, modified_date = NOW() WHERE inv_transaction_id = :invTransactionId";
                safeBatchUpdate(updateLotTxSql, lotTxUpdates);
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
                               SUM(tx.total_amount) AS total_amount
                        FROM scm_inv_service.inv_transaction tx
                        JOIN scm_inv_service.item_site is_table ON tx.company_id = is_table.company_id
                            AND tx.site_id = is_table.site_id
                            AND tx.item_id = is_table.item_id
                            AND (LOWER(COALESCE(tx.base_unit, tx.unit)) = LOWER(is_table.unit) OR (COALESCE(tx.base_unit, tx.unit) IS NULL AND is_table.unit IS NULL))
                        WHERE tx.company_id = :companyId AND tx.status = 1 AND tx.inv_header_id = :invHeaderId AND is_table.id IN (:siteIds)
                        GROUP BY tx.inv_header_id, is_table.id
                        """;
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
                               SUM(tx.total_amount) AS total_amount
                        FROM scm_inv_service.inv_transaction tx
                        JOIN scm_inv_service.item_site is_table ON tx.company_id = is_table.company_id
                            AND tx.site_id = is_table.site_id
                            AND tx.item_id = is_table.item_id
                            AND (LOWER(COALESCE(tx.base_unit, tx.unit)) = LOWER(is_table.unit) OR (COALESCE(tx.base_unit, tx.unit) IS NULL AND is_table.unit IS NULL))
                        WHERE tx.company_id = :companyId AND tx.status = 1 AND is_table.id IN (:siteIds)
                        GROUP BY tx.inv_header_id, is_table.id
                        """;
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
                        SELECT id, item_site_id, inv_header_id, quantity, command
                        FROM scm_inv_service.item_site_history
                        WHERE company_id = :companyId AND item_site_id IN (:siteIds) AND status = 1
                        ORDER BY item_site_id, id ASC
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

                for (Long siteIdKey : affectedSiteIds) {
                    List<Map<String, Object>> rows = historyMap.getOrDefault(siteIdKey, Collections.emptyList());

                    BigDecimal available = BigDecimal.ZERO;
                    BigDecimal averageCost = BigDecimal.ZERO;
                    BigDecimal lastCost = BigDecimal.ZERO;
                    BigDecimal standardCost = BigDecimal.ZERO;

                    for (Map<String, Object> row : rows) {
                        Long histId = getLong(row, "id");
                        Long headerId = getLong(row, "inv_header_id");
                        BigDecimal qty = getBigDecimal(row, "quantity");
                        String cmd = getString(row, "command");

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

                        if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                            BigDecimal oldAvailable = available;
                            BigDecimal oldAmount = oldAvailable.multiply(averageCost);
                            available = available.add(q);
                            if (available.compareTo(BigDecimal.ZERO) > 0) {
                                averageCost = (oldAmount.add(q.multiply(c))).divide(available, java.math.MathContext.DECIMAL128);
                            } else {
                                averageCost = c;
                            }
                            lastCost = c;
                            standardCost = c;
                        } else {
                            available = available.subtract(q);
                        }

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
