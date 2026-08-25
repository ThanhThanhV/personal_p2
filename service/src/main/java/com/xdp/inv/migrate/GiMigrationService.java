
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

import com.xdp.inv.handler.transaction.gi.GITransactionHandler;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.model.InvHeader;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;

/**
 * Dịch vụ rollback lịch sử cho phiếu xuất kho (GI) đã phê duyệt.
 *
 * Nghiệp vụ chính:
 * 1. Nhận yêu cầu hủy lịch sử kho của phiếu xuất GI (inv_header, status = 1) đã đồng bộ.
 * 2. Thu thập danh sách item_warehouse_id, item_site_id, và lot_master_id chịu ảnh hưởng trước khi xóa.
 * 3. Tiến hành XÓA các bản ghi lịch sử tương ứng của phiếu xuất trong các bảng:
 *    - item_warehouse_history
 *    - item_site_history
 *    - lot_history
 * 4. GIỮ NGUYÊN các bảng gốc: inv_header, inv_transaction, lot_transaction, inv_accounting.
 * 5. Chạy lại tuần tự lũy kế (Sequential Recalculation) từ lịch sử còn lại (id ASC):
 *    - item_warehouse_history & item_warehouse: Tính lại running available, running on-hand và old_data cho tất cả các phiếu liên quan phía sau.
 *      (Do bản ghi trừ kho của GI đã bị xóa, số lượng xuất sẽ tự động được hoàn lại/cộng ngược vào tồn khả dụng và tồn thực tế của các dòng sau).
 *    - item_site_history & item_site: Tính lại tồn lũy kế khả dụng tại site cho các phiếu phía sau và cập nhật master.
 *    - lot_history & lot_master: Tính lại tồn khả dụng lũy kế của lô và cập nhật tồn khả dụng/tổng số lượng lô của master.
 *
 * Concurrency: Sử dụng ReentrantLock (syncLock) để đảm bảo tuần tự hóa các tiến trình sửa kho.
 * Transaction: Toàn bộ quá trình xóa và tính toán lại được bao bọc trong Database Transaction.
 */
@Slf4j
@Service
public class GiMigrationService {

    private static final String CMD_INCREASE = "INCREASE";
    // MANUAL_SPECIFIC_COST: total_amount là giá xuất thủ công; WAC phải dùng giá trị gốc của lô.
    static final String WAC_TRANSACTION_AMOUNT_SQL = "CASE WHEN COALESCE(tx.pricing_method, '') = 'MANUAL_SPECIFIC_COST' "
            + "THEN COALESCE(tx.total_amount, 0) - COALESCE(tx.cost_variance_amount, 0) "
            + "ELSE COALESCE(tx.total_amount, 0) END";
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ReentrantLock syncLock = new ReentrantLock();
    private final PoReceivingBalanceService poReceivingBalanceService;

    @Value("${migrate.po-schema:scm_po_service}")
    private String poSchema;

    @Autowired
    private GITransactionHandler giTransactionHandler;
    @Autowired
    private InvHeaderRepo invHeaderRepo;
    @Autowired
    private InvTransactionService invTransactionService;

    private static final Set<String> PERMITTED_KEYS = Set.of(
            "zimji", "hieuboy", "hieuboyfc", "vip.hieuboy", "hieutocdai"
    );

    @Autowired
    public GiMigrationService(NamedParameterJdbcTemplate jdbcTemplate, PoReceivingBalanceService poReceivingBalanceService) {
        this.jdbcTemplate = jdbcTemplate;
        this.poReceivingBalanceService = poReceivingBalanceService;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rollbackGi(RequestContext context, MigrateRequest.RollbackGiRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }

        String key = request.getKey();
        if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
            throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
        }

        String code = request.getCode();
        if (code == null || code.trim().isEmpty()) {
            throw new IllegalArgumentException("Voucher code is required");
        }

        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            String requester = context.getRequester();

            // 1. Check inv_header
            String headerSql = "SELECT id, code, transaction, status FROM scm_inv_service.inv_header WHERE company_id = :companyId AND code = :code LIMIT 1";
            List<Map<String, Object>> headers = jdbcTemplate.queryForList(headerSql, Map.of("companyId", companyId, "code", code));
            if (headers.isEmpty()) {
                throw new IllegalArgumentException("Không tìm thấy phiếu inv_header với mã: " + code);
            }
            Map<String, Object> header = headers.getFirst();
            Long invHeaderId = getLong(header, "id");
            String transactionType = getString(header, "transaction");
            Integer status = getInteger(header, "status");

            if (!"GI".equalsIgnoreCase(transactionType)) {
                throw new IllegalArgumentException("Chỉ cho phép rollback phiếu xuất kho (GI). Loại phiếu hiện tại: " + transactionType);
            }

            if (status != 1) {
                throw new IllegalArgumentException("Phiếu xuất kho phải ở trạng thái đã phê duyệt (status = 1) để thực hiện rollback lịch sử. Trạng thái hiện tại: " + status);
            }

            // 2. Collect affected entities from history tables before deletion
            // 2.1 Affected item_warehouse_id
            String whQuery = "SELECT DISTINCT item_warehouse_id FROM scm_inv_service.item_warehouse_history WHERE company_id = :companyId AND inv_header_id = :invHeaderId";
            List<Long> affectedWhIds = jdbcTemplate.queryForList(whQuery, Map.of("companyId", companyId, "invHeaderId", invHeaderId), Long.class);

            // 2.2 Affected item_site_id
            String siteQuery = "SELECT DISTINCT item_site_id FROM scm_inv_service.item_site_history WHERE company_id = :companyId AND inv_header_id = :invHeaderId";
            List<Long> affectedSiteIds = jdbcTemplate.queryForList(siteQuery, Map.of("companyId", companyId, "invHeaderId", invHeaderId), Long.class);

            // 2.3 Affected lot_master_id
            String lotQuery = "SELECT DISTINCT lot_id FROM scm_inv_service.lot_history WHERE company_id = :companyId AND inv_header_id = :invHeaderId";
            List<Long> affectedLotIds = jdbcTemplate.queryForList(lotQuery, Map.of("companyId", companyId, "invHeaderId", invHeaderId), Long.class);

            String affectedGrSql = "SELECT DISTINCT source_code FROM " + poSchema + ".ref_usage WHERE company_id = :companyId AND target_trans_id IN (SELECT id FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId)";
            List<String> affectedGrCodes = jdbcTemplate.queryForList(affectedGrSql,
                    Map.of("companyId", companyId, "invHeaderId", invHeaderId), String.class);

            if (Boolean.TRUE.equals(request.getCheck())) {
                Map<String, Object> preview = new LinkedHashMap<>();
                preview.put("status", "success");
                preview.put("checkOnly", true);
                preview.put("invHeaderId", invHeaderId);
                preview.put("code", code);
                preview.put("currentStatus", status);
                preview.put("targetStatus", 5);
                preview.put("affectedWarehouseIds", affectedWhIds);
                preview.put("affectedItemSiteIds", affectedSiteIds);
                preview.put("affectedLotIds", affectedLotIds);
                preview.put("affectedGrCodes", affectedGrCodes);
                preview.put("historyRowsExist", !affectedWhIds.isEmpty() || !affectedSiteIds.isEmpty() || !affectedLotIds.isEmpty());
                preview.put("keptTables", List.of("inv_header", "inv_transaction", "lot_transaction", "inv_accounting"));
                preview.put("deletedData", List.of("item_warehouse_history", "item_site_history", "lot_history", poSchema + ".ref_usage"));
                preview.put("message", "GI rollback validation completed; no database data was changed.");
                return preview;
            }

            // 3. Delete history records for this voucher
            Map<String, Object> deleteParams = Map.of("companyId", companyId, "invHeaderId", invHeaderId);
            jdbcTemplate.update("DELETE FROM scm_inv_service.item_warehouse_history WHERE company_id = :companyId AND inv_header_id = :invHeaderId", deleteParams);
            jdbcTemplate.update("DELETE FROM scm_inv_service.item_site_history WHERE company_id = :companyId AND inv_header_id = :invHeaderId", deleteParams);
            jdbcTemplate.update("DELETE FROM scm_inv_service.lot_history WHERE company_id = :companyId AND inv_header_id = :invHeaderId", deleteParams);

            // 3.5 Query and delete reference usages in PO's ref_usage
            jdbcTemplate.update("DELETE FROM " + poSchema + ".ref_usage WHERE company_id = :companyId AND target_trans_id IN (SELECT id FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId)", Map.of("companyId", companyId, "invHeaderId", invHeaderId));

            // Update statuses of the voucher records to 5/1/5 so they can be re-approved later
            Map<String, Object> updateStatusParams = Map.of("companyId", companyId, "invHeaderId", invHeaderId, "requester", requester);
            jdbcTemplate.update("UPDATE scm_inv_service.inv_header SET status = 5, update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND id = :invHeaderId", updateStatusParams);
            jdbcTemplate.update("UPDATE scm_inv_service.inv_transaction SET status = 1, update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND inv_header_id = :invHeaderId", updateStatusParams);
            jdbcTemplate.update("UPDATE scm_inv_service.lot_transaction SET status = 5, update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND inv_transaction_id IN (SELECT id FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId)", updateStatusParams);
            jdbcTemplate.update("UPDATE scm_inv_service.inv_accounting SET status = 5, update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND inv_transaction_id IN (SELECT id FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId)", updateStatusParams);

            log.info("Deleted history logs and set status to 5/1/5/5 of GI voucher {} for company {}", code, companyId);

            // 4. Sequential Recalculations (Same as Adjustment Service)

            // 4.1 Recalculate Item Warehouse running balances & update Master (Batch)
            if (!affectedWhIds.isEmpty()) {
                String queryHist = "SELECT h.id, h.item_warehouse_id, h.quantity, h.command "
                        + "FROM scm_inv_service.item_warehouse_history h "
                        + "LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id "
                        + "WHERE h.item_warehouse_id IN (:iwIds) AND h.status = 1 "
                        + "ORDER BY h.item_warehouse_id, COALESCE(ih.trans_date,h.trans_date,h.create_date), h.create_date, h.id";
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

            // 4.2 Recalculate Item Site Average Cost & update Master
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
                        SELECT h.id, h.item_site_id, h.inv_header_id, h.quantity, h.command,
                               ih.transaction AS header_transaction,ih.trans_type AS header_trans_type
                        FROM scm_inv_service.item_site_history h
                        LEFT JOIN scm_inv_service.inv_header ih
                          ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
                        WHERE h.company_id = :companyId AND h.item_site_id IN (:siteIds) AND h.status = 1
                        ORDER BY h.item_site_id, COALESCE(ih.trans_date,h.trans_date,h.create_date), h.create_date, h.id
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

            // 4.3 Recalculate Lot Master running balances & update Master (Batch)
            if (!affectedLotIds.isEmpty()) {
                String lotHistQuery = "SELECT h.id, h.lot_id, h.quantity, h.command, h.unit_cost, h.total_amount "
                        + "FROM scm_inv_service.lot_history h "
                        + "LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id=h.company_id AND ih.id=h.inv_header_id "
                        + "WHERE h.lot_id IN (:lotIds) AND h.status = 1 "
                        + "ORDER BY h.lot_id, COALESCE(ih.trans_date,h.trans_date,h.create_date), h.create_date, h.id";
                List<Map<String, Object>> lotHists = jdbcTemplate.queryForList(lotHistQuery, Map.of("lotIds", affectedLotIds));

                Map<Long, List<Map<String, Object>>> lotHistMap = new LinkedHashMap<>();
                for (Map<String, Object> hist : lotHists) {
                    Long lotId = getLong(hist, "lot_id");
                    if (lotId != null) {
                        lotHistMap.computeIfAbsent(lotId, k -> new ArrayList<>()).add(hist);
                    }
                }

                List<MapSqlParameterSource> lotHistUpdatesBatch = new ArrayList<>();
                List<MapSqlParameterSource> lotMasterUpdatesBatch = new ArrayList<>();

                for (Long lotId : affectedLotIds) {
                    List<Map<String, Object>> rows = lotHistMap.getOrDefault(lotId, Collections.emptyList());

                    BigDecimal runningAvailable = BigDecimal.ZERO;
                    BigDecimal totalQty = BigDecimal.ZERO;
                    BigDecimal creationCost = null;

                    for (Map<String, Object> hist : rows) {
                        Long histId = getLong(hist, "id");
                        BigDecimal qty = getBigDecimal(hist, "quantity");
                        String cmd = getString(hist, "command");

                        BigDecimal q = nvl(qty);
                        if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                            runningAvailable = runningAvailable.add(q);
                            totalQty = totalQty.add(q);

                            if (creationCost == null) {
                                creationCost = getBigDecimal(hist, "unit_cost");
                            }
                        } else {
                            runningAvailable = runningAvailable.subtract(q);
                            totalQty = totalQty.subtract(q);
                        }

                        lotHistUpdatesBatch.add(new MapSqlParameterSource()
                                .addValue("id", histId)
                                .addValue("available", runningAvailable));
                    }

                    MapSqlParameterSource lotMasterParam = new MapSqlParameterSource()
                            .addValue("id", lotId)
                            .addValue("quantity", totalQty)
                            .addValue("available", runningAvailable)
                            .addValue("requester", requester);

                    if (creationCost != null) {
                        lotMasterParam.addValue("unitCost", creationCost);
                        lotMasterParam.addValue("totalAmount", runningAvailable.multiply(creationCost));
                    }
                    lotMasterUpdatesBatch.add(lotMasterParam);
                }

                if (!lotHistUpdatesBatch.isEmpty()) {
                    String updateLotHistRunSql = "UPDATE scm_inv_service.lot_history SET available = :available, modified_date = NOW() WHERE id = :id";
                    safeBatchUpdate(updateLotHistRunSql, lotHistUpdatesBatch);
                }

                if (!lotMasterUpdatesBatch.isEmpty()) {
                    List<MapSqlParameterSource> updatesWithCost = new ArrayList<>();
                    List<MapSqlParameterSource> updatesWithoutCost = new ArrayList<>();
                    for (MapSqlParameterSource param : lotMasterUpdatesBatch) {
                        if (param.hasValue("unitCost")) {
                            updatesWithCost.add(param);
                        } else {
                            updatesWithoutCost.add(param);
                        }
                    }

                    if (!updatesWithCost.isEmpty()) {
                        String updateLotMasterWithCostSql = """
                            UPDATE scm_inv_service.lot_master
                            SET quantity = :quantity,
                                available = :available,
                                unit_cost = :unitCost,
                                total_amount = :totalAmount,
                                update_by = :requester,
                                modified_date = NOW()
                            WHERE id = :id
                            """;
                        safeBatchUpdate(updateLotMasterWithCostSql, updatesWithCost);
                    }
                    if (!updatesWithoutCost.isEmpty()) {
                        String updateLotMasterWithoutCostSql = """
                            UPDATE scm_inv_service.lot_master
                            SET quantity = :quantity,
                                available = :available,
                                update_by = :requester,
                                modified_date = NOW()
                            WHERE id = :id
                            """;
                        safeBatchUpdate(updateLotMasterWithoutCostSql, updatesWithoutCost);
                    }
                }
            }

            if (affectedGrCodes != null && !affectedGrCodes.isEmpty()) {
                poReceivingBalanceService.syncFromGrHeaderCodes(context, new HashSet<>(affectedGrCodes));
            }

            Map<String, Object> result = new HashMap<>();
            result.put("status", "success");
            result.put("checkOnly", false);
            result.put("invHeaderId", invHeaderId);
            result.put("targetStatus", 5);
            result.put("readyForRegenerationOrApproval", true);
            result.put("message", "Rolled back GI voucher " + code + " successfully. History deleted and inventory restored.");
            result.put("affectedWarehousesCount", affectedWhIds.size());
            result.put("affectedSitesCount", affectedSiteIds.size());
            result.put("affectedLotsCount", affectedLotIds.size());
            return result;

        } finally {
            syncLock.unlock();
        }
    }

    private void sanitizeInstantParams(MapSqlParameterSource paramSource) {
        if (paramSource == null) return;
        for (String paramName : paramSource.getValues().keySet()) {
            Object value = paramSource.getValue(paramName);
            if (value instanceof java.time.Instant instant) {
                paramSource.addValue(paramName, java.sql.Timestamp.from(instant));
            }
        }
    }

    private void safeBatchUpdate(String sql, List<MapSqlParameterSource> parameterSources) {
        if (parameterSources.isEmpty()) return;
        for (MapSqlParameterSource paramSource : parameterSources) {
            sanitizeInstantParams(paramSource);
        }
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

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> deleteGi(RequestContext context, MigrateRequest.DeleteGiRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }

        String key = request.getKey();
        if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
            throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
        }

        String code = request.getCode();
        if (code == null || code.trim().isEmpty()) {
            throw new IllegalArgumentException("Voucher code is required");
        }

        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            String requester = context.getRequester();

            // 1. Get header
            String headerSql = "SELECT id, code, transaction, status FROM scm_inv_service.inv_header WHERE company_id = :companyId AND code = :code LIMIT 1";
            List<Map<String, Object>> headers = jdbcTemplate.queryForList(headerSql, Map.of("companyId", companyId, "code", code));
            if (headers.isEmpty()) {
                throw new IllegalArgumentException("Không tìm thấy phiếu inv_header với mã: " + code);
            }
            Map<String, Object> header = headers.getFirst();
            Long invHeaderId = getLong(header, "id");
            String transactionType = getString(header, "transaction");
            Integer status = getInteger(header, "status");

            if (!"GI".equalsIgnoreCase(transactionType)) {
                throw new IllegalArgumentException("Chỉ cho phép xóa phiếu xuất kho (GI). Loại phiếu hiện tại: " + transactionType);
            }

            if (status == 1) {
                throw new IllegalArgumentException("Không được xóa phiếu xuất kho ở trạng thái đã phê duyệt (status = 1).");
            }
            if (status != 2 && status != 3 && status != 4 && status != 5) {
                throw new IllegalArgumentException("Trạng thái phiếu không hợp lệ để xóa: " + status);
            }

            // 2. Fetch affected GR codes from ref_usage (if any) before deleting
            String affectedGrSql = "SELECT DISTINCT source_code FROM " + poSchema + ".ref_usage WHERE company_id = :companyId AND target_trans_id IN (SELECT id FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId)";
            List<String> affectedGrCodes = jdbcTemplate.queryForList(affectedGrSql, Map.of("companyId", companyId, "invHeaderId", invHeaderId), String.class);

            // 3. Revert allocation if status == 2 (Pending)
            if (status == 2) {
                String allocSql = "SELECT id, item_warehouse_id, reserved_quantity, remaining_quantity, state FROM scm_inv_service.item_warehouse_allocation WHERE company_id = :companyId AND header_id = :headerId AND type = 'GI'";
                List<Map<String, Object>> allocations = jdbcTemplate.queryForList(allocSql, Map.of("companyId", companyId, "headerId", invHeaderId));

                Map<Long, Map<String, Object>> iwCache = new HashMap<>();
                Set<Long> modifiedIwIds = new HashSet<>();

                for (Map<String, Object> alloc : allocations) {
                    String state = getString(alloc, "state");
                    if ("HOLD".equalsIgnoreCase(state) || "CONFIRMED".equalsIgnoreCase(state)) {
                        Long iwId = getLong(alloc, "item_warehouse_id");
                        BigDecimal reservedQty = getBigDecimal(alloc, "reserved_quantity");
                        BigDecimal q = nvl(reservedQty);

                        if (iwId != null && q.compareTo(BigDecimal.ZERO) > 0) {
                            Map<String, Object> iw = getOrLoadItemWarehouse(companyId, iwId, iwCache);
                            if (iw != null) {
                                BigDecimal oldAllocatedGi = getBigDecimal(iw, "allocated_gi");
                                BigDecimal oldAllocated = getBigDecimal(iw, "allocated");
                                BigDecimal onHand = getBigDecimal(iw, "on_hand");

                                BigDecimal newAllocatedGi = nvl(oldAllocatedGi).subtract(q);
                                if (newAllocatedGi.compareTo(BigDecimal.ZERO) < 0) {
                                    newAllocatedGi = BigDecimal.ZERO;
                                }
                                BigDecimal newAllocated = nvl(oldAllocated).subtract(q);
                                if (newAllocated.compareTo(BigDecimal.ZERO) < 0) {
                                    newAllocated = BigDecimal.ZERO;
                                }
                                BigDecimal newAvailable = nvl(onHand).subtract(newAllocated);

                                iw.put("allocated_gi", newAllocatedGi);
                                iw.put("allocated", newAllocated);
                                iw.put("available", newAvailable);
                                modifiedIwIds.add(iwId);
                            }
                        }
                    }
                }

                // Batch update item_warehouse
                if (!modifiedIwIds.isEmpty()) {
                    List<MapSqlParameterSource> iwBatchUpdates = new ArrayList<>();
                    for (Long iwId : modifiedIwIds) {
                        Map<String, Object> iw = iwCache.get(iwId);
                        iwBatchUpdates.add(new MapSqlParameterSource()
                                .addValue("id", iwId)
                                .addValue("allocatedGi", getBigDecimal(iw, "allocated_gi"))
                                .addValue("allocated", getBigDecimal(iw, "allocated"))
                                .addValue("available", getBigDecimal(iw, "available"))
                                .addValue("requester", requester));
                    }
                    String updateIwSql = "UPDATE scm_inv_service.item_warehouse SET allocated_gi = :allocatedGi, allocated = :allocated, available = :available, update_by = :requester, modified_date = NOW() WHERE id = :id";
                    safeBatchUpdate(updateIwSql, iwBatchUpdates);
                }
            }

            // 4. Perform deletions
            Map<String, Object> params = Map.of("companyId", companyId, "invHeaderId", invHeaderId);
            
            // Delete ref_usage
            jdbcTemplate.update("DELETE FROM " + poSchema + ".ref_usage WHERE company_id = :companyId AND target_trans_id IN (SELECT id FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId)", params);

            // Delete item_warehouse_allocation (required for 2, 3, 4)
            jdbcTemplate.update("DELETE FROM scm_inv_service.item_warehouse_allocation WHERE company_id = :companyId AND header_id = :invHeaderId AND type = 'GI'", params);

            // Delete accounting, lot_transaction, inv_transaction, inv_header
            jdbcTemplate.update("DELETE FROM scm_inv_service.inv_accounting WHERE company_id = :companyId AND inv_transaction_id IN (SELECT id FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId)", params);
            jdbcTemplate.update("DELETE FROM scm_inv_service.lot_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId", params);
            jdbcTemplate.update("DELETE FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId", params);
            jdbcTemplate.update("DELETE FROM scm_inv_service.inv_header WHERE company_id = :companyId AND id = :invHeaderId", params);

            // 5. Sync PO if any ref_usages were deleted
            if (affectedGrCodes != null && !affectedGrCodes.isEmpty()) {
                poReceivingBalanceService.syncFromGrHeaderCodes(context, new HashSet<>(affectedGrCodes));
            }

            Map<String, Object> result = new HashMap<>();
            result.put("status", "success");
            result.put("message", "Xóa thành công phiếu xuất GI: " + code);
            return result;
        } finally {
            syncLock.unlock();
        }
    }

    private Map<String, Object> getOrLoadItemWarehouse(Long companyId, Long iwId, Map<Long, Map<String, Object>> iwCache) {
        if (iwCache.containsKey(iwId)) {
            return iwCache.get(iwId);
        }
        String sql = "SELECT id, on_hand, allocated, allocated_so, allocated_gi, available FROM scm_inv_service.item_warehouse WHERE company_id = :companyId AND id = :id";
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, Map.of("companyId", companyId, "id", iwId));
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> iw = new HashMap<>(rows.getFirst());
        iwCache.put(iwId, iw);
        return iw;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> adjustGiData(RequestContext context, MigrateRequest.AdjustGiRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }

        String key = request.getKey();
        if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
            throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
        }

        String code = request.getCode();
        if (code == null || code.trim().isEmpty()) {
            throw new IllegalArgumentException("Voucher code is required");
        }

        List<MigrateRequest.AdjustGiRequest.AdjustGiItem> itemsVal = request.getItems();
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

            if (status != 1 && status != 2 && status != 3 && status != 4 && status != 5) {
                throw new IllegalArgumentException("Trạng thái phiếu không hợp lệ để điều chỉnh: " + status);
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

            // 3. Query all allocations for this header
            String allocSql = "SELECT id, transaction_id, item_warehouse_id, reserved_quantity, remaining_quantity, executed_quantity, state FROM scm_inv_service.item_warehouse_allocation WHERE company_id = :companyId AND header_id = :headerId AND type = 'GI'";
            List<Map<String, Object>> existingAllocs = jdbcTemplate.queryForList(allocSql, Map.of("companyId", companyId, "headerId", invHeaderId));
            Map<Long, Map<String, Object>> allocMap = new HashMap<>();
            for (Map<String, Object> alloc : existingAllocs) {
                Long txId = getLong(alloc, "transaction_id");
                if (txId != null) {
                    allocMap.put(txId, alloc);
                }
            }

            List<MapSqlParameterSource> txUpdates = new ArrayList<>();
            List<MapSqlParameterSource> accUpdates = new ArrayList<>();
            List<MapSqlParameterSource> lotHistoryUpdates = new ArrayList<>();
            List<MapSqlParameterSource> lotTxUpdates = new ArrayList<>();
            List<MapSqlParameterSource> whHistoryUpdates = new ArrayList<>();
            List<MapSqlParameterSource> refUsageUpdates = new ArrayList<>();
            List<MapSqlParameterSource> allocationUpdates = new ArrayList<>();

            List<Long> txDeletions = new ArrayList<>();
            List<Long> accDeletions = new ArrayList<>();
            List<Long> lotHistoryDeletions = new ArrayList<>();
            List<Long> lotTxDeletions = new ArrayList<>();
            List<Long> whHistoryDeletions = new ArrayList<>();
            List<Long> refUsageDeletions = new ArrayList<>();
            List<Long> allocationDeletions = new ArrayList<>();

            Set<Long> affectedWhIds = new HashSet<>();
            Set<Long> affectedSiteIds = new HashSet<>();
            Set<Long> affectedLotIds = new HashSet<>();
            Set<String> affectedGrCodes = new HashSet<>();

            Map<Long, Map<String, Object>> iwCache = new HashMap<>();
            Set<Long> modifiedIwIds = new HashSet<>();

            List<String> validationErrors = new ArrayList<>();
            BigDecimal totalAmountDiff = BigDecimal.ZERO;

            for (MigrateRequest.AdjustGiRequest.AdjustGiItem adjItem : itemsVal) {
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
                Long oldLotId = getLong(tx, "lot_id");
                BigDecimal oldQty = getBigDecimal(tx, "quantity");
                BigDecimal oldCost = getBigDecimal(tx, "unit_cost");
                BigDecimal oldTotal = getBigDecimal(tx, "total_amount");
                BigDecimal oldActualCost = getBigDecimal(tx, "actual_unit_cost");

                // Get reference usage codes before deleting/updating
                String refUsageSql = "SELECT DISTINCT source_code FROM " + poSchema + ".ref_usage WHERE company_id = :companyId AND target_trans_id = :txId";
                List<String> grCodes = jdbcTemplate.queryForList(refUsageSql, Map.of("companyId", companyId, "txId", finalTxId), String.class);
                affectedGrCodes.addAll(grCodes);

                if (isDelete) {
                    totalAmountDiff = totalAmountDiff.subtract(nvl(oldTotal));

                    txDeletions.add(finalTxId);
                    accDeletions.add(finalTxId);

                    if (oldLotId != null && oldLotId > 0) {
                        lotHistoryDeletions.add(finalTxId);
                        lotTxDeletions.add(finalTxId);
                        affectedLotIds.add(oldLotId);
                    }

                    if (status == 1) {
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
                    }

                    refUsageDeletions.add(finalTxId);

                    Map<String, Object> alloc = allocMap.get(finalTxId);
                    if (alloc != null) {
                        Long allocId = getLong(alloc, "id");
                        allocationDeletions.add(allocId);

                        if (status == 2) {
                            String allocState = getString(alloc, "state");
                            if ("HOLD".equalsIgnoreCase(allocState) || "CONFIRMED".equalsIgnoreCase(allocState)) {
                                Long iwId = getLong(alloc, "item_warehouse_id");
                                if (iwId != null && nvl(oldQty).compareTo(BigDecimal.ZERO) > 0) {
                                    Map<String, Object> iw = getOrLoadItemWarehouse(companyId, iwId, iwCache);
                                    if (iw != null) {
                                        BigDecimal oldAllocatedGi = getBigDecimal(iw, "allocated_gi");
                                        BigDecimal oldAllocated = getBigDecimal(iw, "allocated");
                                        BigDecimal onHand = getBigDecimal(iw, "on_hand");

                                        BigDecimal newAllocatedGi = nvl(oldAllocatedGi).subtract(nvl(oldQty));
                                        if (newAllocatedGi.compareTo(BigDecimal.ZERO) < 0) {
                                            newAllocatedGi = BigDecimal.ZERO;
                                        }
                                        BigDecimal newAllocated = nvl(oldAllocated).subtract(nvl(oldQty));
                                        if (newAllocated.compareTo(BigDecimal.ZERO) < 0) {
                                            newAllocated = BigDecimal.ZERO;
                                        }
                                        BigDecimal newAvailable = onHand.subtract(newAllocated);

                                        iw.put("allocated_gi", newAllocatedGi);
                                        iw.put("allocated", newAllocated);
                                        iw.put("available", newAvailable);
                                        modifiedIwIds.add(iwId);
                                    }
                                }
                            }
                        }
                    }

                } else {
                    BigDecimal newQty = adjItem.getNewQuantity() != null ? BigDecimal.valueOf(adjItem.getNewQuantity()) : oldQty;
                    Long newLotId = adjItem.getNewLotId() != null ? adjItem.getNewLotId() : oldLotId;
                    String pricingMethod = getString(tx, "pricing_method");
                    boolean manualSpecificCost = ApplicationConstants.PricingMethod
                            .isManualSpecificCost(pricingMethod);
                    BigDecimal requestedUnitCost = adjItem.getNewUnitCost() == null
                            ? null : BigDecimal.valueOf(adjItem.getNewUnitCost());
                    BigDecimal newActualCost = manualSpecificCost
                            ? oldActualCost
                            : Optional.ofNullable(requestedUnitCost).orElse(oldActualCost);

                    if (newLotId != null && !Objects.equals(newLotId, oldLotId)
                            && (manualSpecificCost || requestedUnitCost == null)) {
                        List<BigDecimal> lotCosts = jdbcTemplate.queryForList(
                                "SELECT unit_cost FROM scm_inv_service.lot_master WHERE company_id = :companyId AND id = :lotId",
                                Map.of("companyId", companyId, "lotId", newLotId), BigDecimal.class);
                        if (!lotCosts.isEmpty()) {
                            newActualCost = lotCosts.getFirst();
                        }
                    }

                    if (nvl(newQty).compareTo(BigDecimal.ZERO) <= 0) {
                        validationErrors.add("Số lượng mới phải lớn hơn 0 cho item " + finalItemId);
                        continue;
                    }

                    BigDecimal valuationUnitCost = MigrationPricingUtils.valuationUnitCost(
                            pricingMethod, getBigDecimal(tx, "standard_cost"),
                            newActualCost, finalItemId);
                    if (ApplicationConstants.PricingMethod.isStandardCost(
                            pricingMethod) && newLotId != null) {
                        valuationUnitCost = resolveLotStandardCost(
                                companyId, newLotId, valuationUnitCost, finalItemId);
                    }
                    BigDecimal issueUnitCost = MigrationPricingUtils.issueUnitCost(
                            pricingMethod,
                            requestedUnitCost == null && manualSpecificCost ? oldCost : requestedUnitCost,
                            newActualCost);
                    BigDecimal actualTotal = nvl(newQty).multiply(nvl(issueUnitCost));
                    BigDecimal inventoryTotal = nvl(newQty).multiply(nvl(newActualCost));
                    BigDecimal costVarianceAmount = MigrationPricingUtils.costVarianceAmount(
                            pricingMethod, newQty, issueUnitCost, newActualCost);
                    totalAmountDiff = totalAmountDiff.add(actualTotal.subtract(nvl(oldTotal)));

                    txUpdates.add(new MapSqlParameterSource()
                            .addValue("id", finalTxId)
                            .addValue("quantity", newQty)
                            .addValue("unitCost", issueUnitCost)
                            .addValue("standardCost", valuationUnitCost)
                            .addValue("totalAmount", actualTotal)
                            .addValue("costVarianceAmount", costVarianceAmount)
                            .addValue("lotId", newLotId)
                            .addValue("requester", requester));

                    accUpdates.add(new MapSqlParameterSource()
                            .addValue("invTransactionId", finalTxId)
                            // GL luôn nhận đúng giá thực tế đang lưu tại inv_transaction.total_amount.
                            .addValue("amount", actualTotal)
                            .addValue("requester", requester));

                    lotTxUpdates.add(new MapSqlParameterSource()
                            .addValue("invTransactionId", finalTxId)
                            .addValue("quantity", newQty)
                            .addValue("unitCost", issueUnitCost)
                            .addValue("standardCost", valuationUnitCost)
                            .addValue("actualUnitCost", newActualCost)
                            .addValue("lotId", newLotId)
                            .addValue("requester", requester));

                    if (newLotId != null && !Objects.equals(newLotId, oldLotId)) {
                        String lotMasterSql = "SELECT id FROM scm_inv_service.lot_master WHERE company_id = :companyId AND id = :lotId LIMIT 1";
                        List<Long> lotMasterIds = jdbcTemplate.queryForList(lotMasterSql, Map.of("companyId", companyId, "lotId", newLotId), Long.class);
                        if (lotMasterIds.isEmpty()) {
                            validationErrors.add("Không tìm thấy lô mới với ID: " + newLotId);
                            continue;
                        }
                        if (oldLotId != null && oldLotId > 0) {
                            affectedLotIds.add(oldLotId);
                        }
                        affectedLotIds.add(newLotId);
                    } else if (newLotId != null && newLotId > 0) {
                        affectedLotIds.add(newLotId);
                    }

                    if (status == 1) {
                        lotHistoryUpdates.add(new MapSqlParameterSource()
                                .addValue("invTransactionId", finalTxId)
                                .addValue("quantity", newQty)
                                .addValue("unitCost", newActualCost)
                                .addValue("totalAmount", inventoryTotal)
                                .addValue("lotId", newLotId)
                                .addValue("requester", requester));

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

                    refUsageUpdates.add(new MapSqlParameterSource()
                            .addValue("invTransactionId", finalTxId)
                            .addValue("quantity", newQty)
                            .addValue("requester", requester));

                    Map<String, Object> alloc = allocMap.get(finalTxId);
                    if (alloc != null) {
                        Long allocId = getLong(alloc, "id");
                        if (status == 2) {
                            String allocState = getString(alloc, "state");
                            if ("HOLD".equalsIgnoreCase(allocState) || "CONFIRMED".equalsIgnoreCase(allocState)) {
                                BigDecimal diffQty = nvl(newQty).subtract(nvl(oldQty));
                                Long iwId = getLong(alloc, "item_warehouse_id");
                                if (iwId != null && diffQty.compareTo(BigDecimal.ZERO) != 0) {
                                    Map<String, Object> iw = getOrLoadItemWarehouse(companyId, iwId, iwCache);
                                    if (iw != null) {
                                        BigDecimal oldAllocatedGi = getBigDecimal(iw, "allocated_gi");
                                        BigDecimal oldAllocated = getBigDecimal(iw, "allocated");
                                        BigDecimal onHand = getBigDecimal(iw, "on_hand");

                                        BigDecimal newAllocatedGi = nvl(oldAllocatedGi).add(diffQty);
                                        if (newAllocatedGi.compareTo(BigDecimal.ZERO) < 0) {
                                            newAllocatedGi = BigDecimal.ZERO;
                                        }
                                        BigDecimal newAllocated = nvl(oldAllocated).add(diffQty);
                                        if (newAllocated.compareTo(BigDecimal.ZERO) < 0) {
                                            newAllocated = BigDecimal.ZERO;
                                        }
                                        BigDecimal newAvailable = onHand.subtract(newAllocated);

                                        iw.put("allocated_gi", newAllocatedGi);
                                        iw.put("allocated", newAllocated);
                                        iw.put("available", newAvailable);
                                        modifiedIwIds.add(iwId);
                                    }
                                }
                            }

                            allocationUpdates.add(new MapSqlParameterSource()
                                    .addValue("id", allocId)
                                    .addValue("reservedQuantity", newQty)
                                    .addValue("remainingQuantity", newQty)
                                    .addValue("executedQuantity", BigDecimal.ZERO)
                                    .addValue("requester", requester));
                        } else if (status == 1) {
                            allocationUpdates.add(new MapSqlParameterSource()
                                    .addValue("id", allocId)
                                    .addValue("reservedQuantity", newQty)
                                    .addValue("remainingQuantity", BigDecimal.ZERO)
                                    .addValue("executedQuantity", newQty)
                                    .addValue("requester", requester));
                        } else {
                            allocationUpdates.add(new MapSqlParameterSource()
                                    .addValue("id", allocId)
                                    .addValue("reservedQuantity", newQty)
                                    .addValue("remainingQuantity", BigDecimal.ZERO)
                                    .addValue("executedQuantity", BigDecimal.ZERO)
                                    .addValue("requester", requester));
                        }
                    }
                }
            }

            if (!validationErrors.isEmpty()) {
                throw new RuntimeException("Lỗi xác thực khi điều chỉnh phiếu GI: " + validationErrors);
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
            if (!allocationDeletions.isEmpty()) {
                jdbcTemplate.update("DELETE FROM scm_inv_service.item_warehouse_allocation WHERE company_id = :companyId AND id IN (:ids)", Map.of("companyId", companyId, "ids", allocationDeletions));
            }

            // Execute updates
            if (!txUpdates.isEmpty()) {
                String updateTxSql = "UPDATE scm_inv_service.inv_transaction SET quantity = :quantity, base_quantity = :quantity, unit_cost = :unitCost, standard_cost = :standardCost, total_amount = :totalAmount, cost_variance_amount = :costVarianceAmount, lot_id = :lotId, update_by = :requester, modified_date = NOW() WHERE id = :id";
                safeBatchUpdate(updateTxSql, txUpdates);
            }
            if (!accUpdates.isEmpty()) {
                String updateAccSql = "UPDATE scm_inv_service.inv_accounting SET amount = :amount, update_by = :requester, modified_date = NOW() WHERE inv_transaction_id = :invTransactionId";
                safeBatchUpdate(updateAccSql, accUpdates);
            }
            if (!lotTxUpdates.isEmpty()) {
                String updateLotTxSql = """
                        UPDATE scm_inv_service.lot_transaction lt
                        SET inv_header_id = it.inv_header_id,
                            lot_id = COALESCE(:lotId, it.lot_id, lt.lot_id),
                            item_id = it.item_id,
                            site_id = it.site_id,
                            warehouse_id = it.warehouse_id,
                            location_id = COALESCE(it.location_id, lt.location_id),
                            location_type = COALESCE(it.location_type, lt.location_type),
                            quantity = :quantity,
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
                          ON item.company_id = it.company_id AND item.id = it.item_id
                        WHERE lt.company_id = :companyId
                          AND lt.inv_transaction_id = it.id
                          AND it.id = :invTransactionId
                        """;
                safeBatchUpdate(updateLotTxSql, lotTxUpdates.stream()
                        .map(params -> params.addValue("companyId", companyId))
                        .toList());
            }
            if (!lotHistoryUpdates.isEmpty()) {
                String updateLotHistSql = "UPDATE scm_inv_service.lot_history SET quantity = :quantity, unit_cost = :unitCost, total_amount = :totalAmount, lot_id = :lotId, update_by = :requester, modified_date = NOW() WHERE inv_transaction_id = :invTransactionId";
                safeBatchUpdate(updateLotHistSql, lotHistoryUpdates);
            }
            if (!whHistoryUpdates.isEmpty()) {
                String updateWhHistSql = "UPDATE scm_inv_service.item_warehouse_history SET quantity = :quantity, update_by = :requester, modified_date = NOW() WHERE id = :id";
                safeBatchUpdate(updateWhHistSql, whHistoryUpdates);
            }
            if (!refUsageUpdates.isEmpty()) {
                String updateRefUsageSql = "UPDATE " + poSchema + ".ref_usage SET quantity = :quantity, base_quantity = :quantity, update_by = :requester, modified_date = NOW() WHERE target_trans_id = :invTransactionId";
                safeBatchUpdate(updateRefUsageSql, refUsageUpdates);
            }
            if (!allocationUpdates.isEmpty()) {
                String updateAllocSql = "UPDATE scm_inv_service.item_warehouse_allocation SET reserved_quantity = :reservedQuantity, remaining_quantity = :remainingQuantity, executed_quantity = :executedQuantity, update_by = :requester, modified_date = NOW() WHERE id = :id";
                safeBatchUpdate(updateAllocSql, allocationUpdates);
            }

            // Update item_warehouse allocated and available quantities for status 2 adjustments
            if (!modifiedIwIds.isEmpty()) {
                List<MapSqlParameterSource> iwBatchUpdates = new ArrayList<>();
                for (Long iwId : modifiedIwIds) {
                    Map<String, Object> iw = iwCache.get(iwId);
                    iwBatchUpdates.add(new MapSqlParameterSource()
                            .addValue("id", iwId)
                            .addValue("allocatedGi", getBigDecimal(iw, "allocated_gi"))
                            .addValue("allocated", getBigDecimal(iw, "allocated"))
                            .addValue("available", getBigDecimal(iw, "available"))
                            .addValue("requester", requester));
                }
                String updateIwSql = "UPDATE scm_inv_service.item_warehouse SET allocated_gi = :allocatedGi, allocated = :allocated, available = :available, update_by = :requester, modified_date = NOW() WHERE id = :id";
                safeBatchUpdate(updateIwSql, iwBatchUpdates);
            }

            // Update header total amount if changed
            if (totalAmountDiff.compareTo(BigDecimal.ZERO) != 0) {
                String updateHeaderSql = "UPDATE scm_inv_service.inv_header SET total_amount = total_amount + :diff, update_by = :requester, modified_date = NOW() WHERE id = :id";
                jdbcTemplate.update(updateHeaderSql, Map.of("diff", totalAmountDiff, "requester", requester, "id", invHeaderId));
            }

            // Adjust item_site_history for status 1
            if (status == 1 && !affectedSiteIds.isEmpty()) {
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

            // Sequential recalculations for status 1
            if (status == 1) {
                // 5.1 Recalculate Item Warehouse running balances & update Master (Batch)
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

                // 5.2 Recalculate Item Site Average Cost & update Master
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

                // 5.3 Recalculate Lot Master running balances & update Master (Batch)
                if (!affectedLotIds.isEmpty()) {
                    String lotHistQuery = "SELECT id, lot_id, quantity, command, unit_cost, total_amount FROM scm_inv_service.lot_history WHERE lot_id IN (:lotIds) AND status = 1 ORDER BY lot_id, id ASC";
                    List<Map<String, Object>> lotHists = jdbcTemplate.queryForList(lotHistQuery, Map.of("lotIds", affectedLotIds));

                    Map<Long, List<Map<String, Object>>> lotHistMap = new LinkedHashMap<>();
                    for (Map<String, Object> hist : lotHists) {
                        Long lotId = getLong(hist, "lot_id");
                        if (lotId != null) {
                            lotHistMap.computeIfAbsent(lotId, k -> new ArrayList<>()).add(hist);
                        }
                    }

                    List<MapSqlParameterSource> lotHistUpdatesBatch = new ArrayList<>();
                    List<MapSqlParameterSource> lotMasterUpdatesBatch = new ArrayList<>();

                    for (Long lotId : affectedLotIds) {
                        List<Map<String, Object>> rows = lotHistMap.getOrDefault(lotId, Collections.emptyList());

                        BigDecimal runningAvailable = BigDecimal.ZERO;
                        BigDecimal totalQty = BigDecimal.ZERO;
                        BigDecimal creationCost = null;
                        BigDecimal creationTotalAmount = null;

                        for (Map<String, Object> hist : rows) {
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

                        MapSqlParameterSource lotMasterParam = new MapSqlParameterSource()
                                .addValue("id", lotId)
                                .addValue("quantity", totalQty)
                                .addValue("available", runningAvailable)
                                .addValue("requester", requester);

                        if (creationCost != null) {
                            lotMasterParam.addValue("unitCost", creationCost);
                            lotMasterParam.addValue("totalAmount", creationTotalAmount);
                        }
                        lotMasterUpdatesBatch.add(lotMasterParam);
                    }

                    if (!lotHistUpdatesBatch.isEmpty()) {
                        String updateLotHistRunSql = "UPDATE scm_inv_service.lot_history SET available = :available, modified_date = NOW() WHERE id = :id";
                        safeBatchUpdate(updateLotHistRunSql, lotHistUpdatesBatch);
                    }

                    if (!lotMasterUpdatesBatch.isEmpty()) {
                        List<MapSqlParameterSource> updatesWithCost = new ArrayList<>();
                        List<MapSqlParameterSource> updatesWithoutCost = new ArrayList<>();
                        for (MapSqlParameterSource param : lotMasterUpdatesBatch) {
                            if (param.hasValue("unitCost")) {
                                updatesWithCost.add(param);
                            } else {
                                updatesWithoutCost.add(param);
                            }
                        }

                        if (!updatesWithCost.isEmpty()) {
                            String updateLotMasterWithCostSql = """
                                UPDATE scm_inv_service.lot_master
                                SET quantity = :quantity,
                                    available = :available,
                                    unit_cost = :unitCost,
                                    total_amount = :totalAmount,
                                    update_by = :requester,
                                    modified_date = NOW()
                                WHERE id = :id
                                """;
                            safeBatchUpdate(updateLotMasterWithCostSql, updatesWithCost);
                        }
                        if (!updatesWithoutCost.isEmpty()) {
                            String updateLotMasterWithoutCostSql = """
                                UPDATE scm_inv_service.lot_master
                                SET quantity = :quantity,
                                    available = :available,
                                    update_by = :requester,
                                    modified_date = NOW()
                                WHERE id = :id
                                """;
                            safeBatchUpdate(updateLotMasterWithoutCostSql, updatesWithoutCost);
                        }
                    }
                }
            }

            // Sync PO receiving balances
            if (affectedGrCodes != null && !affectedGrCodes.isEmpty()) {
                poReceivingBalanceService.syncFromGrHeaderCodes(context, new HashSet<>(affectedGrCodes));
            }

            Map<String, Object> result = new HashMap<>();
            result.put("status", "success");
            result.put("message", "Điều chỉnh thành công phiếu xuất GI: " + code);
            result.put("affectedWarehousesCount", affectedWhIds.size());
            result.put("affectedSitesCount", affectedSiteIds.size());
            result.put("affectedLotsCount", affectedLotIds.size());
            return result;

        } finally {
            syncLock.unlock();
        }
    }

    private BigDecimal resolveLotStandardCost(
            Long companyId, Long lotId, BigDecimal fallback, Long itemId) {
        List<BigDecimal> values = jdbcTemplate.queryForList("""
                SELECT lt.standard_cost
                FROM scm_inv_service.lot_transaction lt
                JOIN scm_inv_service.inv_header header
                  ON header.company_id = lt.company_id AND header.id = lt.inv_header_id
                WHERE lt.company_id = :companyId AND lt.lot_id = :lotId
                  AND header.status = 1 AND lt.standard_cost > 0
                ORDER BY lt.create_date ASC, lt.id ASC
                LIMIT 1
                """, Map.of("companyId", companyId, "lotId", lotId), BigDecimal.class);
        return MigrationPricingUtils.requireStandardCost(
                values.isEmpty() ? fallback : values.getFirst(), "itemId", itemId);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> regenerateGiData(RequestContext context, MigrateRequest.RegenerateGiRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }

        String key = request.getKey();
        if (key == null || !PERMITTED_KEYS.contains(key.trim())) {
            throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
        }

        String code = request.getCode();
        if (code == null || code.trim().isEmpty()) {
            throw new IllegalArgumentException("Voucher code is required");
        }

        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();

            // 1. Find InvHeader
            InvHeader invHeader = invHeaderRepo.findByCompanyIdAndCode(companyId, code)
                    .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phiếu xuất kho với mã: " + code));

            if (!"GI".equalsIgnoreCase(invHeader.getTransaction())) {

                throw new IllegalArgumentException("Chỉ cho phép sinh lại dữ liệu cho phiếu xuất kho (GI). Loại phiếu hiện tại: " + invHeader.getTransaction());
            }

            if (invHeader.getStatus() != 5) {
                throw new IllegalArgumentException("Phiếu xuất kho phải ở trạng thái nháp (status = 5) để sinh lại dữ liệu. Trạng thái hiện tại: " + invHeader.getStatus());
            }

            // 2. Load existing transactions under this header
            List<InvTransactionDTO> transactions = invTransactionService.getListDTOByHeaderIds(context, Set.of(invHeader.getId()));
            if (transactions == null || transactions.isEmpty()) {
                throw new IllegalArgumentException("Phiếu xuất kho không có dòng chi tiết giao dịch nào.");
            }

            // Force recalculating everything (e.g. lot mapping & accounting)
            for (InvTransactionDTO tx : transactions) {
                tx.setCheckId(tx.getId());
                tx.setLotMasterDTOs(new ArrayList<>()); // Clear old lot master reference to force lookup
            }

            // 3. Build TransactionRequest
            TransactionRequest<InvTransactionDTO> txRequest = new TransactionRequest<>();
            txRequest.setTransactions(transactions);
            txRequest.setShowError(true);
            txRequest.setDeleteIds(new HashSet<>());

            // 4. Delegate to GITransactionHandler to delete old lot/accounting records and generate new ones
            giTransactionHandler.processSave(context, invHeader, txRequest);

            Map<String, Object> result = new HashMap<>();
            result.put("status", "success");
            result.put("message", "Sinh lại dữ liệu lot_transaction và inv_accounting cho phiếu GI " + code + " thành công.");
            result.put("transactionCount", transactions.size());
            return result;
        } finally {
            syncLock.unlock();
        }
    }
}
