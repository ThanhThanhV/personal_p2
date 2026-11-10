
package com.xdp.inv.migrate.service.gi;

import com.xdp.inv.migrate.dto.gi.GiAdjustRowRequest;
import com.xdp.inv.migrate.dto.gi.GiAdjustRequest;
import com.xdp.inv.migrate.dto.gi.GiDeleteRequest;
import com.xdp.inv.migrate.dto.gi.GiRegenerateRequest;
import com.xdp.inv.migrate.dto.gi.GiRollbackRequest;
import com.xdp.inv.migrate.constant.MigrationConstants;
import com.xdp.inv.migrate.dto.wac.ItemSiteTarget;
import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;

import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.support.MigrationPricingSupport;
import com.xdp.inv.migrate.service.wac.WacMigrationService;
import com.xdp.inv.migrate.service.inventory.InventoryRollbackTrialService;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.handler.sync_calculation.common.WacCalculator;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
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
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.model.InvHeader;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_invoice.sdk.api.SharedInvoiceAPI;
import com.xdp.scm_invoice.sdk.dto.ApInvoiceTransactionDTO;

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
 * Concurrency: ReentrantLock tuần tự trong một pod; Redis lock theo header,
 * item-site, item-warehouse và lot ngăn writer ở nhiều pod chạy đồng thời.
 * Transaction: Toàn bộ quá trình xóa và tính toán lại được bao bọc trong Database Transaction.
 */
@Slf4j
@Service
public class GiMigrationService {

    private static final String CMD_INCREASE = MigrationConstants.Command.INCREASE;
    // MANUAL_SPECIFIC_COST: total_amount là giá xuất thủ công; WAC phải dùng giá trị gốc của lô.
    static final String WAC_TRANSACTION_AMOUNT_SQL = "CASE WHEN COALESCE(tx.pricing_method, '') = 'MANUAL_SPECIFIC_COST' "
            + "THEN COALESCE(tx.total_amount, 0) - COALESCE(tx.cost_variance_amount, 0) "
            + "ELSE COALESCE(tx.total_amount, 0) END";
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final MdInventoryCatalog mdCatalog;
    private final ReentrantLock syncLock = new ReentrantLock();
    private final PoReceivingBalanceService poReceivingBalanceService;
    private final RedisLockService redisLockService;
    private final GiRollbackDependencyValidator dependencyValidator;
    private final SharedInvoiceAPI sharedInvoiceAPI;
    private final WacMigrationService wacMigrationService;
    private final InventoryRollbackTrialService rollbackTrial;

    @Value("${migrate.po-schema:scm_po_service}")
    private String poSchema;

    @Autowired
    private GITransactionHandler giTransactionHandler;
    @Autowired
    private InvHeaderRepo invHeaderRepo;
    @Autowired
    private InvTransactionService invTransactionService;
    @Autowired
    private InvHeaderService invHeaderService;

    private static final Set<String> PERMITTED_KEYS = MigrationKeyPolicy.allowedKeys();

    @Autowired
    public GiMigrationService(
            NamedParameterJdbcTemplate jdbcTemplate,
            PoReceivingBalanceService poReceivingBalanceService,
            RedisLockService redisLockService,
            GiRollbackDependencyValidator dependencyValidator,
            SharedInvoiceAPI sharedInvoiceAPI,
            WacMigrationService wacMigrationService, InventoryRollbackTrialService rollbackTrial,
            MdInventoryCatalog mdCatalog) {
        this.jdbcTemplate = jdbcTemplate;
        this.mdCatalog = mdCatalog;
        this.poReceivingBalanceService = poReceivingBalanceService;
        this.redisLockService = redisLockService;
        this.dependencyValidator = dependencyValidator;
        this.sharedInvoiceAPI = sharedInvoiceAPI;
        this.wacMigrationService = wacMigrationService;
        this.rollbackTrial = rollbackTrial;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rollback(RequestContext context, GiRollbackRequest request) {
        return rollbackTrial.run(context, request != null && Boolean.TRUE.equals(request.getCheck()),
                () -> executeRollback(context, request));
    }

    private Map<String, Object> executeRollback(RequestContext context, GiRollbackRequest request) {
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
            String headerSql = "SELECT id, code, transaction, trans_type, ref_code, status FROM scm_inv_service.inv_header WHERE company_id = :companyId AND code = :code LIMIT 1";
            List<Map<String, Object>> headers = jdbcTemplate.queryForList(headerSql, Map.of("companyId", companyId, "code", code));
            if (headers.isEmpty()) {
                throw new IllegalArgumentException("Không tìm thấy phiếu inv_header với mã: " + code);
            }
            Map<String, Object> header = headers.getFirst();
            Long invHeaderId = getLong(header, "id");
            String transactionType = getString(header, "transaction");
            String transType = getString(header, "trans_type");
            String refCode = getString(header, "ref_code");
            Integer status = getInteger(header, "status");

            if (!isGiDocument(transactionType, transType)) {
                throw new IllegalArgumentException("Chỉ cho phép rollback phiếu xuất kho (GI). Loại phiếu hiện tại: " + transactionType);
            }

            if (status != 1) {
                throw new IllegalArgumentException("Phiếu xuất kho phải ở trạng thái đã phê duyệt (status = 1) để thực hiện rollback lịch sử. Trạng thái hiện tại: " + status);
            }

            acquireGiLocks(context, invHeaderId);
            header = reloadGiHeader(companyId, invHeaderId);
            transactionType = getString(header, "transaction");
            transType = getString(header, "trans_type");
            refCode = getString(header, "ref_code");
            status = getInteger(header, "status");
            if (!isGiDocument(transactionType, transType) || status == null || status != 1) {
                throw new IllegalStateException("Phiếu GI đã thay đổi trạng thái trong lúc chờ khóa: code="
                        + code + ", transaction=" + transactionType + ", status=" + status);
            }
            if (isGiReturn(transactionType, transType)) {
                validateGiReturnHasNoApInvoice(context, companyId, invHeaderId, refCode, code);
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

            // Allocation thuộc chính phiếu GI không được dependency validator coi là dữ liệu
            // phía sau. Vì vậy rollback phải tự hoàn reservation còn hiệu lực trước khi xóa
            // allocation, nếu không allocated_gi/allocated/available sẽ bị treo sai trên master.
            List<Map<String, Object>> ownGiAllocations = loadGiAllocations(companyId, invHeaderId);
            List<Long> affectedAllocationIds = ownGiAllocations.stream()
                    .map(row -> getLong(row, "id"))
                    .filter(Objects::nonNull)
                    .toList();
            BigDecimal allocationReleaseQuantity = ownGiAllocations.stream()
                    .filter(this::isActiveGiAllocation)
                    .map(this::getAllocationRemainingQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            GiRollbackDependencyValidator.ValidationSummary dependencySummary =
                    dependencyValidator.validate(context, invHeaderId, code);
            // Mặc định giữ chứng từ để tương thích client cũ. Chỉ xóa hẳn khi
            // caller truyền rõ keepDocument=false.
            boolean keepDocument = !Boolean.FALSE.equals(request.getKeepDocument());

            // 3. Delete history records for this voucher
            Map<String, Object> deleteParams = Map.of("companyId", companyId, "invHeaderId", invHeaderId);
            jdbcTemplate.update("DELETE FROM scm_inv_service.item_warehouse_history WHERE company_id = :companyId AND inv_header_id = :invHeaderId", deleteParams);
            jdbcTemplate.update("DELETE FROM scm_inv_service.item_site_history WHERE company_id = :companyId AND inv_header_id = :invHeaderId", deleteParams);
            jdbcTemplate.update("DELETE FROM scm_inv_service.lot_history WHERE company_id = :companyId AND inv_header_id = :invHeaderId", deleteParams);

            // 3.5 Query and delete reference usages in PO's ref_usage
            jdbcTemplate.update("DELETE FROM " + poSchema + ".ref_usage WHERE company_id = :companyId AND target_trans_id IN (SELECT id FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId)", Map.of("companyId", companyId, "invHeaderId", invHeaderId));

            // Hoàn reservation HOLD/CONFIRMED trước khi xóa allocation. RELEASED/CANCELLED
            // không còn giữ tồn nên chỉ cần xóa dấu vết thực thi của lần duyệt cũ.
            releaseActiveGiAllocations(companyId, code, requester, ownGiAllocations);
            jdbcTemplate.update("""
                    DELETE FROM scm_inv_service.item_warehouse_allocation
                    WHERE company_id = :companyId AND header_id = :invHeaderId AND type = 'GI'
                    """, deleteParams);

            Map<String, Object> updateStatusParams = Map.of("companyId", companyId, "invHeaderId", invHeaderId, "requester", requester);
            if (keepDocument) {
                jdbcTemplate.update("UPDATE scm_inv_service.inv_header SET status = 5, update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND id = :invHeaderId", updateStatusParams);
                jdbcTemplate.update("UPDATE scm_inv_service.inv_transaction SET status = 1, update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND inv_header_id = :invHeaderId", updateStatusParams);
                jdbcTemplate.update("UPDATE scm_inv_service.lot_transaction SET status = 5, update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND inv_transaction_id IN (SELECT id FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId)", updateStatusParams);
                jdbcTemplate.update("UPDATE scm_inv_service.inv_accounting SET status = 5, update_by = :requester, modified_date = NOW() WHERE company_id = :companyId AND inv_transaction_id IN (SELECT id FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId)", updateStatusParams);
                log.info("Deleted GI histories and prepared voucher {} as status 5/1/5/5 for company {}",
                        code, companyId);
            } else {
                // Thứ tự xóa tuân theo FK: accounting/lot detail -> transaction -> header.
                jdbcTemplate.update("""
                        DELETE FROM scm_inv_service.inv_accounting
                        WHERE company_id = :companyId
                          AND inv_transaction_id IN (
                              SELECT id FROM scm_inv_service.inv_transaction
                              WHERE company_id = :companyId AND inv_header_id = :invHeaderId
                          )
                        """, deleteParams);
                jdbcTemplate.update("""
                        DELETE FROM scm_inv_service.lot_transaction
                        WHERE company_id = :companyId AND inv_header_id = :invHeaderId
                        """, deleteParams);
                jdbcTemplate.update("""
                        DELETE FROM scm_inv_service.inv_transaction
                        WHERE company_id = :companyId AND inv_header_id = :invHeaderId
                        """, deleteParams);
                jdbcTemplate.update("""
                        DELETE FROM scm_inv_service.inv_header
                        WHERE company_id = :companyId AND id = :invHeaderId
                        """, deleteParams);
                log.info("Deleted GI histories and voucher {} completely for company {}", code, companyId);
            }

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
                    BigDecimal weightedCost = qty.compareTo(BigDecimal.ZERO) > 0 ? amt.divide(qty, MigrationConstants.DECIMAL_CONTEXT) : BigDecimal.ZERO;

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
                        loadConfiguredStandardCosts(context, affectedSiteIds);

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
                            BigDecimal outboundCost = headerTransaction != null
                                    && headerTransaction.startsWith(MigrationConstants.TransactionType.GI)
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
                    BigDecimal creationCost = null;

                    for (Map<String, Object> hist : rows) {
                        Long histId = getLong(hist, "id");
                        BigDecimal qty = getBigDecimal(hist, "quantity");
                        String cmd = getString(hist, "command");

                        BigDecimal q = nvl(qty);
                        if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                            runningAvailable = runningAvailable.add(q);

                            if (creationCost == null) {
                                creationCost = getBigDecimal(hist, "unit_cost");
                            }
                        } else {
                            runningAvailable = runningAvailable.subtract(q);
                        }

                        lotHistUpdatesBatch.add(new MapSqlParameterSource()
                                .addValue("id", histId)
                                .addValue("available", runningAvailable));
                    }

                    if (rows.isEmpty() || creationCost == null) {
                        throw new IllegalStateException("Không thể replay lô " + lotId
                                + " khi rollback GI: thiếu history tăng hoặc unit_cost");
                    }
                    MapSqlParameterSource lotMasterParam = new MapSqlParameterSource()
                            .addValue("id", lotId)
                            .addValue("available", runningAvailable)
                            .addValue("lotStatus", runningAvailable.compareTo(BigDecimal.ZERO) == 0 ? 0 : 1)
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
                            SET available = :available,
                                unit_cost = :unitCost,
                                total_amount = :totalAmount,
                                status = :lotStatus,
                                update_by = :requester,
                                modified_date = NOW()
                            WHERE id = :id
                            """;
                        safeBatchUpdate(updateLotMasterWithCostSql, updatesWithCost);
                    }
                    if (!updatesWithoutCost.isEmpty()) {
                        String updateLotMasterWithoutCostSql = """
                            UPDATE scm_inv_service.lot_master
                            SET available = :available,
                                status = :lotStatus,
                                update_by = :requester,
                                modified_date = NOW()
                            WHERE id = :id
                            """;
                        safeBatchUpdate(updateLotMasterWithoutCostSql, updatesWithoutCost);
                    }
                }
            }

            // Engine WAC dùng chung là bước chốt công thức cho toàn timeline còn
            // lại (GR/GI/ADJ/TRANSFER/GI-RET/DOCUMENT-CANCEL).
            validateNoNegativeAffectedInventory(
                    companyId, affectedSiteIds, affectedWhIds, affectedLotIds, code);
            recalculateAuthoritativeWac(context, request.getKey(), affectedSiteIds);

            if (!Boolean.TRUE.equals(request.getCheck()) && affectedGrCodes != null && !affectedGrCodes.isEmpty()) {
                poReceivingBalanceService.syncFromGrHeaderCodes(context, new HashSet<>(affectedGrCodes));
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "success");
            result.put("checkOnly", false);
            result.put("invHeaderId", invHeaderId);
            result.put("keepDocument", keepDocument);
            result.put("mode", MigrationConstants.RollbackMode.of(keepDocument));
            result.put("targetStatus", keepDocument ? 5 : null);
            result.put("readyForRegenerationOrApproval", keepDocument);
            result.put("giReturn", isGiReturn(transactionType, transType));
            result.put("dependencyValidation", dependencySummary);
            result.put("message", keepDocument
                    ? "Phiếu GI " + code + " đã hoàn tồn và đưa về nháp để phê duyệt lại."
                    : "Phiếu GI " + code + " đã hoàn tồn và xóa sạch chứng từ.");
            result.put("affectedWarehousesCount", affectedWhIds.size());
            result.put("affectedSitesCount", affectedSiteIds.size());
            result.put("affectedLotsCount", affectedLotIds.size());
            result.put("code", code);
            result.put("affectedWarehouseIds", affectedWhIds);
            result.put("affectedItemSiteIds", affectedSiteIds);
            result.put("affectedLotIds", affectedLotIds);
            result.put("affectedGrCodes", affectedGrCodes);
            result.put("affectedAllocationIds", affectedAllocationIds);
            result.put("allocationReleaseQuantity", allocationReleaseQuantity);
            result.put("historyRowsExist", !affectedWhIds.isEmpty() || !affectedSiteIds.isEmpty() || !affectedLotIds.isEmpty());
            result.put("keptTables", keepDocument
                    ? List.of("inv_header", "inv_transaction", "lot_transaction", "inv_accounting") : List.of());
            result.put("deletedDocumentTables", keepDocument ? List.of()
                    : List.of("inv_accounting", "lot_transaction", "inv_transaction", "inv_header"));
            result.put("deletedData", List.of("item_warehouse_history", "item_site_history", "lot_history",
                    "item_warehouse_allocation", poSchema + ".ref_usage"));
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

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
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
    */
    private Map<Long, BigDecimal> loadConfiguredStandardCosts(RequestContext context, Collection<Long> itemSiteIds) {
        if (itemSiteIds == null || itemSiteIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Map<String, Object>> rows = mdCatalog.enrichMigrationItemConfigurations(context,
                jdbcTemplate.queryForList("""
                SELECT site.id AS item_site_id, site.item_id
                FROM scm_inv_service.item_site site
                WHERE site.company_id = :companyId AND site.id IN (:siteIds)
                """, Map.of("companyId", context.getCompanyId(), "siteIds", itemSiteIds)));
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
    public Map<String, Object> delete(RequestContext context, GiDeleteRequest request) {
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
            String headerSql = "SELECT id, code, transaction, trans_type, ref_code, status FROM scm_inv_service.inv_header WHERE company_id = :companyId AND code = :code LIMIT 1";
            List<Map<String, Object>> headers = jdbcTemplate.queryForList(headerSql, Map.of("companyId", companyId, "code", code));
            if (headers.isEmpty()) {
                throw new IllegalArgumentException("Không tìm thấy phiếu inv_header với mã: " + code);
            }
            Map<String, Object> header = headers.getFirst();
            Long invHeaderId = getLong(header, "id");
            String transactionType = getString(header, "transaction");
            Integer status = getInteger(header, "status");

            if (!isGiDocument(transactionType, getString(header, "trans_type"))) {
                throw new IllegalArgumentException("Chỉ cho phép xóa phiếu xuất kho (GI). Loại phiếu hiện tại: " + transactionType);
            }

            if (status == 1) {
                throw new IllegalArgumentException("Không được xóa phiếu xuất kho ở trạng thái đã phê duyệt (status = 1).");
            }
            if (status != 2 && status != 3 && status != 4 && status != 5) {
                throw new IllegalArgumentException("Trạng thái phiếu không hợp lệ để xóa: " + status);
            }

            acquireGiLocks(context, invHeaderId);
            header = reloadGiHeader(companyId, invHeaderId);
            transactionType = getString(header, "transaction");
            status = getInteger(header, "status");
            if (!isGiDocument(transactionType, getString(header, "trans_type"))
                    || status == null || (status != 2 && status != 3 && status != 4 && status != 5)) {
                throw new IllegalStateException("Phiếu GI đã thay đổi trong lúc chờ khóa nên không thể xóa: code="
                        + code + ", transaction=" + transactionType + ", status=" + status);
            }
            if (isGiReturn(transactionType, getString(header, "trans_type"))) {
                validateGiReturnHasNoApInvoice(context, companyId, invHeaderId,
                        getString(header, "ref_code"), code);
            }
            validateNoApprovedInventoryHistory(companyId, invHeaderId,
                    "Không thể xóa phiếu GI chưa duyệt nhưng vẫn còn history tồn kho");

            // 2. Fetch affected GR codes from ref_usage (if any) before deleting
            String affectedGrSql = "SELECT DISTINCT source_code FROM " + poSchema + ".ref_usage WHERE company_id = :companyId AND target_trans_id IN (SELECT id FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id = :invHeaderId)";
            List<String> affectedGrCodes = jdbcTemplate.queryForList(affectedGrSql, Map.of("companyId", companyId, "invHeaderId", invHeaderId), String.class);

            // 3. Release mọi allocation còn hiệu lực trước khi xóa. Dữ liệu legacy
            // có thể còn HOLD ở cả trạng thái 3/4/5; chỉ xử lý status=2 sẽ để master
            // allocated bị treo sau khi dòng allocation đã bị xóa.
            {
                String allocSql = "SELECT id, item_warehouse_id, reserved_quantity, executed_quantity, remaining_quantity, state FROM scm_inv_service.item_warehouse_allocation WHERE company_id = :companyId AND header_id = :headerId AND type = 'GI' AND status <> 0";
                List<Map<String, Object>> allocations = jdbcTemplate.queryForList(allocSql, Map.of("companyId", companyId, "headerId", invHeaderId));

                Map<Long, Map<String, Object>> iwCache = new HashMap<>();
                Set<Long> modifiedIwIds = new HashSet<>();

                for (Map<String, Object> alloc : allocations) {
                    String state = getString(alloc, "state");
                    if (MigrationConstants.Allocation.HOLD.equalsIgnoreCase(state)
                            || MigrationConstants.Allocation.CONFIRMED.equalsIgnoreCase(state)) {
                        Long iwId = getLong(alloc, "item_warehouse_id");
                        BigDecimal remainingQty = getBigDecimal(alloc, "remaining_quantity");
                        BigDecimal q = remainingQty != null ? remainingQty
                                : nvl(getBigDecimal(alloc, "reserved_quantity"))
                                .subtract(nvl(getBigDecimal(alloc, "executed_quantity")));

                        if (q.compareTo(BigDecimal.ZERO) < 0) {
                            throw new IllegalStateException("Không thể xóa GI " + code
                                    + ": allocation " + getLong(alloc, "id")
                                    + " có remaining/reserved-executed âm=" + q
                                    + ". Cần đối soát allocation trước khi xóa.");
                        }

                        if (q.compareTo(BigDecimal.ZERO) > 0) {
                            if (iwId == null) {
                                throw new IllegalStateException("Không thể xóa GI " + code
                                        + ": allocation " + getLong(alloc, "id")
                                        + " còn giữ " + q + " nhưng thiếu item_warehouse_id.");
                            }
                            Map<String, Object> iw = getOrLoadItemWarehouse(companyId, iwId, iwCache);
                            if (iw == null) {
                                throw new IllegalStateException("Không thể xóa GI " + code
                                        + ": không tìm thấy item_warehouse " + iwId
                                        + " của allocation " + getLong(alloc, "id") + ".");
                            }
                            BigDecimal oldAllocatedGi = getBigDecimal(iw, "allocated_gi");
                            BigDecimal oldAllocated = getBigDecimal(iw, "allocated");
                            BigDecimal onHand = getBigDecimal(iw, "on_hand");

                            if (nvl(oldAllocatedGi).compareTo(q) < 0
                                    || nvl(oldAllocated).compareTo(q) < 0) {
                                throw new IllegalStateException("Không thể xóa GI " + code
                                        + ": allocation " + getLong(alloc, "id")
                                        + " còn giữ " + q + " nhưng item_warehouse " + iwId
                                        + " chỉ có allocatedGi=" + nvl(oldAllocatedGi)
                                        + ", allocated=" + nvl(oldAllocated)
                                        + ". Cần đối soát allocation trước khi xóa.");
                            }
                            BigDecimal newAllocatedGi = nvl(oldAllocatedGi).subtract(q);
                            BigDecimal newAllocated = nvl(oldAllocated).subtract(q);
                            BigDecimal newAvailable = nvl(onHand).subtract(newAllocated);

                            iw.put("allocated_gi", newAllocatedGi);
                            iw.put("allocated", newAllocated);
                            iw.put("available", newAvailable);
                            modifiedIwIds.add(iwId);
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

    private List<Map<String, Object>> loadGiAllocations(Long companyId, Long invHeaderId) {
        return jdbcTemplate.queryForList("""
                SELECT id, item_warehouse_id, reserved_quantity, executed_quantity,
                       remaining_quantity, state
                FROM scm_inv_service.item_warehouse_allocation
                WHERE company_id = :companyId
                  AND header_id = :headerId
                  AND type = 'GI'
                  AND status <> 0
                ORDER BY id
                """, Map.of("companyId", companyId, "headerId", invHeaderId));
    }

    private boolean isActiveGiAllocation(Map<String, Object> allocation) {
        String state = getString(allocation, "state");
        return MigrationConstants.Allocation.HOLD.equalsIgnoreCase(state)
                || MigrationConstants.Allocation.CONFIRMED.equalsIgnoreCase(state);
    }

    private BigDecimal getAllocationRemainingQuantity(Map<String, Object> allocation) {
        BigDecimal remaining = getBigDecimal(allocation, "remaining_quantity");
        return remaining != null
                ? remaining
                : nvl(getBigDecimal(allocation, "reserved_quantity"))
                .subtract(nvl(getBigDecimal(allocation, "executed_quantity")));
    }

    /**
     * Hoàn phần tồn đang bị GI giữ trước khi xóa allocation của lần duyệt cũ.
     *
     * <p>Công thức master sau khi hoàn:</p>
     * <pre>
     * allocatedGi = allocatedGi - remainingAllocation
     * allocated   = allocatedSo + allocatedGi
     * available   = onHand - allocated
     * </pre>
     *
     * Dữ liệu âm, thiếu warehouse master hoặc master không đủ lượng đang giữ đều
     * fail-closed để tránh xóa allocation nhưng để lại tồn kho sai.
     */
    private void releaseActiveGiAllocations(
            Long companyId,
            String code,
            String requester,
            List<Map<String, Object>> allocations) {
        Map<Long, Map<String, Object>> iwCache = new HashMap<>();
        Set<Long> modifiedIwIds = new LinkedHashSet<>();

        for (Map<String, Object> allocation : allocations) {
            if (!isActiveGiAllocation(allocation)) {
                continue;
            }

            Long allocationId = getLong(allocation, "id");
            Long itemWarehouseId = getLong(allocation, "item_warehouse_id");
            BigDecimal remaining = getAllocationRemainingQuantity(allocation);
            if (remaining.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalStateException("Không thể rollback GI " + code
                        + ": allocation " + allocationId
                        + " có remaining/reserved-executed âm=" + remaining
                        + ". Cần đối soát allocation trước khi rollback.");
            }
            if (remaining.compareTo(BigDecimal.ZERO) == 0) {
                continue;
            }
            if (itemWarehouseId == null) {
                throw new IllegalStateException("Không thể rollback GI " + code
                        + ": allocation " + allocationId + " còn giữ " + remaining
                        + " nhưng thiếu item_warehouse_id.");
            }

            Map<String, Object> itemWarehouse = getOrLoadItemWarehouse(
                    companyId, itemWarehouseId, iwCache);
            if (itemWarehouse == null) {
                throw new IllegalStateException("Không thể rollback GI " + code
                        + ": không tìm thấy item_warehouse " + itemWarehouseId
                        + " của allocation " + allocationId + ".");
            }

            BigDecimal oldAllocatedGi = nvl(getBigDecimal(itemWarehouse, "allocated_gi"));
            BigDecimal oldAllocated = nvl(getBigDecimal(itemWarehouse, "allocated"));
            BigDecimal allocatedSo = nvl(getBigDecimal(itemWarehouse, "allocated_so"));
            BigDecimal onHand = nvl(getBigDecimal(itemWarehouse, "on_hand"));
            if (oldAllocatedGi.compareTo(remaining) < 0 || oldAllocated.compareTo(remaining) < 0) {
                throw new IllegalStateException("Không thể rollback GI " + code
                        + ": allocation " + allocationId + " còn giữ " + remaining
                        + " nhưng item_warehouse " + itemWarehouseId
                        + " chỉ có allocatedGi=" + oldAllocatedGi
                        + ", allocated=" + oldAllocated
                        + ". Cần đối soát allocation trước khi rollback.");
            }

            BigDecimal newAllocatedGi = oldAllocatedGi.subtract(remaining);
            BigDecimal newAllocated = allocatedSo.add(newAllocatedGi);
            BigDecimal newAvailable = onHand.subtract(newAllocated);
            itemWarehouse.put("allocated_gi", newAllocatedGi);
            itemWarehouse.put("allocated", newAllocated);
            itemWarehouse.put("available", newAvailable);
            modifiedIwIds.add(itemWarehouseId);
        }

        if (modifiedIwIds.isEmpty()) {
            return;
        }

        List<MapSqlParameterSource> updates = new ArrayList<>();
        for (Long itemWarehouseId : modifiedIwIds) {
            Map<String, Object> itemWarehouse = iwCache.get(itemWarehouseId);
            updates.add(new MapSqlParameterSource()
                    .addValue("companyId", companyId)
                    .addValue("id", itemWarehouseId)
                    .addValue("allocatedGi", getBigDecimal(itemWarehouse, "allocated_gi"))
                    .addValue("allocated", getBigDecimal(itemWarehouse, "allocated"))
                    .addValue("available", getBigDecimal(itemWarehouse, "available"))
                    .addValue("requester", requester));
        }
        safeBatchUpdate("""
                UPDATE scm_inv_service.item_warehouse
                SET allocated_gi = :allocatedGi,
                    allocated = :allocated,
                    available = :available,
                    update_by = :requester,
                    modified_date = NOW()
                WHERE company_id = :companyId AND id = :id
                """, updates);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> adjust(RequestContext context, GiAdjustRequest request) {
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

        List<GiAdjustRowRequest> itemsVal = request.getItems();
        if (itemsVal == null || itemsVal.isEmpty()) {
            throw new IllegalArgumentException("Items list is required for adjustment");
        }
        Set<Long> requestedTransactionIds = new HashSet<>();
        for (GiAdjustRowRequest item : itemsVal) {
            if (item == null || item.getTransactionId() == null) {
                throw new IllegalArgumentException(
                        "transactionId là bắt buộc cho mọi dòng điều chỉnh GI.");
            }
            if (!requestedTransactionIds.add(item.getTransactionId())) {
                throw new IllegalArgumentException("transactionId " + item.getTransactionId()
                        + " bị truyền trùng trong yêu cầu điều chỉnh.");
            }
            if (!Boolean.TRUE.equals(item.getDelete()) && item.getNewQuantity() != null
                    && item.getNewQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Số lượng điều chỉnh của transaction "
                        + item.getTransactionId()
                        + " phải lớn hơn 0; muốn bỏ dòng phải truyền delete=true.");
            }
            if (item.getNewUnitCost() != null
                    && item.getNewUnitCost().compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Đơn giá điều chỉnh của transaction "
                        + item.getTransactionId() + " không được nhỏ hơn 0.");
            }
        }

        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            String requester = context.getRequester();

            // 1. Query inv_header
            String headerSql = "SELECT ih.id, ih.code, ih.transaction, ih.trans_type, ih.ref_code, ih.status, (SELECT it.site_id FROM scm_inv_service.inv_transaction it WHERE it.inv_header_id = ih.id LIMIT 1) AS site_id, ih.trans_date, ih.application FROM scm_inv_service.inv_header ih WHERE ih.company_id = :companyId AND ih.code = :code LIMIT 1";
            List<Map<String, Object>> headers = jdbcTemplate.queryForList(headerSql, Map.of("companyId", companyId, "code", code));
            if (headers.isEmpty()) {
                throw new IllegalArgumentException("Không tìm thấy phiếu inv_header với mã: " + code);
            }
            Map<String, Object> header = headers.getFirst();
            Long invHeaderId = getLong(header, "id");
            Integer status = getInteger(header, "status");
            Long siteId = getLong(header, "site_id");
            String application = getString(header, "application");

            if (!isGiDocument(getString(header, "transaction"), getString(header, "trans_type"))) {
                throw new IllegalArgumentException("Chỉ cho phép điều chỉnh phiếu xuất kho GI. Loại phiếu hiện tại: "
                        + getString(header, "transaction"));
            }

            if (status != 1 && status != 2 && status != 3 && status != 5) {
                throw new IllegalArgumentException("Trạng thái phiếu không hợp lệ để điều chỉnh: " + status);
            }

            acquireGiLocks(context, invHeaderId);
            headers = jdbcTemplate.queryForList(headerSql,
                    Map.of("companyId", companyId, "code", code));
            if (headers.isEmpty()) {
                throw new IllegalStateException("Phiếu GI không còn tồn tại sau khi lấy Redis lock: " + code);
            }
            header = headers.getFirst();
            status = getInteger(header, "status");
            siteId = getLong(header, "site_id");
            application = getString(header, "application");
            if (!isGiDocument(getString(header, "transaction"), getString(header, "trans_type"))
                    || status == null || (status != 1 && status != 2 && status != 3 && status != 5)) {
                throw new IllegalStateException("Phiếu GI đã thay đổi trong lúc chờ khóa nên không thể điều chỉnh: code="
                        + code + ", transaction=" + getString(header, "transaction")
                        + ", status=" + status);
            }
            if (isGiReturn(getString(header, "transaction"), getString(header, "trans_type"))) {
                validateGiReturnHasNoApInvoice(context, companyId, invHeaderId,
                        getString(header, "ref_code"), code);
            }
            if (status == 1) {
                dependencyValidator.validate(context, invHeaderId, code);
                return adjustGiWithCanonicalPipeline(
                        context, request, invHeaderId, code, itemsVal, true);
            }
            if (status == ApplicationConstants.STATUS_NEW) {
                validateNoApprovedInventoryHistory(companyId, invHeaderId,
                        "Không thể điều chỉnh GI nháp vì vẫn còn history tồn kho của lần duyệt trước");
                validateNoActiveGiAllocation(companyId, invHeaderId);
                return adjustGiWithCanonicalPipeline(
                        context, request, invHeaderId, code, itemsVal, false);
            }

            // 2. Query all inv_transactions under this header
            /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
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
    */
            String txSql = """
                    SELECT it.id, it.item_id, it.warehouse_id, it.quantity, it.unit_cost,
                           it.total_amount, it.lot_id, it.ref_id, it.ref_header_code,
                           it.pricing_method,
                           COALESCE((
                               SELECT SUM(ABS(lt.quantity) * COALESCE(lt.unit_cost_at_time, lt.unit_cost, 0))
                                      / NULLIF(SUM(ABS(lt.quantity)), 0)
                               FROM scm_inv_service.lot_transaction lt
                               WHERE lt.company_id = it.company_id
                                 AND lt.inv_transaction_id = it.id AND lt.status <> 0
                           ), lot.unit_cost, it.unit_cost) AS actual_unit_cost
                    FROM scm_inv_service.inv_transaction it
                    LEFT JOIN scm_inv_service.lot_master lot
                      ON lot.company_id = it.company_id AND lot.id = it.lot_id
                    WHERE it.company_id = :companyId AND it.inv_header_id = :invHeaderId
                    """;
            List<Map<String, Object>> existingTxs = mdCatalog.enrichMigrationItemConfigurations(context,
                    jdbcTemplate.queryForList(txSql, Map.of("companyId", companyId, "invHeaderId", invHeaderId)));

            // inv_transaction.lot_id có thể rỗng khi GI tự phân bổ nhiều lô. Luôn
            // lấy tập lô thực tế từ lot_transaction để xóa/replay đủ history.
            List<Map<String, Object>> lotLinks = jdbcTemplate.queryForList("""
                    SELECT lt.inv_transaction_id, lt.lot_id
                    FROM scm_inv_service.lot_transaction lt
                    WHERE lt.company_id = :companyId
                      AND lt.inv_header_id = :invHeaderId
                      AND lt.status <> 0
                    ORDER BY lt.inv_transaction_id, lt.id
                    """, Map.of("companyId", companyId, "invHeaderId", invHeaderId));
            Map<Long, Set<Long>> lotIdsByTransaction = new HashMap<>();
            Map<Long, Integer> lotTransactionCount = new HashMap<>();
            for (Map<String, Object> lotLink : lotLinks) {
                Long linkedTransactionId = getLong(lotLink, "inv_transaction_id");
                if (linkedTransactionId == null) {
                    continue;
                }
                lotTransactionCount.merge(linkedTransactionId, 1, Integer::sum);
                Long linkedLotId = getLong(lotLink, "lot_id");
                if (linkedLotId != null && linkedLotId > 0) {
                    lotIdsByTransaction.computeIfAbsent(linkedTransactionId, ignored -> new LinkedHashSet<>())
                            .add(linkedLotId);
                }
            }

            // Map existing transactions by itemId + "_" + warehouseId and by id
            Map<String, Map<String, Object>> txMap = new HashMap<>();
            Set<String> ambiguousItemWarehouseKeys = new HashSet<>();
            for (Map<String, Object> tx : existingTxs) {
                Long itemId = getLong(tx, "item_id");
                Long whId = getLong(tx, "warehouse_id");
                String itemWarehouseKey = itemId + "_" + whId;
                if (txMap.containsKey(itemWarehouseKey)) {
                    ambiguousItemWarehouseKeys.add(itemWarehouseKey);
                } else {
                    txMap.put(itemWarehouseKey, tx);
                }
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

            for (GiAdjustRowRequest adjItem : itemsVal) {
                if (adjItem == null) continue;

                Long itemId = adjItem.getItemId();
                Long whId = adjItem.getWarehouseId();
                Long txId = adjItem.getTransactionId();

                boolean isDelete = adjItem.getDelete() != null && adjItem.getDelete();

                Map<String, Object> tx = null;
                if (txId != null) {
                    tx = txMap.get(String.valueOf(txId));
                } else if (itemId != null && whId != null) {
                    String itemWarehouseKey = itemId + "_" + whId;
                    if (ambiguousItemWarehouseKeys.contains(itemWarehouseKey)) {
                        validationErrors.add("Có nhiều dòng giao dịch cùng item " + itemId
                                + " và kho " + whId + "; bắt buộc truyền transactionId");
                        continue;
                    }
                    tx = txMap.get(itemWarehouseKey);
                }

                if (tx == null) {
                    validationErrors.add("Không tìm thấy dòng giao dịch trong phiếu cho item " + itemId + " và kho " + whId);
                    continue;
                }

                Long finalTxId = getLong(tx, "id");
                Long finalItemId = getLong(tx, "item_id");
                Long finalWhId = getLong(tx, "warehouse_id");
                Long oldLotId = getLong(tx, "lot_id");
                Set<Long> actualOldLotIds = new LinkedHashSet<>(
                        lotIdsByTransaction.getOrDefault(finalTxId, Collections.emptySet()));
                if (oldLotId != null && oldLotId > 0) {
                    actualOldLotIds.add(oldLotId);
                }
                Long resolvedOldLotId = oldLotId;
                if ((resolvedOldLotId == null || resolvedOldLotId <= 0) && actualOldLotIds.size() == 1) {
                    resolvedOldLotId = actualOldLotIds.iterator().next();
                }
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
                    // Xóa theo transaction ngay cả khi inv_transaction.lot_id rỗng;
                    // GI tự phân bổ có thể có nhiều lot_transaction con.
                    lotHistoryDeletions.add(finalTxId);
                    lotTxDeletions.add(finalTxId);
                    affectedLotIds.addAll(actualOldLotIds);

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
                            if (MigrationConstants.Allocation.HOLD.equalsIgnoreCase(allocState)
                                    || MigrationConstants.Allocation.CONFIRMED.equalsIgnoreCase(allocState)) {
                                Long iwId = getLong(alloc, "item_warehouse_id");
                                BigDecimal executedQty = nvl(getBigDecimal(alloc, "executed_quantity"));
                                BigDecimal releaseQty = Optional.ofNullable(
                                        getBigDecimal(alloc, "remaining_quantity"))
                                        .orElse(nvl(getBigDecimal(alloc, "reserved_quantity"))
                                                .subtract(executedQty));
                                if (executedQty.compareTo(BigDecimal.ZERO) != 0
                                        || releaseQty.compareTo(BigDecimal.ZERO) < 0) {
                                    validationErrors.add("Allocation " + allocId
                                            + " của phiếu chờ duyệt không hợp lệ: executed="
                                            + executedQty + ", remaining=" + releaseQty);
                                    continue;
                                }
                                if (releaseQty.compareTo(BigDecimal.ZERO) > 0) {
                                    if (iwId == null) {
                                        validationErrors.add("Allocation " + allocId
                                                + " còn giữ " + releaseQty
                                                + " nhưng thiếu item_warehouse_id");
                                        continue;
                                    }
                                    Map<String, Object> iw = getOrLoadItemWarehouse(companyId, iwId, iwCache);
                                    if (iw == null) {
                                        validationErrors.add("Không tìm thấy item_warehouse " + iwId
                                                + " của allocation " + allocId);
                                        continue;
                                    }
                                    BigDecimal oldAllocatedGi = getBigDecimal(iw, "allocated_gi");
                                    BigDecimal oldAllocated = getBigDecimal(iw, "allocated");
                                    BigDecimal onHand = getBigDecimal(iw, "on_hand");

                                    if (onHand == null || nvl(oldAllocatedGi).compareTo(releaseQty) < 0
                                            || nvl(oldAllocated).compareTo(releaseQty) < 0) {
                                        validationErrors.add("Allocation " + allocId
                                                + " không khớp item_warehouse " + iwId
                                                + ": cần release=" + releaseQty
                                                + ", onHand=" + onHand
                                                + ", allocatedGi=" + nvl(oldAllocatedGi)
                                                + ", allocated=" + nvl(oldAllocated));
                                        continue;
                                    }
                                    BigDecimal newAllocatedGi = nvl(oldAllocatedGi).subtract(releaseQty);
                                    BigDecimal newAllocated = nvl(oldAllocated).subtract(releaseQty);
                                    BigDecimal newAvailable = onHand.subtract(newAllocated);

                                    iw.put("allocated_gi", newAllocatedGi);
                                    iw.put("allocated", newAllocated);
                                    iw.put("available", newAvailable);
                                    modifiedIwIds.add(iwId);
                                }
                            }
                        }
                    }

                } else {
                    if (lotTransactionCount.getOrDefault(finalTxId, 0) > 1) {
                        validationErrors.add("Dòng giao dịch " + finalTxId
                                + " đã tự phân bổ trên nhiều lot_transaction; không thể điều chỉnh "
                                + "số lượng/đơn giá/lô trực tiếp. Hãy rollback phiếu về nháp, "
                                + "sửa inv_transaction rồi chạy regenerate GI để phân bổ lại an toàn.");
                        continue;
                    }
                    affectedLotIds.addAll(actualOldLotIds);
                    BigDecimal newQty = adjItem.getNewQuantity() != null ? adjItem.getNewQuantity() : oldQty;
                    Long newLotId = adjItem.getNewLotId() != null ? adjItem.getNewLotId() : resolvedOldLotId;
                    String pricingMethod = getString(tx, "pricing_method");
                    boolean manualSpecificCost = ApplicationConstants.PricingMethod
                            .isManualSpecificCost(pricingMethod);
                    BigDecimal requestedUnitCost = adjItem.getNewUnitCost() == null
                            ? null : adjItem.getNewUnitCost();
                    BigDecimal newActualCost = manualSpecificCost
                            ? oldActualCost
                            : Optional.ofNullable(requestedUnitCost).orElse(oldActualCost);

                    if (newLotId != null && !Objects.equals(newLotId, resolvedOldLotId)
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

                    BigDecimal valuationUnitCost = MigrationPricingSupport.valuationUnitCost(
                            pricingMethod, getBigDecimal(tx, "standard_cost"),
                            newActualCost, finalItemId);
                    if (ApplicationConstants.PricingMethod.isStandardCost(
                            pricingMethod) && newLotId != null) {
                        valuationUnitCost = resolveLotStandardCost(
                                companyId, newLotId, valuationUnitCost, finalItemId);
                    }
                    BigDecimal issueUnitCost = MigrationPricingSupport.issueUnitCost(
                            pricingMethod,
                            requestedUnitCost == null && manualSpecificCost ? oldCost : requestedUnitCost,
                            newActualCost);
                    BigDecimal actualTotal = nvl(newQty).multiply(nvl(issueUnitCost));
                    BigDecimal inventoryTotal = nvl(newQty).multiply(nvl(newActualCost));
                    BigDecimal costVarianceAmount = MigrationPricingSupport.costVarianceAmount(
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
                            .addValue("itemUnit", getString(tx, "item_unit"))
                            .addValue("invTransactionId", finalTxId)
                            .addValue("quantity", newQty)
                            .addValue("unitCost", issueUnitCost)
                            .addValue("standardCost", valuationUnitCost)
                            .addValue("actualUnitCost", newActualCost)
                            .addValue("lotId", newLotId)
                            .addValue("requester", requester));

                    if (newLotId != null && !Objects.equals(newLotId, resolvedOldLotId)) {
                        String lotMasterSql = "SELECT id FROM scm_inv_service.lot_master WHERE company_id = :companyId AND id = :lotId LIMIT 1";
                        List<Long> lotMasterIds = jdbcTemplate.queryForList(lotMasterSql, Map.of("companyId", companyId, "lotId", newLotId), Long.class);
                        if (lotMasterIds.isEmpty()) {
                            validationErrors.add("Không tìm thấy lô mới với ID: " + newLotId);
                            continue;
                        }
                        affectedLotIds.addAll(actualOldLotIds);
                        affectedLotIds.add(newLotId);
                    } else if (newLotId != null && newLotId > 0) {
                        affectedLotIds.addAll(actualOldLotIds);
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
                            if (MigrationConstants.Allocation.HOLD.equalsIgnoreCase(allocState)
                                    || MigrationConstants.Allocation.CONFIRMED.equalsIgnoreCase(allocState)) {
                                BigDecimal executedQty = nvl(getBigDecimal(alloc, "executed_quantity"));
                                BigDecimal reservedQty = nvl(getBigDecimal(alloc, "reserved_quantity"));
                                BigDecimal remainingQty = Optional.ofNullable(
                                        getBigDecimal(alloc, "remaining_quantity"))
                                        .orElse(reservedQty.subtract(executedQty));
                                if (executedQty.compareTo(BigDecimal.ZERO) != 0
                                        || reservedQty.compareTo(nvl(oldQty)) != 0
                                        || remainingQty.compareTo(nvl(oldQty)) != 0) {
                                    validationErrors.add("Allocation " + allocId
                                            + " của phiếu chờ duyệt không khớp dòng GI: oldQty="
                                            + nvl(oldQty) + ", reserved=" + reservedQty
                                            + ", remaining=" + remainingQty + ", executed=" + executedQty
                                            + "; không thể điều chỉnh an toàn");
                                    continue;
                                }
                                BigDecimal diffQty = nvl(newQty).subtract(nvl(oldQty));
                                Long iwId = getLong(alloc, "item_warehouse_id");
                                if (diffQty.compareTo(BigDecimal.ZERO) != 0) {
                                    if (iwId == null) {
                                        validationErrors.add("Allocation " + allocId
                                                + " thiếu item_warehouse_id");
                                        continue;
                                    }
                                    Map<String, Object> iw = getOrLoadItemWarehouse(companyId, iwId, iwCache);
                                    if (iw == null) {
                                        validationErrors.add("Không tìm thấy item_warehouse " + iwId
                                                + " của allocation " + allocId);
                                        continue;
                                    }
                                    BigDecimal oldAllocatedGi = getBigDecimal(iw, "allocated_gi");
                                    BigDecimal oldAllocated = getBigDecimal(iw, "allocated");
                                    BigDecimal onHand = getBigDecimal(iw, "on_hand");

                                    BigDecimal newAllocatedGi = nvl(oldAllocatedGi).add(diffQty);
                                    BigDecimal newAllocated = nvl(oldAllocated).add(diffQty);
                                    BigDecimal newAvailable = nvl(onHand).subtract(newAllocated);
                                    if (onHand == null || newAllocatedGi.compareTo(BigDecimal.ZERO) < 0
                                            || newAllocated.compareTo(BigDecimal.ZERO) < 0
                                            || newAvailable.compareTo(BigDecimal.ZERO) < 0) {
                                        validationErrors.add("Điều chỉnh allocation " + allocId
                                                + " làm sai tồn kho " + iwId
                                                + ": onHand=" + onHand
                                                + ", allocatedGi=" + newAllocatedGi
                                                + ", allocated=" + newAllocated
                                                + ", available=" + newAvailable);
                                        continue;
                                    }

                                    iw.put("allocated_gi", newAllocatedGi);
                                    iw.put("allocated", newAllocated);
                                    iw.put("available", newAvailable);
                                    modifiedIwIds.add(iwId);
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

            // Xóa các bảng con trước inv_transaction để tuân thủ FK và
            // không để lại history/ref/allocation mồ côi.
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
            if (!txDeletions.isEmpty()) {
                jdbcTemplate.update("DELETE FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND id IN (:ids)", Map.of("companyId", companyId, "ids", txDeletions));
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
                /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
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
    */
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
                            unit = COALESCE(it.base_unit, it.unit, :itemUnit),
                            unit_cost = :unitCost,
                            standard_cost = :standardCost,
                            unit_cost_at_time = :actualUnitCost,
                            trans_code = header.trans_code,
                            update_by = :requester, modified_date = NOW()
                        FROM scm_inv_service.inv_transaction it
                        JOIN scm_inv_service.inv_header header
                          ON header.company_id = it.company_id AND header.id = it.inv_header_id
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
                String updateHeaderSql = "UPDATE scm_inv_service.inv_header SET total_amount = COALESCE(total_amount, 0) + :diff, update_by = :requester, modified_date = NOW() WHERE id = :id";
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
                    BigDecimal cost = qty.compareTo(BigDecimal.ZERO) > 0 ? amt.divide(qty, MigrationConstants.DECIMAL_CONTEXT) : BigDecimal.ZERO;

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
                        BigDecimal weightedCost = qty.compareTo(BigDecimal.ZERO) > 0 ? amt.divide(qty, MigrationConstants.DECIMAL_CONTEXT) : BigDecimal.ZERO;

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
                            loadConfiguredStandardCosts(context, affectedSiteIds);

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
                                BigDecimal outboundCost = headerTransaction != null
                                        && headerTransaction.startsWith(MigrationConstants.TransactionType.GI)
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
                        BigDecimal creationCost = null;

                        for (Map<String, Object> hist : rows) {
                            Long histId = getLong(hist, "id");
                            BigDecimal qty = getBigDecimal(hist, "quantity");
                            String cmd = getString(hist, "command");

                            BigDecimal q = nvl(qty);
                            if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                                runningAvailable = runningAvailable.add(q);

                                if (creationCost == null) {
                                    creationCost = getBigDecimal(hist, "unit_cost");
                                }
                            } else {
                                runningAvailable = runningAvailable.subtract(q);
                            }

                            lotHistUpdatesBatch.add(new MapSqlParameterSource()
                                    .addValue("id", histId)
                                    .addValue("available", runningAvailable));
                        }

                        if (rows.isEmpty() || creationCost == null) {
                            throw new IllegalStateException("Không thể replay lô " + lotId
                                    + " khi điều chỉnh GI: thiếu history tăng hoặc unit_cost");
                        }
                        MapSqlParameterSource lotMasterParam = new MapSqlParameterSource()
                                .addValue("id", lotId)
                                .addValue("available", runningAvailable)
                                .addValue("lotStatus", runningAvailable.compareTo(BigDecimal.ZERO) == 0 ? 0 : 1)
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
                                SET available = :available,
                                    unit_cost = :unitCost,
                                    total_amount = :totalAmount,
                                    status = :lotStatus,
                                    update_by = :requester,
                                    modified_date = NOW()
                                WHERE id = :id
                                """;
                            safeBatchUpdate(updateLotMasterWithCostSql, updatesWithCost);
                        }
                        if (!updatesWithoutCost.isEmpty()) {
                            String updateLotMasterWithoutCostSql = """
                                UPDATE scm_inv_service.lot_master
                                SET available = :available,
                                    status = :lotStatus,
                                    update_by = :requester,
                                    modified_date = NOW()
                                WHERE id = :id
                                """;
                            safeBatchUpdate(updateLotMasterWithoutCostSql, updatesWithoutCost);
                        }
                    }
                }
            }

            // Chốt lại bằng engine WAC dùng chung; phần replay legacy phía trên
            // chỉ giữ nhiệm vụ sửa quantity/history vật lý.
            validateNoNegativeAffectedInventory(
                    companyId, affectedSiteIds, affectedWhIds, affectedLotIds, code);
            recalculateAuthoritativeWac(context, request.getKey(), affectedSiteIds);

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
        return MigrationPricingSupport.requireStandardCost(
                values.isEmpty() ? fallback : values.getFirst(), "itemId", itemId);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> regenerate(RequestContext context, GiRegenerateRequest request) {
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

            if (!isGiDocument(invHeader.getTransaction(), invHeader.getTransType())) {

                throw new IllegalArgumentException("Chỉ cho phép sinh lại dữ liệu cho phiếu xuất kho (GI). Loại phiếu hiện tại: " + invHeader.getTransaction());
            }

            if (invHeader.getStatus() != 5) {
                throw new IllegalArgumentException("Phiếu xuất kho phải ở trạng thái nháp (status = 5) để sinh lại dữ liệu. Trạng thái hiện tại: " + invHeader.getStatus());
            }

            acquireGiLocks(context, invHeader.getId());
            invHeader = invHeaderRepo.findByCompanyIdAndCode(companyId, code)
                    .orElseThrow(() -> new IllegalStateException(
                            "Phiếu GI không còn tồn tại sau khi lấy Redis lock: " + code));
            if (!isGiDocument(invHeader.getTransaction(), invHeader.getTransType())
                    || invHeader.getStatus() == null || invHeader.getStatus() != 5) {
                throw new IllegalStateException("Phiếu GI đã thay đổi trong lúc chờ khóa nên không thể regenerate: "
                        + code + ", transaction=" + invHeader.getTransaction()
                        + ", status=" + invHeader.getStatus());
            }
            if (isGiReturn(invHeader.getTransaction(), invHeader.getTransType())) {
                validateGiReturnHasNoApInvoice(context, companyId, invHeader.getId(),
                        invHeader.getRefCode(), code);
            }
            validateNoApprovedInventoryHistory(companyId, invHeader.getId(),
                    "Không thể sinh lại GI nháp vì vẫn còn history tồn kho của lần duyệt trước");
            validateNoActiveGiAllocation(companyId, invHeader.getId());

            // 2. Load existing transactions under this header
            List<InvTransactionDTO> transactions = invTransactionService.getListDTOByHeaderIds(context, Set.of(invHeader.getId()));
            if (transactions == null || transactions.isEmpty()) {
                throw new IllegalArgumentException("Phiếu xuất kho không có dòng chi tiết giao dịch nào.");
            }

            // Force recalculating everything (e.g. lot mapping & accounting)
            for (InvTransactionDTO tx : transactions) {
                tx.setCheckId(tx.getId());
                // Giữ snapshot lô đích danh cũ làm input nếu pricing method hiện tại
                // yêu cầu chọn lô. Với FIFO/FEFO/LIFO, business handler không
                // dùng danh sách này để chọn lô mà vẫn tự phân bổ lại theo
                // lot_master; danh sách không rỗng còn buộc handler xóa lot cũ
                // trước khi ghi kết quả mới, tránh duplicate.
                tx.setLotMasterDTOs(toSelectedLotsForRegeneration(tx));
            }

            // 3. Build TransactionRequest
            TransactionRequest<InvTransactionDTO> txRequest = new TransactionRequest<>();
            txRequest.setTransactions(transactions);
            txRequest.setShowError(true);
            txRequest.setDeleteIds(new HashSet<>());

            // 4. Delegate to GITransactionHandler to delete old lot/accounting records and generate new ones
            Map<Long, List<InfoMessageDTO>> infoMessages =
                    giTransactionHandler.processSave(context, invHeader, txRequest);
            if (infoMessages != null && !infoMessages.isEmpty()) {
                throw new IllegalStateException("Không thể sinh lại dữ liệu GI " + code
                        + ": dữ liệu xuất kho/lô/hạch toán không hợp lệ. "
                        + "Toàn bộ transaction được rollback. Chi tiết=" + infoMessages);
            }

            Map<String, Object> result = new HashMap<>();
            result.put("status", "success");
            result.put("message", "Sinh lại dữ liệu lot_transaction và inv_accounting cho phiếu GI " + code + " thành công.");
            result.put("transactionCount", transactions.size());
            return result;
        } finally {
            syncLock.unlock();
        }
    }

    /**
     * Điều chỉnh GI đã duyệt bằng đúng pipeline lưu + duyệt chuẩn:
     * rollback vật lý -> sửa input transaction -> sinh lại lot/accounting -> duyệt lại.
     *
     * <p>Không tự viết lại công thức giá tại migration:</p>
     * <ul>
     *   <li>FIFO/LIFO/FEFO tự phân bổ đủ số lượng qua nhiều lô.</li>
     *   <li>LOT/MANUAL_SPECIFIC_COST chỉ dùng đúng lô được chọn.</li>
     *   <li>NO_COST, STANDARD_COST, MOVING_AVERAGE và AVERAGE_PERIOD dùng engine GI chung.</li>
     *   <li>Tổng tiền được roll-up lot_transaction -> inv_transaction -> inv_header.</li>
     * </ul>
     *
     * Toàn bộ chạy trong transaction của adjust; bất kỳ bước nào lỗi sẽ hoàn tác cả
     * rollback lẫn dữ liệu tái duyệt, không để phiếu ở trạng thái nửa vời.
     */
    private Map<String, Object> adjustGiWithCanonicalPipeline(
            RequestContext context,
            GiAdjustRequest request,
            Long invHeaderId,
            String code,
            List<GiAdjustRowRequest> adjustments,
            boolean reapprove) {
        List<InvTransactionDTO> transactions = invTransactionService.getListDTOByHeaderIds(
                context, Set.of(invHeaderId));
        if (transactions == null || transactions.isEmpty()) {
            throw new IllegalStateException("Phiếu GI " + code + " không có giao dịch để điều chỉnh.");
        }

        Map<Long, InvTransactionDTO> transactionById = transactions.stream()
                .filter(Objects::nonNull)
                .filter(transaction -> transaction.getId() != null)
                .collect(java.util.stream.Collectors.toMap(
                        InvTransactionDTO::getId,
                        transaction -> transaction,
                        (left, right) -> left,
                        LinkedHashMap::new));
        Set<Long> deleteIds = new LinkedHashSet<>();
        Set<Long> adjustedIds = new LinkedHashSet<>();

        for (GiAdjustRowRequest adjustment : adjustments) {
            if (adjustment == null) {
                throw new IllegalArgumentException("Dòng điều chỉnh GI không được để null.");
            }
            Long transactionId = adjustment.getTransactionId();
            if (transactionId == null) {
                throw new IllegalArgumentException(
                        "transactionId là bắt buộc cho mọi dòng điều chỉnh GI.");
            }
            if (!adjustedIds.add(transactionId)) {
                throw new IllegalArgumentException(
                        "transactionId " + transactionId + " bị truyền trùng trong yêu cầu điều chỉnh.");
            }

            InvTransactionDTO transaction = transactionById.get(transactionId);
            if (transaction == null) {
                throw new IllegalArgumentException("Không tìm thấy inv_transaction " + transactionId
                        + " thuộc phiếu GI " + code + ".");
            }
            if (Boolean.TRUE.equals(adjustment.getDelete())) {
                deleteIds.add(transactionId);
                continue;
            }

            BigDecimal oldQuantity = nvl(transaction.getQuantity());
            BigDecimal oldBaseQuantity = transaction.getBaseQuantity() == null
                    ? oldQuantity : transaction.getBaseQuantity();
            BigDecimal newQuantity = adjustment.getNewQuantity() == null
                    ? oldQuantity : adjustment.getNewQuantity();
            if (newQuantity.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Số lượng điều chỉnh của transaction "
                        + transactionId + " phải lớn hơn 0; muốn bỏ dòng phải truyền delete=true.");
            }

            BigDecimal newBaseQuantity = oldQuantity.compareTo(BigDecimal.ZERO) > 0
                    ? newQuantity.multiply(oldBaseQuantity)
                    .divide(oldQuantity, MigrationConstants.DECIMAL_CONTEXT)
                    : newQuantity;
            transaction.setQuantity(newQuantity);
            transaction.setBaseQuantity(newBaseQuantity);
            transaction.setCheckId(transactionId);

            String pricingMethod = transaction.getPricingMethod();
            boolean specificLot = ApplicationConstants.PricingMethod
                    .isSpecificLotSelection(pricingMethod);
            boolean manualSpecificCost = ApplicationConstants.PricingMethod
                    .isManualSpecificCost(pricingMethod);
            BigDecimal requestedUnitCost = adjustment.getNewUnitCost() == null
                    ? null : adjustment.getNewUnitCost();

            if (!manualSpecificCost && requestedUnitCost != null) {
                throw new IllegalArgumentException("Không được nhập đơn giá khi điều chỉnh transaction "
                        + transactionId + " có phương pháp " + pricingMethod
                        + "; đơn giá phải do engine GI xác định.");
            }
            if (requestedUnitCost != null && requestedUnitCost.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Đơn giá điều chỉnh của transaction "
                        + transactionId + " không được nhỏ hơn 0.");
            }

            if (specificLot) {
                Long selectedLotId = adjustment.getNewLotId() != null
                        ? adjustment.getNewLotId()
                        : resolveExistingSpecificLotId(transaction);
                if (selectedLotId == null || selectedLotId <= 0) {
                    throw new IllegalArgumentException("Transaction " + transactionId
                            + " dùng phương pháp " + pricingMethod + " nên bắt buộc có một lô đích danh.");
                }
                LotMasterDTO selectedLot = loadSelectedLotForGiAdjustment(
                        context.getCompanyId(), transaction, selectedLotId, newBaseQuantity, code);
                if (manualSpecificCost) {
                    BigDecimal manualCost = requestedUnitCost == null
                            ? transaction.getUnitCost() : requestedUnitCost;
                    selectedLot.setUnitCost(manualCost);
                    transaction.setUnitCost(manualCost);
                }
                transaction.setLotId(selectedLotId);
                transaction.setLotCode(selectedLot.getCode());
                transaction.setLotMasterDTOs(List.of(selectedLot));
            } else {
                // Danh sách cũ chỉ dùng để buộc save handler xóa các lot_transaction cũ.
                // Handler sẽ bỏ lựa chọn này và phân bổ lại từ lot_master theo pricing method.
                transaction.setLotMasterDTOs(toSelectedLotsForRegeneration(transaction));
                transaction.setLotId(null);
                transaction.setLotCode(null);
            }
        }

        List<InvTransactionDTO> retainedTransactions = transactions.stream()
                .filter(transaction -> !deleteIds.contains(transaction.getId()))
                .toList();
        if (reapprove && retainedTransactions.isEmpty()) {
            throw new IllegalArgumentException("Phiếu GI phải còn ít nhất một dòng giao dịch sau điều chỉnh.");
        }
        for (InvTransactionDTO transaction : retainedTransactions) {
            transaction.setCheckId(transaction.getId());
            if (transaction.getLotMasterDTOs() == null) {
                transaction.setLotMasterDTOs(toSelectedLotsForRegeneration(transaction));
            }
        }

        // Chỉ bắt đầu thay đổi DB sau khi toàn bộ request, transaction, lô và giá
        // đã vượt qua kiểm tra tiền điều kiện ở phía trên. Phiếu đã duyệt phải hoàn
        // vật lý về nháp trước; phiếu vốn đã ở status=5 không rollback lần nữa.
        if (reapprove) {
            rollback(context, GiRollbackRequest.builder()
                    .key(request.getKey())
                    .code(code)
                    .keepDocument(true)
                    .check(false)
                    .build());
        }

        InvHeader draftHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), code)
                .orElseThrow(() -> new IllegalStateException(
                        "Không tìm thấy GI " + code + " sau khi rollback về nháp."));
        if (!Objects.equals(draftHeader.getId(), invHeaderId)
                || !Objects.equals(draftHeader.getStatus(), ApplicationConstants.STATUS_NEW)) {
            throw new IllegalStateException("GI " + code
                    + " không ở trạng thái nháp sau rollback; không thể điều chỉnh an toàn.");
        }

        TransactionRequest<InvTransactionDTO> transactionRequest = new TransactionRequest<>();
        transactionRequest.setTransactions(retainedTransactions);
        transactionRequest.setDeleteIds(deleteIds);
        transactionRequest.setShowError(true);
        Map<Long, List<InfoMessageDTO>> infoMessages = giTransactionHandler.processSave(
                context, draftHeader, transactionRequest);
        if (infoMessages != null && !infoMessages.isEmpty()) {
            throw new IllegalStateException("Không thể điều chỉnh GI " + code
                    + ": dữ liệu số lượng/lô/giá/tài khoản không hợp lệ. Chi tiết=" + infoMessages);
        }

        if (reapprove) {
            int approvedHeaderRows = jdbcTemplate.update("""
                    UPDATE scm_inv_service.inv_header
                    SET status = 1, update_by = :requester, modified_date = NOW()
                    WHERE company_id = :companyId AND id = :headerId AND status = 5
                    """, Map.of(
                    "companyId", context.getCompanyId(),
                    "headerId", invHeaderId,
                    "requester", context.getRequester()));
            if (approvedHeaderRows != 1) {
                throw new IllegalStateException("Không thể chuyển GI " + code
                        + " từ nháp sang duyệt để chạy calculation; dữ liệu đã thay đổi đồng thời.");
            }
            com.xdp.scm_inv.sdk.dto.InvHeaderDTO approvedHeader =
                    invHeaderService.getById(context, invHeaderId);
            if (approvedHeader == null) {
                throw new IllegalStateException("Không đọc được GI " + code
                        + " để chạy lại calculation sau điều chỉnh.");
            }
            approvedHeader.setStatus(ApplicationConstants.STATUS_APPROVED);
            invHeaderService.processCalculationOnlyForPos(
                    context, approvedHeader, ApplicationConstants.STATUS_NEW);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "success");
        result.put("message", reapprove
                ? "Điều chỉnh và tái duyệt thành công phiếu xuất GI: " + code
                : "Điều chỉnh và sinh lại dữ liệu nháp thành công phiếu xuất GI: " + code);
        result.put("transactionCount", retainedTransactions.size());
        result.put("adjustedTransactionIds", adjustedIds);
        result.put("deletedTransactionIds", deleteIds);
        result.put("pricingPipeline", reapprove
                ? MigrationConstants.PricingPipeline.GI_CANONICAL_SAVE_AND_APPROVE
                : MigrationConstants.PricingPipeline.GI_CANONICAL_SAVE);
        result.put("glSynced", false);
        return result;
    }

    private Long resolveExistingSpecificLotId(InvTransactionDTO transaction) {
        if (transaction.getLotId() != null && transaction.getLotId() > 0) {
            return transaction.getLotId();
        }
        if (transaction.getLotTransactions() == null) {
            return null;
        }
        Set<Long> lotIds = transaction.getLotTransactions().stream()
                .filter(Objects::nonNull)
                .filter(lot -> lot.getStatus() == null || lot.getStatus() != 0)
                .map(com.xdp.scm_inv.sdk.dto.LotTransactionDTO::getLotId)
                .filter(Objects::nonNull)
                .filter(id -> id > 0)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        if (lotIds.size() != 1) {
            return null;
        }
        return lotIds.iterator().next();
    }

    private LotMasterDTO loadSelectedLotForGiAdjustment(
            Long companyId,
            InvTransactionDTO transaction,
            Long lotId,
            BigDecimal quantity,
            String code) {
        List<Map<String, Object>> lots = jdbcTemplate.queryForList("""
                SELECT id, code, item_id, site_id, warehouse_id, location_id,
                       unit, unit_cost, available, status
                FROM scm_inv_service.lot_master
                WHERE company_id = :companyId AND id = :lotId
                LIMIT 1
                """, Map.of("companyId", companyId, "lotId", lotId));
        if (lots.isEmpty()) {
            throw new IllegalArgumentException("Không tìm thấy lô " + lotId
                    + " để điều chỉnh GI " + code + ".");
        }
        Map<String, Object> row = lots.getFirst();
        if (!Objects.equals(getLong(row, "item_id"), transaction.getItemId())
                || !Objects.equals(getLong(row, "site_id"), transaction.getSiteId())
                || !Objects.equals(getLong(row, "warehouse_id"), transaction.getWarehouseId())
                || !Objects.equals(getLong(row, "location_id"), transaction.getLocationId())) {
            throw new IllegalArgumentException("Lô " + lotId
                    + " không thuộc đúng item/site/warehouse/location của transaction "
                    + transaction.getId() + ".");
        }

        LotMasterDTO selected = new LotMasterDTO();
        selected.setId(lotId);
        selected.setCode(getString(row, "code"));
        selected.setItemId(getLong(row, "item_id"));
        selected.setSiteId(getLong(row, "site_id"));
        selected.setWarehouseId(getLong(row, "warehouse_id"));
        selected.setLocationId(getLong(row, "location_id"));
        selected.setUnit(getString(row, "unit"));
        selected.setQuantity(quantity);
        selected.setAvailable(getBigDecimal(row, "available"));
        selected.setUnitCost(getBigDecimal(row, "unit_cost"));
        selected.setStatus(getInteger(row, "status"));
        return selected;
    }

    private List<LotMasterDTO> toSelectedLotsForRegeneration(InvTransactionDTO transaction) {
        if (transaction == null || transaction.getLotTransactions() == null) {
            return new ArrayList<>();
        }
        return transaction.getLotTransactions().stream()
                .filter(Objects::nonNull)
                .filter(lot -> lot.getStatus() == null || lot.getStatus() != 0)
                .filter(lot -> lot.getLotId() != null && lot.getLotId() > 0)
                .map(lot -> {
                    LotMasterDTO selected = new LotMasterDTO();
                    selected.setId(lot.getLotId());
                    selected.setCode(lot.getLotCode());
                    selected.setQuantity(nvl(lot.getQuantity()));
                    selected.setUnit(lot.getUnit());
                    selected.setUnitCost(lot.getUnitCost());
                    return selected;
                })
                .toList();
    }

    /**
     * Dùng chung namespace Redis lock với save/approve để rollback, adjust,
     * regenerate và delete không chạy đè lên writer tồn kho ở pod khác.
     */
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
private void acquireGiLocks(Long companyId, Long headerId) {
        redisLockService.acquireItemLocksUntilTransactionCompletion(List.of(
                RedisLockService.LockKeyBuilder.invHeader(companyId, headerId)));
        List<Map<String, Object>> stockRows = jdbcTemplate.queryForList("""
                SELECT item.code item_code,site.code site_code,
                       warehouse.code warehouse_code,lot.code lot_code
                FROM scm_inv_service.lot_transaction tx
                JOIN scm_inv_service.item item
                  ON item.company_id=tx.company_id AND item.id=tx.item_id
                LEFT JOIN scm_inv_service.site site
                  ON site.company_id=tx.company_id AND site.id=tx.site_id
                LEFT JOIN scm_inv_service.warehouse warehouse
                  ON warehouse.company_id=tx.company_id AND warehouse.id=tx.warehouse_id
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id=tx.company_id AND lot.id=tx.lot_id
                WHERE tx.company_id=:companyId AND tx.inv_header_id=:headerId AND tx.status<>0
                """, Map.of("companyId", companyId, "headerId", headerId));
        Set<String> keys = new LinkedHashSet<>();
        for (Map<String, Object> row : stockRows) {
            String itemCode = getString(row, "item_code");
            String siteCode = getString(row, "site_code");
            String warehouseCode = getString(row, "warehouse_code");
            String lotCode = getString(row, "lot_code");
            if (itemCode != null && siteCode != null) {
                keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, itemCode, siteCode));
                if (warehouseCode != null) {
                    keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(
                            companyId, itemCode, siteCode, warehouseCode));
                }
            }
            if (lotCode != null) keys.add(RedisLockService.LockKeyBuilder.lot(companyId, lotCode));
        }
        if (!keys.isEmpty()) {
            redisLockService.acquireItemLocksUntilTransactionCompletion(keys.stream().sorted().toList());
        }
    }
    */
    private void acquireGiLocks(RequestContext context, Long headerId) {
        Long companyId = context.getCompanyId();
        redisLockService.acquireItemLocksUntilTransactionCompletion(List.of(
                RedisLockService.LockKeyBuilder.invHeader(companyId, headerId)));
        List<Map<String, Object>> stockRows = mdCatalog.enrichCatalogMaps(context, jdbcTemplate.queryForList("""
                SELECT tx.item_id,tx.site_id,tx.warehouse_id,lot.code lot_code
                FROM scm_inv_service.lot_transaction tx
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id=tx.company_id AND lot.id=tx.lot_id
                WHERE tx.company_id=:companyId AND tx.inv_header_id=:headerId AND tx.status<>0
                """, Map.of("companyId", companyId, "headerId", headerId)));
        Set<String> keys = new LinkedHashSet<>();
        for (Map<String, Object> row : stockRows) {
            String itemCode = getString(row, "item_code");
            String siteCode = getString(row, "site_code");
            String warehouseCode = getString(row, "warehouse_code");
            String lotCode = getString(row, "lot_code");
            if (itemCode == null || siteCode == null || warehouseCode == null) {
                throw new IllegalStateException("Thiếu danh mục MD để khóa tồn của phiếu GI: " + headerId);
            }
            if (itemCode != null && siteCode != null) {
                keys.add(RedisLockService.LockKeyBuilder.itemSite(companyId, itemCode, siteCode));
                if (warehouseCode != null) {
                    keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(
                            companyId, itemCode, siteCode, warehouseCode));
                }
            }
            if (lotCode != null) keys.add(RedisLockService.LockKeyBuilder.lot(companyId, lotCode));
        }
        if (!keys.isEmpty()) {
            redisLockService.acquireItemLocksUntilTransactionCompletion(keys.stream().sorted().toList());
        }
    }

    private void validateNoApprovedInventoryHistory(Long companyId, Long headerId, String prefix) {
        Map<String, Object> params = Map.of("companyId", companyId, "headerId", headerId);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT source_table,history_id FROM (
                    SELECT 'item_site_history' source_table,id history_id
                    FROM scm_inv_service.item_site_history
                    WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1
                    UNION ALL
                    SELECT 'item_warehouse_history',id
                    FROM scm_inv_service.item_warehouse_history
                    WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1
                    UNION ALL
                    SELECT 'lot_history',id FROM scm_inv_service.lot_history
                    WHERE company_id=:companyId AND inv_header_id=:headerId AND status=1
                ) inventory_history
                ORDER BY source_table,history_id LIMIT 20
                """, params);
        if (!rows.isEmpty()) {
            throw new IllegalStateException(prefix + ": " + rows
                    + ". Hãy rollback phiếu đã duyệt trước khi thực hiện thao tác này.");
        }
    }

    private Map<String, Object> reloadGiHeader(Long companyId, Long headerId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id,code,transaction,trans_type,ref_code,status
                FROM scm_inv_service.inv_header
                WHERE company_id=:companyId AND id=:headerId LIMIT 1
                """, Map.of("companyId", companyId, "headerId", headerId));
        if (rows.isEmpty()) {
            throw new IllegalStateException("Phiếu GI không còn tồn tại sau khi lấy Redis lock: " + headerId);
        }
        return rows.getFirst();
    }

    private void validateNoActiveGiAllocation(Long companyId, Long headerId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id,type,state,reserved_quantity,executed_quantity,remaining_quantity,
                       item_warehouse_id
                FROM scm_inv_service.item_warehouse_allocation
                WHERE company_id=:companyId AND header_id=:headerId AND status<>0
                  AND UPPER(COALESCE(state,'')) IN ('HOLD','CONFIRMED')
                ORDER BY id LIMIT 20
                """, Map.of("companyId", companyId, "headerId", headerId));
        if (!rows.isEmpty()) {
            throw new IllegalStateException("Không thể sinh lại GI: phiếu vẫn còn allocation HOLD/CONFIRMED. "
                    + "Phải release giữ chỗ trước: " + rows);
        }
    }

    private void validateGiReturnHasNoApInvoice(
            RequestContext context, Long companyId, Long headerId,
            String grCode, String giCode) {
        if (grCode == null || grCode.isBlank()) {
            throw new IllegalStateException("Không thể rollback GI-RET " + giCode
                    + ": thiếu ref_code của phiếu GR gốc");
        }
        Set<Long> refTransactionIds = new HashSet<>(jdbcTemplate.queryForList("""
                SELECT DISTINCT ref_id FROM scm_inv_service.inv_transaction
                WHERE company_id=:companyId AND inv_header_id=:headerId
                  AND status<>0 AND ref_id IS NOT NULL
                """, Map.of("companyId", companyId, "headerId", headerId), Long.class));
        List<ApInvoiceTransactionDTO> invoices = Optional.ofNullable(
                sharedInvoiceAPI.getApInvoiceTransactionByGR(context, Set.of(grCode)))
                .orElse(Collections.emptyList());
        List<String> dependencies = invoices.stream()
                .filter(invoice -> grCode.equals(invoice.getGrHeaderCode()))
                .filter(invoice -> refTransactionIds.isEmpty()
                        || refTransactionIds.contains(invoice.getRefTransactionId()))
                .map(invoice -> grCode + "/" + invoice.getRefTransactionId())
                .distinct().toList();
        if (!dependencies.isEmpty()) {
            throw new IllegalStateException("Không thể rollback GI-RET " + giCode
                    + ": giao dịch GR gốc đã có hóa đơn AP/credit note liên kết "
                    + dependencies + ". Phải xử lý chứng từ AP trước.");
        }
    }

    private void recalculateAuthoritativeWac(
            RequestContext context, String key, Collection<Long> itemSiteIds) {
        if (itemSiteIds == null || itemSiteIds.isEmpty()) return;
        Set<Long> distinctIds = new LinkedHashSet<>(itemSiteIds);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id,item_id,site_id FROM scm_inv_service.item_site
                WHERE company_id=:companyId AND id IN (:itemSiteIds)
                ORDER BY id
                """, Map.of("companyId", context.getCompanyId(), "itemSiteIds", distinctIds));
        if (rows.size() != distinctIds.size()) {
            throw new IllegalStateException("Không thể replay WAC sau khi sửa GI: thiếu item_site. "
                    + "Yêu cầu=" + distinctIds + ", tìm thấy=" + rows);
        }
        List<ItemSiteTarget> targets = rows.stream()
                .map(row -> ItemSiteTarget.builder()
                        .itemId(getLong(row, "item_id"))
                        .siteId(getLong(row, "site_id"))
                        .build())
                .toList();
        if (targets.stream().anyMatch(target -> target.getItemId() == null
                || target.getSiteId() == null)) {
            throw new IllegalStateException("Không thể replay WAC sau khi sửa GI: item_site thiếu item/site "
                    + rows);
        }
        Map<String, Object> result = wacMigrationService.recalculateHistory(context,
                WacRecalculateRequest.builder()
                        .key(key).check(false).useProd(true).targetTable("prod")
                        .targets(targets).build());
        if (!"success".equals(result.get("status"))) {
            throw new IllegalStateException("Replay WAC sau khi sửa GI thất bại: " + result);
        }
    }

    private void validateNoNegativeAffectedInventory(
            Long companyId,
            Collection<Long> itemSiteIds,
            Collection<Long> itemWarehouseIds,
            Collection<Long> lotIds,
            String code) {
        List<Map<String, Object>> errors = new ArrayList<>();
        if (itemSiteIds != null && !itemSiteIds.isEmpty()) {
            errors.addAll(jdbcTemplate.queryForList("""
                    SELECT 'item_site' source_table,id parent_id,NULL::bigint history_id,
                           available,NULL::numeric on_hand
                    FROM scm_inv_service.item_site
                    WHERE company_id=:companyId AND id IN (:ids) AND COALESCE(available,0)<0
                    UNION ALL
                    SELECT 'item_site_history',item_site_id,id,available,NULL::numeric
                    FROM scm_inv_service.item_site_history
                    WHERE company_id=:companyId AND item_site_id IN (:ids)
                      AND status=1 AND COALESCE(available,0)<0
                    LIMIT 100
                    """, Map.of("companyId", companyId, "ids", new LinkedHashSet<>(itemSiteIds))));
        }
        if (itemWarehouseIds != null && !itemWarehouseIds.isEmpty()) {
            errors.addAll(jdbcTemplate.queryForList("""
                    SELECT 'item_warehouse' source_table,id parent_id,NULL::bigint history_id,
                           available,on_hand
                    FROM scm_inv_service.item_warehouse
                    WHERE company_id=:companyId AND id IN (:ids)
                      AND (COALESCE(available,0)<0 OR COALESCE(on_hand,0)<0)
                    UNION ALL
                    SELECT 'item_warehouse_history',item_warehouse_id,id,available,on_hand
                    FROM scm_inv_service.item_warehouse_history
                    WHERE company_id=:companyId AND item_warehouse_id IN (:ids) AND status=1
                      AND (COALESCE(available,0)<0 OR COALESCE(on_hand,0)<0)
                    LIMIT 100
                    """, Map.of("companyId", companyId, "ids", new LinkedHashSet<>(itemWarehouseIds))));
        }
        if (lotIds != null && !lotIds.isEmpty()) {
            errors.addAll(jdbcTemplate.queryForList("""
                    SELECT 'lot_master' source_table,id parent_id,NULL::bigint history_id,
                           available,NULL::numeric on_hand
                    FROM scm_inv_service.lot_master
                    WHERE company_id=:companyId AND id IN (:ids) AND COALESCE(available,0)<0
                    UNION ALL
                    SELECT 'lot_history',lot_id,id,available,NULL::numeric
                    FROM scm_inv_service.lot_history
                    WHERE company_id=:companyId AND lot_id IN (:ids)
                      AND status=1 AND COALESCE(available,0)<0
                    LIMIT 100
                    """, Map.of("companyId", companyId, "ids", new LinkedHashSet<>(lotIds))));
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Không thể hoàn tất rollback/điều chỉnh GI " + code
                    + ": replay làm âm tồn site/kho/vị trí/lô. Toàn bộ transaction sẽ rollback. "
                    + "Chi tiết=" + errors);
        }
    }

    private boolean isGiDocument(String transaction, String transType) {
        return MigrationConstants.TransactionType.GI.equalsIgnoreCase(transaction)
                || isGiReturn(transaction, transType);
    }

    private boolean isGiReturn(String transaction, String transType) {
        return "GI-RET".equalsIgnoreCase(transaction) || "GI-RET".equalsIgnoreCase(transType);
    }
}
