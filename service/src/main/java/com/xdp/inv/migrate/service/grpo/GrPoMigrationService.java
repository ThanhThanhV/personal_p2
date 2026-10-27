
package com.xdp.inv.migrate.service.grpo;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.handler.sync_calculation.common.WacCalculator;
import com.xdp.inv.migrate.constant.MigrationConstants;
import com.xdp.inv.migrate.dto.gr.GrAdjustRequest;
import com.xdp.inv.migrate.dto.gr.GrAdjustRowRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoCheckRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoResyncRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoRollbackRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoSyncRequest;
import com.xdp.inv.migrate.service.support.MigrationPricingSupport;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * MigrateDataService - Hỗ trợ kiểm tra và đồng bộ số lượng lớn phiếu GR từ PO sang Kho.
 * Thiết kế theo kiến trúc Batch Processing tối ưu hóa hiệu năng, xử lý in-memory tránh vòng lặp gọi DB.
 * <p>
 * Lưu ý nghiệp vụ:
 * - document_date bên PO tương ứng là Ngày nhập kho (Được lấy làm trans_date cho inv_header và xuyên suốt các bảng liên quan).
 * - trans_date bên PO tương ứng là Ngày giao dịch / Ngày nhận hàng (Chỉ dùng làm fallback nếu document_date rỗng).
 */
@Slf4j
@Service
public class GrPoMigrationService {

    // Khai báo các hằng số chuỗi cho gọn gàng và dễ quản lý
    private static final String APP_NAME = MigrationConstants.Application.PO_SERVICE;
    private static final String REF_TYPE_GR = MigrationConstants.ReferenceType.GR;
    private static final String TRANS_TYPE_IN = MigrationConstants.TransactionDirection.IN;
    private static final String TYPE_AVAILABLE = MigrationConstants.TransactionType.GR_PO;
    private static final String ACTION_GR = MigrationConstants.TransactionType.GR;
    private static final String CMD_INCREASE = MigrationConstants.Command.INCREASE;
    private static final String CMD_DECREASE = MigrationConstants.Command.DECREASE;
    private static final String METHOD_MIGRATION = MigrationConstants.MigrationMethod.MIGRATION;
    private static final String METHOD_ROLLBACK = MigrationConstants.MigrationMethod.ROLLBACK;
    private static final String STATE_SUCCESS = MigrationConstants.ResultState.SUCCESS;
    private static final String STATE_FAILED = MigrationConstants.ResultState.FAILED;
    private static final String ACC_TYPE_DEBIT = MigrationConstants.AccountingSide.DEBIT;
    private static final String ACC_TYPE_CREDIT = MigrationConstants.AccountingSide.CREDIT;
    private static final String ACCOUNT_VALIDATION_SOURCE = "GR_PO_MIGRATION";
    private static final String DOCUMENT_NO_PREFIX = "GR-";
    static final String LOT_TRANSACTION_INSERT_SQL =
            "INSERT INTO scm_inv_service.lot_transaction " +
                    "(id, company_id, create_by, update_by, create_date, modified_date, status, " +
                    "lot_id, inv_header_id, inv_transaction_id, item_id, site_id, warehouse_id, " +
                    "location_id, location_type, quantity, unit, unit_cost, standard_cost, unit_cost_at_time, " +
                    "trans_code, action, version) " +
                    "VALUES (:id, :companyId, :createBy, :updateBy, :createDate, :modifiedDate, :status, " +
                    ":lotId, :invHeaderId, :invTransactionId, :itemId, :siteId, :warehouseId, " +
                    ":locationId, :locationType, :quantity, :unit, :unitCost, :standardCost, :unitCostAtTime, " +
                    ":transCode, :action, :version)";
    private static final DateTimeFormatter DOCUMENT_DATE_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMdd").withZone(DateUtils.DEFAULT_ZONE_ID);

    private final NamedParameterJdbcTemplate jdbcTemplate;

    private final ReentrantLock syncLock = new ReentrantLock();

    private final ExecuteErpMdService executeErpMdService;
    private final PoReceivingBalanceService poReceivingBalanceService;
    private final RedisLockService redisLockService;
    private final AccountUsageValidator accountUsageValidator;
    private final LogSyncDataService logSyncDataService;

    private final GrPoMigrationReferenceSupport referenceSupport;

    @Autowired
    public GrPoMigrationService(
            NamedParameterJdbcTemplate jdbcTemplate,
            ExecuteErpMdService executeErpMdService,
            PoReceivingBalanceService poReceivingBalanceService,
            RedisLockService redisLockService,
            AccountUsageValidator accountUsageValidator,
            LogSyncDataService logSyncDataService,
            GrPoMigrationReferenceSupport referenceSupport
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.executeErpMdService = executeErpMdService;
        this.poReceivingBalanceService = poReceivingBalanceService;
        this.redisLockService = redisLockService;
        this.accountUsageValidator = accountUsageValidator;
        this.logSyncDataService = logSyncDataService;
        this.referenceSupport = referenceSupport;
    }

    /** Kiem tra metadata cuc bo; schema va marker PO duoc quan ly boi PO API. */
    public void verifySchema() {
        Boolean exists = jdbcTemplate.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM information_schema.columns
                WHERE table_schema='scm_inv_service' AND table_name='inv_header' AND column_name='data')
                """, Map.of(), Boolean.class);
        if (!Boolean.TRUE.equals(exists)) {
            throw new IllegalStateException(
                    "Chưa có cột inv_header.data. Vui lòng kiểm tra schema kho trước khi chạy migrate.");
        }
    }

    private static class ItemMeta {
        public Long id;
        public String code;
        public String name;
        public String unit;
        public String pricingMethod;
        public BigDecimal standardCost;
        public String accountId;

        public Boolean expiryManaged;

        public String expiryCalculationMethod;

        public Integer expiryDays;

        public Long expiryPolicyVersion;

        public Boolean useManualLot;
    }

    private static class ItemExchangeKey {
        public Long itemId;
        public String fromUnit;
        public String toUnit;

        ItemExchangeKey(Long itemId, String fromUnit, String toUnit) {
            this.itemId = itemId;
            this.fromUnit = fromUnit != null ? fromUnit : "";
            this.toUnit = toUnit != null ? toUnit : "";
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ItemExchangeKey that)) return false;
            return Objects.equals(itemId, that.itemId) &&
                    Objects.equals(fromUnit, that.fromUnit) &&
                    Objects.equals(toUnit, that.toUnit);
        }

        @Override
        public int hashCode() {
            return Objects.hash(itemId, fromUnit, toUnit);
        }
    }

    private static class ItemWarehouseState {
        public Long id;
        public Long siteId;
        public Long warehouseId;
        public Long itemId;
        public String unit;
        public BigDecimal available;
        public BigDecimal onHand;
        public BigDecimal allocated;
        public BigDecimal allocatedSo;
        public BigDecimal allocatedGi;
        public BigDecimal quantityPo;
        public BigDecimal quantityPp;
        public boolean isNew = false;
        public boolean isModified = false;
    }

    private static class ItemSiteState {
        public Long id;
        public Long siteId;
        public Long itemId;
        public String unit;
        public BigDecimal available;
        public BigDecimal averageCost;
        public BigDecimal standardCost;
        public boolean isNew = false;
        public boolean isModified = false;
    }

    private static class LotMasterState {
        public Long id;
        public String code;
        public BigDecimal quantity;
        public BigDecimal available;
        public BigDecimal unitCost;
        public BigDecimal totalAmount;
        public Long siteId;
        public Long warehouseId;
        public Long itemId;
        public boolean isNew = false;
        public boolean isModified = false;
    }

    private static class CoaMeta {
        public String accountCode;
        public Long coaId;
        public Long sobId;
    }

    private static class SourceReconcilePlan {
        final List<String> validationErrors = new ArrayList<>();
        final Set<Long> changedSourceIds = new LinkedHashSet<>();
        final Set<Long> updatedSourceIds = new LinkedHashSet<>();
        final Set<Long> newSourceIds = new LinkedHashSet<>();
        final Set<Long> deletedInventoryIds = new LinkedHashSet<>();
        final Map<Long, Long> inventoryIdBySourceId = new LinkedHashMap<>();
        final Map<Long, Long> newInventoryIdBySourceId = new LinkedHashMap<>();
        final Map<Long, BigDecimal> quantityBySourceId = new LinkedHashMap<>();
        final Map<Long, BigDecimal> costBySourceId = new LinkedHashMap<>();
        final Map<Long, BigDecimal> totalBySourceId = new LinkedHashMap<>();
        final Map<Long, InvTransactionDTO> expiryBySourceId = new LinkedHashMap<>();
        Instant receiptDate;
        SyncMetadata metadata;
    }

    // Đối tượng gom nhóm tất cả các siêu dữ liệu cần tải một lần từ DB

    private static class SyncMetadata {
        private boolean preserveHistoricalExpiry = true;
        public Map<Long, ItemMeta> itemMap;
        public Map<ItemExchangeKey, BigDecimal> exchangeMap;
        public Set<String> existingInvHeaders;
        public Map<String, CoaMeta> coaMap;
        public Set<String> postableAccountCodes;
        public Map<String, ItemWarehouseState> warehouseStateMap;
        public Map<String, ItemSiteState> siteStateMap;
        public Map<String, LotMasterState> lotStateMap;
        public Map<String, Integer> lotSeqMap;
        public Map<String, Integer> docSeqMap;
    }

    private static class BatchParameterSources {
        private long historyAuditOffsetMillis;

        final List<MapSqlParameterSource> headerInserts = new ArrayList<>();
        final List<MapSqlParameterSource> txInserts = new ArrayList<>();
        final List<MapSqlParameterSource> warehouseInserts = new ArrayList<>();
        final List<MapSqlParameterSource> warehouseUpdates = new ArrayList<>();
        final List<MapSqlParameterSource> warehouseHistoryInserts = new ArrayList<>();
        final List<MapSqlParameterSource> siteInserts = new ArrayList<>();
        final List<MapSqlParameterSource> siteUpdates = new ArrayList<>();
        final List<MapSqlParameterSource> siteHistoryInserts = new ArrayList<>();
        final List<MapSqlParameterSource> lotMasterInserts = new ArrayList<>();
        final List<MapSqlParameterSource> lotMasterUpdates = new ArrayList<>();
        final List<MapSqlParameterSource> lotHistoryInserts = new ArrayList<>();
        final List<MapSqlParameterSource> lotTxInserts = new ArrayList<>();
        final List<MapSqlParameterSource> accountingInserts = new ArrayList<>();
        final List<MapSqlParameterSource> logSyncInserts = new ArrayList<>();
        final List<MapSqlParameterSource> refUsageInserts = new ArrayList<>();

        /**
         * Mỗi dòng history trong cùng batch phải có một mốc audit xác định và tăng dần.
         * Không dùng Instant.now() trong vòng lặp vì đồng hồ hệ điều hành vẫn có thể trả về
         * cùng một giá trị khi batch chạy nhanh; requestTime + sequence giúp kết quả ổn định.
         */
        Instant nextHistoryAuditTime(Instant requestTime) {
            return requestTime.plusMillis(historyAuditOffsetMillis++);
        }
    }

    private void executeBatchWrites(BatchParameterSources bp) {
        executeBatchWrites(
                bp.headerInserts, bp.txInserts, bp.warehouseInserts, bp.warehouseUpdates, bp.warehouseHistoryInserts,
                bp.siteInserts, bp.siteUpdates, bp.siteHistoryInserts, bp.lotMasterInserts, bp.lotMasterUpdates, bp.lotHistoryInserts,
                bp.lotTxInserts, bp.accountingInserts, bp.logSyncInserts, bp.refUsageInserts
        );
    }

    /**
     * Tải toàn bộ dữ liệu cấu hình và trạng thái cần dùng từ DB lên RAM trong 8 câu lệnh SQL.
     */
    private SyncMetadata loadSyncMetadata(
            RequestContext context,
            List<Map<String, Object>> grHeaders,
            List<Map<String, Object>> grTransactions,
            String siteConfigType
    ) {
        Long companyId = context.getCompanyId();
        Set<String> codes = new HashSet<>();
        Set<String> transCodes = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        for (Map<String, Object> h : grHeaders) {
            String code = getString(h, "code");
            String transCode = getString(h, "trans_code");
            Long siteId = getLong(h, "site_id");
            if (!isBlank(code)) codes.add(code);
            if (!isBlank(transCode)) transCodes.add(transCode);
            if (siteId != null) siteIds.add(siteId);
        }

        Set<Long> itemIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        for (Map<String, Object> tx : grTransactions) {
            Long itemId = getLong(tx, "item_id");
            Long warehouseId = getLong(tx, "warehouse_id");
            if (itemId != null) itemIds.add(itemId);
            if (warehouseId != null) warehouseIds.add(warehouseId);
            Long sId = getLong(tx, "site_id");
            if (sId != null) {
                siteIds.add(sId);
            }
        }

        SyncMetadata meta = new SyncMetadata();
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            // Cùng khóa Item với API/import/MD trước khi chụp bộ cấu hình batch.
            redisLockService.acquireItemLocksUntilTransactionCompletion(itemIds.stream()
                    .map(id -> RedisLockService.LockKeyBuilder.itemId(companyId, id)).sorted().toList());
        }
        meta.itemMap = loadItems(companyId, itemIds);
        meta.exchangeMap = loadExchanges(companyId, itemIds);
        meta.existingInvHeaders = loadExistingInvHeaders(companyId, codes);
        meta.coaMap = loadTransCoas(context, transCodes);
        meta.postableAccountCodes = accountUsageValidator.loadPostableAccountCodes(
                context, ACCOUNT_VALIDATION_SOURCE);
        meta.warehouseStateMap = loadItemWarehouses(companyId, itemIds, siteIds, warehouseIds);
        meta.siteStateMap = loadItemSites(companyId, itemIds, siteIds, siteConfigType);

        meta.lotSeqMap = loadMaxLotSequences(companyId, itemIds);
        meta.lotStateMap = loadLotMasters(companyId, itemIds);

        Set<String> dates = new HashSet<>();
        Date fallbackDate = new Date();
        for (Map<String, Object> h : grHeaders) {
            dates.add(formatDocumentDate(resolveReceiverDate(h, fallbackDate)));
        }
        meta.docSeqMap = loadMaxDocSequences(companyId, dates);

        return meta;
    }

    /**
     * API kiểm tra dữ liệu trước khi đồng bộ (Dry Run).
     * Trả về danh sách lỗi chi tiết theo từng dòng của phiếu GR PO.
     */
    public List<Map<String, Object>> check(RequestContext context, String code) {
        List<String> codes = (code != null && !code.trim().isEmpty()) ? List.of(code) : Collections.emptyList();
        return check(context, codes, false, Collections.emptyList());
    }

    public List<Map<String, Object>> check(RequestContext context, String code, boolean showUsed) {
        List<String> codes = (code != null && !code.trim().isEmpty()) ? List.of(code) : Collections.emptyList();
        return check(context, codes, showUsed, Collections.emptyList());
    }

    public List<Map<String, Object>> check(RequestContext context, GrPoCheckRequest request) {
        List<String> codes = new ArrayList<>();
        boolean showUsed = false;
        List<String> simulatedTables = new ArrayList<>();
        Integer month = null;
        Integer year = null;
        List<String> ignoreCodes = new ArrayList<>();

        if (request != null) {
            if (request.getCodes() != null) {
                codes.addAll(request.getCodes());
            }
            if (request.getShowUsed() != null) {
                showUsed = request.getShowUsed();
            }
            if (request.getIgnoreCodes() != null) {
                ignoreCodes.addAll(request.getIgnoreCodes());
            }
        }

        return check(context, codes, showUsed, simulatedTables, month, year, ignoreCodes,
                request == null || !Boolean.FALSE.equals(request.getPreserveHistoricalExpiry()));
    }

    public List<Map<String, Object>> check(RequestContext context, List<String> codes, boolean showUsed) {
        return check(context, codes, showUsed, Collections.emptyList(), null, null);
    }

    public List<Map<String, Object>> check(RequestContext context, List<String> codes, boolean showUsed, List<String> simulatedTables) {
        return check(context, codes, showUsed, simulatedTables, null, null);
    }

    public List<Map<String, Object>> check(RequestContext context, List<String> codes, boolean showUsed, List<String> simulatedTables, Integer month, Integer year) {
        return check(context, codes, showUsed, simulatedTables, month, year, Collections.emptyList());
    }

    public List<Map<String, Object>> check(RequestContext context, List<String> codes, boolean showUsed, List<String> simulatedTables, Integer month, Integer year, List<String> ignoreCodes) {
        return check(context, codes, showUsed, simulatedTables, month, year, ignoreCodes, true);
    }

    private List<Map<String, Object>> check(RequestContext context, List<String> codes, boolean showUsed,
            List<String> simulatedTables, Integer month, Integer year,
            List<String> ignoreCodes, boolean preserveHistoricalExpiry) {
        Long companyId = context.getCompanyId();

        List<Map<String, Object>> grHeaders;
        if (codes != null && !codes.isEmpty()) {
            grHeaders = queryAllGrHeadersByCodes(companyId, codes);
        } else {
            grHeaders = queryUnsyncedGrHeaders(companyId, null, month, year);
        }

        // Lọc bỏ các mã phiếu cần bỏ qua
        Set<String> ignoreSet = new HashSet<>();
        if (ignoreCodes != null) {
            for (String ic : ignoreCodes) {
                if (ic != null && !ic.trim().isEmpty()) {
                    ignoreSet.add(ic.trim());
                }
            }
        }
        if (!grHeaders.isEmpty() && !ignoreSet.isEmpty()) {
            grHeaders = new ArrayList<>(grHeaders);

            grHeaders.removeIf(h -> {
                String c = getString(h, "code");
                return c != null && ignoreSet.contains(c);
            });
        }

        if (grHeaders.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> headerIds = new ArrayList<>();
        for (Map<String, Object> h : grHeaders) {
            headerIds.add(getLong(h, "id"));
        }

        List<Map<String, Object>> grTransactions = queryGrTransactions(companyId, headerIds);
        Map<Long, List<Map<String, Object>>> transactionsByHeaderId = indexTransactionsByHeaderId(grTransactions);
        String siteConfigType = getSiteConfigType(companyId);
        SyncMetadata meta = loadSyncMetadata(context, grHeaders, grTransactions, siteConfigType);
        meta.preserveHistoricalExpiry = preserveHistoricalExpiry;

        List<Map<String, Object>> results = new ArrayList<>();
        Date now = new Date();

        for (Map<String, Object> headerRow : grHeaders) {
            String grCode = getString(headerRow, "code");
            Long grId = getLong(headerRow, "id");
            Long siteId = getLong(headerRow, "site_id");

            Map<String, Object> checkResult = new HashMap<>();
            checkResult.put("id", grId);
            checkResult.put("code", grCode);

            if (meta.existingInvHeaders.contains(grCode)) {
                checkResult.put("status", "warning");
                checkResult.put("message", "Already synced in warehouse");
                if (showUsed) {
                    checkResult.put("usageDetails", getBusinessUsageDetails(companyId, grCode));
                }
                results.add(checkResult);
                continue;
            }

            List<Map<String, Object>> headerTransactions = transactionsByHeaderId.getOrDefault(grId, Collections.emptyList());
            List<String> errors = validateBusinessInMemory(headerRow, headerTransactions, meta.itemMap,
                    meta.coaMap, meta.exchangeMap, meta.postableAccountCodes);
            if (errors.isEmpty() && !Boolean.FALSE.equals(headerRow.get("sync_auto"))) {
                prepareSyncExpiryLines(context, headerRow, headerTransactions, meta, errors);
            }

            if (!errors.isEmpty()) {
                checkResult.put("status", "error");
                checkResult.put("errors", errors);
            } else {
                checkResult.put("status", "success");

                if (simulatedTables != null && !simulatedTables.isEmpty()) {
                    // Giả lập đồng bộ để sinh tham số SQL
                    BatchParameterSources singleParams = new BatchParameterSources();
                    syncSingleBusiness(context, companyId, headerRow, headerTransactions, meta, siteConfigType, now, singleParams, new ArrayList<>(), false);

                    // Gói dữ liệu giả lập trả về
                    Map<String, Object> simulatedData = new HashMap<>();
                    boolean showAll = false;

                    if (simulatedTables.contains("inv_header")) {
                        simulatedData.put("inv_header", getParamValues(singleParams.headerInserts));
                    }
                    if (simulatedTables.contains("inv_transaction")) {
                        simulatedData.put("inv_transaction", getParamValues(singleParams.txInserts));
                    }
                    if (simulatedTables.contains("lot_master")) {
                        simulatedData.put("lot_master", getParamValues(singleParams.lotMasterInserts));
                    }
                    if (simulatedTables.contains("lot_history")) {
                        simulatedData.put("lot_history", getParamValues(singleParams.lotHistoryInserts));
                    }
                    if (simulatedTables.contains("lot_transaction")) {
                        simulatedData.put("lot_transaction", getParamValues(singleParams.lotTxInserts));
                    }
                    if (simulatedTables.contains("item_warehouse_history")) {
                        simulatedData.put("item_warehouse_history", getParamValues(singleParams.warehouseHistoryInserts));
                    }

                    // Lấy thông tin trạng thái kho và nhà máy sau giả lập
                    List<Map<String, Object>> warehouseStates = new ArrayList<>();
                    List<Map<String, Object>> siteStates = new ArrayList<>();


                    if (simulatedTables.contains("item_warehouse") || simulatedTables.contains("item_site")) {
                        for (Map<String, Object> tx : grTransactions) {
                            if (grId.equals(getLong(tx, "header_id")) || grId.equals(getLong(tx, "inv_header_id"))) {
                                Long itemId = getLong(tx, "item_id");
                                Long whId = getLong(tx, "warehouse_id");
                                Long lineSiteId = getLong(tx, "site_id");
                                if (lineSiteId == null) {
                                    lineSiteId = siteId;
                                }
                                ItemMeta item = meta.itemMap.get(itemId);
                                if (item != null) {
                                    String unitKey = item.unit != null ? item.unit : "";

                                    if (simulatedTables.contains("item_warehouse")) {
                                        String iwKey = lineSiteId + "_" + whId + "_" + itemId + "_" + unitKey;
                                        ItemWarehouseState iw = meta.warehouseStateMap.get(iwKey);
                                        if (iw != null) {
                                            Map<String, Object> wMap = new HashMap<>();
                                            wMap.put("warehouseId", iw.warehouseId);
                                            wMap.put("itemId", iw.itemId);
                                            wMap.put("unit", iw.unit);
                                            wMap.put("available", iw.available);
                                            wMap.put("onHand", iw.onHand);
                                            wMap.put("isNew", iw.isNew);
                                            warehouseStates.add(wMap);
                                        }
                                    }

                                    if (simulatedTables.contains("item_site")) {
                                        Long mappedSiteId = "COMPANY".equalsIgnoreCase(siteConfigType) ? 0L : lineSiteId;
                                        String isKey = mappedSiteId + "_" + itemId + "_" + unitKey;
                                        ItemSiteState is = meta.siteStateMap.get(isKey);
                                        if (is != null) {
                                            Map<String, Object> sMap = new HashMap<>();
                                            sMap.put("siteId", is.siteId);
                                            sMap.put("itemId", is.itemId);
                                            sMap.put("unit", is.unit);
                                            sMap.put("available", is.available);
                                            sMap.put("averageCost", is.averageCost);
                                            sMap.put("isNew", is.isNew);
                                            siteStates.add(sMap);
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (simulatedTables.contains("item_warehouse")) {
                        simulatedData.put("item_warehouse", warehouseStates);
                    }
                    if (simulatedTables.contains("item_site")) {
                        simulatedData.put("item_site", siteStates);
                    }

                    checkResult.put("simulatedData", simulatedData);
                }
            }

            results.add(checkResult);
        }

        return results;
    }

    private List<Map<String, Object>> getParamValues(List<MapSqlParameterSource> sources) {
        if (sources == null) return Collections.emptyList();
        List<Map<String, Object>> list = new ArrayList<>();
        for (MapSqlParameterSource src : sources) {
            list.add(src.getValues());
        }
        return list;
    }

    /**
     * API thực thi đồng bộ dữ liệu số lượng lớn.
     * Sử dụng ReentrantLock để kiểm soát đồng quy.
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> sync(RequestContext context, String code) {
        List<String> codes = (code != null && !code.trim().isEmpty()) ? List.of(code) : Collections.emptyList();
        return sync(context, codes);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> sync(RequestContext context, GrPoSyncRequest request) {
        List<String> codes = new ArrayList<>();
        Integer month = null;
        Integer year = null;
        List<String> ignoreCodes = new ArrayList<>();

        if (request != null) {
            if (request.getCodes() != null) {
                codes.addAll(request.getCodes());
            }
            if (request.getIgnoreCodes() != null) {
                ignoreCodes.addAll(request.getIgnoreCodes());
            }
        }

        return sync(context, codes, month, year, ignoreCodes,
                request == null || !Boolean.FALSE.equals(request.getPreserveHistoricalExpiry()));
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> sync(RequestContext context, List<String> codes) {
        return sync(context, codes, null, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> sync(RequestContext context, List<String> codes, Integer month, Integer year) {
        return sync(context, codes, month, year, Collections.emptyList());
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> sync(RequestContext context, List<String> codes, Integer month, Integer year, List<String> ignoreCodes) {
        return sync(context, codes, month, year, ignoreCodes, true);
    }

    private Map<String, Object> sync(RequestContext context, List<String> codes, Integer month, Integer year,
            List<String> ignoreCodes, boolean preserveHistoricalExpiry) {
        long startTime = System.currentTimeMillis();
        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            acquireMigrationLock(companyId);
            verifySchema();
            if (codes != null && !codes.isEmpty()) {
                Set<String> requestedCodes = new LinkedHashSet<>(codes);
                if (ignoreCodes != null) requestedCodes.removeAll(ignoreCodes);
                for (String existingCode : loadExistingInvHeaders(companyId, requestedCodes)) {
                    saveBlockedSyncLog(context, existingCode, "SKIPPED",
                            "Already exists in warehouse; sync blocked for company_id="
                                    + companyId + ", application=" + APP_NAME + ", code=" + existingCode);
                }
            }

            // Lấy danh sách phiếu PO chưa sync
            List<Map<String, Object>> grHeaders;
            if (codes != null && !codes.isEmpty()) {
                grHeaders = queryUnsyncedGrHeadersByCodes(companyId, codes);
            } else {
                grHeaders = queryUnsyncedGrHeaders(companyId, null, month, year);
            }

            // Lọc bỏ các mã phiếu cần bỏ qua
            Set<String> ignoreSet = new HashSet<>();
            if (ignoreCodes != null) {
                for (String ic : ignoreCodes) {
                    if (ic != null && !ic.trim().isEmpty()) {
                        ignoreSet.add(ic.trim());
                    }
                }
            }
            if (!grHeaders.isEmpty() && !ignoreSet.isEmpty()) {
                grHeaders = new ArrayList<>(grHeaders);
                grHeaders.removeIf(h -> {
                    String c = getString(h, "code");
                    return c != null && ignoreSet.contains(c);
                });
            }

            if (grHeaders.isEmpty()) {
                long duration = System.currentTimeMillis() - startTime;
                Map<String, Object> emptyResp = new HashMap<>();
                emptyResp.put("total", 0);
                emptyResp.put("success", 0);
                emptyResp.put("failed", 0);
                emptyResp.put("skipped", 0);
                emptyResp.put("details", Collections.emptyList());
                emptyResp.put("timeElapsedMs", duration);
                emptyResp.put("timeElapsed", formatDuration(duration));
                return emptyResp;
            }

            // Chặn trước khi tải metadata/tính tồn: hai đầu phiếu nguồn cùng mã
            // không được tự chọn một phiếu hoặc cộng tồn hai lần.
            validateUniqueSourceHeaders(context, grHeaders);
            int total = grHeaders.size();

            // Tải chi tiết các giao dịch PO tương ứng
            List<Long> headerIds = new ArrayList<>();
            for (Map<String, Object> h : grHeaders) {

                headerIds.add(getLong(h, "id"));
            }
            // Dang ky callback truoc khi doc dong/metadata de loi validation cung tra marker ve false.
            for (Map<String, Object> header : grHeaders) {
                if (Boolean.FALSE.equals(header.get("sync_auto"))) {
                    referenceSupport.draftAttempt(context, getString(header, "code"));
                } else {
                    referenceSupport.attempt(context, List.of(getString(header, "code")));
                }
            }
            List<Map<String, Object>> grTransactions = queryGrTransactions(companyId, headerIds);
            Map<Long, List<Map<String, Object>>> transactionsByHeaderId = indexTransactionsByHeaderId(grTransactions);

            // 1. Tải siêu dữ liệu bulk từ DB lên RAM
            String siteConfigType = getSiteConfigType(companyId);
            SyncMetadata meta = loadSyncMetadata(context, grHeaders, grTransactions, siteConfigType);
            meta.preserveHistoricalExpiry = preserveHistoricalExpiry;

            // 2. Gom tham số chạy batch insert/update
            BatchParameterSources batchParams = new BatchParameterSources();
            List<Map<String, Object>> details = new ArrayList<>();
            int successCount = 0;
            int failedCount = 0;
            int skippedCount = 0;
            Date now = new Date();

            // 3. Tiến hành xử lý in-memory trên từng phiếu GR
            for (Map<String, Object> headerRow : grHeaders) {
                Long headerId = getLong(headerRow, "id");
                List<Map<String, Object>> headerTransactions = transactionsByHeaderId.getOrDefault(headerId, Collections.emptyList());
                String status = syncSingleBusiness(context, companyId, headerRow, headerTransactions, meta, siteConfigType, now, batchParams, details, true);
                switch (status) {
                    case "success" -> successCount++;
                    case "error" -> failedCount++;
                    case "skipped" -> skippedCount++;
                }
            }

            if (failedCount > 0) {
                List<String> errorMessages = new ArrayList<>();
                for (Map<String, Object> det : details) {
                    if ("error".equals(det.get("status"))) {
                        errorMessages.add("Voucher [" + det.get("code") + "]: " + det.get("message"));
                    }
                }
                throw new RuntimeException("Migration failed. One or more vouchers failed validation. Rolling back entire transaction. Details: " + errorMessages);
            }

            // Ghi nhận trạng thái thay đổi kho/nhà máy/lô hàng vào tham số SQL
            populateWarehouseSiteAndLotParameters(companyId, context, meta.warehouseStateMap, meta.siteStateMap, meta.lotStateMap,
                    batchParams.warehouseInserts, batchParams.warehouseUpdates, batchParams.siteInserts, batchParams.siteUpdates, batchParams.lotMasterUpdates);

            // 4. Thực thi ghi dữ liệu hàng loạt xuống Database
            executeBatchWrites(batchParams);

            // 4.5 Đồng bộ dữ liệu PoReceivingBalance và ItemWarehouse.quantityPo
            Set<String> syncedGrCodes = new HashSet<>();
            for (Map<String, Object> det : details) {
                if ("success".equals(det.get("status"))) {
                    syncedGrCodes.add((String) det.get("code"));
                }
            }
            if (!syncedGrCodes.isEmpty()) {
                syncPoReceivingBalanceAfterCommit(context, syncedGrCodes);
            }

            long duration = System.currentTimeMillis() - startTime;
            Map<String, Object> response = new HashMap<>();
            response.put("total", total);
            response.put("success", successCount);
            response.put("failed", failedCount);
            response.put("skipped", skippedCount);
            response.put("details", details);
            response.put("timeElapsedMs", duration);
            response.put("timeElapsed", formatDuration(duration));
            log.info("Migration completed in {}", formatDuration(duration));
            return response;
        } finally {
            syncLock.unlock();
        }
    }

    void validateUniqueSourceHeaders(RequestContext context, List<Map<String, Object>> headers) {
        Map<String, List<Long>> sourceIdsByCode = new LinkedHashMap<>();
        for (Map<String, Object> header : headers) {
            sourceIdsByCode.computeIfAbsent(getString(header, "code"), key -> new ArrayList<>())
                    .add(getLong(header, "id"));
        }
        List<String> errors = new ArrayList<>();
        sourceIdsByCode.forEach((code, ids) -> {
            if (ids.size() > 1) {
                String message = "Duplicate GR-PO source code; sync blocked for company_id="
                        + context.getCompanyId() + ", application=" + APP_NAME
                        + ", code=" + code + ", source_header_ids=" + ids;
                saveBlockedSyncLog(context, code, STATE_FAILED, message);
                errors.add(message);
            }
        });
        if (!errors.isEmpty()) {
            throw new IllegalStateException(String.join("; ", errors));
        }
    }

    private void saveBlockedSyncLog(RequestContext context, String code, String state, String message) {
        LogSyncData entry = LogSyncData.of(context, code, METHOD_MIGRATION, TYPE_AVAILABLE, state);
        entry.setEndDate(Instant.now());
        entry.setTimeSync(0.0);
        entry.setMessageError(message);
        entry.setStatus("SKIPPED".equals(state)
                ? ApplicationConstants.STATUS_ACTIVE : ApplicationConstants.ENTITY_INACTIVE);
        // Gọi bean riêng có REQUIRES_NEW: log vẫn còn khi batch nghiệp vụ rollback.
        logSyncDataService.saveLog(entry);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> rollback(RequestContext context, GrPoRollbackRequest request) {
        List<String> codes = new ArrayList<>();
        Integer month = null;
        Integer year = null;
        String application = null;
        boolean check = false;
        boolean keepDocument = false;

        if (request != null) {
            if (request.getCodes() != null) {
                codes.addAll(request.getCodes());
            }
            if (request.getCheck() != null) {
                check = request.getCheck();
            }
            keepDocument = Boolean.TRUE.equals(request.getKeepDocument());
        }

        return rollback(context, codes, month, year, application, check, keepDocument);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> rollback(
            RequestContext context, List<String> codes, Integer month, Integer year, String application, boolean isCheckOnly
    ) {
        return rollback(context, codes, month, year, application, isCheckOnly, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> rollback(
            RequestContext context, List<String> codes, Integer month, Integer year, String application,
            boolean isCheckOnly, boolean keepDocument
    ) {
        // Nếu không truyền gì (cả codes và month/year đều rỗng) thì không làm gì cả
        if ((codes == null || codes.isEmpty()) && (month == null || year == null)) {
            return Collections.emptyList();
        }

        long startTime = System.currentTimeMillis();
        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            if (!isCheckOnly) {
                acquireMigrationLock(companyId);
            }
            verifySchema();
            String requester = context.getRequester();
            Date now = new Date();

            // 1. Tìm thông tin inv_header trong DB dựa trên điều kiện động
            StringBuilder sqlBuilder = new StringBuilder("SELECT id, code FROM scm_inv_service.inv_header WHERE company_id = :companyId AND trans_type = :receiptType");
            Map<String, Object> sqlParams = new HashMap<>();
            sqlParams.put("companyId", companyId);
            sqlParams.put("receiptType", ApplicationConstants.TransactionType.GR_PO.getValue());

            if (codes != null && !codes.isEmpty()) {
                sqlBuilder.append(" AND code IN (:codes)");
                sqlParams.put("codes", codes);
            }

            if (application != null && !application.trim().isEmpty()) {
                sqlBuilder.append(" AND application = :application");
                sqlParams.put("application", application.trim());
            }

            if (year != null && month != null) {
                Calendar cal = Calendar.getInstance();
                cal.set(Calendar.YEAR, year);
                cal.set(Calendar.MONTH, month - 1);
                cal.set(Calendar.DAY_OF_MONTH, 1);
                cal.set(Calendar.HOUR_OF_DAY, 0);
                cal.set(Calendar.MINUTE, 0);
                cal.set(Calendar.SECOND, 0);
                cal.set(Calendar.MILLISECOND, 0);
                Date startDate = cal.getTime();

                cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH));
                cal.set(Calendar.HOUR_OF_DAY, 23);
                cal.set(Calendar.MINUTE, 59);
                cal.set(Calendar.SECOND, 59);
                cal.set(Calendar.MILLISECOND, 999);
                Date endDate = cal.getTime();

                sqlBuilder.append(" AND trans_date >= :startDate AND trans_date <= :endDate");
                sqlParams.put("startDate", startDate);
                sqlParams.put("endDate", endDate);
            }

            List<Map<String, Object>> headers = jdbcTemplate.queryForList(sqlBuilder.toString(), sqlParams);
            if (headers.isEmpty()) {
                return Collections.emptyList();
            }

            Map<String, Long> codeToHeaderId = new HashMap<>();
            List<Long> rollbackHeaderIds = new ArrayList<>();
            List<String> foundCodes = new ArrayList<>();
            for (Map<String, Object> h : headers) {
                String code = getString(h, "code");
                Long id = getLong(h, "id");
                if (code != null && id != null) {
                    codeToHeaderId.put(code, id);
                    rollbackHeaderIds.add(id);
                    foundCodes.add(code);
                }

            }

            Map<Long, String> receiptCodeById = codeToHeaderId.entrySet().stream()
                    .collect(java.util.stream.Collectors.toMap(Map.Entry::getValue, Map.Entry::getKey));

            // 2. Tìm chi tiết giao dịch để lấy lot_id
            List<Long> rollbackTxIds = new ArrayList<>();
            Map<Long, List<String>> lotToGrCodes = new HashMap<>(); // lot_id -> list of GR codes
            if (!rollbackHeaderIds.isEmpty()) {
                String txSql = "SELECT id, inv_header_id, lot_id, ref_header_code FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)";
                List<Map<String, Object>> txs = jdbcTemplate.queryForList(txSql, Map.of("companyId", companyId, "rollbackHeaderIds", rollbackHeaderIds));
                for (Map<String, Object> tx : txs) {
                    Long txId = getLong(tx, "id");
                    Long lotId = getLong(tx, "lot_id");
                    // Loi movement phai gan vao ma phieu kho, khong phai ma GR nguon.
                    String grCode = receiptCodeById.get(getLong(tx, "inv_header_id"));
                    if (txId != null) {
                        rollbackTxIds.add(txId);
                    }
                    if (lotId != null && lotId > 0 && grCode != null) {
                        lotToGrCodes.computeIfAbsent(lotId, k -> new ArrayList<>()).add(grCode);
                    }
                }
            }

            // 3. Thực hiện kiểm tra lot_id đã được sử dụng ở các phiếu khác chưa
            Map<String, List<String>> grCodeToErrors = new HashMap<>();
            if (!lotToGrCodes.isEmpty() && !rollbackHeaderIds.isEmpty()) {
                String checkSql = """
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
                          AND ih.transaction IN ('GI', 'TRANSFER', 'ADJ', 'ADJ-IN', 'ADJ-OUT')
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
                    BigDecimal qty = getBigDecimal(use, "quantity");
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

            // Mọi movement phía sau cùng item/site đều đã nhận chuỗi tồn/WAC sau GR.
            // Bao gồm nhập, xuất, điều chỉnh tăng/giảm và cả hai vế điều chuyển.
            List<String> downstreamMovementErrors = findUnsafeDownstreamMovements(companyId, rollbackTxIds);
            if (!downstreamMovementErrors.isEmpty()) {
                for (String grCode : foundCodes) {
                    grCodeToErrors.computeIfAbsent(grCode, ignored -> new ArrayList<>())
                            .addAll(downstreamMovementErrors);
                }
            }
            if (!rollbackTxIds.isEmpty()) {
                try {
                    validateAccountingPairs(companyId, rollbackTxIds, "rollback GR-PO");
                } catch (IllegalStateException exception) {
                    for (String grCode : foundCodes) {
                        grCodeToErrors.computeIfAbsent(grCode, ignored -> new ArrayList<>())
                                .add(exception.getMessage());
                    }
                }
            }

            // 4. Tổ chức kết quả kiểm tra cho từng mã phiếu yêu cầu/tìm thấy
            List<Map<String, Object>> results = new ArrayList<>();
            List<String> allErrors = new ArrayList<>();

            List<String> codesToReport = (codes != null && !codes.isEmpty()) ? codes : foundCodes;

            for (String code : codesToReport) {
                Map<String, Object> res = new HashMap<>();
                res.put("code", code);
                res.put("checkOnly", isCheckOnly);
                res.put("keepDocument", keepDocument);
                res.put("mode", MigrationConstants.RollbackMode.of(keepDocument));
                res.put("targetStatus", keepDocument ? 5 : null);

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
                    res.put("readyForReapproval", keepDocument);
                    res.put("keptTables", keepDocument
                            ? List.of("inv_header", "inv_transaction", "inv_accounting")
                            : Collections.emptyList());
                    res.put("deletedTables", keepDocument
                            ? List.of("lot_transaction", "lot_history", "item_warehouse_history",
                                    "item_site_history", "orphan lot_master", "PO reference release API")
                            : List.of("inv_header", "inv_transaction", "inv_accounting", "lot_transaction",
                                    "lot_history", "item_warehouse_history", "item_site_history",
                                    "orphan lot_master", "PO reference release API"));
                    res.put("message", keepDocument
                            ? "Hợp lệ để rollback và giữ phiếu nháp chờ phê duyệt lại"
                            : "Hợp lệ để rollback và xóa hẳn chứng từ INV");
                }
                results.add(res);
            }

            // Nếu không phải chỉ kiểm tra (chạy rollback thực tế)
            if (!isCheckOnly) {
                if (!allErrors.isEmpty()) {
                    throw new RuntimeException("Rollback failed due to validation errors. Details: " + allErrors);
                }

                if (!rollbackHeaderIds.isEmpty()) {
                    // Bước 5: Tìm các ID bị ảnh hưởng trước khi xóa lịch sử
                    String whHistSql = "SELECT DISTINCT item_warehouse_id FROM scm_inv_service.item_warehouse_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)";
                    List<Long> affectedWhIds = jdbcTemplate.queryForList(whHistSql, Map.of("companyId", companyId, "rollbackHeaderIds", rollbackHeaderIds), Long.class);

                    String siteHistSql = "SELECT DISTINCT item_site_id FROM scm_inv_service.item_site_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)";
                    List<Long> affectedSiteIds = jdbcTemplate.queryForList(siteHistSql, Map.of("companyId", companyId, "rollbackHeaderIds", rollbackHeaderIds), Long.class);

                    String lotHistSql = "SELECT DISTINCT lot_id FROM scm_inv_service.lot_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)";
                    List<Long> affectedLotIds = jdbcTemplate.queryForList(lotHistSql, Map.of("companyId", companyId, "rollbackHeaderIds", rollbackHeaderIds), Long.class);

                    // Bước 6: Tiến hành xóa dữ liệu liên quan
                    Map<String, Object> params = new HashMap<>();
                    params.put("companyId", companyId);
                    params.put("rollbackHeaderIds", rollbackHeaderIds);
                    params.put("rollbackTxIds", rollbackTxIds);
                    params.put("codes", foundCodes);

                    // Xóa các bảng lịch sử
                    jdbcTemplate.update("DELETE FROM scm_inv_service.item_warehouse_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)", params);
                    jdbcTemplate.update("DELETE FROM scm_inv_service.item_site_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)", params);
                    jdbcTemplate.update("DELETE FROM scm_inv_service.lot_history WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)", params);

                    // lot_transaction là kết quả thực thi của lần duyệt cũ, cả hai chế độ đều phải xóa.
                    if (!rollbackTxIds.isEmpty()) {
                        jdbcTemplate.update("DELETE FROM scm_inv_service.lot_transaction WHERE company_id = :companyId AND inv_transaction_id IN (:rollbackTxIds)", params);
                    }

                    // Ref usage cũng thuộc lần duyệt cũ; lần phê duyệt lại sẽ sinh lại từ các transaction giữ nguyên.
                    // Chi go usage cua dung phieu kho; PO thuc hien qua API va bu lai neu rollback.
                    Set<String> releasedSources = referenceSupport.releaseReceipts(context, rollbackHeaderIds);

                    // Sau khi xóa lot_history của lần duyệt cũ, lot không còn movement nào phải được xóa
                    // trước inv_transaction để tránh tham chiếu treo. Lot dùng chung hợp lệ vẫn được giữ.
                    if (!affectedLotIds.isEmpty()) {
                        Map<String, Object> lotCleanupParams = Map.of("companyId", companyId,
                                "lotIds", affectedLotIds, "requester", requester);
                        jdbcTemplate.update("""
                                DELETE FROM scm_inv_service.lot_master lot
                                WHERE lot.company_id = :companyId AND lot.id IN (:lotIds)
                                  AND NOT EXISTS (
                                      SELECT 1 FROM scm_inv_service.lot_history history
                                      WHERE history.company_id = lot.company_id
                                        AND history.lot_id = lot.id AND history.status = 1
                                  )
                                """, lotCleanupParams);
                        jdbcTemplate.update("""
                                WITH source AS (
                                    SELECT DISTINCT ON (history.lot_id)
                                           history.lot_id, history.inv_header_id,
                                           history.inv_transaction_id, history.unit_cost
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
                                    unit_cost = source.unit_cost,
                                    update_by = :requester, modified_date = NOW()
                                FROM source
                                WHERE lot.company_id = :companyId AND lot.id = source.lot_id
                                """, lotCleanupParams);
                    }

                    if (keepDocument) {
                        // Giữ đúng ba bảng chứng từ. lot_id phải rỗng để GRCalculationHandler tạo lot mới
                        // và processUpdateByLot gán lại lot_id theo từng inv_transaction khi phê duyệt lại.
                        jdbcTemplate.update("""
                                UPDATE scm_inv_service.inv_transaction
                                SET lot_id = NULL, status = 1,
                                    update_by = :requester, modified_date = NOW()
                                WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)
                                """, Map.of("companyId", companyId, "rollbackHeaderIds", rollbackHeaderIds,
                                "requester", requester));
                        if (!rollbackTxIds.isEmpty()) {
                            jdbcTemplate.update("""
                                    UPDATE scm_inv_service.inv_accounting
                                    SET status = 1, update_by = :requester, modified_date = NOW()
                                    WHERE company_id = :companyId
                                      AND inv_transaction_id IN (:rollbackTxIds)
                                    """, Map.of("companyId", companyId, "rollbackTxIds", rollbackTxIds,
                                    "requester", requester));
                        }
                        jdbcTemplate.update("""
                                UPDATE scm_inv_service.inv_header
                                SET status = 5, update_by = :requester, modified_date = NOW()
                                WHERE company_id = :companyId AND id IN (:rollbackHeaderIds)
                                """, Map.of("companyId", companyId, "rollbackHeaderIds", rollbackHeaderIds,
                                "requester", requester));
                        // Phiếu đã hoàn tồn và chỉ còn bản nháp nên không còn được xem là đã sync hiệu lực.
                        // sync vẫn không insert trùng vì query nguồn luôn NOT EXISTS inv_header theo code/app.

                    } else {
                        // Xóa đúng thứ tự bảng con -> bảng cha.
                        if (!rollbackTxIds.isEmpty()) {
                            jdbcTemplate.update("DELETE FROM scm_inv_service.inv_accounting WHERE company_id = :companyId AND inv_transaction_id IN (:rollbackTxIds)", params);
                        }
                        jdbcTemplate.update("DELETE FROM scm_inv_service.inv_transaction WHERE company_id = :companyId AND inv_header_id IN (:rollbackHeaderIds)", params);
                        jdbcTemplate.update("DELETE FROM scm_inv_service.inv_header WHERE company_id = :companyId AND id IN (:rollbackHeaderIds)", params);

                    }

                    // Bước 7: Cập nhật lại số liệu tồn kho từ lịch sử còn lại cho các ID bị ảnh hưởng bằng cách dùng câu SQL gộp (Bulk Update) tránh gọi DB trong vòng lặp (N+1 query)
                    // 7.1 Cập nhật Item Warehouse
                    if (!affectedWhIds.isEmpty()) {
                        replayItemWarehouseHistories(companyId, requester, affectedWhIds);
                        String bulkUpdateWhSql = """
                                WITH history_totals AS (
                                    SELECT iw2.id AS item_warehouse_id,
                                           COALESCE(SUM(CASE
                                               WHEN iwh.command = 'INCREASE' THEN iwh.quantity
                                               WHEN iwh.id IS NOT NULL THEN -iwh.quantity
                                               ELSE 0
                                           END), 0.0) AS quantity
                                    FROM scm_inv_service.item_warehouse iw2
                                    LEFT JOIN scm_inv_service.item_warehouse_history iwh
                                      ON iwh.company_id = iw2.company_id
                                     AND iwh.item_warehouse_id = iw2.id
                                     AND iwh.status = 1
                                    WHERE iw2.company_id = :companyId
                                      AND iw2.id IN (:whIds)
                                    GROUP BY iw2.id
                                )
                                UPDATE scm_inv_service.item_warehouse AS iw
                                SET on_hand = ht.quantity,
                                    available = ht.quantity - COALESCE(iw.allocated, 0.0),
                                    update_by = :requester,
                                    modified_date = NOW()
                                FROM history_totals ht
                                WHERE iw.id = ht.item_warehouse_id
                                  AND iw.company_id = :companyId
                                """;
                        jdbcTemplate.update(bulkUpdateWhSql, Map.of(
                                "companyId", companyId, "whIds", affectedWhIds, "requester", requester));
                    }

                    // 7.2 Cập nhật Item Site (Tính toán lại giá trung bình theo trình tự lịch sử còn lại)
                    if (!affectedSiteIds.isEmpty()) {
                        // 1. Truy vấn đơn giá bình quân gia quyền của từng đầu phiếu (inv_header) từ inv_transaction
                        // Dùng COALESCE(base_quantity, quantity) và COALESCE(base_unit, unit) để tương thích cả phiếu migration và phiếu thường
                        String txSummarySql = """
                                SELECT tx.inv_header_id, is_table.id AS item_site_id,
                                       SUM(COALESCE(tx.base_quantity, tx.quantity)) AS total_qty,
                                       SUM(COALESCE(tx.base_quantity, tx.quantity)
                                           * COALESCE(actual.actual_unit_cost, tx.unit_cost, 0)) AS total_amount
                                FROM scm_inv_service.inv_transaction tx
                                JOIN scm_inv_service.inv_header txh
                                  ON txh.company_id = tx.company_id
                                 AND txh.id = tx.inv_header_id
                                 AND txh.status = 1
                                JOIN scm_inv_service.item_site is_table ON tx.company_id = is_table.company_id
                                    AND tx.item_id = is_table.item_id
                                    AND (is_table.site_id = 0 OR tx.site_id = is_table.site_id)
                                    AND (LOWER(COALESCE(tx.base_unit, tx.unit)) = LOWER(is_table.unit) OR (COALESCE(tx.base_unit, tx.unit) IS NULL AND is_table.unit IS NULL))
                                LEFT JOIN (
                                    SELECT inv_transaction_id,
                                           SUM(quantity * COALESCE(unit_cost_at_time, unit_cost, 0))
                                           / NULLIF(SUM(quantity), 0) AS actual_unit_cost
                                    FROM scm_inv_service.lot_transaction
                                    WHERE company_id = :companyId AND status = 1
                                    GROUP BY inv_transaction_id
                                ) actual ON actual.inv_transaction_id = tx.id
                                WHERE tx.company_id = :companyId AND tx.status <> 0 AND is_table.id IN (:siteIds)
                                GROUP BY tx.inv_header_id, is_table.id
                                """;
                        List<Map<String, Object>> txSummaries = jdbcTemplate.queryForList(txSummarySql, Map.of("companyId", companyId, "siteIds", affectedSiteIds));

                        // Map lưu unit_cost thực tế theo inv_header_id + "_" + item_site_id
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

                        // 2. Truy vấn trình tự lịch sử còn lại
                        String querySql = """
                                SELECT ish.id, ish.item_site_id, ish.inv_header_id, ish.quantity, ish.command,
                                       ish.last_cost, ih.transaction AS header_transaction,
                                       ih.trans_type AS header_trans_type, ih.ref_type AS header_ref_type
                                FROM scm_inv_service.item_site_history ish
                                LEFT JOIN scm_inv_service.inv_header ih
                                  ON ih.company_id = ish.company_id AND ih.id = ish.inv_header_id
                                WHERE ish.company_id = :companyId
                                  AND ish.item_site_id IN (:siteIds) AND ish.status = 1
                                  AND ih.status = 1
                                ORDER BY ish.item_site_id,
                                         COALESCE(ih.trans_date, ish.create_date),
                                         ish.inv_header_id,
                                         ish.id
                                """;
                        List<Map<String, Object>> histories = jdbcTemplate.queryForList(querySql, Map.of("companyId", companyId, "siteIds", affectedSiteIds));

                        Map<Long, List<Map<String, Object>>> historyMap = new LinkedHashMap<>();
                        for (Map<String, Object> hist : histories) {
                            Long siteIdKey = getLong(hist, "item_site_id");
                            if (siteIdKey != null) {
                                historyMap.computeIfAbsent(siteIdKey, k -> new ArrayList<>()).add(hist);
                            }
                        }

                        List<MapSqlParameterSource> siteUpdates = new ArrayList<>();
                        List<MapSqlParameterSource> siteHistoryUpdates = new ArrayList<>();

                        Map<Long, BigDecimal> configuredStandardCostBySite = new HashMap<>();
                        Set<Long> standardCostSiteIds = new HashSet<>();
                        for (Map<String, Object> configRow : jdbcTemplate.queryForList("""
                                SELECT site.id AS item_site_id, item.pricing_method, item.standard_cost
                                FROM scm_inv_service.item_site site
                                JOIN scm_inv_service.item item
                                  ON item.company_id = site.company_id AND item.id = site.item_id
                                WHERE site.company_id = :companyId AND site.id IN (:siteIds)
                                """, Map.of("companyId", companyId, "siteIds", affectedSiteIds))) {
                            Long configuredSiteId = getLong(configRow, "item_site_id");
                            if (ApplicationConstants.PricingMethod.isStandardCost(
                                    getString(configRow, "pricing_method"))) {
                                BigDecimal configuredCost = getBigDecimal(configRow, "standard_cost");
                                standardCostSiteIds.add(configuredSiteId);
                                configuredStandardCostBySite.put(configuredSiteId,
                                        MigrationPricingSupport.requireStandardCost(
                                                configuredCost, "itemSiteId", configuredSiteId));
                            }
                        }

                        for (Long siteIdKey : affectedSiteIds) {
                            List<Map<String, Object>> rows = historyMap.getOrDefault(siteIdKey, Collections.emptyList());

                            BigDecimal available = BigDecimal.ZERO;
                            BigDecimal runningTotalAmount = BigDecimal.ZERO;
                            BigDecimal averageCost = BigDecimal.ZERO;
                            BigDecimal lastCost = BigDecimal.ZERO;
                            boolean standardCostMethod = standardCostSiteIds.contains(siteIdKey);
                            BigDecimal standardCost = standardCostMethod
                                    ? configuredStandardCostBySite.get(siteIdKey) : BigDecimal.ZERO;

                            for (Map<String, Object> row : rows) {
                                Long histId = getLong(row, "id");
                                Long headerId = getLong(row, "inv_header_id");
                                BigDecimal qty = getBigDecimal(row, "quantity");
                                String cmd = getString(row, "command");
                                String headerTransaction = getString(row, "header_transaction");
                                String headerTransType = getString(row, "header_trans_type");
                                String headerRefType = getString(row, "header_ref_type");

                                BigDecimal q = nvl(qty);
                                // Lấy đơn giá thực tế bình quân của cả phiếu từ txCostMap
                                String costKey = headerId + "_" + siteIdKey;
                                BigDecimal itemCost = txCostMap.get(costKey);
                                if (itemCost == null) {
                                    itemCost = getBigDecimal(row, "last_cost");
                                    if (itemCost != null) {
                                        log.warn("Rollback WAC uses item_site_history.last_cost fallback | historyId={} | invHeaderId={} | itemSiteId={} | unitCost={}",
                                                histId, headerId, siteIdKey, itemCost);
                                    }
                                }

                                // Dữ liệu cũ trước khi áp dụng dòng giao dịch hiện tại
                                Map<String, Object> oldSiteData = new HashMap<>();
                                oldSiteData.put("id", siteIdKey);
                                oldSiteData.put("available", available);
                                oldSiteData.put("lastCost", lastCost);
                                oldSiteData.put("averageCost", averageCost);
                                oldSiteData.put("standardCost", standardCost);
                                String oldDataJson = toJson(oldSiteData);

                                boolean normalGiIssue = CMD_DECREASE.equalsIgnoreCase(cmd)
                                        && headerTransaction != null
                                        && headerTransaction.startsWith(MigrationConstants.TransactionType.GI)
                                        && !"DOCUMENT-CANCEL".equalsIgnoreCase(headerRefType)
                                        && !"GI-RET".equalsIgnoreCase(headerTransType);
                                if (normalGiIssue) {
                                    itemCost = averageCost;
                                }

                                if (CMD_INCREASE.equalsIgnoreCase(cmd)) {
                                    if (itemCost == null) {
                                        throw new IllegalStateException("Cannot recalculate average cost: both transaction cost and history last_cost are missing"
                                                + " for history_id=" + histId + ", inv_header_id=" + headerId
                                                + ", item_site_id=" + siteIdKey);
                                    }
                                    WacCalculator.State state = WacCalculator.increase(
                                            new WacCalculator.State(available, runningTotalAmount, averageCost), q, itemCost);
                                    available = state.quantity();
                                    runningTotalAmount = state.amount();
                                    averageCost = state.averageCost();
                                    lastCost = itemCost;
                                    if (!standardCostMethod) {
                                        standardCost = itemCost;
                                    }
                                } else if (CMD_DECREASE.equalsIgnoreCase(cmd)) {
                                    if (itemCost == null) {
                                        throw new IllegalStateException("Cannot recalculate average cost: missing decrease cost"
                                                + " for history_id=" + histId + ", inv_header_id=" + headerId
                                                + ", item_site_id=" + siteIdKey);
                                    }
                                    WacCalculator.State state = WacCalculator.decrease(
                                            new WacCalculator.State(available, runningTotalAmount, averageCost), q, itemCost);
                                    available = state.quantity();
                                    runningTotalAmount = state.amount();
                                    averageCost = state.averageCost();
                                } else {
                                    throw new IllegalStateException("Unsupported command '" + cmd
                                            + "' in item_site_history id=" + histId);
                                }

                                if (histId != null) {
                                    siteHistoryUpdates.add(new MapSqlParameterSource()
                                            .addValue("id", histId)
                                            .addValue("available", available)
                                            .addValue("averageCost", averageCost)
                                            .addValue("lastCost", lastCost)
                                            .addValue("standardCost", standardCost)
                                            .addValue("oldData", oldDataJson));
                                }
                            }

                            siteUpdates.add(new MapSqlParameterSource()
                                    .addValue("id", siteIdKey)
                                    .addValue("available", available)
                                    .addValue("averageCost", averageCost)
                                    .addValue("lastCost", lastCost)
                                    .addValue("standardCost", standardCost)
                                    .addValue("requester", requester));
                        }

                        if (!siteUpdates.isEmpty()) {
                            String updateSiteSql = """
                                    UPDATE scm_inv_service.item_site
                                    SET available = :available,
                                        unit_cost = :averageCost,
                                        average_cost = :averageCost,
                                        last_cost = :lastCost,
                                        standard_cost = :standardCost,
                                        update_by = :requester,
                                        modified_date = NOW()
                                    WHERE id = :id
                                    """;
                            safeBatchUpdate(updateSiteSql, siteUpdates);
                        }

                        if (!siteHistoryUpdates.isEmpty()) {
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
                            safeBatchUpdate(updateHistSql, siteHistoryUpdates);
                        }
                    }

                    // 7.3 Cập nhật Lot Master
                    if (!affectedLotIds.isEmpty()) {
                        replayLotHistories(companyId, requester, affectedLotIds);
                        // Xóa các Lot Master không còn lịch sử giao dịch nào
                        String bulkDeleteLotSql = """
                                DELETE FROM scm_inv_service.lot_master lm
                                WHERE lm.id IN (:lotIds)
                                  AND lm.company_id = :companyId
                                  AND NOT EXISTS (
                                      SELECT 1 FROM scm_inv_service.lot_history lh
                                      WHERE lh.company_id = :companyId
                                        AND lh.lot_id = lm.id AND lh.status = 1
                                  )
                                """;
                        jdbcTemplate.update(bulkDeleteLotSql, Map.of("companyId", companyId, "lotIds", affectedLotIds));

                        // Cập nhật lại số lượng cho các Lot Master còn lịch sử
                        String bulkUpdateLotSql = """
                                WITH history_totals AS (
                                    SELECT lot_id,
                                           SUM(CASE WHEN command = 'INCREASE' THEN quantity ELSE -quantity END) AS quantity
                                    FROM scm_inv_service.lot_history
                                    WHERE company_id = :companyId
                                      AND status = 1
                                      AND lot_id IN (:lotIds)
                                    GROUP BY lot_id
                                )
                                UPDATE scm_inv_service.lot_master AS lm
                                SET quantity = ht.quantity,
                                    available = ht.quantity,
                                    update_by = :requester,
                                    modified_date = NOW()
                                FROM history_totals ht
                                WHERE lm.id IN (:lotIds)
                                  AND lm.company_id = :companyId
                                  AND ht.lot_id = lm.id
                                """;
                        jdbcTemplate.update(bulkUpdateLotSql, Map.of(
                                "companyId", companyId, "lotIds", affectedLotIds, "requester", requester));
                    }

                    // Bước 8: Ghi nhận log rollback thành công
                    List<MapSqlParameterSource> logInserts = new ArrayList<>();
                    for (String code : codeToHeaderId.keySet()) {
                        logInserts.add(new MapSqlParameterSource()
                                .addValue("id", SnowflakeId.getInstance().nextId())
                                .addValue("companyId", companyId)
                                .addValue("createBy", requester)
                                .addValue("updateBy", requester)
                                .addValue("createDate", now)
                                .addValue("modifiedDate", now)
                                .addValue("status", 1)
                                .addValue("code", code)
                                .addValue("type", REF_TYPE_GR)
                                .addValue("startDate", new Date(startTime))
                                .addValue("endDate", new Date())
                                .addValue("timeSync", (System.currentTimeMillis() - startTime) / 1000.0)
                                .addValue("method", METHOD_ROLLBACK)
                                .addValue("messageError", null)
                                .addValue("stackTrace", "Rollback successful")
                                .addValue("state", STATE_SUCCESS)
                                .addValue("version", 0L));
                    }
                    if (!logInserts.isEmpty()) {
                        String sql = "INSERT INTO scm_inv_service.log_sync_data (id, company_id, create_by, update_by, create_date, modified_date, status, code, type, start_date, end_date, time_sync, method, message_error, stack_trace, state, version) " +
                                "VALUES (:id, :companyId, :createBy, :updateBy, :createDate, :modifiedDate, :status, :code, :type, :startDate, :endDate, :timeSync, :method, :messageError, :stackTrace, :state, :version)";
                        safeBatchUpdate(sql, logInserts);
                    }
                    if (!releasedSources.isEmpty()) {
                        syncPoReceivingBalanceAfterCommit(context, releasedSources);
                    }
                }
                for (Map<String, Object> result : results) {
                    if ("success".equals(result.get("status"))) {
                        result.put("message", keepDocument
                                ? "Đã hoàn tồn và giữ phiếu status=5; sẵn sàng phê duyệt lại để sinh lot mới"
                                : "Đã hoàn tồn và xóa hẳn chứng từ INV");
                    }
                }
            }

            return results;
        } finally {
            syncLock.unlock();
        }
    }

    /**
     * PoReceivingBalance mo REQUIRES_NEW va co the cap nhat lai item_warehouse.
     * Chi chay sau commit de transaction moi khong cho row-lock cua transaction migration hien tai.
     */
    private void syncPoReceivingBalanceAfterCommit(RequestContext context, Set<String> grHeaderCodes) {
        if (grHeaderCodes == null || grHeaderCodes.isEmpty()) {
            return;
        }
        Set<String> codes = Set.copyOf(grHeaderCodes);
        Runnable syncTask = () -> {
            long startedAt = System.nanoTime();
            log.info("[PERF][PO] syncFromGrHeaderCodes START | companyId={} | codeCount={}",
                    context.getCompanyId(), codes.size());
            try {
                poReceivingBalanceService.syncFromGrHeaderCodes(context, codes);
                log.info("[PERF][PO] syncFromGrHeaderCodes DONE | companyId={} | codeCount={} | elapsedMs={} | elapsedSeconds={}",
                        context.getCompanyId(), codes.size(), elapsedMillis(startedAt), elapsedSeconds(startedAt));
            } catch (Exception e) {
                log.error("[PERF][PO] syncFromGrHeaderCodes FAILED | companyId={} | codeCount={} | elapsedMs={} | elapsedSeconds={} | error={}",
                        context.getCompanyId(), codes.size(), elapsedMillis(startedAt), elapsedSeconds(startedAt), e.getMessage(), e);
            }
        };

        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    syncTask.run();
                }
            });
        } else {
            syncTask.run();
        }
    }

    /**
     * Điều chỉnh GR được sinh từ PO. PO phải được sửa trước; lớp này khóa theo tenant,
     * đối chiếu toàn bộ row nguồn/INV, hoàn tác tồn và tái tạo chứng từ INV nháp từ PO.
     * Luồng này không gọi adjustInternalGr của GR nội bộ và tuyệt đối không sửa ngược PO từ payload INV.
     * Chỉ cho chạy khi không có bất kỳ movement tồn phía sau và cặp hạch toán còn nguyên vẹn.
     * Không đồng bộ GL tại đây; inv_accounting là dữ liệu nguồn để chức năng GL xử lý sau.
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> adjust(RequestContext context, GrAdjustRequest request) {
        if (request == null || isBlank(request.getCode())) {
            throw new IllegalArgumentException("Mã phiếu GR-PO cần điều chỉnh là bắt buộc");
        }
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new IllegalArgumentException("Danh sách dòng GR-PO cần điều chỉnh là bắt buộc");
        }

        Long companyId = context.getCompanyId();
        String code = request.getCode().trim();
        acquireMigrationLock(companyId);

        Map<String, Object> sourceHeader = requireActivePoHeader(companyId, code);
        Map<String, Object> inventoryHeader = requireApprovedGrPoInventoryHeader(companyId, code);
        // Doi soat toan bo nguon se lam mat luong nhap mot phan, nen chi cho phep phieu auto.
        referenceSupport.requireAutomaticReceipt(sourceHeader, inventoryHeader);
        Long sourceHeaderId = getLong(sourceHeader, "id");
        Long inventoryHeaderId = getLong(inventoryHeader, "id");
        List<Map<String, Object>> sourceRows = queryGrTransactions(companyId, List.of(sourceHeaderId));
        List<Map<String, Object>> inventoryRows = queryInventoryRowsForGrPo(companyId, inventoryHeaderId);

        SourceReconcilePlan plan = buildSourceReconcilePlan(context, sourceHeader, sourceRows,
                inventoryRows);
        if (!plan.validationErrors.isEmpty()) {
            throw new IllegalStateException("Không thể điều chỉnh GR-PO " + code
                    + "; dữ liệu PO phải được sửa và khớp hoàn toàn trước: " + plan.validationErrors);
        }
        requirePoAdjustmentDifference(code,
                !plan.changedSourceIds.isEmpty() || !plan.deletedInventoryIds.isEmpty());
        validateRequestedChangesAgainstPo(plan, request.getItems(), inventoryRows, sourceRows);
        if (!plan.validationErrors.isEmpty()) {
            throw new IllegalStateException("Không thể điều chỉnh GR-PO " + code
                    + "; payload phải khớp toàn bộ thay đổi đã duyệt ở PO: " + plan.validationErrors);
        }

        Set<Long> allInventoryIds = inventoryRows.stream().map(row -> getLong(row, "id"))
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        validateAccountingPairs(companyId, allInventoryIds, "điều chỉnh " + code);
        List<String> downstreamErrors = findUnsafeDownstreamMovements(companyId, allInventoryIds);
        if (!downstreamErrors.isEmpty()) {
            throw new IllegalStateException("Không thể điều chỉnh GR-PO " + code
                    + " vì đã có biến động tồn phía sau: " + downstreamErrors);
        }

        // Hoàn lại toàn bộ tác động của lần duyệt cũ và giữ ba bảng chứng từ ở trạng thái nháp.
        rollback(context, GrPoRollbackRequest.builder().codes(List.of(code))
                .keepDocument(true).check(false).build());
        reconcileDraftDocumentFromPo(context, sourceHeader, inventoryHeaderId, sourceRows, inventoryRows, plan);

        Set<Long> reconciledIds = new LinkedHashSet<>(plan.inventoryIdBySourceId.values());
        reconciledIds.addAll(plan.newInventoryIdBySourceId.values());
        validateAccountingPairs(companyId, reconciledIds, "hoàn tất đối chiếu nháp " + code);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "success");
        result.put("code", code);
        result.put("sourceRows", sourceRows.size());
        result.put("updatedRows", plan.updatedSourceIds.size());
        result.put("addedRows", plan.newSourceIds.size());
        result.put("deletedRows", plan.deletedInventoryIds.size());
        result.put("headerStatus", 5);
        result.put("requiresReapproval", true);
        result.put("message", "Đã đối chiếu toàn bộ PO, hoàn tồn và cập nhật phiếu INV về nháp. "
                + "Phê duyệt lại để sinh lot/history/tồn mới; API không sửa ngược dữ liệu PO và không đẩy GL.");
        return result;
    }

    private Map<String, Object> requireActivePoHeader(Long companyId, String code) {
        return queryAllGrHeadersByCodes(companyId, List.of(code)).stream()
                .findFirst().orElseThrow(() -> new IllegalArgumentException(
                        "Không tìm thấy gr_header PO hiệu lực cho phiếu " + code));
    }

    void requirePoAdjustmentDifference(String code, boolean hasDifference) {
        if (!hasDifference) {
            throw new IllegalStateException("Không thể điều chỉnh GR-PO " + code
                    + " vì dữ liệu nguồn PO và dữ liệu Kho đang hoàn toàn giống nhau; "
                    + "hãy điều chỉnh và duyệt nguồn PO trước rồi mới chạy điều chỉnh GR-PO.");
        }
    }

    private Map<String, Object> requireApprovedGrPoInventoryHeader(Long companyId, String code) {
        return jdbcTemplate.queryForList("""
                SELECT id, code, status, application, trans_code, total_amount, data
                FROM scm_inv_service.inv_header
                WHERE company_id = :companyId AND code = :code
                  AND trans_type = :receiptType
                  AND LOWER(REPLACE(COALESCE(application, ''), '_', '-'))
                      = LOWER(REPLACE(:application, '_', '-'))
                LIMIT 1
                """, Map.of("companyId", companyId, "code", code, "application", APP_NAME,
                "receiptType", ApplicationConstants.TransactionType.GR_PO.getValue())).stream()
                .findFirst().filter(row -> Objects.equals(1, getInteger(row, "status")))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Phiếu INV " + code + " phải là GR-PO đã duyệt (status=1)"));
    }

    private List<Map<String, Object>> queryInventoryRowsForGrPo(Long companyId, Long headerId) {
        return jdbcTemplate.queryForList("""
                SELECT id, ref_id, item_id, site_id, warehouse_id, quantity, unit,
                       unit_cost, total_amount, lot_id, debit, credit, coa_id, sob_id,
                       manufactured_at, expired_at, data
                FROM scm_inv_service.inv_transaction
                WHERE company_id = :companyId AND inv_header_id = :headerId AND status <> 0
                ORDER BY id
                """, Map.of("companyId", companyId, "headerId", headerId));
    }

    private SourceReconcilePlan buildSourceReconcilePlan(
            RequestContext context, Map<String, Object> sourceHeader,
            List<Map<String, Object>> sourceRows, List<Map<String, Object>> inventoryRows
    ) {
        SourceReconcilePlan plan = new SourceReconcilePlan();
        Long companyId = context.getCompanyId();
        plan.metadata = loadSyncMetadata(context, List.of(sourceHeader), sourceRows, getSiteConfigType(companyId));
        plan.validationErrors.addAll(validateBusinessInMemory(sourceHeader, sourceRows,
                plan.metadata.itemMap, plan.metadata.coaMap, plan.metadata.exchangeMap,
                plan.metadata.postableAccountCodes));
        if (!plan.validationErrors.isEmpty()) return plan;
        Date receiptDate = resolveReceiverDate(sourceHeader, null);
        if (receiptDate == null) {
            plan.validationErrors.add("Phiếu PO thiếu ngày nhập kho/ngày giao dịch");
            return plan;
        }
        plan.receiptDate = receiptDate.toInstant();

        Map<Long, Map<String, Object>> sourceById = sourceRows.stream().collect(
                Collectors.toMap(row -> getLong(row, "id"), row -> row));
        Map<Long, Map<String, Object>> inventoryById = inventoryRows.stream().collect(
                Collectors.toMap(row -> getLong(row, "id"), row -> row));
        Map<Long, Map<String, Object>> inventoryBySourceId = inventoryRows.stream()
                .filter(row -> getLong(row, "ref_id") != null).collect(
                        Collectors.toMap(row -> getLong(row, "ref_id"), row -> row,
                                (first, duplicate) -> {
                                    plan.validationErrors.add("Trùng ref_id=" + getLong(first, "ref_id")
                                            + " trên nhiều inv_transaction");
                                    return first;
                                }));

        for (Map<String, Object> source : sourceRows) {
            Long sourceId = getLong(source, "id");
            Long itemId = getLong(source, "item_id");
            ItemMeta item = plan.metadata.itemMap.get(itemId);
            if (sourceId == null || item == null) continue;
            BigDecimal sourceQuantity = getBigDecimal(source, "quantity");
            BigDecimal sourceCost = resolveGrUnitCost(source);
            BigDecimal convertedQuantity = convertQuantityInMemory(itemId, getString(source, "unit"),
                    item.unit, sourceQuantity, plan.metadata.exchangeMap);
            BigDecimal convertedCost = sourceCost;
            if (!normalizeUnit(getString(source, "unit")).equals(normalizeUnit(item.unit))) {
                convertedCost = sourceQuantity.multiply(sourceCost)
                        .divide(convertedQuantity, MigrationConstants.DECIMAL_CONTEXT);
            }
            BigDecimal convertedTotal = convertedQuantity.multiply(convertedCost);
            plan.quantityBySourceId.put(sourceId, convertedQuantity);
            plan.costBySourceId.put(sourceId, convertedCost);
            plan.totalBySourceId.put(sourceId, convertedTotal);

            Map<String, Object> inventory = inventoryBySourceId.get(sourceId);
            try {
                if (Boolean.TRUE.equals(item.useManualLot)) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.lot_policy_manual_catalog_required);
                }
                InvTransactionDTO stored = inventory == null ? null : storedExpiryLine(inventory);
                plan.expiryBySourceId.put(sourceId, prepareReceiptExpiry(context, plan.receiptDate,
                        source, expiryItem(item), stored, false));
            } catch (BusinessException failure) {
                plan.validationErrors.add("Dòng PO " + sourceId + " - HSD: " + failure.getMessage());
                continue;
            }
            if (inventory == null) {
                plan.changedSourceIds.add(sourceId);
                plan.newSourceIds.add(sourceId);
                continue;
            }
            Long inventoryId = getLong(inventory, "id");
            boolean structureChanged = !Objects.equals(itemId, getLong(inventory, "item_id"))
                    || !Objects.equals(resolveSourceSiteId(sourceHeader, source), getLong(inventory, "site_id"))
                    || !Objects.equals(getLong(source, "warehouse_id"), getLong(inventory, "warehouse_id"))
                    || !normalizeUnit(item.unit).equals(normalizeUnit(getString(inventory, "unit")));
            if (structureChanged) {
                plan.changedSourceIds.add(sourceId);
                plan.newSourceIds.add(sourceId);
                plan.deletedInventoryIds.add(inventoryId);
            } else {
                plan.inventoryIdBySourceId.put(sourceId, inventoryId);
                if (convertedQuantity.compareTo(nvl(getBigDecimal(inventory, "quantity"))) != 0
                        || convertedCost.compareTo(nvl(getBigDecimal(inventory, "unit_cost"))) != 0
                        || convertedTotal.compareTo(nvl(getBigDecimal(inventory, "total_amount"))) != 0) {
                    plan.changedSourceIds.add(sourceId);
                    plan.updatedSourceIds.add(sourceId);
                }
            }
        }
        for (Map<String, Object> inventory : inventoryRows) {
            Long sourceId = getLong(inventory, "ref_id");
            if (sourceId == null || !sourceById.containsKey(sourceId)) {
                plan.changedSourceIds.add(sourceId == null ? -getLong(inventory, "id") : sourceId);
                plan.deletedInventoryIds.add(getLong(inventory, "id"));
            }
        }
        return plan;
    }

    private Long resolveSourceSiteId(Map<String, Object> header, Map<String, Object> source) {
        Long siteId = getLong(source, "site_id");
        return siteId != null ? siteId : getLong(header, "site_id");
    }

    private void validateRequestedChangesAgainstPo(
            SourceReconcilePlan plan, List<GrAdjustRowRequest> requestedItems,
            List<Map<String, Object>> inventoryRows, List<Map<String, Object>> sourceRows
    ) {
        Map<Long, Map<String, Object>> inventoryById = inventoryRows.stream().collect(
                Collectors.toMap(row -> getLong(row, "id"), row -> row));
        Map<Long, Map<String, Object>> sourceById = sourceRows.stream().collect(
                Collectors.toMap(row -> getLong(row, "id"), row -> row));
        Set<Long> requestedSourceIds = new LinkedHashSet<>();
        for (GrAdjustRowRequest requested : requestedItems) {
            if (requested == null) {
                plan.validationErrors.add("Dòng yêu cầu điều chỉnh không được null");
                continue;
            }
            Map<String, Object> inventory = requested.getTransactionId() == null
                    ? null : inventoryById.get(requested.getTransactionId());
            Long sourceId = requested.getSourceTransactionId() != null
                    ? requested.getSourceTransactionId()
                    : inventory == null ? null : getLong(inventory, "ref_id");
            if (sourceId == null) {
                plan.validationErrors.add("Phải truyền sourceTransactionId cho dòng PO mới; transactionId="
                        + requested.getTransactionId());
                continue;
            }
            if (!requestedSourceIds.add(sourceId)) {
                plan.validationErrors.add("Dòng nguồn PO " + sourceId + " bị truyền lặp");
                continue;
            }
            Map<String, Object> source = sourceById.get(sourceId);
            if (Boolean.TRUE.equals(requested.getDelete())) {
                if (source != null) {
                    plan.validationErrors.add("Yêu cầu xóa dòng " + sourceId
                            + " nhưng gr_transaction PO vẫn đang hiệu lực; phải xóa bên PO trước");
                }
                continue;
            }
            if (source == null) {
                plan.validationErrors.add("Không tìm thấy gr_transaction PO hiệu lực " + sourceId);
                continue;
            }
            if (requested.getNewQuantity() == null || requested.getNewUnitCost() == null) {
                plan.validationErrors.add("Dòng PO " + sourceId
                        + " phải truyền đủ newQuantity và newUnitCost để đối chiếu với nguồn PO");
                continue;
            }
            BigDecimal requestedQuantity = requested.getNewQuantity();
            BigDecimal requestedCost = requested.getNewUnitCost();
            BigDecimal sourceQuantity = getBigDecimal(source, "quantity");
            BigDecimal sourceCost = resolveGrUnitCost(source);
            if (requestedQuantity != null && requestedQuantity.compareTo(sourceQuantity) != 0) {
                plan.validationErrors.add("Dòng PO " + sourceId + " lệch số lượng: payload="
                        + requestedQuantity + ", PO=" + sourceQuantity);
            }
            if (requestedCost != null && requestedCost.compareTo(sourceCost) != 0) {
                plan.validationErrors.add("Dòng PO " + sourceId + " lệch đơn giá: payload="
                        + requestedCost + ", PO=" + sourceCost);
            }
        }
        Set<Long> expected = new LinkedHashSet<>(plan.changedSourceIds);
        if (!expected.equals(requestedSourceIds)) {
            Set<Long> missing = new LinkedHashSet<>(expected);
            missing.removeAll(requestedSourceIds);
            Set<Long> unexpected = new LinkedHashSet<>(requestedSourceIds);
            unexpected.removeAll(expected);
            plan.validationErrors.add("Payload phải mô tả đúng toàn bộ row thay đổi của PO; thiếu="
                    + missing + ", thừa=" + unexpected);
        }
    }

    private void reconcileDraftDocumentFromPo(
            RequestContext context, Map<String, Object> sourceHeader, Long inventoryHeaderId,
            List<Map<String, Object>> sourceRows, List<Map<String, Object>> oldInventoryRows,
            SourceReconcilePlan plan
    ) {
        Long companyId = context.getCompanyId();
        String requester = context.getRequester();
        String code = getString(sourceHeader, "code");
        CoaMeta coa = plan.metadata.coaMap.get(getString(sourceHeader, "trans_code"));
        Map<Long, Map<String, Object>> sourceById = sourceRows.stream().collect(
                Collectors.toMap(row -> getLong(row, "id"), row -> row));

        if (!plan.deletedInventoryIds.isEmpty()) {
            Map<String, Object> deleteParams = Map.of("companyId", companyId,
                    "ids", plan.deletedInventoryIds);
            jdbcTemplate.update("""
                    DELETE FROM scm_inv_service.inv_accounting
                    WHERE company_id = :companyId AND inv_transaction_id IN (:ids)
                    """, deleteParams);
            jdbcTemplate.update("""
                    DELETE FROM scm_inv_service.inv_transaction
                    WHERE company_id = :companyId AND id IN (:ids)
                    """, deleteParams);
        }

        List<MapSqlParameterSource> updates = new ArrayList<>();
        // Cả dòng không đổi lượng cũng phải chuyển khỏi snapshot legacy khi về nháp.
        for (Map.Entry<Long, Long> entry : plan.inventoryIdBySourceId.entrySet()) {
            Long sourceId = entry.getKey();
            Map<String, Object> source = sourceById.get(sourceId);
            InvTransactionDTO expiryLine = plan.expiryBySourceId.get(sourceId);
            updates.add(new MapSqlParameterSource()
                    .addValue("companyId", companyId)
                    .addValue("id", entry.getValue())
                    .addValue("quantity", plan.quantityBySourceId.get(sourceId))
                    .addValue("unitCost", plan.costBySourceId.get(sourceId))
                    .addValue("totalAmount", plan.totalBySourceId.get(sourceId))
                    .addValue("description", appendSyncDescription(getString(source, "description")))
                    .addValue("manufacturedAt", expiryLine.getManufacturedAt())
                    .addValue("expiredAt", expiryLine.getExpiredAt())
                    .addValue("data", toJson(expiryLine.getData()))
                    .addValue("requester", requester));
        }
        safeBatchUpdate("""
                UPDATE scm_inv_service.inv_transaction
                SET quantity = :quantity, base_quantity = :quantity,
                    unit_cost = :unitCost, total_amount = :totalAmount,
                    description = :description, lot_id = NULL, status = 1,
                    manufactured_at = :manufacturedAt, expired_at = :expiredAt, data = :data,
                    update_by = :requester, modified_date = NOW(), version = COALESCE(version, 0) + 1
                WHERE company_id = :companyId AND id = :id
                """, updates);
        safeBatchUpdate("""
                UPDATE scm_inv_service.inv_accounting
                SET amount = :totalAmount, status = 1,
                    update_by = :requester, modified_date = NOW()
                WHERE company_id = :companyId AND inv_transaction_id = :id
                """, updates);

        BatchParameterSources inserts = new BatchParameterSources();
        for (Long sourceId : plan.newSourceIds) {
            Map<String, Object> source = sourceById.get(sourceId);
            ItemMeta item = plan.metadata.itemMap.get(getLong(source, "item_id"));
            Long inventoryId = SnowflakeId.getInstance().nextId();
            plan.newInventoryIdBySourceId.put(sourceId, inventoryId);
            buildTransactionParameters(inserts.txInserts, inventoryId, companyId, requester, context,
                    inventoryHeaderId, item.id, item, resolveSourceSiteId(sourceHeader, source), source, code,
                    plan.quantityBySourceId.get(sourceId), plan.costBySourceId.get(sourceId),
                    plan.totalBySourceId.get(sourceId), coa.accountCode, coa.coaId, coa.sobId, null);
            InvTransactionDTO expiryLine = plan.expiryBySourceId.get(sourceId);
            inserts.txInserts.getLast().addValue("manufacturedAt", expiryLine.getManufacturedAt())
                    .addValue("expiredAt", expiryLine.getExpiredAt()).addValue("data", toJson(expiryLine.getData()));
            buildAccountingParameters(inserts.accountingInserts, companyId, requester, context,
                    inventoryId, item, coa.accountCode, coa.coaId, coa.sobId,
                    plan.totalBySourceId.get(sourceId));
        }
        executeBatchWrites(Collections.emptyList(), inserts.txInserts,
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), inserts.accountingInserts,
                Collections.emptyList(), Collections.emptyList());

        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_header
                SET total_amount = :totalAmount, status = 5, trans_date = :receiptDate,
                    update_by = :requester, modified_date = NOW()
                WHERE company_id = :companyId AND id = :headerId
                """, Map.of("companyId", companyId, "headerId", inventoryHeaderId,
                "totalAmount", getBigDecimal(sourceHeader, "total_amount"), "requester", requester,
                "receiptDate", Timestamp.from(plan.receiptDate)));

        // Không ghi ref_usage khi phiếu đang nháp; GRCalculationHandler sẽ tạo lại khi phê duyệt.
        // Không cập nhật bất kỳ gr_header/gr_transaction nào tại đây: PO bắt buộc là nguồn đã sửa trước.
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> resync(RequestContext context, GrPoResyncRequest request) {
        long startedAt = System.currentTimeMillis();
        boolean checkOnly = request == null || !Boolean.FALSE.equals(request.getCheck());
        List<String> codes = request == null || request.getCodes() == null
                ? Collections.emptyList()
                : request.getCodes().stream().filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();

        syncLock.lock();
        try {
            Long companyId = context.getCompanyId();
            if (!checkOnly) {
                acquireMigrationLock(companyId);
            }
            String requester = context.getRequester();
            Map<String, Object> params = new HashMap<>();
            params.put("companyId", companyId);
            if (!codes.isEmpty()) params.put("codes", codes);

            // API PO cung cap nguon; helper giu nguyen nhap/pending/manual va tra danh sach bo qua.
            GrPoMigrationReferenceSupport.Comparison comparison = referenceSupport.compare(context, codes);
            List<Map<String, Object>> rows = comparison.rows();
            List<Map<String, Object>> extraRows = comparison.extraRows();

            Set<Long> itemIds = rows.stream().map(r -> getLong(r, "source_item_id")).filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            Map<Long, ItemMeta> items = loadItems(companyId, itemIds);
            Map<ItemExchangeKey, BigDecimal> exchanges = loadExchanges(companyId, itemIds);
            List<Map<String, Object>> differences = new ArrayList<>();
            List<String> structuralErrors = new ArrayList<>();
            List<MapSqlParameterSource> txUpdates = new ArrayList<>();
            Set<Long> affectedHeaderIds = new HashSet<>();
            Set<Long> affectedTxIds = new HashSet<>();
            Set<Long> affectedLotIds = new HashSet<>();
            Map<Long, BigDecimal> proposedQuantityByInvTxId = new HashMap<>();
            Map<String, BigDecimal> sourceTransactionTotalsByCode = new LinkedHashMap<>();
            Map<String, BigDecimal> sourceHeaderTotalsByCode = new LinkedHashMap<>();
            Map<String, BigDecimal> inventoryHeaderTotalsByCode = new LinkedHashMap<>();
            Map<String, Long> inventoryHeaderIdsByCode = new LinkedHashMap<>();

            for (Map<String, Object> row : rows) {
                String code = getString(row, "gr_code");
                Long sourceTxId = getLong(row, "gr_transaction_id");
                Long invTxId = getLong(row, "inv_transaction_id");
                if (invTxId == null) {
                    structuralErrors.add("Voucher " + code + " has new GR transaction " + sourceTxId + " which is missing in inventory");
                    continue;
                }
                Long itemId = getLong(row, "source_item_id");
                ItemMeta item = items.get(itemId);
                if (item == null) {
                    structuralErrors.add("Voucher " + code + ", GR transaction " + sourceTxId + " references missing inventory item " + itemId);
                    continue;
                }
                if (!Objects.equals(itemId, getLong(row, "inv_item_id"))
                        || !Objects.equals(getLong(row, "source_site_id"), getLong(row, "inv_site_id"))
                        || !Objects.equals(getLong(row, "source_warehouse_id"), getLong(row, "inv_warehouse_id"))) {
                    structuralErrors.add("Voucher " + code + ", GR transaction " + sourceTxId
                            + " changed item/site/warehouse; automatic in-place resync is unsafe");
                    continue;
                }
                BigDecimal sourceQty = getBigDecimal(row, "source_quantity");
                BigDecimal sourceCost = resolveAliasedGrUnitCost(row);
                BigDecimal sourceTotal = getBigDecimal(row, "source_total_amount");
                sourceHeaderTotalsByCode.putIfAbsent(code, getBigDecimal(row, "source_header_total"));
                inventoryHeaderTotalsByCode.putIfAbsent(code, getBigDecimal(row, "inventory_header_total"));
                inventoryHeaderIdsByCode.putIfAbsent(code, getLong(row, "inventory_header_id"));
                if (sourceTotal != null) {
                    sourceTransactionTotalsByCode.merge(code, sourceTotal, BigDecimal::add);
                }
                if (sourceQty == null || sourceQty.compareTo(BigDecimal.ZERO) <= 0 || sourceCost == null || sourceTotal == null
                        || sourceCost.multiply(sourceQty).compareTo(sourceTotal) != 0) {
                    structuralErrors.add("Voucher " + code + ", GR transaction " + sourceTxId
                            + " has invalid quantity/cost/total_amount");
                    continue;
                }
                BigDecimal convertedQty = convertQuantityInMemory(itemId, getString(row, "source_unit"), item.unit, sourceQty, exchanges);
                BigDecimal convertedCost = sourceCost;
                if (!Objects.equals(normalizeUnit(getString(row, "source_unit")), normalizeUnit(item.unit))) {
                    convertedCost = sourceQty.multiply(sourceCost).divide(convertedQty, MigrationConstants.DECIMAL_CONTEXT);
                }
                BigDecimal convertedTotal = convertedQty.multiply(convertedCost);
                boolean lotTransactionNeedsRepair = Boolean.TRUE.equals(row.get("lot_transaction_needs_repair"));
                boolean changed = lotTransactionNeedsRepair
                        || convertedQty.compareTo(nvl(getBigDecimal(row, "inv_quantity"))) != 0
                        || convertedCost.compareTo(nvl(getBigDecimal(row, "inv_unit_cost"))) != 0
                        || convertedTotal.compareTo(nvl(getBigDecimal(row, "inv_total_amount"))) != 0;
                if (!changed) continue;

                Map<String, Object> difference = new LinkedHashMap<>();
                difference.put("code", code);
                difference.put("grTransactionId", sourceTxId);
                difference.put("invTransactionId", invTxId);
                difference.put("quantityBefore", getBigDecimal(row, "inv_quantity"));
                difference.put("quantityAfter", convertedQty);
                difference.put("unitCostBefore", getBigDecimal(row, "inv_unit_cost"));
                difference.put("unitCostAfter", convertedCost);
                difference.put("totalAmountBefore", getBigDecimal(row, "inv_total_amount"));
                difference.put("totalAmountAfter", convertedTotal);
                difference.put("lotId", getLong(row, "lot_id"));
                difference.put("lotTransactionRepair", lotTransactionNeedsRepair);
                differences.add(difference);

                txUpdates.add(new MapSqlParameterSource()
                        .addValue("id", invTxId).addValue("quantity", convertedQty)
                        .addValue("unitCost", convertedCost).addValue("totalAmount", convertedTotal)
                        .addValue("requester", requester));
                affectedTxIds.add(invTxId);
                proposedQuantityByInvTxId.put(invTxId, convertedQty);
                affectedHeaderIds.add(getLong(row, "inv_header_id"));
                Long lotId = getLong(row, "lot_id");
                if (lotId != null) affectedLotIds.add(lotId);
            }
            for (Map<String, Object> extra : extraRows) {
                structuralErrors.add("Voucher " + getString(extra, "gr_code") + " has inventory transaction "
                        + getLong(extra, "inv_transaction_id") + " whose GR transaction "
                        + getLong(extra, "gr_transaction_id") + " was deleted");
            }

            List<Map<String, Object>> headerDifferences = new ArrayList<>();
            for (Map.Entry<String, BigDecimal> entry : sourceTransactionTotalsByCode.entrySet()) {
                String code = entry.getKey();
                BigDecimal transactionTotal = entry.getValue();
                BigDecimal sourceHeaderTotal = sourceHeaderTotalsByCode.get(code);
                BigDecimal inventoryHeaderTotal = inventoryHeaderTotalsByCode.get(code);
                if (sourceHeaderTotal == null || sourceHeaderTotal.compareTo(transactionTotal) != 0) {
                    structuralErrors.add("Voucher " + code + " total mismatch in PO: gr_header.total_amount="
                            + sourceHeaderTotal + ", sum(gr_transaction.total_amount)=" + transactionTotal);
                }
                if (inventoryHeaderTotal == null || inventoryHeaderTotal.compareTo(transactionTotal) != 0) {
                    Map<String, Object> headerDifference = new LinkedHashMap<>();
                    headerDifference.put("code", code);
                    headerDifference.put("grHeaderTotal", sourceHeaderTotal);
                    headerDifference.put("grTransactionTotal", transactionTotal);
                    headerDifference.put("inventoryHeaderTotalBefore", inventoryHeaderTotal);
                    headerDifference.put("inventoryHeaderTotalAfter", transactionTotal);
                    headerDifferences.add(headerDifference);
                    Long inventoryHeaderId = inventoryHeaderIdsByCode.get(code);
                    if (inventoryHeaderId != null) affectedHeaderIds.add(inventoryHeaderId);
                }
            }

            structuralErrors.addAll(preflightLotResync(companyId, affectedLotIds, proposedQuantityByInvTxId));
            if (!affectedTxIds.isEmpty()) {
                try {
                    validateAccountingPairs(companyId, affectedTxIds, "resync GR-PO");
                } catch (IllegalStateException exception) {
                    structuralErrors.add(exception.getMessage());
                }
                List<String> downstreamErrors = findUnsafeDownstreamMovements(companyId, affectedTxIds);
                if (!downstreamErrors.isEmpty()) {
                    structuralErrors.add("Không thể resync vì đã có biến động tồn phía sau; "
                            + "resync sẽ làm thay đổi giá vốn/hạch toán của chứng từ sau: " + downstreamErrors);
                }
            }

            if (!structuralErrors.isEmpty() && !checkOnly) {
                throw new IllegalStateException("GR-PO resync validation failed: " + structuralErrors);
            }
            if (!checkOnly && (!txUpdates.isEmpty() || !headerDifferences.isEmpty())) {
                if (!txUpdates.isEmpty()) {
                    applyGrPoResyncUpdates(companyId, requester, txUpdates, affectedTxIds, affectedHeaderIds, affectedLotIds);
                } else {
                    updateInventoryHeaderTotals(companyId, requester, affectedHeaderIds);
                }
                Set<String> changedCodes = new HashSet<>();
                differences.forEach(d -> changedCodes.add((String) d.get("code")));
                headerDifferences.forEach(d -> changedCodes.add((String) d.get("code")));
                syncPoReceivingBalanceAfterCommit(context, changedCodes);
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", structuralErrors.isEmpty() ? "success" : "validation_error");
            result.put("checkOnly", checkOnly);
            result.put("skippedReceipts", comparison.skipped());
            result.put("scannedTransactions", rows.size() + extraRows.size());
            result.put("changedTransactions", differences.size());
            result.put("changedHeaders", headerDifferences.size());
            result.put("structuralErrorCount", structuralErrors.size());
            result.put("structuralErrors", structuralErrors);
            result.put("differences", differences);
            result.put("headerDifferences", headerDifferences);
            result.put("timeElapsedMs", System.currentTimeMillis() - startedAt);
            return result;
        } finally {
            syncLock.unlock();
        }
    }

    private BigDecimal resolveAliasedGrUnitCost(Map<String, Object> row) {
        return resolveMatchingGrUnitCost(
                row,
                "source_unit_cost",
                "source_final_unit_cost",
                "source_quantity",
                "source_total_amount");
    }

    private void updateInventoryHeaderTotals(Long companyId, String requester, Set<Long> headerIds) {
        if (headerIds.isEmpty()) return;
        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_header ih
                SET total_amount = totals.total_amount, update_by = :requester, modified_date = NOW()
                FROM (SELECT inv_header_id, SUM(total_amount) AS total_amount
                      FROM scm_inv_service.inv_transaction
                      WHERE company_id = :companyId AND inv_header_id IN (:headerIds) AND status = 1
                      GROUP BY inv_header_id) totals
                WHERE ih.company_id = :companyId AND ih.id = totals.inv_header_id
                """, Map.of("companyId", companyId, "headerIds", headerIds, "requester", requester));
    }

    private String normalizeUnit(String unit) {
        return unit == null ? "" : unit.trim().toLowerCase(Locale.ROOT);
    }

    void validateAccountingPairs(Long companyId, Collection<Long> transactionIds, String operation) {
        if (transactionIds == null || transactionIds.isEmpty()) return;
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
                """, Map.of("companyId", companyId, "transactionIds", transactionIds));
        Map<Long, Map<String, Object>> byId = new HashMap<>();
        rows.forEach(row -> byId.put(getLong(row, "inv_transaction_id"), row));
        List<String> errors = new ArrayList<>();
        for (Long transactionId : transactionIds) {
            Map<String, Object> row = byId.get(transactionId);
            if (row == null) {
                errors.add("không tìm thấy inv_transaction " + transactionId);
                continue;
            }
            int count = Optional.ofNullable(getInteger(row, "accounting_count")).orElse(0);
            int debitCount = Optional.ofNullable(getInteger(row, "debit_count")).orElse(0);
            int creditCount = Optional.ofNullable(getInteger(row, "credit_count")).orElse(0);
            int invalidCount = Optional.ofNullable(getInteger(row, "invalid_account_count")).orElse(0);
            BigDecimal transactionAmount = getBigDecimal(row, "total_amount");
            BigDecimal debitAmount = getBigDecimal(row, "debit_amount");
            BigDecimal creditAmount = getBigDecimal(row, "credit_amount");
            if (count != 2 || debitCount != 1 || creditCount != 1) {
                errors.add("giao dịch " + transactionId + " phải có đúng 1 DEBIT và 1 CREDIT"
                        + " (hiện có debit=" + debitCount + ", credit=" + creditCount + ", tổng=" + count + ")");
            } else if (invalidCount > 0) {
                errors.add("giao dịch " + transactionId + " thiếu tài khoản/COA/SOB trên inv_accounting");
            } else if (transactionAmount == null || debitAmount == null || creditAmount == null
                    || debitAmount.compareTo(creditAmount) != 0
                    || debitAmount.compareTo(transactionAmount) != 0) {
                errors.add("giao dịch " + transactionId + " lệch tiền: transaction=" + transactionAmount
                        + ", DEBIT=" + debitAmount + ", CREDIT=" + creditAmount);
            }
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Không thể " + operation
                    + " vì cặp hạch toán GR-PO không hợp lệ: " + errors);
        }
    }

    List<String> findUnsafeDownstreamMovements(Long companyId, Collection<Long> sourceTransactionIds) {
        if (sourceTransactionIds == null || sourceTransactionIds.isEmpty()) return Collections.emptyList();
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
                ORDER BY movement_date, document_code
                """, Map.of("companyId", companyId, "transactionIds", sourceTransactionIds));
        return rows.stream().map(row -> "phiếu " + getString(row, "document_code")
                + " (" + getString(row, "document_type") + ", ngày " + row.get("movement_date")
                + ", item=" + getLong(row, "item_id") + ", itemSite=" + getLong(row, "item_site_id")
                + ", kho=" + getLong(row, "warehouse_id") + ", vị trí=" + getLong(row, "location_id")
                + ", biến động=" + getString(row, "command")
                + ", số lượng=" + getBigDecimal(row, "quantity") + ")").toList();
    }

    List<String> preflightLotResync(Long companyId, Set<Long> lotIds,
                                    Map<Long, BigDecimal> proposedQuantityByInvTxId) {
        if (lotIds.isEmpty()) return Collections.emptyList();
        List<Map<String, Object>> histories = jdbcTemplate.queryForList("""
                SELECT lh.id, lh.lot_id, lh.inv_transaction_id, lh.quantity, lh.command,
                       COALESCE(lh.trans_date, ih.trans_date, lh.create_date) AS movement_date
                FROM scm_inv_service.lot_history lh
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id = lh.company_id AND ih.id = lh.inv_header_id
                WHERE lh.company_id = :companyId AND lh.status = 1 AND lh.lot_id IN (:lotIds)
                ORDER BY lh.lot_id, COALESCE(lh.trans_date, ih.trans_date, lh.create_date),
                         lh.inv_header_id, lh.id
                """, Map.of("companyId", companyId, "lotIds", lotIds));
        Map<Long, BigDecimal> balanceByLot = new HashMap<>();
        Set<Long> invalidLots = new HashSet<>();
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> history : histories) {
            Long lotId = getLong(history, "lot_id");
            Long invTxId = getLong(history, "inv_transaction_id");
            BigDecimal quantity = proposedQuantityByInvTxId.getOrDefault(invTxId,
                    nvl(getBigDecimal(history, "quantity")));
            BigDecimal before = balanceByLot.getOrDefault(lotId, BigDecimal.ZERO);
            BigDecimal after = CMD_INCREASE.equalsIgnoreCase(getString(history, "command"))
                    ? before.add(quantity)
                    : before.subtract(quantity);
            balanceByLot.put(lotId, after);
            if (after.compareTo(BigDecimal.ZERO) < 0 && invalidLots.add(lotId)) {
                errors.add("Lot " + lotId + " would become negative at history " + getLong(history, "id")
                        + ": balance before=" + before + ", movement=" + quantity
                        + " " + getString(history, "command") + ", balance after=" + after
                        + ". The GR quantity cannot be reduced below the quantity already consumed at that point.");
            }
        }
        return errors;
    }

    private long elapsedMillis(long startedAt) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
    }

    private double elapsedSeconds(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000_000.0;
    }

    private Map<Long, List<Map<String, Object>>> indexTransactionsByHeaderId(List<Map<String, Object>> transactions) {
        Map<Long, List<Map<String, Object>>> result = new HashMap<>();
        for (Map<String, Object> transaction : transactions) {
            Long headerId = getLong(transaction, "header_id");
            if (headerId != null) {
                result.computeIfAbsent(headerId, ignored -> new ArrayList<>()).add(transaction);
            }
        }
        return result;
    }

    private void replayItemWarehouseHistories(Long companyId, String requester, List<Long> itemWarehouseIds) {
        String sql = """
                SELECT iwh.id, iwh.item_warehouse_id, iwh.quantity, iwh.command,
                       iwh.allocated, iwh.allocated_so, iwh.allocated_gi
                FROM scm_inv_service.item_warehouse_history iwh
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id = iwh.company_id AND ih.id = iwh.inv_header_id
                WHERE iwh.company_id = :companyId
                  AND iwh.item_warehouse_id IN (:itemWarehouseIds)
                  AND iwh.status = 1
                ORDER BY iwh.item_warehouse_id,
                         COALESCE(iwh.trans_date, ih.trans_date, iwh.create_date),
                         iwh.inv_header_id,
                         iwh.id
                """;
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, Map.of(
                "companyId", companyId, "itemWarehouseIds", itemWarehouseIds));

        Map<Long, BigDecimal> onHandByWarehouse = new HashMap<>();
        Map<Long, BigDecimal> allocatedByWarehouse = new HashMap<>();
        Map<Long, BigDecimal> allocatedSoByWarehouse = new HashMap<>();
        Map<Long, BigDecimal> allocatedGiByWarehouse = new HashMap<>();
        List<MapSqlParameterSource> updates = new ArrayList<>();

        for (Map<String, Object> row : rows) {
            Long historyId = getLong(row, "id");
            Long warehouseId = getLong(row, "item_warehouse_id");
            BigDecimal oldOnHand = onHandByWarehouse.getOrDefault(warehouseId, BigDecimal.ZERO);
            BigDecimal oldAllocated = allocatedByWarehouse.getOrDefault(warehouseId, BigDecimal.ZERO);
            BigDecimal oldAllocatedSo = allocatedSoByWarehouse.getOrDefault(warehouseId, BigDecimal.ZERO);
            BigDecimal oldAllocatedGi = allocatedGiByWarehouse.getOrDefault(warehouseId, BigDecimal.ZERO);

            Map<String, Object> oldData = new LinkedHashMap<>();
            oldData.put("id", warehouseId);
            oldData.put("onHand", oldOnHand);
            oldData.put("available", oldOnHand.subtract(oldAllocated));
            oldData.put("allocated", oldAllocated);
            oldData.put("allocatedSo", oldAllocatedSo);
            oldData.put("allocatedGi", oldAllocatedGi);

            BigDecimal newOnHand = applyHistoryMovement(oldOnHand, getBigDecimal(row, "quantity"),
                    getString(row, "command"), "item_warehouse_history", historyId);
            BigDecimal rowAllocated = getBigDecimal(row, "allocated");
            BigDecimal rowAllocatedSo = getBigDecimal(row, "allocated_so");
            BigDecimal rowAllocatedGi = getBigDecimal(row, "allocated_gi");
            BigDecimal newAllocated = rowAllocated != null ? rowAllocated : oldAllocated;
            BigDecimal newAllocatedSo = rowAllocatedSo != null ? rowAllocatedSo : oldAllocatedSo;
            BigDecimal newAllocatedGi = rowAllocatedGi != null ? rowAllocatedGi : oldAllocatedGi;

            onHandByWarehouse.put(warehouseId, newOnHand);
            allocatedByWarehouse.put(warehouseId, newAllocated);
            allocatedSoByWarehouse.put(warehouseId, newAllocatedSo);
            allocatedGiByWarehouse.put(warehouseId, newAllocatedGi);

            updates.add(new MapSqlParameterSource()
                    .addValue("id", historyId)
                    .addValue("onHand", newOnHand)
                    .addValue("available", newOnHand.subtract(newAllocated))
                    .addValue("oldData", toJson(oldData))
                    .addValue("requester", requester));
        }

        if (!updates.isEmpty()) {
            safeBatchUpdate("""
                    UPDATE scm_inv_service.item_warehouse_history
                    SET on_hand = :onHand, available = :available, old_data = :oldData,
                        update_by = :requester, modified_date = NOW()
                    WHERE id = :id
                    """, updates);
        }
    }

    private void replayLotHistories(Long companyId, String requester, List<Long> lotIds) {
        String sql = """
                SELECT lh.id, lh.lot_id, lh.inv_header_id, lh.inv_transaction_id,
                       lh.quantity, lh.command, lh.unit_cost
                FROM scm_inv_service.lot_history lh
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id = lh.company_id AND ih.id = lh.inv_header_id
                WHERE lh.company_id = :companyId AND lh.lot_id IN (:lotIds) AND lh.status = 1
                ORDER BY lh.lot_id,
                         COALESCE(lh.trans_date, ih.trans_date, lh.create_date),
                         lh.inv_header_id,
                         lh.id
                """;
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, Map.of(
                "companyId", companyId, "lotIds", lotIds));

        Map<Long, BigDecimal> availableByLot = new HashMap<>();
        Map<Long, BigDecimal> unitCostByLot = new HashMap<>();
        Map<Long, Long> headerByLot = new HashMap<>();
        Map<Long, Long> transactionByLot = new HashMap<>();
        List<MapSqlParameterSource> updates = new ArrayList<>();

        for (Map<String, Object> row : rows) {
            Long historyId = getLong(row, "id");
            Long lotId = getLong(row, "lot_id");
            BigDecimal oldAvailable = availableByLot.getOrDefault(lotId, BigDecimal.ZERO);
            BigDecimal oldUnitCost = unitCostByLot.getOrDefault(lotId, BigDecimal.ZERO);

            Map<String, Object> oldData = new LinkedHashMap<>();
            oldData.put("id", lotId);
            oldData.put("available", oldAvailable);
            oldData.put("unitCost", oldUnitCost);
            oldData.put("totalAmount", oldAvailable.multiply(oldUnitCost));
            oldData.put("invHeaderId", headerByLot.get(lotId));
            oldData.put("invTransactionId", transactionByLot.get(lotId));

            BigDecimal newAvailable = applyHistoryMovement(oldAvailable, getBigDecimal(row, "quantity"),
                    getString(row, "command"), "lot_history", historyId);
            BigDecimal rowUnitCost = getBigDecimal(row, "unit_cost");
            availableByLot.put(lotId, newAvailable);
            if (CMD_INCREASE.equalsIgnoreCase(getString(row, "command")) && rowUnitCost != null
                    && !unitCostByLot.containsKey(lotId)) {
                unitCostByLot.put(lotId, rowUnitCost);
                headerByLot.put(lotId, getLong(row, "inv_header_id"));
                transactionByLot.put(lotId, getLong(row, "inv_transaction_id"));
            } else {
                unitCostByLot.putIfAbsent(lotId, oldUnitCost);
            }

            updates.add(new MapSqlParameterSource()
                    .addValue("id", historyId)
                    .addValue("available", newAvailable)
                    .addValue("oldData", toJson(oldData))
                    .addValue("requester", requester));
        }

        if (!updates.isEmpty()) {
            safeBatchUpdate("""
                    UPDATE scm_inv_service.lot_history
                    SET available = :available, old_data = :oldData,
                        update_by = :requester, modified_date = NOW()
                    WHERE id = :id
                    """, updates);
        }
    }

    private void applyGrPoResyncUpdates(Long companyId, String requester,
                                        List<MapSqlParameterSource> txUpdates,
                                        Set<Long> affectedTxIds, Set<Long> affectedHeaderIds,
                                        Set<Long> affectedLotIds) {
        // Tiền là dữ liệu fail-closed: không sửa số tiền nếu chứng từ đã mất cân đối Nợ/Có.
        validateAccountingPairs(companyId, affectedTxIds, "cập nhật dữ liệu GR-PO");
        safeBatchUpdate("""
                UPDATE scm_inv_service.inv_transaction
                SET quantity = :quantity, base_quantity = :quantity,
                    base_unit = COALESCE(base_unit, unit),
                    pricing_method = COALESCE(pricing_method, (
                        SELECT item.pricing_method FROM scm_inv_service.item item
                        WHERE item.company_id = scm_inv_service.inv_transaction.company_id
                          AND item.id = scm_inv_service.inv_transaction.item_id
                    )),
                    standard_cost = CASE
                        WHEN (SELECT item.pricing_method FROM scm_inv_service.item item
                              WHERE item.company_id = scm_inv_service.inv_transaction.company_id
                                AND item.id = scm_inv_service.inv_transaction.item_id) = 'STANDARD_COST'
                        THEN (SELECT item.standard_cost FROM scm_inv_service.item item
                              WHERE item.company_id = scm_inv_service.inv_transaction.company_id
                                AND item.id = scm_inv_service.inv_transaction.item_id)
                        ELSE standard_cost
                    END,
                    unit_cost = :unitCost,
                    total_amount = :quantity * :unitCost,
                    update_by = :requester, modified_date = NOW(), version = COALESCE(version, 0) + 1
                WHERE company_id = :companyId AND id = :id
                """, txUpdates.stream().map(p -> p.addValue("companyId", companyId)).toList());

        Map<String, Object> params = Map.of("companyId", companyId, "txIds", affectedTxIds,
                "headerIds", affectedHeaderIds, "requester", requester);
        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_accounting ia
                SET amount = it.total_amount, update_by = :requester, modified_date = NOW()
                FROM scm_inv_service.inv_transaction it
                WHERE ia.company_id = :companyId AND ia.inv_transaction_id = it.id AND it.id IN (:txIds)
                """, params);
        jdbcTemplate.update("""
                UPDATE scm_inv_service.lot_history lh
                SET quantity = it.quantity,
                    unit_cost = COALESCE(lot.unit_cost, it.unit_cost),
                    total_amount = it.quantity * COALESCE(lot.unit_cost, it.unit_cost),
                    update_by = :requester, modified_date = NOW()
                FROM scm_inv_service.inv_transaction it
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id = it.company_id AND lot.id = it.lot_id
                WHERE lh.company_id = :companyId AND lh.inv_transaction_id = it.id AND it.id IN (:txIds)
                """, params);
        insertMissingLotTransactions(companyId, requester, affectedTxIds);
        jdbcTemplate.update("""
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
                    unit_cost = COALESCE(it.unit_cost, (
                        SELECT lot.unit_cost FROM scm_inv_service.lot_master lot
                        WHERE lot.company_id = it.company_id
                          AND lot.id = COALESCE(it.lot_id, lt.lot_id)
                    ), lt.unit_cost),
                    standard_cost = COALESCE(it.standard_cost, lt.standard_cost),
                    unit_cost_at_time = COALESCE((
                        SELECT lot.unit_cost FROM scm_inv_service.lot_master lot
                        WHERE lot.company_id = it.company_id
                          AND lot.id = COALESCE(it.lot_id, lt.lot_id)
                    ), lt.unit_cost_at_time, it.unit_cost),
                    trans_code = header.trans_code,
                    update_by = :requester, modified_date = NOW()
                FROM scm_inv_service.inv_transaction it
                JOIN scm_inv_service.inv_header header
                  ON header.company_id = it.company_id AND header.id = it.inv_header_id
                JOIN scm_inv_service.item item
                  ON item.id = it.item_id AND item.company_id = it.company_id
                WHERE lt.company_id = :companyId AND lt.inv_transaction_id = it.id AND it.id IN (:txIds)
                """, params);
        jdbcTemplate.update("""
                UPDATE scm_inv_service.item_warehouse_history iwh
                SET quantity = it.quantity, trans_date = ih.trans_date,
                    update_by = :requester, modified_date = NOW()
                FROM scm_inv_service.inv_transaction it
                JOIN scm_inv_service.inv_header ih
                  ON ih.company_id = it.company_id AND ih.id = it.inv_header_id
                WHERE iwh.company_id = :companyId
                  AND iwh.inv_transaction_id = it.id AND it.id IN (:txIds)
                """, params);
        // Usage PO phai ghi qua API va kiem tra ca nhap khac truoc khi nhan luong moi.
        referenceSupport.refreshUsage(RequestContext.of(companyId, requester), affectedHeaderIds);
        jdbcTemplate.update("""
                UPDATE scm_inv_service.inv_header ih
                SET total_amount = totals.total_amount, update_by = :requester, modified_date = NOW()
                FROM (SELECT inv_header_id, SUM(total_amount) AS total_amount
                      FROM scm_inv_service.inv_transaction
                      WHERE company_id = :companyId AND inv_header_id IN (:headerIds) AND status = 1
                      GROUP BY inv_header_id) totals
                WHERE ih.company_id = :companyId AND ih.id = totals.inv_header_id
                """, params);

        List<Long> whIds = jdbcTemplate.queryForList("""
                SELECT DISTINCT item_warehouse_id FROM scm_inv_service.item_warehouse_history
                WHERE company_id = :companyId AND inv_transaction_id IN (:txIds) AND item_warehouse_id IS NOT NULL
                """, params, Long.class);
        List<Long> siteIds = jdbcTemplate.queryForList("""
                SELECT DISTINCT item_site_id FROM scm_inv_service.item_site_history
                WHERE company_id = :companyId AND inv_header_id IN (:headerIds) AND item_site_id IS NOT NULL
                """, params, Long.class);

        validateResyncDoesNotCreateNegativeStock(companyId, whIds, affectedLotIds);

        if (!siteIds.isEmpty()) {
            Map<String, Object> siteParams = new HashMap<>(params);
            siteParams.put("siteIds", siteIds);
            jdbcTemplate.update("""
                    WITH totals AS (
                        SELECT it.inv_header_id, mappings.item_site_id,
                               SUM(COALESCE(it.base_quantity, it.quantity)) AS quantity,
                               SUM(it.total_amount) / NULLIF(SUM(COALESCE(it.base_quantity, it.quantity)), 0) AS unit_cost
                        FROM scm_inv_service.inv_transaction it
                        JOIN (SELECT DISTINCT company_id, inv_header_id, item_id, item_site_id
                              FROM scm_inv_service.item_site_history
                              WHERE company_id = :companyId AND item_site_id IN (:siteIds)) mappings
                          ON mappings.company_id = it.company_id AND mappings.inv_header_id = it.inv_header_id
                         AND mappings.item_id = it.item_id
                        WHERE it.company_id = :companyId AND it.inv_header_id IN (:headerIds) AND it.status <> 0
                        GROUP BY it.inv_header_id, mappings.item_site_id
                    )
                    UPDATE scm_inv_service.item_site_history ish
                    SET quantity = totals.quantity, last_cost = totals.unit_cost,
                        standard_cost = CASE
                            WHEN item.pricing_method = 'STANDARD_COST'
                                THEN item.standard_cost
                            ELSE totals.unit_cost
                        END,
                        update_by = :requester, modified_date = NOW()
                    FROM totals, scm_inv_service.item item
                    WHERE ish.company_id = :companyId AND ish.inv_header_id = totals.inv_header_id
                      AND ish.item_site_id = totals.item_site_id
                      AND item.company_id = ish.company_id AND item.id = ish.item_id
                    """, siteParams);
        }

        if (!whIds.isEmpty()) {
            replayItemWarehouseHistories(companyId, requester, whIds);
            jdbcTemplate.update("""
                    UPDATE scm_inv_service.item_warehouse iw
                    SET on_hand = h.on_hand,
                        available = h.on_hand - COALESCE(iw.allocated, 0),
                        update_by = :requester, modified_date = NOW()
                    FROM (SELECT item_warehouse_id,
                                 SUM(CASE WHEN command = 'INCREASE' THEN quantity ELSE -quantity END) AS on_hand
                          FROM scm_inv_service.item_warehouse_history
                          WHERE company_id = :companyId AND status = 1 AND item_warehouse_id IN (:ids)
                          GROUP BY item_warehouse_id) h
                    WHERE iw.company_id = :companyId AND iw.id = h.item_warehouse_id
                    """, Map.of("companyId", companyId, "ids", whIds, "requester", requester));
        }
        if (!affectedLotIds.isEmpty()) {
            List<Long> lotIds = new ArrayList<>(affectedLotIds);
            replayLotHistories(companyId, requester, lotIds);
            jdbcTemplate.update("""
                    UPDATE scm_inv_service.lot_master lm
                    SET quantity = h.quantity, available = h.available,
                        unit_cost = h.unit_cost, total_amount = h.available * COALESCE(h.unit_cost, 0),
                        status = CASE WHEN h.available <= 0 THEN 0 ELSE 1 END,
                        update_by = :requester, modified_date = NOW()
                    FROM (SELECT lot_id,
                                 SUM(CASE WHEN command = 'INCREASE' THEN quantity ELSE -quantity END) AS quantity,
                                 SUM(CASE WHEN command = 'INCREASE' THEN quantity ELSE -quantity END) AS available,
                                 (ARRAY_AGG(unit_cost ORDER BY create_date, id) FILTER (WHERE command = 'INCREASE'))[1] AS unit_cost
                          FROM scm_inv_service.lot_history
                          WHERE company_id = :companyId AND status = 1 AND lot_id IN (:ids)
                          GROUP BY lot_id) h
                    WHERE lm.company_id = :companyId AND lm.id = h.lot_id
                    """, Map.of("companyId", companyId, "ids", lotIds, "requester", requester));
        }
        if (!siteIds.isEmpty()) {
            replayItemSiteHistories(companyId, requester, siteIds);
        }
    }

    /**
     * Tạo lại movement GR nếu migration cũ có inv_transaction/lot_master nhưng thiếu lot_transaction.
     */
    private void insertMissingLotTransactions(Long companyId, String requester, Set<Long> transactionIds) {
        if (transactionIds.isEmpty()) {
            return;
        }
        List<MapSqlParameterSource> inserts = transactionIds.stream()
                .map(transactionId -> new MapSqlParameterSource()
                        .addValue("id", SnowflakeId.getInstance().nextId())
                        .addValue("companyId", companyId)
                        .addValue("transactionId", transactionId)
                        .addValue("requester", requester))
                .toList();
        safeBatchUpdate("""
                INSERT INTO scm_inv_service.lot_transaction (
                    id, company_id, create_by, update_by, create_date, modified_date, status,
                    lot_id, inv_header_id, inv_transaction_id, item_id, site_id, warehouse_id,
                    location_id, location_type, quantity, unit, unit_cost, standard_cost, unit_cost_at_time,
                    trans_code, action, version
                )
                SELECT :id, it.company_id, :requester, :requester, NOW(), NOW(), 1,
                       COALESCE(it.lot_id, (
                           SELECT source_lot.id FROM scm_inv_service.lot_master source_lot
                           WHERE source_lot.company_id = it.company_id
                             AND source_lot.inv_transaction_id = it.id
                           ORDER BY source_lot.id LIMIT 1
                       )), it.inv_header_id, it.id, it.item_id, it.site_id, it.warehouse_id,
                       it.location_id, it.location_type,
                       COALESCE(it.base_quantity, it.quantity),
                       COALESCE(it.base_unit, it.unit, item.unit),
                       COALESCE(it.unit_cost, (
                           SELECT source_lot.unit_cost FROM scm_inv_service.lot_master source_lot
                           WHERE source_lot.company_id = it.company_id
                             AND (source_lot.id = it.lot_id OR source_lot.inv_transaction_id = it.id)
                           ORDER BY CASE WHEN source_lot.id = it.lot_id THEN 0 ELSE 1 END, source_lot.id
                           LIMIT 1
                       )),
                       it.standard_cost,
                       COALESCE((
                           SELECT source_lot.unit_cost FROM scm_inv_service.lot_master source_lot
                           WHERE source_lot.company_id = it.company_id
                             AND (source_lot.id = it.lot_id OR source_lot.inv_transaction_id = it.id)
                           ORDER BY CASE WHEN source_lot.id = it.lot_id THEN 0 ELSE 1 END, source_lot.id
                           LIMIT 1
                       ), it.unit_cost),
                       header.trans_code, 'GR', 0
                FROM scm_inv_service.inv_transaction it
                JOIN scm_inv_service.inv_header header
                  ON header.company_id = it.company_id AND header.id = it.inv_header_id
                JOIN scm_inv_service.item item
                  ON item.company_id = it.company_id AND item.id = it.item_id
                WHERE it.company_id = :companyId AND it.id = :transactionId
                  AND NOT EXISTS (
                      SELECT 1 FROM scm_inv_service.lot_transaction existing
                      WHERE existing.company_id = it.company_id
                        AND existing.inv_transaction_id = it.id
                  )
                """, inserts);
    }

    private void validateResyncDoesNotCreateNegativeStock(Long companyId, List<Long> warehouseIds,
                                                          Set<Long> lotIds) {
        if (!warehouseIds.isEmpty()) {
            Integer invalid = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM (
                        SELECT SUM(CASE WHEN h.command = 'INCREASE' THEN h.quantity ELSE -h.quantity END)
                               OVER (PARTITION BY h.item_warehouse_id
                                     ORDER BY COALESCE(h.trans_date, ih.trans_date, h.create_date), h.inv_header_id, h.id) AS balance
                        FROM scm_inv_service.item_warehouse_history h
                        LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id = h.company_id AND ih.id = h.inv_header_id
                        WHERE h.company_id = :companyId AND h.status = 1 AND h.item_warehouse_id IN (:ids)
                    ) x WHERE x.balance < 0
                    """, Map.of("companyId", companyId, "ids", warehouseIds), Integer.class);
            if (invalid != null && invalid > 0) {
                throw new IllegalStateException("GR-PO resync would make item_warehouse history negative at " + invalid + " movement(s)");
            }
        }
        if (!lotIds.isEmpty()) {
            Integer invalid = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM (
                        SELECT SUM(CASE WHEN h.command = 'INCREASE' THEN h.quantity ELSE -h.quantity END)
                               OVER (PARTITION BY h.lot_id
                                     ORDER BY COALESCE(h.trans_date, ih.trans_date, h.create_date), h.inv_header_id, h.id) AS balance
                        FROM scm_inv_service.lot_history h
                        LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id = h.company_id AND ih.id = h.inv_header_id
                        WHERE h.company_id = :companyId AND h.status = 1 AND h.lot_id IN (:ids)
                    ) x WHERE x.balance < 0
                    """, Map.of("companyId", companyId, "ids", lotIds), Integer.class);
            if (invalid != null && invalid > 0) {
                throw new IllegalStateException("GR-PO resync would make lot history negative at " + invalid + " movement(s)");
            }
        }
    }

    private void replayItemSiteHistories(Long companyId, String requester, List<Long> itemSiteIds) {
        String txCostSql = """
                SELECT tx.inv_header_id, s.id AS item_site_id,
                       SUM(COALESCE(tx.base_quantity, tx.quantity)) AS quantity,
                       SUM(COALESCE(tx.base_quantity, tx.quantity)
                           * COALESCE(actual.actual_unit_cost, tx.unit_cost, 0)) AS amount
                FROM scm_inv_service.inv_transaction tx
                JOIN scm_inv_service.inv_header txh ON txh.company_id = tx.company_id
                  AND txh.id = tx.inv_header_id AND txh.status = 1
                JOIN scm_inv_service.item_site s ON s.company_id = tx.company_id AND s.item_id = tx.item_id
                  AND (s.site_id = 0 OR s.site_id = tx.site_id)
                  AND LOWER(COALESCE(s.unit, '')) = LOWER(COALESCE(tx.base_unit, tx.unit, ''))
                LEFT JOIN (
                    SELECT inv_transaction_id,
                           SUM(quantity * COALESCE(unit_cost_at_time, unit_cost, 0))
                           / NULLIF(SUM(quantity), 0) AS actual_unit_cost
                    FROM scm_inv_service.lot_transaction
                    WHERE company_id = :companyId AND status = 1
                    GROUP BY inv_transaction_id
                ) actual ON actual.inv_transaction_id = tx.id
                WHERE tx.company_id = :companyId AND tx.status <> 0 AND s.id IN (:ids)
                GROUP BY tx.inv_header_id, s.id
                """;
        Map<String, Object> queryParams = Map.of("companyId", companyId, "ids", itemSiteIds);
        Map<String, BigDecimal> costs = new HashMap<>();
        for (Map<String, Object> row : jdbcTemplate.queryForList(txCostSql, queryParams)) {
            BigDecimal quantity = nvl(getBigDecimal(row, "quantity"));
            BigDecimal amount = nvl(getBigDecimal(row, "amount"));
            if (quantity.compareTo(BigDecimal.ZERO) > 0) {
                costs.put(getLong(row, "inv_header_id") + "_" + getLong(row, "item_site_id"),
                        amount.divide(quantity, MigrationConstants.DECIMAL_CONTEXT));
            }
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT ish.id, ish.item_site_id, ish.inv_header_id, ish.quantity, ish.command, ish.last_cost,
                       item.pricing_method, item.standard_cost AS item_standard_cost,
                       ih.transaction AS header_transaction, ih.trans_type AS header_trans_type,
                       ih.ref_type AS header_ref_type
                FROM scm_inv_service.item_site_history ish
                LEFT JOIN scm_inv_service.inv_header ih ON ih.company_id = ish.company_id AND ih.id = ish.inv_header_id
                JOIN scm_inv_service.item_site site ON site.company_id = ish.company_id AND site.id = ish.item_site_id
                JOIN scm_inv_service.item item ON item.company_id = site.company_id AND item.id = site.item_id
                WHERE ish.company_id = :companyId AND ish.status = 1 AND ih.status = 1
                  AND ish.item_site_id IN (:ids)
                ORDER BY ish.item_site_id, COALESCE(ih.trans_date, ish.create_date), ish.inv_header_id, ish.id
                """, queryParams);
        Map<Long, BigDecimal> availableBySite = new HashMap<>();
        Map<Long, BigDecimal> averageBySite = new HashMap<>();
        Map<Long, BigDecimal> amountBySite = new HashMap<>();
        Map<Long, BigDecimal> lastBySite = new HashMap<>();
        Map<Long, BigDecimal> standardBySite = new HashMap<>();
        List<MapSqlParameterSource> historyUpdates = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Long siteId = getLong(row, "item_site_id");
            BigDecimal available = availableBySite.getOrDefault(siteId, BigDecimal.ZERO);
            BigDecimal average = averageBySite.getOrDefault(siteId, BigDecimal.ZERO);
            BigDecimal amount = amountBySite.getOrDefault(siteId, BigDecimal.ZERO);
            BigDecimal last = lastBySite.getOrDefault(siteId, BigDecimal.ZERO);
            boolean standardCostMethod = ApplicationConstants.PricingMethod.isStandardCost(
                    getString(row, "pricing_method"));
            BigDecimal configuredStandardCost = getBigDecimal(row, "item_standard_cost");
            if (standardCostMethod) {
                configuredStandardCost = MigrationPricingSupport.requireStandardCost(
                        configuredStandardCost, "itemSiteId", siteId);
            }
            BigDecimal historyStandardCost = standardCostMethod ? configuredStandardCost : last;
            BigDecimal quantity = nvl(getBigDecimal(row, "quantity"));
            String command = getString(row, "command");
            Map<String, Object> oldData = Map.of("id", siteId, "available", available,
                    "averageCost", average, "lastCost", last, "standardCost", historyStandardCost);
            BigDecimal cost = costs.get(getLong(row, "inv_header_id") + "_" + siteId);
            if (cost == null) cost = getBigDecimal(row, "last_cost");
            String headerTransaction = getString(row, "header_transaction");
            String headerTransType = getString(row, "header_trans_type");
            String headerRefType = getString(row, "header_ref_type");
            boolean normalGiIssue = CMD_DECREASE.equalsIgnoreCase(command)
                    && headerTransaction != null
                    && headerTransaction.startsWith(MigrationConstants.TransactionType.GI)
                    && !"DOCUMENT-CANCEL".equalsIgnoreCase(headerRefType)
                    && !"GI-RET".equalsIgnoreCase(headerTransType);
            if (normalGiIssue) cost = average;
            if (cost == null) {
                throw new IllegalStateException("Cannot replay WAC: missing cost for history " + getLong(row, "id"));
            }
            WacCalculator.State state = new WacCalculator.State(available, amount, average);
            if (CMD_INCREASE.equalsIgnoreCase(command)) {
                state = WacCalculator.increase(state, quantity, cost);
                last = cost;
            } else if (CMD_DECREASE.equalsIgnoreCase(command)) {
                state = WacCalculator.decrease(state, quantity, cost);
            } else {
                throw new IllegalStateException("Unsupported item_site_history command " + command);
            }
            available = state.quantity();
            amount = state.amount();
            average = state.averageCost();
            availableBySite.put(siteId, available);
            averageBySite.put(siteId, average);
            amountBySite.put(siteId, amount);
            lastBySite.put(siteId, last);
            standardBySite.put(siteId, standardCostMethod ? configuredStandardCost : last);
            historyUpdates.add(new MapSqlParameterSource().addValue("id", getLong(row, "id"))
                    .addValue("available", available).addValue("averageCost", average)
                    .addValue("lastCost", last)
                    .addValue("standardCost", standardCostMethod ? configuredStandardCost : last)
                    .addValue("oldData", toJson(oldData))
                    .addValue("requester", requester));
        }
        safeBatchUpdate("""
                UPDATE scm_inv_service.item_site_history
                SET available = :available, average_cost = :averageCost, last_cost = :lastCost,
                    standard_cost = :standardCost, old_data = :oldData,
                    update_by = :requester, modified_date = NOW()
                WHERE id = :id
                """, historyUpdates);
        List<MapSqlParameterSource> siteUpdates = itemSiteIds.stream().map(id -> new MapSqlParameterSource()
                .addValue("id", id).addValue("available", availableBySite.getOrDefault(id, BigDecimal.ZERO))
                .addValue("averageCost", averageBySite.getOrDefault(id, BigDecimal.ZERO))
                .addValue("lastCost", lastBySite.getOrDefault(id, BigDecimal.ZERO))
                .addValue("standardCost", standardBySite.getOrDefault(id,
                        lastBySite.getOrDefault(id, BigDecimal.ZERO)))
                .addValue("requester", requester)).toList();
        safeBatchUpdate("""
                UPDATE scm_inv_service.item_site
                SET available = :available, unit_cost = :averageCost, average_cost = :averageCost,
                    last_cost = :lastCost, standard_cost = :standardCost,
                    update_by = :requester, modified_date = NOW()
                WHERE id = :id
                """, siteUpdates);
    }

    BigDecimal applyHistoryMovement(BigDecimal current, BigDecimal movement, String command, String table, Long historyId) {
        if (current == null || movement == null || movement.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalStateException("Invalid quantity in " + table + " id=" + historyId);
        }
        if (CMD_INCREASE.equalsIgnoreCase(command)) {
            return current.add(movement);
        }
        if (CMD_DECREASE.equalsIgnoreCase(command)) {
            return current.subtract(movement);
        }
        throw new IllegalStateException("Unsupported command '" + command + "' in " + table + " id=" + historyId);
    }

    private String syncSingleBusiness(
            RequestContext context,
            Long companyId,
            Map<String, Object> headerRow,
            List<Map<String, Object>> grTransactions,
            SyncMetadata meta,
            String siteConfigType,
            Date now,
            BatchParameterSources batchParams,
            List<Map<String, Object>> details,
            boolean write
    ) {
        String grCode = getString(headerRow, "code");
        Long grId = getLong(headerRow, "id");
        Long headerSiteId = getLong(headerRow, "site_id");
        String transCode = getString(headerRow, "trans_code");

        String creator = getString(headerRow, "create_by");
        if (creator == null || creator.trim().isEmpty()) {
            creator = context.getRequester();
        }

        // Phiếu mới không được lấy giờ migrate thay cho ngày nguồn của công thức HSD.
        Date receiverDate = resolveReceiverDate(headerRow, null);

        // Maps to aggregate item_site_history by site, item, unit
        Map<String, List<Long>> siteHistTxIds = new LinkedHashMap<>();
        Map<String, BigDecimal> siteHistQty = new LinkedHashMap<>();
        Map<String, BigDecimal> siteHistLastCost = new LinkedHashMap<>();
        Map<String, ItemSiteState> siteHistState = new LinkedHashMap<>();
        Map<String, ItemMeta> siteHistItem = new LinkedHashMap<>();

        Map<String, Object> syncResult = new HashMap<>();
        syncResult.put("code", grCode);

        // Phiếu có sẵn tuyệt đối không được tính tồn hoặc tạo lại các dòng chi tiết.
        if (meta.existingInvHeaders.contains(grCode)) {
            String message = "Already exists in warehouse; sync blocked";
            syncResult.put("status", "skipped");
            syncResult.put("message", message);
            details.add(syncResult);
            saveBlockedSyncLog(context, grCode, "SKIPPED", message);
            return "skipped";
        }

        if (Boolean.FALSE.equals(headerRow.get("sync_auto"))) {
            // Dry-run chi mo ta ket qua; chi luong ghi that moi duoc goi runtime tao nhap.
            if (write) {
                referenceSupport.syncDraft(context, grCode);
            }
            syncResult.put("status", "success");
            syncResult.put("syncAuto", false);
            syncResult.put("headerStatus", ApplicationConstants.STATUS_NEW);
            details.add(syncResult);
            return "success";
        }

        // 2. Kiểm tra hợp lệ nghiệp vụ trên RAM
        List<String> errors = validateBusinessInMemory(headerRow, grTransactions, meta.itemMap,
                meta.coaMap, meta.exchangeMap, meta.postableAccountCodes);
        if (receiverDate == null) {
            errors.add("Phiếu PO thiếu ngày nhập kho/ngày giao dịch");
        }
        Map<Long, InvTransactionDTO> expiryLines = errors.isEmpty()
                ? prepareSyncExpiryLines(context, headerRow, grTransactions, meta, errors) : Map.of();
        if (!errors.isEmpty()) {
            syncResult.put("status", "error");
            syncResult.put("message", "Validation error: " + errors);
            details.add(syncResult);

            batchParams.logSyncInserts.add(buildLogSyncParams(context, grCode, 0, "Validation error: " + errors, null, now, creator));
            return "error";
        }

        // 3. Xử lý tạo thông tin phiếu nhập kho
        Long invHeaderId = SnowflakeId.getInstance().nextId();
        CoaMeta coa = meta.coaMap.get(transCode);
        // validateBusinessInMemory đã fail-closed toàn bộ cấu hình tiền trước khi tới đây.
        String creditAccountId = coa.accountCode.trim();
        Long coaId = coa.coaId;
        Long sobId = coa.sobId;

        BigDecimal totalAmountCalculated = BigDecimal.ZERO;

        // 4. Lọc chi tiết giao dịch của phiếu hiện tại
        List<Map<String, Object>> currentTransactions = new ArrayList<>();
        for (Map<String, Object> tx : grTransactions) {
            if (Objects.equals(grId, getLong(tx, "header_id"))) {
                currentTransactions.add(tx);
            }
        }

        // Capture old site data before modifying siteStateMap in the loop
        Map<String, Map<String, Object>> siteOldDataMap = new HashMap<>();
        for (Map<String, Object> tx : currentTransactions) {
            Long itemId = getLong(tx, "item_id");
            ItemMeta item = meta.itemMap.get(itemId);
            if (item != null) {
                Long txSiteId = getLong(tx, "site_id");
                if (txSiteId == null) {
                    txSiteId = headerSiteId;
                }
                Long mappedSiteId = "COMPANY".equalsIgnoreCase(siteConfigType) ? Long.valueOf(0L) : txSiteId;
                String unitKey = item.unit != null ? item.unit : "";
                String sHistKey = mappedSiteId + "_" + itemId + "_" + unitKey;
                if (!siteOldDataMap.containsKey(sHistKey)) {
                    ItemSiteState is = meta.siteStateMap.get(sHistKey);
                    if (is != null) {
                        Map<String, Object> oldSiteData = new HashMap<>();
                        oldSiteData.put("id", is.id);

                        oldSiteData.put("available", is.available);
                        oldSiteData.put("lastCost", is.averageCost != null ? is.averageCost : BigDecimal.ZERO);
                        oldSiteData.put("averageCost", is.averageCost);
                        oldSiteData.put("standardCost", is.standardCost != null ? is.standardCost : BigDecimal.ZERO);
                        siteOldDataMap.put(sHistKey, oldSiteData);
                    }
                }
            }
        }

        // 5. Xử lý từng dòng chi tiết của phiếu
        for (Map<String, Object> tx : currentTransactions) {
            Long itemId = getLong(tx, "item_id");
            ItemMeta item = meta.itemMap.get(itemId);
            Long siteId = getLong(tx, "site_id");
            if (siteId == null) {
                siteId = headerSiteId;
            }

            String txUnit = getString(tx, "unit");
            BigDecimal txQtyObj = getBigDecimal(tx, "quantity");
            BigDecimal txCostObj = resolveGrUnitCost(tx);

            BigDecimal txQty = nvl(txQtyObj);
            BigDecimal txCost = nvl(txCostObj);

            // Quy đổi số lượng & đơn giá sang đơn vị cơ sở
            BigDecimal convertedQty = convertQuantityInMemory(item.id, txUnit, item.unit, txQty, meta.exchangeMap);
            BigDecimal convertedCost = txCostObj != null ? txCostObj : BigDecimal.ZERO;
            boolean unitEquals = txUnit != null && txUnit.equalsIgnoreCase(item.unit);
            if (txQty.compareTo(BigDecimal.ZERO) > 0 && !unitEquals && convertedQty.compareTo(BigDecimal.ZERO) > 0) {
                convertedCost = (txQty.multiply(txCost)).divide(convertedQty, MigrationConstants.DECIMAL_CONTEXT);
            }

            Long invTxId = SnowflakeId.getInstance().nextId();
            Long lotId = SnowflakeId.getInstance().nextId();

            BigDecimal txTotalAmount = convertedQty.multiply(convertedCost);
            totalAmountCalculated = totalAmountCalculated.add(txTotalAmount);

            String unitKey = item.unit != null ? item.unit : "";

            // Cập nhật tồn kho ItemWarehouse
            String iwKey = siteId + "_" + getLong(tx, "warehouse_id") + "_" + itemId + "_" + unitKey;
            ItemWarehouseState iw = meta.warehouseStateMap.get(iwKey);
            Map<String, Object> oldWarehouseData = null;

            if (iw == null) {
                iw = new ItemWarehouseState();
                iw.id = SnowflakeId.getInstance().nextId();
                iw.siteId = siteId;
                iw.warehouseId = getLong(tx, "warehouse_id");
                iw.itemId = itemId;
                iw.unit = item.unit;
                iw.available = convertedQty;
                iw.onHand = convertedQty;
                iw.allocated = BigDecimal.ZERO;
                iw.allocatedSo = BigDecimal.ZERO;
                iw.allocatedGi = BigDecimal.ZERO;
                iw.quantityPo = BigDecimal.ZERO;
                iw.quantityPp = BigDecimal.ZERO;
                iw.isNew = true;
                meta.warehouseStateMap.put(iwKey, iw);
            } else {
                oldWarehouseData = new HashMap<>();
                oldWarehouseData.put("id", iw.id);
                oldWarehouseData.put("available", nvl(iw.available));
                oldWarehouseData.put("onHand", nvl(iw.onHand));
                oldWarehouseData.put("allocated", nvl(iw.allocated));
                oldWarehouseData.put("allocatedSo", nvl(iw.allocatedSo));
                oldWarehouseData.put("allocatedGi", nvl(iw.allocatedGi));
                oldWarehouseData.put("quantityPo", nvl(iw.quantityPo));
                oldWarehouseData.put("quantityPp", nvl(iw.quantityPp));

                iw.available = nvl(iw.available).add(convertedQty);
                iw.onHand = nvl(iw.onHand).add(convertedQty);
                iw.isModified = true;
            }

            // Cập nhật giá vốn ItemSite
            Long mappedSiteId = "COMPANY".equalsIgnoreCase(siteConfigType) ? Long.valueOf(0L) : siteId;
            String isKey = mappedSiteId + "_" + itemId + "_" + unitKey;
            ItemSiteState is = meta.siteStateMap.get(isKey);
            if (is == null) {
                is = new ItemSiteState();
                is.id = SnowflakeId.getInstance().nextId();
                is.siteId = mappedSiteId;
                is.itemId = itemId;
                is.unit = item.unit;

                is.available = convertedQty;
                is.averageCost = convertedCost;
                is.standardCost = resolveItemSiteStandardCost(item, convertedCost);
                is.isNew = true;
                meta.siteStateMap.put(isKey, is);
            } else {
                BigDecimal oldAvailable = nvl(is.available);
                BigDecimal oldAvgCost = nvl(is.averageCost);

                BigDecimal newAvailable = oldAvailable.add(convertedQty);

                is.available = newAvailable;
                is.averageCost = calculateIncomingAverageCost(oldAvailable, oldAvgCost, convertedQty, convertedCost);
                is.standardCost = resolveItemSiteStandardCost(item, is.averageCost);
                is.isModified = true;
            }

            // Sinh mã lô hàng & ngày hết hạn
            SimpleDateFormat lotDf = new SimpleDateFormat("ddMMyyyy");
            String dateStr = lotDf.format(receiverDate);
            String seqKey = itemId + "_" + dateStr;
            int nextSeq = meta.lotSeqMap.getOrDefault(seqKey, 0) + 1;
            meta.lotSeqMap.put(seqKey, nextSeq);

            String lotCode = "LOT-" + item.code + "-" + dateStr + "-" + String.format("%05d", nextSeq);
            InvTransactionDTO expiryLine = expiryLines.get(getLong(tx, "id"));
            Date expiredDate = expiryLine.getExpiredAt() == null ? null : Date.from(expiryLine.getExpiredAt());

            // Cập nhật LotMaster
            LotMasterState lot = meta.lotStateMap.get(lotCode);
            Long lotIdToUse;
            if (lot == null) {
                lot = new LotMasterState();
                lot.id = lotId;
                lot.code = lotCode;
                lot.quantity = convertedQty;
                lot.available = convertedQty;
                lot.unitCost = convertedCost;
                lot.totalAmount = txTotalAmount;
                lot.isNew = true;
                meta.lotStateMap.put(lotCode, lot);
                lotIdToUse = lotId;
            } else {
                lot.quantity = nvl(lot.quantity).add(convertedQty);
                lot.available = nvl(lot.available).add(convertedQty);
                if (lot.unitCost == null || lot.unitCost.compareTo(BigDecimal.ZERO) == 0) {
                    lot.unitCost = convertedCost;
                }
                lot.totalAmount = lot.available.multiply(nvl(lot.unitCost));
                lot.isModified = true;
                lotIdToUse = lot.id;
            }

            // Ghi nhận tham số dòng giao dịch
            buildTransactionParameters(batchParams.txInserts, invTxId, companyId, creator, context, invHeaderId, itemId, item, siteId, tx, grCode, convertedQty, convertedCost, txTotalAmount, creditAccountId, coaId, sobId, lotIdToUse);
            batchParams.txInserts.getLast()
                    .addValue("manufacturedAt", expiryLine.getManufacturedAt())
                    .addValue("expiredAt", expiryLine.getExpiredAt())
                    .addValue("data", toJson(expiryLine.getData()));

            // Ghi nhận lịch sử kho
            buildWarehouseHistoryParameters(batchParams.warehouseHistoryInserts, companyId, creator,
                    batchParams.nextHistoryAuditTime(context.getRequestTime()),
                    meta.warehouseStateMap.get(iwKey), tx, siteId, itemId, invHeaderId, invTxId,
                    item, convertedQty, receiverDate, toJson(oldWarehouseData));

            // Lưu trữ thông tin gom nhóm để ghi nhận lịch sử giá vốn nhà máy sau vòng lặp
            String sHistKey = mappedSiteId + "_" + itemId + "_" + unitKey;
            siteHistTxIds.computeIfAbsent(sHistKey, k -> new ArrayList<>()).add(invTxId);
            siteHistQty.put(sHistKey, siteHistQty.getOrDefault(sHistKey, BigDecimal.ZERO).add(convertedQty));
            siteHistLastCost.put(sHistKey, convertedCost);
            siteHistState.put(sHistKey, is);
            siteHistItem.put(sHistKey, item);

            // Ghi nhận Lot Master
            if (lot.isNew) {
                buildLotMasterParameters(batchParams.lotMasterInserts, lotIdToUse, companyId, creator, context, lotCode, transCode, headerRow, invHeaderId, invTxId, item, siteId, tx, receiverDate, expiredDate, convertedQty, convertedCost, txTotalAmount);
                batchParams.lotMasterInserts.getLast().addValue("manufacturedAt", expiryLine.getManufacturedAt());
            }

            // Ghi nhận Lot History
            buildLotHistoryParameters(batchParams.lotHistoryInserts, companyId, creator,
                    batchParams.nextHistoryAuditTime(context.getRequestTime()),
                    lotIdToUse, tx, siteId, itemId, invHeaderId, invTxId, item, convertedQty,
                    receiverDate, transCode, getString(headerRow, "trans_type"), grCode,
                    convertedCost, txTotalAmount);

            // Ghi nhận Lot Transaction
            buildLotTransactionParameters(batchParams.lotTxInserts, companyId, creator, context,
                    lotIdToUse, invHeaderId, invTxId, itemId, siteId,
                    getLong(tx, "warehouse_id"), null, "warehouse",
                    convertedQty, convertedCost, transCode, item);


            // Bút toán kế toán Nợ/Có đối ứng
            // GL lấy giá thực tế giống inv_transaction.total_amount, không lấy standard_cost.
            buildAccountingParameters(batchParams.accountingInserts, companyId, creator, context,
                    invTxId, item, creditAccountId, coaId, sobId, txTotalAmount);

            // Ghi nhận sử dụng ở bảng ref_usage
            buildRefUsageParameters(batchParams.refUsageInserts, companyId, creator, context, tx, grCode, invHeaderId, invTxId, convertedQty, item);
        }

        // 5.b Ghi nhận lịch sử giá vốn nhà máy (site history) đã được gom nhóm
        for (Map.Entry<String, List<Long>> entry : siteHistTxIds.entrySet()) {
            String key = entry.getKey();
            List<Long> txIds = entry.getValue();
            BigDecimal totalQty = siteHistQty.get(key);
            BigDecimal lastCost = siteHistLastCost.get(key);
            ItemSiteState is = siteHistState.get(key);
            ItemMeta item = siteHistItem.get(key);

            buildSiteHistoryParameters(batchParams.siteHistoryInserts, companyId, creator,
                    batchParams.nextHistoryAuditTime(context.getRequestTime()),
                    is, is.siteId, is.itemId, invHeaderId, lastCost, totalQty, item, txIds,
                    toJson(siteOldDataMap.get(key)));
        }

        // 6. Ghi nhận phiếu nhập kho Header
        String docDateStr = formatDocumentDate(receiverDate);
        int docSeq = meta.docSeqMap.getOrDefault(docDateStr, 0) + 1;
        meta.docSeqMap.put(docDateStr, docSeq);
        String documentNo = buildDocumentNo(receiverDate, docSeq);
        log.info("Generated documentNo: {} from date: {} for voucher code: {}", documentNo, receiverDate, grCode);

        buildHeaderParameters(batchParams.headerInserts, invHeaderId, companyId, creator, context, headerRow, transCode, totalAmountCalculated, coaId, sobId, documentNo, receiverDate);

        // 8. Lưu log đồng bộ thành công
        batchParams.logSyncInserts.add(buildLogSyncParams(context, grCode, 1, "Sync successful", null, now, creator));

        syncResult.put("status", "success");
        details.add(syncResult);
        return "success";
    }

    /** Cùng preflight HSD cho check và sync; không sửa tồn hoặc ghi DB trong vòng kiểm tra. */
    private Map<Long, InvTransactionDTO> prepareSyncExpiryLines(
            RequestContext context, Map<String, Object> header, List<Map<String, Object>> sources,
            SyncMetadata metadata, List<String> errors) {
        Map<Long, InvTransactionDTO> result = new LinkedHashMap<>();
        Date receiptDate = resolveReceiverDate(header, null);
        if (receiptDate == null) {
            errors.add("Phiếu PO thiếu ngày nhập kho/ngày giao dịch");
            return result;
        }
        // Chỉ replay nguồn đã duyệt do API PO trả về; không dùng cờ này cho chứng từ nguồn nháp.
        if (metadata.preserveHistoricalExpiry
                && !Objects.equals(getInteger(header, "status"), ApplicationConstants.STATUS_APPROVED)) {
            errors.add("Chỉ được giữ NSX/HSD lịch sử khi tái dựng GR nguồn đã phê duyệt");
            return result;
        }
        for (Map<String, Object> source : sources) {
            if (!Objects.equals(getLong(header, "id"), getLong(source, "header_id"))) {
                continue;
            }
            ItemMeta item = metadata.itemMap.get(getLong(source, "item_id"));
            try {
                if (Boolean.TRUE.equals(item.useManualLot)) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.lot_policy_manual_catalog_required);
                }
                InvTransactionDTO line = metadata.preserveHistoricalExpiry
                        ? prepareHistoricalReceiptExpiry(receiptDate.toInstant(), source, expiryItem(item))
                        : prepareReceiptExpiry(context, receiptDate.toInstant(), source, expiryItem(item));
                result.put(getLong(source, "id"), line);
            } catch (BusinessException failure) {
                errors.add("Transaction row [ID: " + getLong(source, "id") + "] - HSD: " + failure.getMessage());
            }
        }
        return result;
    }

    /** Nhánh preserveHistoricalExpiry=false dùng policy hiện tại; không tạo marker legacy từ payload. */
    static InvTransactionDTO prepareReceiptExpiry(RequestContext context, Instant transDate,
            Map<String, Object> source, ItemDTO item) {
        return prepareReceiptExpiry(context, transDate, source, item, null, true);
    }

    /**
     * Replay mặc định giữ nguyên ngày/snapshot của nguồn PO đã duyệt, kể cả ngày null.
     * Thiếu snapshot không có nghĩa Item hiện tại không quản lý HSD; không ghi policy giả hoặc ngày mới.
     */
    static InvTransactionDTO prepareHistoricalReceiptExpiry(
            Instant receiptDate, Map<String, Object> source, ItemDTO item) {
        if (receiptDate == null || item.getId() == null || item.getId() <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_expiry_snapshot_invalid);
        }
        Map<String, Object> data = null;
        Object raw = source.get("data");
        try {
            if (raw instanceof Map<?, ?>) {
                data = OBJECT_MAPPER.convertValue(raw, new TypeReference<Map<String, Object>>() { });
            } else if (raw instanceof String json && !json.isBlank()) {
                data = OBJECT_MAPPER.readValue(json, new TypeReference<Map<String, Object>>() { });
            } else if (raw != null && !(raw instanceof String)) {
                throw new IllegalArgumentException("Transaction data must be a JSON object");
            }
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_expiry_snapshot_invalid);
        }
        InvTransactionDTO line = InvTransactionDTO.builder().itemId(item.getId()).itemCode(item.getCode())
                .itemName(item.getName()).manufacturedAt(sourceInstant(source.get("manufactured_at")))
                .expiredAt(sourceInstant(source.get("expired_at"))).data(data).build();
        if (data != null && data.containsKey(ReceiptExpiryPolicy.KEY)) {
            Map<?, ?> snapshot = ReceiptExpiryPolicy.snapshot(line);
            // Marker cutover của Inventory không phải cấu hình nguồn PO để tiếp nhận qua sync.
            if (snapshot == null || ReceiptExpiryPolicy.LEGACY_PRESERVED.equals(snapshot.get("kind"))) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_expiry_snapshot_invalid);
            }
            ReceiptExpiryPolicy.validateStored(line, receiptDate);
            // Hàng phải hợp lệ tại giao dịch gốc; ngày chạy lại chỉ dùng cho audit, không đổi ngày hàng.
            ReceiptExpiryPolicy.validateDates(line, receiptDate, receiptDate);
        }
        return line;
    }

    /**
     * Phiếu mới dùng policy hiện tại; điều chỉnh đã được yêu cầu rõ ràng sẽ refresh
     * toàn bộ nháp trước rollback/ghi batch. Không tin snapshot từ nguồn PO.
     */
    static InvTransactionDTO prepareReceiptExpiry(RequestContext context, Instant transDate,
            Map<String, Object> source, ItemDTO item, InvTransactionDTO stored, boolean frozen) {
        if (transDate == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_expiry_dates_invalid);
        }
        InvTransactionDTO line = InvTransactionDTO.builder().itemId(item.getId()).itemCode(item.getCode())
                .itemName(item.getName())
                .manufacturedAt(sourceInstant(source.get("manufactured_at")))
                .expiredAt(sourceInstant(source.get("expired_at")))
                .refreshExpiryPolicy(stored != null)
                .build();
        if (stored != null && Objects.equals(stored.getItemId(), item.getId())) {
            if (!source.containsKey("manufactured_at")) line.setManufacturedAt(stored.getManufacturedAt());
            if (!source.containsKey("expired_at")) line.setExpiredAt(stored.getExpiredAt());
        }
        ReceiptExpiryPolicy.capture(line, stored, item, transDate);
        ReceiptExpiryPolicy.validateDates(line, transDate, context.getRequestTime());
        if (frozen) ReceiptExpiryPolicy.freeze(line);
        return line;
    }

    private static ItemDTO expiryItem(ItemMeta item) {
        return ItemDTO.builder().id(item.id).code(item.code).name(item.name).expiryManaged(item.expiryManaged)
                .expiryCalculationMethod(item.expiryCalculationMethod).expiryDays(item.expiryDays)
                .expiryPolicyVersion(item.expiryPolicyVersion).build();
    }

    private InvTransactionDTO storedExpiryLine(Map<String, Object> row) {
        Map<String, Object> data = null;
        String json = getString(row, "data");
        if (json != null && !json.isBlank()) {
            try {
                data = OBJECT_MAPPER.readValue(json, new TypeReference<Map<String, Object>>() { });
            } catch (JsonProcessingException exception) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_expiry_snapshot_invalid);
            }
        }
        return InvTransactionDTO.builder().itemId(getLong(row, "item_id"))
                .manufacturedAt(sourceInstant(row.get("manufactured_at")))
                .expiredAt(sourceInstant(row.get("expired_at"))).data(data).build();
    }

    private static Instant sourceInstant(Object value) {
        if (value == null) return null;
        if (value instanceof Instant instant) return instant;
        if (value instanceof Date date) return date.toInstant();
        throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_expiry_dates_invalid);
    }


    private void buildTransactionParameters(
            List<MapSqlParameterSource> txInserts, Long invTxId, Long companyId, String creator, RequestContext context,
            Long invHeaderId, Long itemId, ItemMeta item, Long siteId, Map<String, Object> tx, String grCode,
            BigDecimal convertedQty, BigDecimal convertedCost, BigDecimal txTotalAmount, String creditAccountId, Long coaId, Long sobId, Long lotId
    ) {
        Long warehouseId = getLong(tx, "warehouse_id");
        // GR của scm-po-service chỉ nhập trực tiếp cấp kho; trường location chuỗi bên PO
        // không phải warehouse_location ID và không được dùng để tạo bucket vị trí.
        Long locationId = null;
        String locationType = "warehouse";

        txInserts.add(new MapSqlParameterSource()
                .addValue("id", invTxId)
                .addValue("companyId", companyId)
                .addValue("createBy", creator)
                .addValue("updateBy", creator)
                .addValue("createDate", context.getRequestTime())
                .addValue("modifiedDate", context.getRequestTime())
                .addValue("status", 1)
                .addValue("invHeaderId", invHeaderId)
                .addValue("itemId", itemId)
                .addValue("itemCode", item.code)
                .addValue("pricingMethod", item.pricingMethod)
                .addValue("standardCost", ApplicationConstants.PricingMethod.isStandardCost(item.pricingMethod)
                        ? MigrationPricingSupport.requireStandardCost(item.standardCost, "itemId", item.id)
                        : item.standardCost)
                .addValue("siteId", siteId)
                .addValue("warehouseId", warehouseId)
                .addValue("refId", getLong(tx, "id"))
                .addValue("refCode", getString(tx, "ref_code"))
                .addValue("refHeaderCode", grCode)
                .addValue("quantity", convertedQty)
                .addValue("unit", item.unit)
                // GR-PO migration persists inventory in the item's base unit.
                // Keep both legacy and normalized quantity/unit columns aligned.
                .addValue("baseQuantity", convertedQty)
                .addValue("unitBase", item.unit)
                .addValue("unitCost", convertedCost)
                .addValue("totalAmount", txTotalAmount)
                .addValue("debit", item.accountId.trim())
                .addValue("credit", creditAccountId)

                .addValue("coaId", coaId)
                .addValue("sobId", sobId)
                .addValue("description", appendSyncDescription(getString(tx, "description")))
                .addValue("lotId", lotId)
                .addValue("locationId", locationId)
                .addValue("locationType", locationType)
                .addValue("manufacturedAt", null)
                .addValue("expiredAt", null)
                .addValue("data", null)
                .addValue("version", 0L));
    }

    private void buildWarehouseHistoryParameters(
            List<MapSqlParameterSource> warehouseHistoryInserts, Long companyId, String creator, Instant historyAuditTime,
            ItemWarehouseState iw, Map<String, Object> tx, Long siteId, Long itemId, Long invHeaderId, Long invTxId, ItemMeta item, BigDecimal convertedQty, Date receiverDate, String oldDataJson
    ) {
        warehouseHistoryInserts.add(new MapSqlParameterSource()
                .addValue("id", SnowflakeId.getInstance().nextId())
                .addValue("companyId", companyId)
                .addValue("createBy", creator)
                .addValue("updateBy", creator)
                .addValue("createDate", historyAuditTime)
                .addValue("modifiedDate", historyAuditTime)
                .addValue("status", 1)
                .addValue("itemWarehouseId", iw.id)
                .addValue("type", TYPE_AVAILABLE)
                .addValue("warehouseId", getLong(tx, "warehouse_id"))
                .addValue("locationId", null)
                .addValue("locationType", "warehouse")
                .addValue("siteId", siteId)
                .addValue("itemId", itemId)
                .addValue("invHeaderId", invHeaderId)
                .addValue("invTransactionId", invTxId)
                .addValue("transDate", receiverDate)
                .addValue("unit", item.unit)
                .addValue("quantity", convertedQty)
                .addValue("available", iw.available)
                .addValue("onHand", iw.onHand)
                .addValue("allocated", nvl(iw.allocated))
                .addValue("allocatedSo", nvl(iw.allocatedSo))
                .addValue("allocatedGi", nvl(iw.allocatedGi))
                .addValue("action", ACTION_GR)
                .addValue("command", CMD_INCREASE)
                .addValue("week", DateUtils.getWeekCurrent())
                .addValue("oldData", oldDataJson)
                .addValue("version", 0L));
    }

    private void buildSiteHistoryParameters(
            List<MapSqlParameterSource> siteHistoryInserts, Long companyId, String creator, Instant historyAuditTime,
            ItemSiteState is, Long mappedSiteId, Long itemId, Long invHeaderId, BigDecimal convertedCost, BigDecimal convertedQty, ItemMeta item, List<Long> txIds, String oldDataJson
    ) {
        siteHistoryInserts.add(new MapSqlParameterSource()
                .addValue("id", SnowflakeId.getInstance().nextId())
                .addValue("companyId", companyId)
                .addValue("createBy", creator)
                .addValue("updateBy", creator)
                .addValue("createDate", historyAuditTime)
                .addValue("modifiedDate", historyAuditTime)
                .addValue("status", 1)
                .addValue("itemSiteId", is.id)
                .addValue("type", TYPE_AVAILABLE)
                .addValue("siteId", mappedSiteId)
                .addValue("itemId", itemId)
                .addValue("invHeaderId", invHeaderId)
                .addValue("lastCost", convertedCost)
                .addValue("averageCost", is.averageCost)
                .addValue("standardCost", resolveItemSiteStandardCost(item, is.averageCost))
                .addValue("unit", item.unit)
                .addValue("quantity", convertedQty)
                .addValue("available", is.available)
                .addValue("action", ACTION_GR)
                .addValue("command", CMD_INCREASE)
                .addValue("week", DateUtils.getWeekCurrent())
                .addValue("transactionIds", convertLongListToJson(txIds))
                .addValue("oldData", oldDataJson)
                .addValue("version", 0L));
    }

    private String convertLongListToJson(List<Long> list) {
        if (list == null || list.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder();

        sb.append("[");
        for (int i = 0; i < list.size(); i++) {
            sb.append(list.get(i));
            if (i < list.size() - 1) {
                sb.append(",");
            }
        }
        sb.append("]");
        return sb.toString();
    }

    private void buildLotMasterParameters(
            List<MapSqlParameterSource> lotMasterInserts, Long lotId, Long companyId, String creator, RequestContext context,
            String lotCode, String transCode, Map<String, Object> headerRow, Long invHeaderId, Long invTxId, ItemMeta item, Long siteId,
            Map<String, Object> tx, Date receiverDate, Date expiredDate, BigDecimal convertedQty, BigDecimal convertedCost, BigDecimal txTotalAmount
    ) {
        lotMasterInserts.add(new MapSqlParameterSource()
                .addValue("id", lotId)
                .addValue("companyId", companyId)
                .addValue("createBy", creator)
                .addValue("updateBy", creator)
                .addValue("createDate", context.getRequestTime())
                .addValue("modifiedDate", context.getRequestTime())
                .addValue("status", 1)
                .addValue("code", lotCode)
                .addValue("transCode", transCode)
                .addValue("transType", getString(headerRow, "trans_type"))
                .addValue("type", TRANS_TYPE_IN)
                .addValue("invHeaderId", invHeaderId)
                .addValue("invTransactionId", invTxId)
                .addValue("itemCode", item.code)
                .addValue("itemId", item.id)
                .addValue("siteId", siteId)
                .addValue("warehouseId", getLong(tx, "warehouse_id"))
                .addValue("locationId", null)
                .addValue("locationType", "warehouse")
                .addValue("receiverDate", receiverDate)
                .addValue("expiredDate", expiredDate)
                .addValue("quantity", convertedQty)
                .addValue("available", convertedQty)
                .addValue("index", 0L)
                .addValue("unit", item.unit)
                .addValue("unitCost", convertedCost)
                .addValue("totalAmount", txTotalAmount)
                .addValue("description", "CREATE FROM TRANSACTION ---> GR ---> MIGRATE DATA")
                .addValue("version", 0L));
    }

    private void buildLotHistoryParameters(
            List<MapSqlParameterSource> lotHistoryInserts, Long companyId, String creator, Instant historyAuditTime,
            Long lotId, Map<String, Object> tx, Long siteId, Long itemId, Long invHeaderId, Long invTxId, ItemMeta item,
            BigDecimal convertedQty, Date receiverDate, String transCode, String transType, String grCode, BigDecimal convertedCost, BigDecimal txTotalAmount
    ) {
        lotHistoryInserts.add(new MapSqlParameterSource()
                .addValue("id", SnowflakeId.getInstance().nextId())
                .addValue("companyId", companyId)
                .addValue("createBy", creator)
                .addValue("updateBy", creator)
                .addValue("createDate", historyAuditTime)
                .addValue("modifiedDate", historyAuditTime)
                .addValue("status", 1)
                .addValue("lotMasterId", lotId)
                .addValue("warehouseId", getLong(tx, "warehouse_id"))
                .addValue("locationId", null)
                .addValue("locationType", "warehouse")
                .addValue("siteId", siteId)
                .addValue("itemId", itemId)
                .addValue("invHeaderId", invHeaderId)
                .addValue("invTransactionId", invTxId)
                .addValue("unit", item.unit)
                .addValue("quantity", convertedQty)
                .addValue("available", convertedQty)
                .addValue("action", ACTION_GR)
                .addValue("command", CMD_INCREASE)
                .addValue("week", DateUtils.getWeekCurrent())
                .addValue("description", "CREATE FROM TRANSACTION ---> GR ---> MIGRATE DATA")
                .addValue("transCode", transCode)
                .addValue("transDate", receiverDate)
                .addValue("transType", transType)
                .addValue("type", transType)

                .addValue("unitCost", convertedCost)
                .addValue("totalAmount", txTotalAmount)
                .addValue("version", 0L));
    }

    private void buildLotTransactionParameters(
            List<MapSqlParameterSource> lotTxInserts, Long companyId, String creator, RequestContext context,
            Long lotId, Long invHeaderId, Long invTxId, Long itemId, Long siteId, Long warehouseId, Long locationId, String locationType,
            BigDecimal convertedQty, BigDecimal convertedCost, String transCode, ItemMeta item
    ) {
        lotTxInserts.add(new MapSqlParameterSource()
                .addValue("id", SnowflakeId.getInstance().nextId())
                .addValue("companyId", companyId)
                .addValue("createBy", creator)
                .addValue("updateBy", creator)
                .addValue("createDate", context.getRequestTime())
                .addValue("modifiedDate", context.getRequestTime())
                .addValue("status", 1)
                .addValue("lotId", lotId)
                .addValue("invHeaderId", invHeaderId)
                .addValue("invTransactionId", invTxId)
                .addValue("itemId", itemId)
                .addValue("siteId", siteId)
                .addValue("warehouseId", warehouseId)
                .addValue("locationId", locationId)
                .addValue("locationType", locationId == null ? "warehouse" : locationType)
                .addValue("quantity", convertedQty)
                .addValue("unit", item.unit)
                .addValue("baseQuantity", convertedQty)
                .addValue("unitBase", item.unit)
                .addValue("unitCost", convertedCost)
                .addValue("standardCost", ApplicationConstants.PricingMethod.isStandardCost(item.pricingMethod)
                        ? MigrationPricingSupport.requireStandardCost(item.standardCost, "itemId", item.id)
                        : item.standardCost)
                .addValue("unitCostAtTime", convertedCost)
                .addValue("transCode", transCode)
                .addValue("action", ACTION_GR)
                .addValue("version", 0L));
    }

    private void buildAccountingParameters(
            List<MapSqlParameterSource> accountingInserts, Long companyId, String creator, RequestContext context,
            Long invTxId, ItemMeta item, String creditAccountId, Long coaId, Long sobId, BigDecimal txTotalAmount
    ) {
        String debitAccount = item.accountId.trim();
        String debitHash = String.join("#", String.valueOf(companyId), String.valueOf(invTxId), ACC_TYPE_DEBIT, debitAccount, "");
        String creditHash = String.join("#", String.valueOf(companyId), String.valueOf(invTxId), ACC_TYPE_CREDIT, creditAccountId, "");

        accountingInserts.add(new MapSqlParameterSource()
                .addValue("id", SnowflakeId.getInstance().nextId())
                .addValue("companyId", companyId)
                .addValue("createBy", creator)
                .addValue("updateBy", creator)
                .addValue("createDate", context.getRequestTime())
                .addValue("modifiedDate", context.getRequestTime())
                .addValue("status", 1)
                .addValue("invTransactionId", invTxId)
                .addValue("type", ACC_TYPE_DEBIT)
                .addValue("accounting", debitAccount)
                .addValue("hash", debitHash)
                .addValue("amount", txTotalAmount)
                .addValue("description", "Auto create accounting for transaction: " + invTxId + ", type: DEBIT")
                .addValue("coaId", coaId)
                .addValue("sobId", sobId)
                .addValue("version", 0L));

        accountingInserts.add(new MapSqlParameterSource()
                .addValue("id", SnowflakeId.getInstance().nextId())
                .addValue("companyId", companyId)
                .addValue("createBy", creator)
                .addValue("updateBy", creator)
                .addValue("createDate", context.getRequestTime())
                .addValue("modifiedDate", context.getRequestTime())
                .addValue("status", 1)
                .addValue("invTransactionId", invTxId)
                .addValue("type", ACC_TYPE_CREDIT)
                .addValue("accounting", creditAccountId)
                .addValue("hash", creditHash)
                .addValue("amount", txTotalAmount)
                .addValue("description", "Auto create accounting for transaction: " + invTxId + ", type: CREDIT")
                .addValue("coaId", coaId)
                .addValue("sobId", sobId)
                .addValue("version", 0L));
    }

    private void buildRefUsageParameters(
            List<MapSqlParameterSource> refUsageInserts, Long companyId, String creator, RequestContext context,
            Map<String, Object> tx, String grCode, Long invHeaderId, Long invTxId, BigDecimal convertedQty, ItemMeta item
    ) {
        refUsageInserts.add(new MapSqlParameterSource()
                .addValue("id", SnowflakeId.getInstance().nextId())
                .addValue("companyId", companyId)
                .addValue("createBy", creator)
                .addValue("updateBy", creator)
                .addValue("createDate", context.getRequestTime())
                .addValue("modifiedDate", context.getRequestTime())

                .addValue("status", 1)
                .addValue("sourceType", MigrationConstants.TransactionType.GR)
                .addValue("sourceCode", grCode)
                .addValue("sourceTransId", getLong(tx, "id"))
                .addValue("targetType", ApplicationConstants.TransactionType.INV_GR.getValue())
                .addValue("targetCode", grCode)
                .addValue("targetTransId", invTxId)
                .addValue("targetItemId", item.id)
                .addValue("invHeaderId", invHeaderId)
                .addValue("unit", item.unit)
                .addValue("unitBase", item.unit)
                .addValue("quantity", convertedQty)
                .addValue("baseQuantity", convertedQty)
                .addValue("baseUnit", item.unit));
    }

    private void buildHeaderParameters(
            List<MapSqlParameterSource> headerInserts, Long invHeaderId, Long companyId, String creator, RequestContext context,
            Map<String, Object> headerRow, String transCode, BigDecimal totalAmountCalculated, Long coaId, Long sobId, String documentNo, Date receiverDate
    ) {
        headerInserts.add(new MapSqlParameterSource()
                .addValue("id", invHeaderId)
                .addValue("companyId", companyId)
                .addValue("createBy", creator)
                .addValue("updateBy", creator)
                .addValue("createDate", context.getRequestTime())
                .addValue("modifiedDate", context.getRequestTime())
                .addValue("status", 1)
                .addValue("application", APP_NAME)
                .addValue("refType", REF_TYPE_GR)
                .addValue("refCode", getString(headerRow, "code"))
                .addValue("code", getString(headerRow, "code"))
                .addValue("transCode", transCode)
                .addValue("transType", TYPE_AVAILABLE)
                .addValue("data", new io.vertx.core.json.JsonObject()
                        .put(ApplicationConstants.GR_PO_SOURCE_CODE, getString(headerRow, "code"))
                        .put(ApplicationConstants.GR_PO_SYNC_AUTO, true).encode())
                .addValue("transaction", ACTION_GR)
                .addValue("type", TRANS_TYPE_IN)
                .addValue("period", getString(headerRow, "period"))
                .addValue("transDate", receiverDate)
                .addValue("currency", getString(headerRow, "currency"))
                .addValue("exchangeRate", getBigDecimal(headerRow, "exchange_rate"))
                .addValue("exchangeType", getString(headerRow, "exchange_type"))
                .addValue("exchangeEffectDate", headerRow.get("exchange_effect_date"))
                .addValue("documentNo", documentNo)
                .addValue("documentDate", headerRow.get("document_date"))
                .addValue("totalAmount", totalAmountCalculated)
                .addValue("description", appendSyncDescription(getString(headerRow, "description")))
                .addValue("coaId", coaId)
                .addValue("sobId", sobId)
                .addValue("version", 0L));
    }

    /**
     * Tách logic kiểm tra tính hợp lệ nghiệp vụ của phiếu GR PO trên bộ nhớ.
     */
    private List<String> validateBusinessInMemory(
            Map<String, Object> headerRow,
            List<Map<String, Object>> grTransactions,
            Map<Long, ItemMeta> itemMap,
            Map<String, CoaMeta> coaMap,
            Map<ItemExchangeKey, BigDecimal> exchangeMap,
            Set<String> postableAccountCodes
    ) {
        List<String> errors = new ArrayList<>();
        Long grId = getLong(headerRow, "id");
        String transCode = getString(headerRow, "trans_code");
        Set<String> allowedAccountCodes = postableAccountCodes == null
                ? Collections.emptySet()
                : postableAccountCodes;

        if (grId == null) {
            errors.add("Header ID is required");
        }
        if (isBlank(getString(headerRow, "code"))) {
            errors.add("Header code is required");
        }
        if (headerRow.get("document_date") == null && headerRow.get("trans_date") == null) {
            errors.add("Header document date or transaction date is required");
        }
        if (isBlank(getString(headerRow, "trans_type"))) {
            errors.add("Header transaction type is required");
        }
        if (isBlank(getString(headerRow, "currency"))) {
            errors.add("Header currency is required");
        }
        if (isBlank(getString(headerRow, "period"))) {
            errors.add("Header accounting period is required");
        }
        BigDecimal exchangeRate = getBigDecimal(headerRow, "exchange_rate");
        if (exchangeRate == null || exchangeRate.compareTo(BigDecimal.ZERO) <= 0) {
            errors.add("Header exchange rate must be greater than 0");
        }

        long transactionCount = grTransactions.stream()
                .filter(tx -> Objects.equals(grId, getLong(tx, "header_id")))
                .count();
        if (transactionCount == 0) {
            errors.add("Header must contain at least one GR transaction");
        }

        if (transCode == null || transCode.trim().isEmpty()) {
            errors.add("Header transaction code is required");
        } else if (!coaMap.containsKey(transCode)) {
            errors.add("Transaction code '" + transCode + "' accounting config (COA) is not setup in ERP/MD service");
        } else {
            CoaMeta coa = coaMap.get(transCode);
            if (coa.coaId == null) {
                errors.add("Transaction code '" + transCode + "' COA ID is required");
            }
            if (coa.sobId == null) {
                errors.add("Transaction code '" + transCode + "' set of books ID is required");
            }
            if (isBlank(coa.accountCode)) {
                errors.add("Transaction code '" + transCode
                        + "' credit account (accountRefType=2) is required");
            } else if (!allowedAccountCodes.contains(coa.accountCode.trim())) {
                errors.add("Transaction code '" + transCode + "' credit account '"
                        + coa.accountCode + "' is not an active posting account");
            }
        }

        for (Map<String, Object> tx : grTransactions) {
            if (!Objects.equals(grId, getLong(tx, "header_id"))) continue;

            Long txId = getLong(tx, "id");
            Long itemId = getLong(tx, "item_id");
            String txItemCode = getString(tx, "item_code");
            Long txSiteId = getLong(tx, "site_id");

            if (txSiteId == null && getLong(headerRow, "site_id") == null) {
                errors.add("Transaction row [ID: " + txId + "] - site ID is required");
            }
            if (itemId == null) {
                errors.add("Transaction row [ID: " + txId + "] is missing Item ID");
                continue;
            }
            ItemMeta item = itemMap.get(itemId);
            if (item == null) {
                errors.add("Transaction row [ID: " + txId + "] - Item ID " + itemId + " (" + txItemCode + ") does not exist in inventory system");
                continue;
            }
            if (isBlank(item.accountId)) {
                errors.add("Transaction row [ID: " + txId + "] - Item " + item.code
                        + " inventory debit account is required on its goods group");
            } else if (!allowedAccountCodes.contains(item.accountId.trim())) {
                errors.add("Transaction row [ID: " + txId + "] - Item " + item.code
                        + " inventory debit account '" + item.accountId
                        + "' is not an active posting account");
            }
            BigDecimal qtyObj = getBigDecimal(tx, "quantity");
            if (qtyObj == null) {
                errors.add("Transaction row [ID: " + txId + "] - Item " + item.code + " quantity is required");
            } else if (qtyObj.compareTo(BigDecimal.ZERO) <= 0) {
                errors.add("Transaction row [ID: " + txId + "] - Item " + item.code + " quantity (" + qtyObj + ") must be greater than 0");
            }
            BigDecimal unitCostObj = resolveGrUnitCost(tx);
            if (unitCostObj == null) {
                String costColumn = getBigDecimal(tx, "final_unit_cost") != null ? "final unit cost" : "unit cost";
                errors.add("Transaction row [ID: " + txId + "] - Item " + item.code + " " + costColumn + " is required");
            } else if (qtyObj != null) {
                BigDecimal storedTotalAmount = resolveGrTotalAmount(tx);
                if (storedTotalAmount == null) {
                    errors.add("Transaction row [ID: " + txId + "] - Item " + item.code + " total amount is required");
                } else {
                    BigDecimal calculatedTotalAmount = unitCostObj.multiply(qtyObj);
                    if (calculatedTotalAmount.compareTo(storedTotalAmount) != 0) {
                        errors.add("Transaction row [ID: " + txId + "] - Item " + item.code
                                + " total amount mismatch: unit cost (" + unitCostObj + ") * quantity (" + qtyObj
                                + ") = " + calculatedTotalAmount + ", but database amount is " + storedTotalAmount);
                    }
                }
            }
            String txUnit = getString(tx, "unit");
            if (txUnit == null || txUnit.trim().isEmpty()) {
                errors.add("Transaction row [ID: " + txId + "] - Item " + item.code + " unit is required");
            }
            if (getLong(tx, "warehouse_id") == null) {
                errors.add("Transaction row [ID: " + txId + "] - Item " + item.code + " warehouse ID is required");
            }

            // Kiểm tra quy đổi đơn vị tính nâng cao
            if (qtyObj != null && qtyObj.compareTo(BigDecimal.ZERO) > 0 && txUnit != null && item.unit != null && !item.unit.equalsIgnoreCase(txUnit)) {
                ItemExchangeKey key = new ItemExchangeKey(itemId, txUnit, item.unit);
                BigDecimal rate = exchangeMap.get(key);
                BigDecimal convertedQty;
                if (rate == null) {
                    ItemExchangeKey reverseKey = new ItemExchangeKey(itemId, item.unit, txUnit);
                    BigDecimal reverseRate = exchangeMap.get(reverseKey);
                    if (reverseRate == null || reverseRate.compareTo(BigDecimal.ZERO) <= 0) {
                        errors.add("Transaction row [ID: " + txId + "] - Unit conversion from '" + txUnit + "' to base unit '" + item.unit + "' is missing or invalid in exchange setup");
                        continue;
                    } else {
                        convertedQty = qtyObj.divide(reverseRate, MigrationConstants.DECIMAL_CONTEXT);
                    }
                } else {
                    convertedQty = qtyObj.multiply(rate);
                }
                if (convertedQty.compareTo(BigDecimal.ZERO) <= 0) {
                    errors.add("Transaction row [ID: " + txId + "] - Calculated converted quantity (" + convertedQty + ") is invalid (must be greater than 0)");
                }
            }
        }

        BigDecimal headerTotal = getBigDecimal(headerRow, "total_amount");
        BigDecimal transactionTotal = grTransactions.stream()
                .filter(tx -> Objects.equals(grId, getLong(tx, "header_id")))
                .map(this::resolveGrTotalAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (headerTotal == null) {
            errors.add("Header total amount is required");
        } else if (headerTotal.compareTo(transactionTotal) != 0) {
            errors.add("Header total amount mismatch: header=" + headerTotal
                    + ", sum(active transactions)=" + transactionTotal);
        }
        return errors;
    }

    /**
     * Tách logic phân bổ các tham số insert/update kho và nhà máy.
     */
    private void populateWarehouseSiteAndLotParameters(
            Long companyId,
            RequestContext context,
            Map<String, ItemWarehouseState> warehouseStateMap,
            Map<String, ItemSiteState> siteStateMap,
            Map<String, LotMasterState> lotStateMap,
            List<MapSqlParameterSource> warehouseInserts,
            List<MapSqlParameterSource> warehouseUpdates,
            List<MapSqlParameterSource> siteInserts,
            List<MapSqlParameterSource> siteUpdates,
            List<MapSqlParameterSource> lotMasterUpdates
    ) {
        for (ItemWarehouseState wState : warehouseStateMap.values()) {
            if (wState.isNew) {
                warehouseInserts.add(new MapSqlParameterSource()
                        .addValue("id", wState.id)
                        .addValue("companyId", companyId)
                        .addValue("siteId", wState.siteId)
                        .addValue("warehouseId", wState.warehouseId)
                        .addValue("locationId", null)
                        .addValue("locationType", "warehouse")
                        .addValue("itemId", wState.itemId)
                        .addValue("unit", wState.unit)
                        .addValue("available", wState.available)
                        .addValue("onHand", wState.onHand)
                        .addValue("allocated", nvl(wState.allocated))
                        .addValue("allocatedSo", nvl(wState.allocatedSo))
                        .addValue("allocatedGi", nvl(wState.allocatedGi))

                        .addValue("quantityPo", nvl(wState.quantityPo))
                        .addValue("quantityPp", nvl(wState.quantityPp))
                        .addValue("createBy", context.getRequester())
                        .addValue("updateBy", context.getRequester())
                        .addValue("createDate", context.getRequestTime())
                        .addValue("modifiedDate", context.getRequestTime())
                        .addValue("status", 1)
                        .addValue("version", 0L));
            } else if (wState.isModified) {
                warehouseUpdates.add(new MapSqlParameterSource()
                        .addValue("id", wState.id)
                        .addValue("available", wState.available)
                        .addValue("onHand", wState.onHand)
                        .addValue("updateBy", context.getRequester())
                        .addValue("modifiedDate", context.getRequestTime()));
            }
        }

        for (ItemSiteState sState : siteStateMap.values()) {
            if (sState.isNew) {
                siteInserts.add(new MapSqlParameterSource()
                        .addValue("id", sState.id)
                        .addValue("companyId", companyId)
                        .addValue("siteId", sState.siteId)
                        .addValue("itemId", sState.itemId)
                        .addValue("unit", sState.unit)
                        .addValue("available", sState.available)
                        .addValue("unitCost", sState.averageCost)
                        .addValue("lastCost", sState.averageCost)
                        .addValue("averageCost", sState.averageCost)
                        .addValue("standardCost", sState.standardCost)
                        .addValue("description", "CREATE FROM TRANSACTION ---> GR ---> MIGRATE DATA")
                        .addValue("createBy", context.getRequester())
                        .addValue("updateBy", context.getRequester())
                        .addValue("createDate", context.getRequestTime())
                        .addValue("modifiedDate", context.getRequestTime())
                        .addValue("status", 1)
                        .addValue("version", 0L));
            } else if (sState.isModified) {
                siteUpdates.add(new MapSqlParameterSource()
                        .addValue("id", sState.id)
                        .addValue("available", sState.available)
                        .addValue("lastCost", sState.averageCost)
                        .addValue("averageCost", sState.averageCost)
                        .addValue("standardCost", sState.standardCost)
                        .addValue("updateBy", context.getRequester())
                        .addValue("modifiedDate", context.getRequestTime()));
            }
        }

        for (LotMasterState lot : lotStateMap.values()) {
            if (lot.isModified) {
                lotMasterUpdates.add(new MapSqlParameterSource()
                        .addValue("id", lot.id)
                        .addValue("quantity", lot.quantity)
                        .addValue("available", lot.available)
                        .addValue("unitCost", lot.unitCost)
                        .addValue("totalAmount", lot.available.multiply(nvl(lot.unitCost)))
                        .addValue("status", lot.available.compareTo(BigDecimal.ZERO) <= 0 ? 0 : 1)
                        .addValue("updateBy", context.getRequester())
                        .addValue("modifiedDate", context.getRequestTime()));
            }
        }
    }

    private void sanitizeInstantParams(MapSqlParameterSource paramSource) {
        if (paramSource == null) return;
        for (String paramName : paramSource.getValues().keySet()) {
            Object value = paramSource.getValue(paramName);
            if (value instanceof Instant instant) {
                paramSource.addValue(paramName, Timestamp.from(instant));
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

    /**
     * Tách phương thức chạy các hàm batchUpdate của Spring JDBC để đảm bảo code gọn gàng.
     */
    private void executeBatchWrites(
            List<MapSqlParameterSource> headerInserts,
            List<MapSqlParameterSource> txInserts,
            List<MapSqlParameterSource> warehouseInserts,
            List<MapSqlParameterSource> warehouseUpdates,

            List<MapSqlParameterSource> warehouseHistoryInserts,
            List<MapSqlParameterSource> siteInserts,
            List<MapSqlParameterSource> siteUpdates,
            List<MapSqlParameterSource> siteHistoryInserts,
            List<MapSqlParameterSource> lotMasterInserts,
            List<MapSqlParameterSource> lotMasterUpdates,
            List<MapSqlParameterSource> lotHistoryInserts,
            List<MapSqlParameterSource> lotTxInserts,
            List<MapSqlParameterSource> accountingInserts,
            List<MapSqlParameterSource> logSyncInserts,
            List<MapSqlParameterSource> refUsageInserts
    ) {
        if (!headerInserts.isEmpty()) {
            String sql = "INSERT INTO scm_inv_service.inv_header (id, company_id, create_by, update_by, create_date, modified_date, status, application, ref_type, ref_code, code, trans_code, trans_type, transaction, type, period, trans_date, currency, exchange_rate, exchange_type, exchange_effect_date, document_no, document_date, total_amount, description, coa_id, sob_id, version, data) " +
                    "VALUES (:id, :companyId, :createBy, :updateBy, :createDate, :modifiedDate, :status, :application, :refType, :refCode, :code, :transCode, :transType, :transaction, :type, :period, :transDate, :currency, :exchangeRate, :exchangeType, :exchangeEffectDate, :documentNo, :documentDate, :totalAmount, :description, :coaId, :sobId, :version, CAST(:data AS jsonb))";
            safeBatchUpdate(sql, headerInserts);
        }

        if (!txInserts.isEmpty()) {
            String sql = """
                    INSERT INTO scm_inv_service.inv_transaction
                        (id, company_id, create_by, update_by, create_date, modified_date, status,
                         inv_header_id, item_id, pricing_method, standard_cost, site_id, warehouse_id,
                         ref_id, ref_code, ref_header_code, quantity, unit, base_quantity, base_unit,
                         unit_cost, total_amount, debit, credit, coa_id, sob_id, description,
                         lot_id, location_id, location_type, version, manufactured_at, expired_at, data)
                    VALUES
                        (:id, :companyId, :createBy, :updateBy, :createDate, :modifiedDate, :status,
                         :invHeaderId, :itemId, :pricingMethod, :standardCost, :siteId, :warehouseId,
                         :refId, :refCode, :refHeaderCode, :quantity, :unit, :baseQuantity, :unitBase,
                         :unitCost, :totalAmount, :debit, :credit, :coaId, :sobId, :description,
                         :lotId, :locationId, :locationType, :version, :manufacturedAt, :expiredAt, :data)
                    """;
            safeBatchUpdate(sql, txInserts);
        }

        if (!warehouseInserts.isEmpty()) {
            String sql = "INSERT INTO scm_inv_service.item_warehouse (id, company_id, site_id, warehouse_id, location_id, location_type, item_id, unit, available, on_hand, allocated, allocated_so, allocated_gi, quantity_po, quantity_pp, create_by, update_by, create_date, modified_date, status, version) " +
                    "VALUES (:id, :companyId, :siteId, :warehouseId, :locationId, :locationType, :itemId, :unit, :available, :onHand, :allocated, :allocatedSo, :allocatedGi, :quantityPo, :quantityPp, :createBy, :updateBy, :createDate, :modifiedDate, :status, :version)";
            safeBatchUpdate(sql, warehouseInserts);
        }

        if (!warehouseUpdates.isEmpty()) {
            String sql = "UPDATE scm_inv_service.item_warehouse SET available = :available, on_hand = :onHand, update_by = :updateBy, modified_date = :modifiedDate WHERE id = :id";
            safeBatchUpdate(sql, warehouseUpdates);
        }

        if (!warehouseHistoryInserts.isEmpty()) {
            String sql = "INSERT INTO scm_inv_service.item_warehouse_history (id, company_id, create_by, update_by, create_date, modified_date, status, item_warehouse_id, type, warehouse_id, location_id, location_type, site_id, item_id, inv_header_id, inv_transaction_id, trans_date, unit, quantity, available, on_hand, allocated, allocated_so, allocated_gi, action, command, week, old_data, version) " +
                    "VALUES (:id, :companyId, :createBy, :updateBy, :createDate, :modifiedDate, :status, :itemWarehouseId, :type, :warehouseId, :locationId, :locationType, :siteId, :itemId, :invHeaderId, :invTransactionId, :transDate, :unit, :quantity, :available, :onHand, :allocated, :allocatedSo, :allocatedGi, :action, :command, :week, :oldData, :version)";
            safeBatchUpdate(sql, warehouseHistoryInserts);
        }

        if (!siteInserts.isEmpty()) {
            String sql = "INSERT INTO scm_inv_service.item_site (id, company_id, site_id, item_id, unit, available, unit_cost, last_cost, average_cost, standard_cost, description, create_by, update_by, create_date, modified_date, status, version) " +
                    "VALUES (:id, :companyId, :siteId, :itemId, :unit, :available, :unitCost, :lastCost, :averageCost, :standardCost, :description, :createBy, :updateBy, :createDate, :modifiedDate, :status, :version)";
            safeBatchUpdate(sql, siteInserts);
        }

        if (!siteUpdates.isEmpty()) {
            String sql = "UPDATE scm_inv_service.item_site SET available = :available, last_cost = :lastCost, average_cost = :averageCost, standard_cost = :standardCost, update_by = :updateBy, modified_date = :modifiedDate WHERE id = :id";
            safeBatchUpdate(sql, siteUpdates);
        }

        if (!siteHistoryInserts.isEmpty()) {
            String sql = "INSERT INTO scm_inv_service.item_site_history (id, company_id, create_by, update_by, create_date, modified_date, status, item_site_id, type, site_id, item_id, inv_header_id, last_cost, average_cost, standard_cost, unit, quantity, available, action, command, week, transaction_ids, old_data, version) " +
                    "VALUES (:id, :companyId, :createBy, :updateBy, :createDate, :modifiedDate, :status, :itemSiteId, :type, :siteId, :itemId, :invHeaderId, :lastCost, :averageCost, :standardCost, :unit, :quantity, :available, :action, :command, :week, :transactionIds, :oldData, :version)";
            safeBatchUpdate(sql, siteHistoryInserts);
        }

        if (!lotMasterInserts.isEmpty()) {
            String sql = """
                    INSERT INTO scm_inv_service.lot_master
                        (id, company_id, create_by, update_by, create_date, modified_date, status,
                         code, trans_code, trans_type, type, inv_header_id, inv_transaction_id,
                         item_id, site_id, warehouse_id, location_id, location_type, receiver_date,
                         manufactured_at, expired_date, quantity, available, index, unit, unit_cost,
                         total_amount, description, version)
                    VALUES
                        (:id, :companyId, :createBy, :updateBy, :createDate, :modifiedDate, :status,
                         :code, :transCode, :transType, :type, :invHeaderId, :invTransactionId,
                         :itemId, :siteId, :warehouseId, :locationId, :locationType, :receiverDate,
                         :manufacturedAt, :expiredDate, :quantity, :available, :index, :unit, :unitCost,
                         :totalAmount, :description, :version)
                    """;
            safeBatchUpdate(sql, lotMasterInserts);
        }

        if (!lotMasterUpdates.isEmpty()) {
            String sql = "UPDATE scm_inv_service.lot_master SET quantity = :quantity, available = :available, unit_cost = :unitCost, total_amount = :totalAmount, status = :status, update_by = :updateBy, modified_date = :modifiedDate WHERE id = :id";
            safeBatchUpdate(sql, lotMasterUpdates);
        }

        if (!lotHistoryInserts.isEmpty()) {
            String sql = "INSERT INTO scm_inv_service.lot_history (id, company_id, create_by, update_by, create_date, modified_date, status, lot_id, warehouse_id, location_id, location_type, site_id, item_id, inv_header_id, inv_transaction_id, unit, quantity, available, action, command, week, description, trans_code, trans_date, trans_type, type, unit_cost, total_amount, version) " +
                    "VALUES (:id, :companyId, :createBy, :updateBy, :createDate, :modifiedDate, :status, :lotMasterId, :warehouseId, :locationId, :locationType, :siteId, :itemId, :invHeaderId, :invTransactionId, :unit, :quantity, :available, :action, :command, :week, :description, :transCode, :transDate, :transType, :type, :unitCost, :totalAmount, :version)";
            safeBatchUpdate(sql, lotHistoryInserts);
        }

        if (!lotTxInserts.isEmpty()) {
            safeBatchUpdate(LOT_TRANSACTION_INSERT_SQL, lotTxInserts);

        }

        if (!accountingInserts.isEmpty()) {
            String sql = "INSERT INTO scm_inv_service.inv_accounting (id, company_id, create_by, update_by, create_date, modified_date, status, inv_transaction_id, type, accounting, hash, amount, description, coa_id, sob_id, version) " +
                    "VALUES (:id, :companyId, :createBy, :updateBy, :createDate, :modifiedDate, :status, :invTransactionId, :type, :accounting, :hash, :amount, :description, :coaId, :sobId, :version)";
            safeBatchUpdate(sql, accountingInserts);
        }

        if (!logSyncInserts.isEmpty()) {
            String sql = "INSERT INTO scm_inv_service.log_sync_data (id, company_id, create_by, update_by, create_date, modified_date, status, code, type, start_date, end_date, time_sync, method, message_error, stack_trace, state, version) " +
                    "VALUES (:id, :companyId, :createBy, :updateBy, :createDate, :modifiedDate, :status, :code, :type, :startDate, :endDate, :timeSync, :method, :messageError, :stackTrace, :state, :version)";
            safeBatchUpdate(sql, logSyncInserts);
        }

        if (!refUsageInserts.isEmpty()) {
            referenceSupport.writeUsage(refUsageInserts);
        }
    }

    private MapSqlParameterSource buildLogSyncParams(
            RequestContext context, String refCode, Integer status,
            String message, String detail, Date startTime, String creator
    ) {
        Date now = new Date();
        double duration = (now.getTime() - startTime.getTime()) / 1000.0;
        return new MapSqlParameterSource()
                .addValue("id", SnowflakeId.getInstance().nextId())
                .addValue("companyId", context.getCompanyId())
                .addValue("createBy", creator)
                .addValue("updateBy", creator)
                .addValue("createDate", context.getRequestTime())
                .addValue("modifiedDate", context.getRequestTime())
                .addValue("status", 1)
                .addValue("code", refCode)
                .addValue("type", REF_TYPE_GR)
                .addValue("startDate", startTime)
                .addValue("endDate", now)
                .addValue("timeSync", duration)
                .addValue("method", METHOD_MIGRATION)
                .addValue("messageError", status == 1 ? null : message)
                .addValue("stackTrace", detail)
                .addValue("state", status == 1 ? STATE_SUCCESS : STATE_FAILED)
                .addValue("version", 0L);
    }

    private BigDecimal convertQuantityInMemory(Long itemId, String fromUnit, String toUnit, BigDecimal quantity, Map<ItemExchangeKey, BigDecimal> exchangeMap) {
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) return BigDecimal.ZERO;
        if (fromUnit == null || toUnit == null) return quantity;
        if (fromUnit.equalsIgnoreCase(toUnit)) return quantity;

        ItemExchangeKey directKey = new ItemExchangeKey(itemId, fromUnit, toUnit);
        BigDecimal directRate = exchangeMap.get(directKey);
        if (directRate != null && directRate.compareTo(BigDecimal.ZERO) > 0) {
            return quantity.multiply(directRate);
        }

        ItemExchangeKey reverseKey = new ItemExchangeKey(itemId, toUnit, fromUnit);
        BigDecimal reverseRate = exchangeMap.get(reverseKey);
        if (reverseRate != null && reverseRate.compareTo(BigDecimal.ZERO) > 0) {
            return quantity.divide(reverseRate, MigrationConstants.DECIMAL_CONTEXT);
        }

        return quantity;
    }

    // Các hàm nạp dữ liệu gom nhóm (Bulk DB Loaders)
    private List<Map<String, Object>> queryUnsyncedGrHeaders(Long companyId, String code, Integer month, Integer year) {
        List<Map<String, Object>> rows = referenceSupport.sourceHeaders(companyId,
                isBlank(code) ? List.of() : List.of(code));
        Set<String> existing = loadExistingInvHeaders(companyId, rows.stream().map(row -> getString(row, "code"))
                .collect(java.util.stream.Collectors.toSet()));
        return rows.stream().filter(row -> !existing.contains(getString(row, "code")))
                .filter(row -> {
                    if (month == null || year == null) {
                        return true;
                    }
                    Object raw = row.get("document_date") == null ? row.get("trans_date") : row.get("document_date");
                    if (!(raw instanceof Date date)) {
                        return false;
                    }
                    java.time.LocalDate local = date.toInstant().atZone(DateUtils.DEFAULT_ZONE_ID).toLocalDate();
                    return local.getMonthValue() == month && local.getYear() == year;
                }).toList();
    }

    private List<Map<String, Object>> queryGrTransactions(Long companyId, List<Long> grHeaderIds) {
        return referenceSupport.sourceLines(companyId, grHeaderIds);
    }

    private Map<Long, ItemMeta> loadItems(Long companyId, Set<Long> itemIds) {
        if (itemIds.isEmpty()) return Collections.emptyMap();
        String sql = """
                SELECT i.id, i.code, i.name, i.unit, i.pricing_method, i.standard_cost,
                       c.account_id,
                       i.expiry_managed,
                       i.expiry_calculation_method,
                       i.expiry_days,
                       i.expiry_policy_version,
                       i.use_manual_lot
                FROM scm_inv_service.item i
                LEFT JOIN scm_inv_service.category c
                  ON c.company_id = i.company_id AND c.id = i.goods_group_id AND c.type = 'goods-group'
                WHERE i.company_id = :companyId AND i.id IN (:itemIds)
                """;
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("itemIds", itemIds);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, params);
        Map<Long, ItemMeta> map = new HashMap<>();
        for (Map<String, Object> row : rows) {
            ItemMeta item = new ItemMeta();
            item.id = getLong(row, "id");
            item.code = getString(row, "code");
            item.name = getString(row, "name");
            item.unit = getString(row, "unit");
            item.pricingMethod = getString(row, "pricing_method");
            item.standardCost = getBigDecimal(row, "standard_cost");
            resolveValuationUnitCost(item, BigDecimal.ZERO);

            item.accountId = getString(row, "account_id");
            item.expiryManaged = (Boolean) row.get("expiry_managed");
            item.expiryCalculationMethod = getString(row, "expiry_calculation_method");
            item.expiryDays = row.get("expiry_days") == null ? null : ((Number) row.get("expiry_days")).intValue();
            item.expiryPolicyVersion = getLong(row, "expiry_policy_version");
            item.useManualLot = (Boolean) row.get("use_manual_lot");
            map.put(item.id, item);
        }
        return map;
    }

    private Map<ItemExchangeKey, BigDecimal> loadExchanges(Long companyId, Set<Long> itemIds) {
        if (itemIds.isEmpty()) return Collections.emptyMap();
        String sql = "SELECT item_id, from_unit, to_unit, rate " +
                "FROM scm_inv_service.item_exchange " +
                "WHERE company_id = :companyId AND item_id IN (:itemIds) AND status = 1";
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("itemIds", itemIds);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, params);
        Map<ItemExchangeKey, BigDecimal> map = new HashMap<>();
        for (Map<String, Object> row : rows) {
            ItemExchangeKey key = new ItemExchangeKey(
                    getLong(row, "item_id"),
                    getString(row, "from_unit"),
                    getString(row, "to_unit")
            );
            map.put(key, getBigDecimal(row, "rate"));
        }
        return map;
    }

    private Set<String> loadExistingInvHeaders(Long companyId, Set<String> codes) {
        if (codes.isEmpty()) return Collections.emptySet();
        String sql = "SELECT code FROM scm_inv_service.inv_header " +
                "WHERE company_id = :companyId AND application = :sourceApplication AND code IN (:codes)";
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("sourceApplication", APP_NAME);
        params.put("codes", codes);

        List<String> list = jdbcTemplate.queryForList(sql, params, String.class);
        return new HashSet<>(list);
    }

    private Map<String, CoaMeta> loadTransCoas(RequestContext context, Set<String> transCodes) {
        if (transCodes.isEmpty()) return Collections.emptyMap();
        Map<String, CoaMeta> map = new HashMap<>();

        // Sử dụng dịch vụ API có sẵn executeErpMdService để tải cấu hình TransCoa nhằm tránh lỗi truy vấn chéo schema
        for (String tc : transCodes) {
            if (tc != null && !map.containsKey(tc)) {
                try {
                    TransCoaDTO transCoa = executeErpMdService.getTransByCode(context, tc);
                    if (transCoa != null) {
                        CoaMeta coa = new CoaMeta();
                        coa.coaId = transCoa.getCoaId();
                        coa.sobId = transCoa.getSetOfBooksId();

                        // GR: tài khoản Có lấy đúng cấu hình accountRefType=2.
                        // Không fallback tài khoản vì đây là dữ liệu tiền.
                        String creditAccount = null;
                        if (transCoa.getItems() != null) {
                            for (AccountRefDTO item : transCoa.getItems()) {
                                if (Objects.equals(item.getAccountRefType(), 2)
                                        && !isBlank(item.getAccountCode())) {
                                    creditAccount = item.getAccountCode().trim();
                                    break;
                                }
                            }
                        }
                        coa.accountCode = creditAccount;
                        map.put(tc, coa);
                        log.info("Successfully fetched TransCoa config for {} via REST API", tc);
                    }
                } catch (Exception e) {
                    log.error("Failed to fetch TransCoa config for {} via REST API: {}", tc, e.getMessage());
                }
            }
        }

        return map;
    }

    private Map<String, Integer> loadMaxLotSequences(Long companyId, Set<Long> itemIds) {
        if (itemIds.isEmpty()) return new HashMap<>();

        String sql = "SELECT code, item_id, receiver_date FROM scm_inv_service.lot_master " +
                "WHERE company_id = :companyId AND item_id IN (:itemIds) AND code LIKE 'LOT-%'";
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("itemIds", itemIds);

        Map<String, Integer> map = new HashMap<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, params);
            SimpleDateFormat df = new SimpleDateFormat("ddMMyyyy");
            for (Map<String, Object> row : rows) {
                String code = getString(row, "code");
                Long itemId = getLong(row, "item_id");
                Date receiverDate = (Date) row.get("receiver_date");
                if (code == null || itemId == null || receiverDate == null) continue;

                String dateStr = df.format(receiverDate);
                String key = itemId + "_" + dateStr;

                int lastDash = code.lastIndexOf("-");
                if (lastDash > 0) {
                    try {
                        int seq = Integer.parseInt(code.substring(lastDash + 1));
                        map.merge(key, seq, Math::max);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to load lot sequences dynamically: {}", e.getMessage());
        }
        return map;
    }

    private Map<String, Integer> loadMaxDocSequences(Long companyId, Set<String> dates) {
        if (dates.isEmpty()) return new HashMap<>();
        String sql = "SELECT document_no FROM scm_inv_service.inv_header " +
                "WHERE company_id = :companyId AND (" +
                "(document_no LIKE 'GR-%' AND SUBSTRING(document_no, 4, 8) IN (:dates)) " +
                "OR REPLACE(SUBSTRING(document_no, 1, 10), '-', '') IN (:dates))";
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("dates", dates);

        Map<String, Integer> map = new HashMap<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, params);
            for (Map<String, Object> row : rows) {
                String docNo = getString(row, "document_no");
                if (docNo == null) continue;
                String dateStr;
                String seqStr;
                if (docNo.matches("GR-\\d{8}-\\d+")) {
                    dateStr = docNo.substring(3, 11);
                    seqStr = docNo.substring(12);
                } else if (docNo.matches("\\d{4}-\\d{2}-\\d{2}-\\d+")) {
                    dateStr = docNo.substring(0, 10).replace("-", "");
                    seqStr = docNo.substring(11);
                } else {
                    continue;
                }
                try {
                    int seq = Integer.parseInt(seqStr);
                    map.merge(dateStr, seq, Math::max);
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Exception e) {
            log.warn("Failed to load max document sequences: {}", e.getMessage());
        }
        return map;
    }

    String buildDocumentNo(Date receiverDate, int sequence) {
        if (receiverDate == null) {
            throw new IllegalArgumentException("receiverDate is required to generate documentNo");
        }
        if (sequence < 1 || sequence > 99_999) {
            throw new IllegalStateException("GR documentNo sequence must be between 00001 and 99999");
        }
        return DOCUMENT_NO_PREFIX + formatDocumentDate(receiverDate) + "-"
                + String.format(Locale.ROOT, "%05d", sequence);
    }

    private String formatDocumentDate(Date receiverDate) {
        return DOCUMENT_DATE_FORMATTER.format(receiverDate.toInstant());
    }

    private Date resolveReceiverDate(Map<String, Object> headerRow, Date fallback) {
        Object documentDate = headerRow.get("document_date");
        if (documentDate instanceof Date date) return date;
        Object transDate = headerRow.get("trans_date");
        if (transDate instanceof Date date) return date;
        return fallback;
    }

    private Map<String, ItemWarehouseState> loadItemWarehouses(
            Long companyId, Set<Long> itemIds, Set<Long> siteIds, Set<Long> warehouseIds
    ) {
        if (itemIds.isEmpty() || siteIds.isEmpty() || warehouseIds.isEmpty()) {
            return Collections.emptyMap();
        }
        String sql = "SELECT id, site_id, warehouse_id, item_id, unit, available, on_hand, " +
                "allocated, allocated_so, allocated_gi, quantity_po, quantity_pp " +
                "FROM scm_inv_service.item_warehouse " +
                "WHERE company_id = :companyId AND item_id IN (:itemIds) " +
                "AND site_id IN (:siteIds) AND warehouse_id IN (:warehouseIds) " +
                "AND (location_id IS NULL OR location_id = 0)";
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("itemIds", itemIds);
        params.put("siteIds", siteIds);
        params.put("warehouseIds", warehouseIds);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, params);
        Map<String, ItemWarehouseState> map = new HashMap<>();
        for (Map<String, Object> row : rows) {
            ItemWarehouseState iw = new ItemWarehouseState();
            iw.id = getLong(row, "id");

            iw.siteId = getLong(row, "site_id");
            iw.warehouseId = getLong(row, "warehouse_id");
            iw.itemId = getLong(row, "item_id");
            iw.unit = getString(row, "unit");
            iw.available = getBigDecimal(row, "available");
            iw.onHand = getBigDecimal(row, "on_hand");
            iw.allocated = getBigDecimal(row, "allocated");
            iw.allocatedSo = getBigDecimal(row, "allocated_so");
            iw.allocatedGi = getBigDecimal(row, "allocated_gi");
            iw.quantityPo = getBigDecimal(row, "quantity_po");
            iw.quantityPp = getBigDecimal(row, "quantity_pp");

            String unitKey = iw.unit != null ? iw.unit : "";
            String key = iw.siteId + "_" + iw.warehouseId + "_" + iw.itemId + "_" + unitKey;
            ItemWarehouseState duplicate = map.putIfAbsent(key, iw);
            if (duplicate != null) {
                throw new IllegalStateException("Duplicate warehouse-level item_warehouse bucket for key "
                        + key + ": ids=" + duplicate.id + "," + iw.id);
            }
        }
        return map;
    }

    private Map<String, ItemSiteState> loadItemSites(Long companyId, Set<Long> itemIds, Set<Long> siteIds, String siteConfigType) {
        if (itemIds.isEmpty()
                || (siteIds.isEmpty() && !"COMPANY".equalsIgnoreCase(siteConfigType))) {
            return Collections.emptyMap();
        }

        Set<Long> querySiteIds = new HashSet<>(siteIds);
        if ("COMPANY".equalsIgnoreCase(siteConfigType)) {
            querySiteIds = Set.of(0L);
        }

        String sql = "SELECT id, site_id, item_id, unit, available, average_cost, standard_cost " +
                "FROM scm_inv_service.item_site " +
                "WHERE company_id = :companyId AND item_id IN (:itemIds) AND site_id IN (:siteIds)";
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("itemIds", itemIds);
        params.put("siteIds", querySiteIds);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, params);
        Map<String, ItemSiteState> map = new HashMap<>();
        for (Map<String, Object> row : rows) {
            ItemSiteState is = new ItemSiteState();
            is.id = getLong(row, "id");
            is.siteId = getLong(row, "site_id");
            is.itemId = getLong(row, "item_id");
            is.unit = getString(row, "unit");
            is.available = getBigDecimal(row, "available");
            is.averageCost = getBigDecimal(row, "average_cost");
            is.standardCost = getBigDecimal(row, "standard_cost");

            String unitKey = is.unit != null ? is.unit : "";
            String key = is.siteId + "_" + is.itemId + "_" + unitKey;
            map.put(key, is);
        }
        return map;
    }

    private Map<String, LotMasterState> loadLotMasters(Long companyId, Set<Long> itemIds) {
        if (itemIds.isEmpty()) return new HashMap<>();
        String sql = "SELECT id, code, quantity, available, unit_cost, total_amount, site_id, warehouse_id, item_id " +
                "FROM scm_inv_service.lot_master " +
                "WHERE company_id = :companyId AND item_id IN (:itemIds) AND status = 1";
        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("itemIds", itemIds);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, params);
        Map<String, LotMasterState> map = new HashMap<>();
        for (Map<String, Object> row : rows) {
            LotMasterState lot = new LotMasterState();
            lot.id = getLong(row, "id");
            lot.code = getString(row, "code");
            lot.quantity = getBigDecimal(row, "quantity");
            lot.available = getBigDecimal(row, "available");
            lot.unitCost = getBigDecimal(row, "unit_cost");
            lot.totalAmount = getBigDecimal(row, "total_amount");
            lot.siteId = getLong(row, "site_id");
            lot.warehouseId = getLong(row, "warehouse_id");
            lot.itemId = getLong(row, "item_id");
            map.put(lot.code, lot);
        }
        return map;
    }

    // Các hàm tiện ích để parse dữ liệu kiểu JDBC
    private Long getLong(Map<String, Object> row, String key) {
        Object val = row.get(key);
        return val != null ? ((Number) val).longValue() : null;
    }

    private BigDecimal getBigDecimal(Map<String, Object> row, String key) {
        Object val = row.get(key);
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

    /**
     * Chon unit_cost neu khop tong tien; neu khong khop moi thu final_unit_cost.
     */
    private BigDecimal resolveGrUnitCost(Map<String, Object> transaction) {
        return resolveMatchingGrUnitCost(
                transaction,
                "unit_cost",
                "final_unit_cost",
                "quantity",
                "total_amount");
    }

    private BigDecimal resolveMatchingGrUnitCost(
            Map<String, Object> transaction,
            String unitCostKey,
            String finalUnitCostKey,
            String quantityKey,
            String totalAmountKey
    ) {
        BigDecimal unitCost = getBigDecimal(transaction, unitCostKey);
        BigDecimal finalUnitCost = getBigDecimal(transaction, finalUnitCostKey);
        BigDecimal quantity = getBigDecimal(transaction, quantityKey);
        BigDecimal totalAmount = getBigDecimal(transaction, totalAmountKey);

        if (matchesTotalAmount(unitCost, quantity, totalAmount)) {
            return unitCost;
        }
        if (matchesTotalAmount(finalUnitCost, quantity, totalAmount)) {
            return finalUnitCost;
        }

        // Tra ve gia goc neu ca hai deu khong khop de validator bao mismatch ro rang.
        return unitCost != null ? unitCost : finalUnitCost;
    }

    private boolean matchesTotalAmount(BigDecimal unitCost, BigDecimal quantity, BigDecimal totalAmount) {
        return unitCost != null
                && quantity != null
                && totalAmount != null
                && unitCost.multiply(quantity).compareTo(totalAmount) == 0;
    }

    /**
     * Tong tien doi chieu luon lay tu gr_transaction.total_amount.
     */
    private BigDecimal resolveGrTotalAmount(Map<String, Object> transaction) {
        return getBigDecimal(transaction, "total_amount");
    }

    BigDecimal calculateIncomingAverageCost(
            BigDecimal oldAvailable,
            BigDecimal oldAverageCost,
            BigDecimal incomingQuantity,
            BigDecimal incomingUnitCost
    ) {
        if (oldAvailable == null || oldAverageCost == null || incomingQuantity == null || incomingUnitCost == null) {
            throw new IllegalArgumentException("Average-cost inputs must not be null");
        }
        if (incomingQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Incoming quantity must be greater than 0");
        }

        return WacCalculator.increase(
                WacCalculator.opening(oldAvailable, oldAverageCost),
                incomingQuantity,
                incomingUnitCost
        ).averageCost();
    }

    private BigDecimal resolveValuationUnitCost(ItemMeta item, BigDecimal actualUnitCost) {
        if (!ApplicationConstants.PricingMethod.isStandardCost(item.pricingMethod)) {
            return nvl(actualUnitCost);
        }
        return MigrationPricingSupport.requireStandardCost(item.standardCost, "itemId", item.id);
    }

    private BigDecimal resolveItemSiteStandardCost(ItemMeta item, BigDecimal averageCost) {
        return ApplicationConstants.PricingMethod.isStandardCost(item.pricingMethod)
                ? resolveValuationUnitCost(item, averageCost)
                : nvl(averageCost);
    }

    private BigDecimal nvl(BigDecimal val) {
        return val == null ? BigDecimal.ZERO : val;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private void acquireMigrationLock(Long companyId) {
        if (companyId == null || companyId <= 0) {
            throw new IllegalArgumentException("Company ID is required for GR-PO migration");
        }
        redisLockService.acquireItemLocksUntilTransactionCompletion(List.of(
                RedisLockService.LockKeyBuilder.grPoMigration(companyId)));
        referenceSupport.lock(RequestContext.of(companyId, "system"));
    }

    private String getString(Map<String, Object> row, String key) {
        Object val = row.get(key);
        return val != null ? val.toString() : null;
    }

    private List<String> getListString(Map<String, Object> map, String key) {
        if (map == null) return Collections.emptyList();
        Object val = map.get(key);
        List<String> list = new ArrayList<>();
        if (val instanceof List) {
            for (Object o : (List<?>) val) {
                if (o != null) list.add(o.toString());
            }
        } else if (val != null) {
            list.add(val.toString());
        }
        return list;
    }

    private boolean getBoolean(Map<String, Object> map, String key) {
        if (map == null) return false;
        Object val = map.get(key);
        if (val instanceof Boolean) return (Boolean) val;
        if (val != null) return Boolean.parseBoolean(val.toString());
        return false;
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

    private List<Map<String, Object>> queryAllGrHeadersByCodes(Long companyId, List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return List.of();
        }
        return referenceSupport.sourceHeaders(companyId, codes);
    }

    private List<Map<String, Object>> queryUnsyncedGrHeadersByCodes(Long companyId, List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> rows = queryAllGrHeadersByCodes(companyId, codes);
        Set<String> existing = loadExistingInvHeaders(companyId, new LinkedHashSet<>(codes));
        return rows.stream().filter(row -> !existing.contains(getString(row, "code"))).toList();
    }

    private List<Map<String, Object>> getBusinessUsageDetails(Long companyId, String grCode) {
        List<Map<String, Object>> usageDetails = new ArrayList<>();
        try {
            // 1. Query inv_header
            String headerSql = "SELECT ih.id, (SELECT it.site_id FROM scm_inv_service.inv_transaction it WHERE it.inv_header_id = ih.id LIMIT 1) AS site_id FROM scm_inv_service.inv_header ih WHERE ih.company_id = :companyId AND ih.application = :sourceApplication AND ih.code = :code LIMIT 1";
            Map<String, Object> params = new HashMap<>();
            params.put("companyId", companyId);
            params.put("sourceApplication", APP_NAME);
            params.put("code", grCode);
            List<Map<String, Object>> headers = jdbcTemplate.queryForList(headerSql, params);
            if (headers.isEmpty()) return usageDetails;

            Long invHeaderId = getLong(headers.getFirst(), "id");
            Long siteId = getLong(headers.getFirst(), "site_id");

            // 2. Query inv_transactions
            String txSql = "SELECT it.id, it.item_id, item.code AS item_code, it.quantity, it.unit, it.warehouse_id, it.ref_id FROM scm_inv_service.inv_transaction it LEFT JOIN scm_inv_service.item item ON item.id = it.item_id WHERE it.company_id = :companyId AND it.inv_header_id = :invHeaderId";
            params.clear();
            params.put("companyId", companyId);
            params.put("invHeaderId", invHeaderId);
            List<Map<String, Object>> txs = jdbcTemplate.queryForList(txSql, params);

            // Fetch site config type for item_site mapping
            String siteConfigType = getSiteConfigType(companyId);

            for (Map<String, Object> tx : txs) {
                Long txId = getLong(tx, "id");
                Long itemId = getLong(tx, "item_id");
                String itemCode = getString(tx, "item_code");
                BigDecimal originalQty = getBigDecimal(tx, "quantity");
                String unit = getString(tx, "unit");
                Long warehouseId = getLong(tx, "warehouse_id");
                Long refId = getLong(tx, "ref_id");

                BigDecimal poQtyObj = null;
                String poUnit = null;
                if (refId != null) {
                    try {
                        Map<String, Object> source = referenceSupport.sourceLine(companyId, refId);
                        if (!source.isEmpty()) {
                            poQtyObj = getBigDecimal(source, "quantity");
                            poUnit = getString(source, "unit");
                        }
                    } catch (Exception e) {
                        log.warn("Failed to query original PO gr_transaction: {}", e.getMessage());
                    }
                }

                BigDecimal conversionRate = poQtyObj != null
                        && poQtyObj.compareTo(BigDecimal.ZERO) > 0 && originalQty != null
                        ? originalQty.divide(poQtyObj, MigrationConstants.DECIMAL_CONTEXT)
                        : BigDecimal.ONE;

                Map<String, Object> detail = new HashMap<>();
                detail.put("itemId", itemId);
                detail.put("itemCode", itemCode);
                detail.put("poQuantity", poQtyObj);
                detail.put("poUnit", poUnit);
                detail.put("syncedQuantity", originalQty);
                detail.put("syncedUnit", unit);

                // Query Lot Master
                String lotSql = "SELECT code, quantity, available FROM scm_inv_service.lot_master WHERE company_id = :companyId AND inv_transaction_id = :txId LIMIT 1";
                Map<String, Object> lotParams = new HashMap<>();
                lotParams.put("companyId", companyId);
                lotParams.put("txId", txId);
                List<Map<String, Object>> lots = jdbcTemplate.queryForList(lotSql, lotParams);
                if (!lots.isEmpty()) {
                    Map<String, Object> lot = lots.getFirst();
                    String lotCode = getString(lot, "code");
                    BigDecimal lotQtyObj = getBigDecimal(lot, "quantity");
                    BigDecimal lotAvailObj = getBigDecimal(lot, "available");

                    BigDecimal lotQty = lotQtyObj != null ? lotQtyObj : BigDecimal.ZERO;
                    BigDecimal lotAvail = lotAvailObj != null ? lotAvailObj : BigDecimal.ZERO;
                    BigDecimal lotUsed = lotQty.subtract(lotAvail);

                    detail.put("lotCode", lotCode);
                    detail.put("lotOriginalQty", lotQty);
                    detail.put("lotAvailableQty", lotAvail);
                    detail.put("lotUsedQty", lotUsed);
                    detail.put("isLotUsed", lotUsed.compareTo(BigDecimal.ZERO) > 0);

                    // Quy đổi ngược về đơn vị gốc của PO
                    BigDecimal lotAvailInPo = conversionRate.compareTo(BigDecimal.ZERO) > 0
                            ? lotAvail.divide(conversionRate, MigrationConstants.DECIMAL_CONTEXT) : lotAvail;
                    BigDecimal lotUsedInPo = conversionRate.compareTo(BigDecimal.ZERO) > 0
                            ? lotUsed.divide(conversionRate, MigrationConstants.DECIMAL_CONTEXT) : lotUsed;
                    detail.put("lotAvailableInPoUnit", lotAvailInPo);
                    detail.put("lotUsedInPoUnit", lotUsedInPo);
                } else {
                    detail.put("isLotUsed", false);
                }

                // Query Item Warehouse
                String whSql = "SELECT available, on_hand FROM scm_inv_service.item_warehouse WHERE company_id = :companyId AND site_id = :siteId AND warehouse_id = :warehouseId AND item_id = :itemId AND LOWER(unit) = LOWER(:unit) LIMIT 1";
                Map<String, Object> whParams = new HashMap<>();
                whParams.put("companyId", companyId);
                whParams.put("siteId", siteId);
                whParams.put("warehouseId", warehouseId);
                whParams.put("itemId", itemId);
                whParams.put("unit", unit);
                List<Map<String, Object>> whs = jdbcTemplate.queryForList(whSql, whParams);
                if (!whs.isEmpty()) {
                    detail.put("warehouseAvailable", getBigDecimal(whs.getFirst(), "available"));
                    detail.put("warehouseOnHand", getBigDecimal(whs.getFirst(), "on_hand"));
                }

                // Query Item Site
                Long mappedSiteId = "COMPANY".equalsIgnoreCase(siteConfigType) ? Long.valueOf(0L) : siteId;
                String siteSql = "SELECT available FROM scm_inv_service.item_site WHERE company_id = :companyId AND site_id = :siteId AND item_id = :itemId AND LOWER(unit) = LOWER(:unit) LIMIT 1";
                Map<String, Object> siteParams = new HashMap<>();
                siteParams.put("companyId", companyId);
                siteParams.put("siteId", mappedSiteId);
                siteParams.put("itemId", itemId);
                siteParams.put("unit", unit);
                List<Map<String, Object>> sites = jdbcTemplate.queryForList(siteSql, siteParams);
                if (!sites.isEmpty()) {
                    detail.put("siteAvailable", getBigDecimal(sites.getFirst(), "available"));
                }

                usageDetails.add(detail);
            }
        } catch (Exception e) {
            log.warn("Failed to query voucher usage details for {}: {}", grCode, e.getMessage());
        }
        return usageDetails;
    }

    private String formatDuration(long durationMs) {
        long seconds = durationMs / 1000;
        long minutes = seconds / 60;
        long remainingSeconds = seconds % 60;
        long remainingMs = durationMs % 1000;

        if (minutes > 0) {
            return minutes + " phút " + remainingSeconds + " giây " + remainingMs + " ms";
        } else if (seconds > 0) {
            return seconds + " giây " + remainingMs + " ms";
        } else {
            return durationMs + " ms";
        }
    }

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private String toJson(Object obj) {
        if (obj == null) return null;
        try {
            return OBJECT_MAPPER.writeValueAsString(obj);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Không thể lưu JSON snapshot migrate GR-PO", exception);
        }
    }


    private String appendSyncDescription(String desc) {
        String suffix = "Sync từ Nhập hàng về kho bên Mua hàng";
        if (desc == null || desc.trim().isEmpty()) {
            return suffix;
        }
        return desc.trim() + " - " + suffix;
    }

}
