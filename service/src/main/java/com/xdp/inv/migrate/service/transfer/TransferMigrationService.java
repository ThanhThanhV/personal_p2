package com.xdp.inv.migrate.service.transfer;

import com.xdp.inv.migrate.constant.MigrationConstants;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.inventory.InventoryRollbackTrialService;
import com.xdp.inv.migrate.dto.transfer.TransferRollbackRequest;
import com.xdp.inv.migrate.dto.transfer.TransferSyncRequest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.WeekFields;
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
    private static final String SOURCE = MigrationConstants.PairSide.SOURCE;
    private static final String TARGET = MigrationConstants.PairSide.TARGET;

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final MdInventoryCatalog mdCatalog;
    private final ObjectMapper objectMapper;
    private final RedisLockService redisLockService;
    private final AccountUsageValidator accountUsageValidator;
    private final InventoryRollbackTrialService rollbackTrial;

    /**
     * Đồng bộ lại TRANSFER bằng engine migration độc lập.
     *
     * <p>Không gọi calculation/approval handler của runtime. Engine chỉ dùng dữ
     * liệu chứng từ đã lưu (inv_transaction và các cặp lot SOURCE/TARGET), khóa
     * cùng namespace với runtime, tự dựng master/history và chỉ cho phép chạy ở
     * status 5/2 khi chưa có history của lần duyệt khác.</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> sync(RequestContext context, TransferSyncRequest request) {
        validateSyncRequest(request);
        List<String> codes = normalizeCodes(request.getCodes());
        Long companyId = context.getCompanyId();
        List<Map<String, Object>> headers = loadSyncHeaders(companyId, codes, false);
        validateSyncHeaders(codes, headers);

        List<Long> headerIds = headers.stream()
                .map(row -> longValue(row.get("id"))).filter(Objects::nonNull).toList();
        acquireSharedHeaderLocks(companyId, headerIds);

        // Đọc lại sau Redis lock để status không thể bị đổi trong lúc chờ khóa.
        headers = loadSyncHeaders(companyId, headerIds, true);
        validateSyncHeaders(codes, headers);

        Map<String, Object> params = new HashMap<>();
        params.put("companyId", companyId);
        params.put("headerIds", headerIds);
        params.put("requester", context.getRequester());

        validateNoApprovedHistory(params);
        List<Map<String, Object>> pairs = loadSyncPairs(params);
        validateSyncTransactionCoverage(params, pairs);
        validateSyncPairs(headers, pairs);
        validateSyncPostingAccounts(context, pairs);
        acquireSharedStockLocks(context, params);

        // PostgreSQL row locks là hàng rào cuối cùng nếu writer ngoài hệ thống
        // không tuân thủ Redis lock.
        SyncPlan plan = buildSyncPlan(context, headers, pairs, params);
        Map<String, Object> preview = buildSyncPreview(headers, plan);
        if (Boolean.TRUE.equals(request.getCheck())) {
            return preview;
        }

        executeSyncPlan(context, plan, params);
        validatePersistedSync(params, plan);

        Map<String, Object> result = new LinkedHashMap<>(preview);
        result.put("checkOnly", false);
        result.put("status", MigrationConstants.ResultState.SUCCESS);
        result.put("message", "TRANSFER đã được đồng bộ lại và phê duyệt bằng migration");
        return result;
    }

    public TransferMigrationService(
            NamedParameterJdbcTemplate jdbcTemplate,
            RedisLockService redisLockService,
            AccountUsageValidator accountUsageValidator,
            InventoryRollbackTrialService rollbackTrial,
            MdInventoryCatalog mdCatalog
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.mdCatalog = mdCatalog;
        this.objectMapper = new ObjectMapper();
        this.redisLockService = redisLockService;
        this.accountUsageValidator = accountUsageValidator;
        this.rollbackTrial = rollbackTrial;
    }

    private void validateSyncPostingAccounts(
            RequestContext context, List<Map<String, Object>> pairs
    ) {
        Set<String> accountCodes = new LinkedHashSet<>();
        pairs.stream().filter(row -> !Objects.equals(
                        requiredLong(row, "transaction_site_id"),
                        requiredLong(row, "transaction_to_site_id")))
                .forEach(row -> {
                    String debit = stringValue(row.get("debit"));
                    String credit = stringValue(row.get("credit"));
                    if (!isBlank(debit)) accountCodes.add(debit.trim());
                    if (!isBlank(credit)) accountCodes.add(credit.trim());
                });
        accountUsageValidator.validateCodes(
                context, accountCodes, "TransferMigrationService.sync");
    }

    private void validateSyncRequest(TransferSyncRequest request) {
        if (request == null) throw new IllegalArgumentException("Request body is required");
        if (request.getKey() == null || !PERMITTED_KEYS.contains(request.getKey().trim())) {
            throw new IllegalArgumentException("Unauthorized: Invalid or missing secret key");
        }
        if (request.getCodes() == null) {
            throw new IllegalArgumentException("Danh sách mã phiếu TRANSFER là bắt buộc");
        }
    }

    private List<String> normalizeCodes(Collection<String> rawCodes) {
        List<String> codes = Optional.ofNullable(rawCodes).orElse(List.of()).stream()
                .filter(Objects::nonNull).map(String::trim).filter(code -> !code.isBlank())
                .distinct().toList();
        if (codes.isEmpty()) {
            throw new IllegalArgumentException("Danh sách mã phiếu TRANSFER không được rỗng");
        }
        return codes;
    }

    private List<Map<String, Object>> loadSyncHeaders(
            Long companyId, Collection<?> values, boolean byId
    ) {
        String condition = byId ? "id IN (:values)" : "code IN (:values)";
        return jdbcTemplate.queryForList("""
                SELECT id, code, transaction, status, canceled, trans_date,
                       document_date, create_date, trans_code, trans_type, type,
                       total_amount
                FROM scm_inv_service.inv_header
                WHERE company_id=:companyId AND %s
                ORDER BY id
                """.formatted(condition), Map.of("companyId", companyId, "values", values));
    }

    void validateSyncHeaders(
            List<String> requestedCodes, List<Map<String, Object>> headers
    ) {
        Set<String> foundCodes = new LinkedHashSet<>();
        for (Map<String, Object> header : headers) {
            String code = stringValue(header.get("code"));
            foundCodes.add(code);
            String transaction = stringValue(header.get("transaction"));
            Integer status = integerValue(header.get("status"));
            if (!ApplicationConstants.TransactionType.TRANSFER.getValue()
                    .equalsIgnoreCase(transaction)) {
                throw new IllegalArgumentException("Chỉ hỗ trợ sync TRANSFER V2; phiếu "
                        + code + " có transaction=" + transaction);
            }
            if (!Objects.equals(status, ApplicationConstants.STATUS_NEW)
                    && !Objects.equals(status, ApplicationConstants.STATUS_PENDING)) {
                throw new IllegalArgumentException("Phiếu " + code
                        + " chỉ được sync lại khi status=5 hoặc status=2; hiện tại=" + status);
            }
            if (Boolean.TRUE.equals(booleanValue(header.get("canceled")))) {
                throw new IllegalArgumentException("Không sync lại TRANSFER đã canceled: " + code);
            }
            if (header.get("trans_date") == null && header.get("document_date") == null) {
                throw new IllegalArgumentException("Phiếu " + code
                        + " thiếu ngày giao dịch/ngày chứng từ");
            }
        }
        List<String> missing = requestedCodes.stream()
                .filter(code -> !foundCodes.contains(code)).toList();
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Không tìm thấy phiếu TRANSFER: " + missing);
        }
    }

    private void validateNoApprovedHistory(Map<String, Object> params) {
        List<Map<String, Object>> counts = jdbcTemplate.queryForList("""
                SELECT
                    (SELECT COUNT(*) FROM scm_inv_service.item_site_history
                     WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status<>0)
                        AS site_history_count,
                    (SELECT COUNT(*) FROM scm_inv_service.item_warehouse_history
                     WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status<>0)
                        AS warehouse_history_count,
                    (SELECT COUNT(*) FROM scm_inv_service.lot_history
                     WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status<>0)
                        AS lot_history_count
                """, params);
        if (counts.isEmpty()) return;
        Map<String, Object> row = counts.getFirst();
        long site = Optional.ofNullable(longValue(row.get("site_history_count"))).orElse(0L);
        long warehouse = Optional.ofNullable(longValue(row.get("warehouse_history_count"))).orElse(0L);
        long lot = Optional.ofNullable(longValue(row.get("lot_history_count"))).orElse(0L);
        if (site + warehouse + lot > 0) {
            throw new IllegalStateException("Không thể sync TRANSFER: phiếu status=5/2 vẫn còn history "
                    + "(item_site=" + site + ", item_warehouse=" + warehouse + ", lot=" + lot
                    + "). Hãy rollback sạch dữ liệu cũ trước.");
        }
    }

    private List<Map<String, Object>> loadSyncPairs(Map<String, Object> params) {
        return jdbcTemplate.queryForList("""
                SELECT h.id AS header_id, h.code AS header_code,
                       COALESCE(h.trans_date,h.document_date,h.create_date) AS movement_date,
                       h.trans_code AS header_trans_code, h.trans_type AS header_trans_type,
                       it.id AS inv_transaction_id, it.item_id, it.pricing_method,
                       it.standard_cost, it.quantity AS transaction_quantity,
                       it.unit AS transaction_unit, it.total_amount AS transaction_amount,
                       it.site_id AS transaction_site_id,
                       it.warehouse_id AS transaction_warehouse_id,
                       it.location_id AS transaction_location_id,
                       it.to_site_id AS transaction_to_site_id,
                       it.to_warehouse_id AS transaction_to_warehouse_id,
                       it.to_location_id AS transaction_to_location_id,
                       it.debit, it.credit, it.coa_id, it.sob_id,
                       source.id AS source_row_id, source.lot_id AS source_lot_id,
                       source.ref_code, source.item_id AS source_item_id,
                       source.site_id AS source_site_id,
                       source.warehouse_id AS source_warehouse_id,
                       source.location_id AS source_location_id,
                       source.location_type AS source_location_type,
                       source.unit AS source_unit, source.quantity AS source_quantity,
                       source.lot_id AS source_row_lot_id,
                       target.id AS target_row_id, target.lot_id AS target_lot_id,
                       target.item_id AS target_item_id,
                       target.site_id AS target_site_id,
                       target.warehouse_id AS target_warehouse_id,
                       target.location_id AS target_location_id,
                       target.location_type AS target_location_type,
                       target.unit AS target_unit, target.quantity AS target_quantity,
                       source.unit_cost AS saved_source_unit_cost,
                       source.unit_cost_at_time AS saved_source_unit_cost_at_time
                FROM scm_inv_service.inv_header h
                JOIN scm_inv_service.inv_transaction it
                  ON it.company_id=h.company_id AND it.inv_header_id=h.id AND it.status<>0
                JOIN scm_inv_service.lot_transaction source
                  ON source.company_id=it.company_id
                 AND source.inv_transaction_id=it.id AND source.status<>0
                 AND LOWER(COALESCE(source.ref_type,''))='source'
                JOIN scm_inv_service.lot_transaction target
                  ON target.company_id=source.company_id
                 AND target.inv_transaction_id=source.inv_transaction_id
                 AND target.ref_code=source.ref_code AND target.status<>0
                 AND LOWER(COALESCE(target.ref_type,''))='target'
                WHERE h.company_id=:companyId AND h.id IN (:headerIds)
                ORDER BY h.id, it.id, source.id
                """, params);
    }

    private void validateSyncTransactionCoverage(
            Map<String, Object> params, List<Map<String, Object>> pairs
    ) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT it.id AS inv_transaction_id,
                       COUNT(lt.id) AS lot_row_count,
                       COUNT(lt.id) FILTER
                         (WHERE LOWER(COALESCE(lt.ref_type,''))='source') AS source_count,
                       COUNT(lt.id) FILTER
                         (WHERE LOWER(COALESCE(lt.ref_type,''))='target') AS target_count,
                       COUNT(DISTINCT lt.ref_code) AS pair_count,
                       COUNT(lt.id) FILTER
                         (WHERE LOWER(COALESCE(lt.ref_type,'')) NOT IN ('source','target')
                            OR lt.ref_code IS NULL OR BTRIM(lt.ref_code)='') AS invalid_count
                FROM scm_inv_service.inv_transaction it
                LEFT JOIN scm_inv_service.lot_transaction lt
                  ON lt.company_id=it.company_id AND lt.inv_transaction_id=it.id
                 AND lt.status<>0
                WHERE it.company_id=:companyId AND it.inv_header_id IN (:headerIds)
                  AND it.status<>0
                GROUP BY it.id
                ORDER BY it.id
                """, params);
        Set<Long> pairTransactionIds = pairs.stream()
                .map(row -> requiredLong(row, "inv_transaction_id"))
                .collect(java.util.stream.Collectors.toSet());
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Long transactionId = requiredLong(row, "inv_transaction_id");
            long total = Optional.ofNullable(longValue(row.get("lot_row_count"))).orElse(0L);
            long source = Optional.ofNullable(longValue(row.get("source_count"))).orElse(0L);
            long target = Optional.ofNullable(longValue(row.get("target_count"))).orElse(0L);
            long pairCount = Optional.ofNullable(longValue(row.get("pair_count"))).orElse(0L);
            long invalid = Optional.ofNullable(longValue(row.get("invalid_count"))).orElse(0L);
            if (!pairTransactionIds.contains(transactionId) || pairCount == 0
                    || source != pairCount || target != pairCount
                    || total != pairCount * 2 || invalid > 0) {
                errors.add("transaction=" + transactionId + " total=" + total
                        + " source=" + source + " target=" + target
                        + " pairs=" + pairCount + " invalid=" + invalid);
            }
        }
        if (rows.isEmpty() || !errors.isEmpty()) {
            throw new IllegalStateException("Cấu trúc lot_transaction TRANSFER không đầy đủ: " + errors);
        }
    }

    void validateSyncPairs(
            List<Map<String, Object>> headers, List<Map<String, Object>> pairs
    ) {
        if (pairs.isEmpty()) {
            throw new IllegalStateException("TRANSFER không có cặp lot SOURCE/TARGET để sync");
        }
        Set<Long> expectedHeaders = headers.stream().map(row -> longValue(row.get("id")))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        Set<Long> actualHeaders = new LinkedHashSet<>();
        Map<Long, BigDecimal> quantityByTransaction = new LinkedHashMap<>();
        Map<Long, BigDecimal> expectedByTransaction = new LinkedHashMap<>();
        Set<String> pairKeys = new LinkedHashSet<>();
        for (Map<String, Object> row : pairs) {
            Long headerId = requiredLong(row, "header_id");
            Long transactionId = requiredLong(row, "inv_transaction_id");
            actualHeaders.add(headerId);
            String refCode = requiredText(row, "ref_code");
            if (!pairKeys.add(transactionId + "#" + refCode)) {
                throw new IllegalStateException("Cặp TRANSFER bị trùng refCode=" + refCode
                        + " tại transaction=" + transactionId);
            }
            validateStorage(row, transactionId);
            BigDecimal sourceQty = positiveDecimal(row, "source_quantity", transactionId);
            BigDecimal targetQty = positiveDecimal(row, "target_quantity", transactionId);
            if (sourceQty.compareTo(targetQty) != 0) {
                throw new IllegalStateException("Cặp SOURCE/TARGET lệch số lượng tại transaction="
                        + transactionId + ", refCode=" + refCode);
            }
            if (!Objects.equals(requiredLong(row, "source_item_id"), requiredLong(row, "target_item_id"))
                    || !Objects.equals(requiredLong(row, "item_id"), requiredLong(row, "source_item_id"))
                    || !equalsUnit(row.get("source_unit"), row.get("target_unit"))
                    || !equalsUnit(row.get("transaction_unit"), row.get("source_unit"))) {
                throw new IllegalStateException("Cặp TRANSFER lệch item/unit tại transaction="
                        + transactionId + ", refCode=" + refCode);
            }
            Long sourceLotId = requiredLong(row, "source_lot_id");
            if (sourceLotId <= 0) {
                throw new IllegalStateException("SOURCE thiếu lot_id tại transaction=" + transactionId);
            }
            Long targetLotId = longValue(row.get("target_lot_id"));
            if (targetLotId != null && targetLotId > 0) {
                throw new IllegalStateException("TARGET đã có lot_id=" + targetLotId
                        + "; phiếu chưa rollback sạch hoặc đã được sync trước đó");
            }
            quantityByTransaction.merge(transactionId, sourceQty, BigDecimal::add);
            expectedByTransaction.put(transactionId,
                    positiveDecimal(row, "transaction_quantity", transactionId));
        }
        if (!actualHeaders.equals(expectedHeaders)) {
            Set<Long> missing = new LinkedHashSet<>(expectedHeaders);
            missing.removeAll(actualHeaders);
            throw new IllegalStateException("TRANSFER có header không có giao dịch/cặp lot: " + missing);
        }
        quantityByTransaction.forEach((transactionId, quantity) -> {
            if (quantity.compareTo(expectedByTransaction.get(transactionId)) != 0) {
                throw new IllegalStateException("Tổng lượng SOURCE/TARGET không bằng inv_transaction.quantity"
                        + " tại transaction=" + transactionId + ": lot=" + quantity
                        + ", transaction=" + expectedByTransaction.get(transactionId));
            }
        });
    }

    private void validateStorage(Map<String, Object> row, Long transactionId) {
        Long sourceSite = requiredLong(row, "source_site_id");
        Long sourceWarehouse = requiredLong(row, "source_warehouse_id");
        Long targetSite = requiredLong(row, "target_site_id");
        Long targetWarehouse = requiredLong(row, "target_warehouse_id");
        Long sourceLocation = longValue(row.get("source_location_id"));
        Long targetLocation = longValue(row.get("target_location_id"));
        if (!Objects.equals(sourceSite, requiredLong(row, "transaction_site_id"))
                || !Objects.equals(sourceWarehouse, requiredLong(row, "transaction_warehouse_id"))
                || !Objects.equals(normalizeLocation(sourceLocation),
                        normalizeLocation(longValue(row.get("transaction_location_id"))))
                || !Objects.equals(targetSite, requiredLong(row, "transaction_to_site_id"))
                || !Objects.equals(targetWarehouse, requiredLong(row, "transaction_to_warehouse_id"))
                || !Objects.equals(normalizeLocation(targetLocation),
                        normalizeLocation(longValue(row.get("transaction_to_location_id"))))) {
            throw new IllegalStateException("Kho/vị trí của cặp lot không khớp inv_transaction="
                    + transactionId);
        }
        if ((sourceLocation == null) != (targetLocation == null)) {
            throw new IllegalStateException("TRANSFER chỉ cho phép kho→kho hoặc vị trí→vị trí; transaction="
                    + transactionId);
        }
        if (Objects.equals(sourceSite, targetSite)
                && Objects.equals(sourceWarehouse, targetWarehouse)
                && Objects.equals(normalizeLocation(sourceLocation), normalizeLocation(targetLocation))) {
            throw new IllegalStateException("Không hỗ trợ điều chuyển về chính kho/vị trí nguồn; transaction="
                    + transactionId);
        }
    }

    private SyncPlan buildSyncPlan(
            RequestContext context,
            List<Map<String, Object>> headers,
            List<Map<String, Object>> pairs,
            Map<String, Object> params
    ) {
        Long companyId = context.getCompanyId();
        String requester = Optional.ofNullable(context.getRequester()).orElse("system");
        Instant auditTime = Optional.ofNullable(context.getRequestTime()).orElse(Instant.now());
        boolean companyPricing = isCompanyPricing(companyId);

        Map<Long, Map<String, Object>> headerById = headers.stream().collect(
                java.util.stream.Collectors.toMap(row -> requiredLong(row, "id"), row -> row));
        Set<Long> sourceLotIds = pairs.stream().map(row -> requiredLong(row, "source_lot_id"))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        Map<Long, LotSyncState> lots = loadSourceLotStates(companyId, sourceLotIds);
        if (!lots.keySet().containsAll(sourceLotIds)) {
            Set<Long> missing = new LinkedHashSet<>(sourceLotIds);
            missing.removeAll(lots.keySet());
            throw new IllegalStateException("Không tìm thấy lot nguồn (kể cả status=0): " + missing);
        }
        validatePendingSourceAvailability(companyId, params, pairs, lots);
        Set<String> targetCodes = new LinkedHashSet<>();
        for (Map<String, Object> pair : pairs) {
            String code = migrationTargetLotCode(requiredLong(pair, "header_id"), requiredLong(pair, "target_row_id"));
            if (!targetCodes.add(code)) {
                throw new IllegalStateException("Trùng mã lô đích trong batch điều chuyển: " + code);
            }
        }
        ensureTargetLotCodesAvailable(companyId, targetCodes);

        Map<String, WarehouseSyncState> warehouses = loadWarehouseStates(companyId, pairs);
        Map<String, SiteSyncState> sites = loadSiteStates(companyId, pairs, companyPricing);
        SyncPlan plan = new SyncPlan();
        Map<Long, TransactionTransferAccumulator> siteTransfers = new LinkedHashMap<>();
        Map<Long, BigDecimal> transactionAmounts = new LinkedHashMap<>();
        Map<Long, BigDecimal> transactionQuantities = new LinkedHashMap<>();

        for (Map<String, Object> pair : pairs) {
            Long headerId = requiredLong(pair, "header_id");
            Long transactionId = requiredLong(pair, "inv_transaction_id");
            Long sourceRowId = requiredLong(pair, "source_row_id");
            Long targetRowId = requiredLong(pair, "target_row_id");
            BigDecimal quantity = positiveDecimal(pair, "source_quantity", transactionId);
            LotSyncState sourceLot = lots.get(requiredLong(pair, "source_lot_id"));
            validateSourceLot(pair, sourceLot, quantity);
            Map<String, Object> transferHeader = headerById.get(headerId);
            Instant movementTime = sourceInstant(movementDate(transferHeader));
            if (movementTime == null) {
                throw new IllegalStateException("Phiếu điều chuyển thiếu ngày giao dịch gốc: " + headerId);
            }
            // Phiếu đã duyệt được replay tại thời gian gốc; phiếu đang chờ còn kiểm tra giờ thực hiện.
            Instant validationTime = Objects.equals(intNumber(transferHeader.get("status")),
                    ApplicationConstants.STATUS_APPROVED) ? movementTime : auditTime;
            Instant expiry = sourceInstant(sourceLot.expiredDate);
            if (!ExpiryDates.usable(expiry, validationTime) || !ExpiryDates.usable(expiry, movementTime)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.lot_master_expiry_expired, sourceLot.code);
            }

            BigDecimal sourceCost = nvl(sourceLot.unitCost);
            BigDecimal movementAmount = quantity.multiply(sourceCost);
            Map<String, Object> sourceLotOld = sourceLot.oldData();
            sourceLot.available = sourceLot.available.subtract(quantity);
            sourceLot.quantity = sourceLot.quantity.subtract(quantity);
            if (sourceLot.quantity.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalStateException("Số lượng tổng của lot nguồn bị âm: lotId="
                        + sourceLot.id + ", quantity=" + sourceLot.quantity);
            }
            sourceLot.totalAmount = sourceLot.available.multiply(sourceCost);
            sourceLot.status = sourceLot.available.signum() == 0
                    ? ApplicationConstants.STATUS_INACTIVE : ApplicationConstants.STATUS_ACTIVE;
            sourceLot.dirty = true;

            Long targetLotId = SnowflakeId.getInstance().nextId();
            String targetLotCode = migrationTargetLotCode(headerId, targetRowId);
            LotSyncState targetLot = LotSyncState.targetFrom(
                    targetLotId, targetLotCode, sourceLot, pair, headerId,
                    transactionId, quantity, movementAmount);
            lots.put(targetLotId, targetLot);
            plan.createdLotIds.add(targetLotId);

            plan.lotHistoryInserts.add(lotHistoryParams(
                    context, auditTime, headerById.get(headerId), pair, sourceRowId,
                    sourceLot, sourceLotOld, quantity, movementAmount,
                    MigrationConstants.Command.DECREASE, null));
            plan.lotHistoryInserts.add(lotHistoryParams(
                    context, auditTime.plusNanos(plan.nextSequence()), headerById.get(headerId),
                    pair, targetRowId, targetLot, Map.of(), quantity, movementAmount,
                    MigrationConstants.Command.INCREASE, sourceLot.id));

            WarehouseSyncState sourceWarehouse = requireWarehouseState(
                    warehouses, pair, false, sourceLot, context);
            WarehouseSyncState targetWarehouse = requireWarehouseState(
                    warehouses, pair, true, targetLot, context);
            applyWarehouseMovement(context, auditTime.plusNanos(plan.nextSequence()), plan,
                    headerById.get(headerId), pair, sourceWarehouse, sourceRowId,
                    quantity, false);
            applyWarehouseMovement(context, auditTime.plusNanos(plan.nextSequence()), plan,
                    headerById.get(headerId), pair, targetWarehouse, targetRowId,
                    quantity, true);

            long pricingSourceSiteId = companyPricing ? 0L : requiredLong(pair, "source_site_id");
            long pricingTargetSiteId = companyPricing ? 0L : requiredLong(pair, "target_site_id");
            String unit = requiredText(pair, "source_unit");
            TransactionTransferAccumulator transfer = siteTransfers.computeIfAbsent(
                    transactionId,
                    ignored -> new TransactionTransferAccumulator(
                            transactionId, headerId, requiredLong(pair, "item_id"), unit,
                            pricingSourceSiteId, pricingTargetSiteId,
                            stringValue(pair.get("pricing_method")),
                            decimalOrNull(pair.get("standard_cost"))));
            transfer.add(quantity, sourceCost);
            transactionAmounts.merge(transactionId, movementAmount, BigDecimal::add);
            transactionQuantities.merge(transactionId, quantity, BigDecimal::add);

            plan.targetLotTransactionUpdates.add(new MapSqlParameterSource()
                    .addValue("id", targetRowId).addValue("lotId", targetLotId)
                    .addValue("unitCost", sourceCost).addValue("amount", movementAmount)
                    .addValue("companyId", companyId).addValue("requester", requester));
            plan.sourceLotTransactionUpdates.add(new MapSqlParameterSource()
                    .addValue("id", sourceRowId).addValue("unitCost", sourceCost)
                    .addValue("amount", movementAmount).addValue("companyId", companyId)
                    .addValue("requester", requester));
        }

        siteTransfers.values().forEach(transfer -> applySiteTransfer(
                context, auditTime.plusNanos(plan.nextSequence()), plan, headers,
                sites, transfer));

        validateTransactionAndAccounting(params, pairs, transactionAmounts, transactionQuantities);
        pairs.stream().filter(row -> !Objects.equals(
                        requiredLong(row, "transaction_site_id"),
                        requiredLong(row, "transaction_to_site_id")))
                .map(row -> requiredLong(row, "inv_transaction_id"))
                .forEach(plan.postingTransactionIds::add);
        plan.transactionAmounts.putAll(transactionAmounts);
        plan.transactionQuantities.putAll(transactionQuantities);
        plan.headerAmounts.putAll(transactionAmountsByHeader(pairs, transactionAmounts));
        plan.lotStates.addAll(lots.values());
        plan.warehouseStates.addAll(warehouses.values());
        plan.siteStates.addAll(sites.values());
        return plan;
    }

    private Map<Long, LotSyncState> loadSourceLotStates(
            Long companyId, Set<Long> sourceLotIds
    ) {
        if (sourceLotIds.isEmpty()) return new LinkedHashMap<>();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id, code, status, trans_code, trans_type, type,
                       inv_header_id, inv_transaction_id, index, item_id, site_id,
                       warehouse_id, location_id, location_type, receiver_date,
                       manufactured_at, expired_date, quantity, available, unit, unit_cost,
                       total_amount, description
                FROM scm_inv_service.lot_master
                WHERE company_id=:companyId AND id IN (:ids)
                ORDER BY id
                FOR UPDATE
                """, Map.of("companyId", companyId, "ids", sourceLotIds));
        Map<Long, LotSyncState> result = new LinkedHashMap<>();
        rows.forEach(row -> {
            LotSyncState state = LotSyncState.from(row);
            result.put(state.id, state);
        });
        return result;
    }

    /**
     * Chặn sync chiếm vào phần tồn đã được các chứng từ trạng thái 2/5 khác giữ.
     * Kiểm tra được thực hiện sau Redis stock lock và sau khi khóa các lot nguồn
     * bằng {@code FOR UPDATE}, nên cùng một lot không thể bị hai luồng sync hợp lệ
     * tiêu thụ đồng thời.
     */
    private void validatePendingSourceAvailability(
            Long companyId,
            Map<String, Object> params,
            List<Map<String, Object>> pairs,
            Map<Long, LotSyncState> lots
    ) {
        Map<Long, BigDecimal> requestedByLot = new LinkedHashMap<>();
        for (Map<String, Object> pair : pairs) {
            requestedByLot.merge(
                    requiredLong(pair, "source_lot_id"),
                    positiveDecimal(pair, "source_quantity",
                            requiredLong(pair, "inv_transaction_id")),
                    BigDecimal::add);
        }
        if (requestedByLot.isEmpty()) return;

        Map<String, Object> queryParams = new HashMap<>(params);
        queryParams.put("lotIds", requestedByLot.keySet());
        Map<Long, BigDecimal> pendingByLot = new LinkedHashMap<>();
        jdbcTemplate.queryForList("""
                SELECT lt.lot_id, COALESCE(SUM(lt.quantity), 0) AS pending_quantity
                FROM scm_inv_service.lot_transaction lt
                JOIN scm_inv_service.inv_header h
                  ON h.company_id=lt.company_id AND h.id=lt.inv_header_id
                WHERE lt.company_id=:companyId
                  AND lt.lot_id IN (:lotIds)
                  AND h.status IN (2, 5)
                  AND h.id NOT IN (:headerIds)
                  AND (LOWER(COALESCE(lt.ref_type, ''))='source'
                       OR COALESCE(lt.ref_type, '')='')
                GROUP BY lt.lot_id
                """, queryParams).forEach(row -> pendingByLot.put(
                requiredLong(row, "lot_id"), nvl(decimalOrNull(row.get("pending_quantity")))));

        requestedByLot.forEach((lotId, requested) -> {
            LotSyncState lot = lots.get(lotId);
            BigDecimal available = lot == null ? BigDecimal.ZERO : nvl(lot.available);
            BigDecimal pending = pendingByLot.getOrDefault(lotId, BigDecimal.ZERO);
            if (requested.add(pending).compareTo(available) > 0) {
                throw new IllegalStateException(
                        "Lot nguồn không đủ tồn sau khi trừ lượng đang được phiếu khác giữ: lotId="
                                + lotId + ", available=" + available + ", pending=" + pending
                                + ", requested=" + requested);
            }
        });
    }

    private Map<String, WarehouseSyncState> loadWarehouseStates(
            Long companyId, List<Map<String, Object>> pairs
    ) {
        Set<Long> itemIds = values(pairs, "item_id");
        Set<Long> siteIds = new LinkedHashSet<>(values(pairs, "source_site_id"));
        siteIds.addAll(values(pairs, "target_site_id"));
        Set<Long> warehouseIds = new LinkedHashSet<>(values(pairs, "source_warehouse_id"));
        warehouseIds.addAll(values(pairs, "target_warehouse_id"));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id, status, item_id, site_id, warehouse_id, location_id,
                       location_type, unit, available, on_hand, allocated,
                       allocated_so, allocated_gi, quantity_po, quantity_pp
                FROM scm_inv_service.item_warehouse
                WHERE company_id=:companyId AND item_id IN (:itemIds)
                  AND site_id IN (:siteIds) AND warehouse_id IN (:warehouseIds)
                ORDER BY id
                FOR UPDATE
                """, Map.of("companyId", companyId, "itemIds", itemIds,
                "siteIds", siteIds, "warehouseIds", warehouseIds));
        Map<String, WarehouseSyncState> result = new LinkedHashMap<>();
        rows.forEach(row -> {
            WarehouseSyncState state = WarehouseSyncState.from(row);
            String previous = result.putIfAbsent(state.key(), state) == null ? null : state.key();
            if (previous != null) {
                throw new IllegalStateException("Trùng bucket item_warehouse: " + previous);
            }
        });
        return result;
    }

    private Map<String, SiteSyncState> loadSiteStates(
            Long companyId, List<Map<String, Object>> pairs, boolean companyPricing
    ) {
        Set<Long> itemIds = values(pairs, "item_id");
        Set<Long> siteIds = companyPricing ? Set.of(0L) : new LinkedHashSet<>();
        if (!companyPricing) {
            siteIds.addAll(values(pairs, "source_site_id"));
            siteIds.addAll(values(pairs, "target_site_id"));
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id, status, type, site_id, item_id, unit, available,
                       last_cost, average_cost, standard_cost, description
                FROM scm_inv_service.item_site
                WHERE company_id=:companyId AND item_id IN (:itemIds) AND site_id IN (:siteIds)
                ORDER BY id
                FOR UPDATE
                """, Map.of("companyId", companyId, "itemIds", itemIds, "siteIds", siteIds));
        Map<String, SiteSyncState> result = new LinkedHashMap<>();
        rows.forEach(row -> {
            SiteSyncState state = SiteSyncState.from(row);
            if (result.putIfAbsent(state.key(), state) != null) {
                throw new IllegalStateException("Trùng bucket item_site: " + state.key());
            }
        });
        return result;
    }

    private boolean isCompanyPricing(Long companyId) {
        List<String> configs = jdbcTemplate.queryForList("""
                SELECT config::text
                FROM scm_inv_service.config
                WHERE company_id=:companyId AND type='item_site' AND status=1
                ORDER BY create_date DESC, id DESC
                LIMIT 1
                """, Map.of("companyId", companyId), String.class);
        return configs.isEmpty() || configs.getFirst() == null
                || configs.getFirst().toUpperCase(Locale.ROOT).contains("COMPANY");
    }

    private void validateSourceLot(
            Map<String, Object> pair, LotSyncState lot, BigDecimal quantity
    ) {
        Long transactionId = requiredLong(pair, "inv_transaction_id");
        if (lot == null
                || !Objects.equals(lot.itemId, requiredLong(pair, "source_item_id"))
                || !Objects.equals(lot.siteId, requiredLong(pair, "source_site_id"))
                || !Objects.equals(lot.warehouseId, requiredLong(pair, "source_warehouse_id"))
                || !Objects.equals(normalizeLocation(lot.locationId),
                        normalizeLocation(longValue(pair.get("source_location_id"))))
                || !equalsUnit(lot.unit, pair.get("source_unit"))) {
            throw new IllegalStateException("Lot nguồn không khớp item/kho/vị trí của transaction="
                    + transactionId + ", lotId=" + (lot == null ? null : lot.id));
        }
        if (lot.available.compareTo(quantity) < 0 || lot.quantity.compareTo(quantity) < 0) {
            throw new IllegalStateException("Lot nguồn không đủ tồn tại transaction=" + transactionId
                    + ", lot=" + lot.code + ", yêu cầu=" + quantity
                    + ", available=" + lot.available + ", quantity=" + lot.quantity);
        }
        if (lot.available.signum() < 0 || lot.quantity.compareTo(lot.available) < 0
                || nvl(lot.totalAmount).compareTo(lot.available.multiply(nvl(lot.unitCost))) != 0) {
            throw new IllegalStateException("Lot nguồn đang lệch quantity/available/totalAmount: lot="
                    + lot.code + ", quantity=" + lot.quantity + ", available=" + lot.available
                    + ", unitCost=" + lot.unitCost + ", totalAmount=" + lot.totalAmount);
        }
        BigDecimal storedCost = decimalOrNull(pair.get("saved_source_unit_cost_at_time"));
        if (storedCost == null) storedCost = decimalOrNull(pair.get("saved_source_unit_cost"));
        if (storedCost != null && storedCost.compareTo(nvl(lot.unitCost)) != 0) {
            throw new IllegalStateException("Giá lot nguồn đã thay đổi sau khi lưu phiếu; transaction="
                    + transactionId + ", lot=" + lot.code + ", giá phiếu=" + storedCost
                    + ", giá hiện tại=" + lot.unitCost);
        }
    }

    private WarehouseSyncState requireWarehouseState(
            Map<String, WarehouseSyncState> states,
            Map<String, Object> pair,
            boolean target,
            LotSyncState lot,
            RequestContext context
    ) {
        String prefix = target ? "target_" : "source_";
        String key = warehouseKey(
                requiredLong(pair, prefix + "site_id"),
                requiredLong(pair, prefix + "warehouse_id"),
                longValue(pair.get(prefix + "location_id")),
                requiredLong(pair, "item_id"), requiredText(pair, "source_unit"));
        WarehouseSyncState state = states.get(key);
        if (state == null && states.values().stream().anyMatch(existing ->
                Objects.equals(existing.siteId, requiredLong(pair, prefix + "site_id"))
                        && Objects.equals(existing.warehouseId,
                                requiredLong(pair, prefix + "warehouse_id"))
                        && Objects.equals(normalizeLocation(existing.locationId),
                                normalizeLocation(longValue(pair.get(prefix + "location_id"))))
                        && Objects.equals(existing.itemId, requiredLong(pair, "item_id")))) {
            throw new IllegalStateException("item_warehouse cùng bucket nhưng khác unit: " + key);
        }
        if (state == null && !target) {
            throw new IllegalStateException("Không tìm thấy item_warehouse nguồn: " + key);
        }
        if (state == null) {
            state = WarehouseSyncState.create(
                    SnowflakeId.getInstance().nextId(), requiredLong(pair, "item_id"),
                    requiredLong(pair, "target_site_id"),
                    requiredLong(pair, "target_warehouse_id"),
                    longValue(pair.get("target_location_id")),
                    storageType(pair.get("target_location_type"),
                            longValue(pair.get("target_location_id"))),
                    requiredText(pair, "source_unit"));
            states.put(key, state);
        }
        return state;
    }

    private void applyWarehouseMovement(
            RequestContext context,
            Instant auditTime,
            SyncPlan plan,
            Map<String, Object> header,
            Map<String, Object> pair,
            WarehouseSyncState state,
            Long lotTransactionId,
            BigDecimal quantity,
            boolean increase
    ) {
        BigDecimal expectedAvailable = state.onHand.subtract(state.allocated);
        if (state.available.compareTo(expectedAvailable) != 0
                || state.allocated.signum() < 0 || state.onHand.signum() < 0) {
            throw new IllegalStateException("item_warehouse đang lệch onHand/allocated/available: id="
                    + state.id + ", onHand=" + state.onHand + ", allocated=" + state.allocated
                    + ", available=" + state.available);
        }
        Map<String, Object> oldData = state.oldData();
        BigDecimal operand = increase ? quantity : quantity.negate();
        state.onHand = state.onHand.add(operand);
        state.available = state.onHand.subtract(state.allocated);
        state.dirty = true;
        if (state.onHand.signum() < 0 || state.available.signum() < 0) {
            throw new IllegalStateException("Không đủ tồn item_warehouse nguồn: id=" + state.id
                    + ", onHand=" + state.onHand + ", available=" + state.available
                    + ", yêu cầu=" + quantity);
        }
        plan.warehouseHistoryInserts.add(new MapSqlParameterSource()
                .addValue("id", SnowflakeId.getInstance().nextId())
                .addValue("companyId", context.getCompanyId())
                .addValue("requester", context.getRequester())
                .addValue("auditTime", auditTime)
                .addValue("itemWarehouseId", state.id)
                .addValue("locationType", state.locationType)
                .addValue("warehouseId", state.warehouseId)
                .addValue("locationId", state.locationId)
                .addValue("siteId", state.siteId)
                .addValue("itemId", state.itemId)
                .addValue("headerId", requiredLong(pair, "header_id"))
                .addValue("transactionId", requiredLong(pair, "inv_transaction_id"))
                .addValue("lotTransactionId", lotTransactionId)
                .addValue("transDate", movementDate(header))
                .addValue("unit", state.unit)
                .addValue("quantity", quantity)
                .addValue("available", state.available)
                .addValue("onHand", state.onHand)
                .addValue("allocated", state.allocated)
                .addValue("allocatedSo", state.allocatedSo)
                .addValue("allocatedGi", state.allocatedGi)
                .addValue("type", "available")
                .addValue("week", weekOf(auditTime))
                .addValue("action", MigrationConstants.TransactionType.TRANSFER)
                .addValue("command", increase
                        ? MigrationConstants.Command.INCREASE
                        : MigrationConstants.Command.DECREASE)
                .addValue("oldData", toJson(oldData)));
    }

    private void applySiteTransfer(
            RequestContext context,
            Instant auditTime,
            SyncPlan plan,
            List<Map<String, Object>> headers,
            Map<String, SiteSyncState> sites,
            TransactionTransferAccumulator transfer
    ) {
        Map<Long, Map<String, Object>> headerById = headers.stream().collect(
                java.util.stream.Collectors.toMap(row -> requiredLong(row, "id"), row -> row));
        String sourceKey = siteKey(transfer.sourceSiteId, transfer.itemId, transfer.unit);
        String targetKey = siteKey(transfer.targetSiteId, transfer.itemId, transfer.unit);
        SiteSyncState source = sites.get(sourceKey);
        if (source == null) {
            throw new IllegalStateException("Không tìm thấy item_site nguồn: " + sourceKey);
        }
        Map<String, Object> sourceOld = source.oldData();
        source.available = source.available.subtract(transfer.quantity);
        source.dirty = true;
        if (source.available.signum() < 0) {
            throw new IllegalStateException("Không đủ tồn item_site nguồn: " + sourceKey
                    + ", tồn sau=" + source.available);
        }
        plan.siteHistoryInserts.add(siteHistoryParams(
                context, auditTime, headerById.get(transfer.headerId), source,
                transfer, sourceOld, MigrationConstants.Command.DECREASE));

        SiteSyncState target = sites.get(targetKey);
        if (target == null) {
            if (sites.values().stream().anyMatch(existing ->
                    Objects.equals(existing.siteId, transfer.targetSiteId)
                            && Objects.equals(existing.itemId, transfer.itemId))) {
                throw new IllegalStateException("item_site đích cùng item/site nhưng khác unit: "
                        + targetKey);
            }
            target = SiteSyncState.create(SnowflakeId.getInstance().nextId(),
                    transfer.targetSiteId, transfer.itemId, transfer.unit);
            sites.put(targetKey, target);
        }
        Map<String, Object> targetOld = target.oldData();
        if (Objects.equals(sourceKey, targetKey)) {
            // Cùng pricing bucket: trừ rồi cộng lại, giá không đổi.
            target.available = target.available.add(transfer.quantity);
        } else {
            BigDecimal oldAvailable = target.available;
            BigDecimal newAvailable = oldAvailable.add(transfer.quantity);
            target.available = newAvailable;
            target.averageCost = calculateIncomingAverageCost(
                    oldAvailable, target.averageCost,
                    transfer.quantity, transfer.amount);
            if (ApplicationConstants.PricingMethod.isStandardCost(transfer.pricingMethod)) {
                if (target.standardCost == null) {
                    if (transfer.standardCost == null || transfer.standardCost.signum() <= 0) {
                        throw new IllegalStateException("STANDARD_COST thiếu standard_cost tại transaction="
                                + transfer.transactionId);
                    }
                    target.standardCost = transfer.standardCost;
                }
            } else {
            target.standardCost = target.averageCost;
            }
        }
        target.dirty = true;
        plan.siteHistoryInserts.add(siteHistoryParams(
                context, auditTime.plusNanos(plan.nextSequence()),
                headerById.get(transfer.headerId), target,
                transfer, targetOld, MigrationConstants.Command.INCREASE));
    }

    BigDecimal calculateIncomingAverageCost(
            BigDecimal oldQuantity,
            BigDecimal oldAverageCost,
            BigDecimal incomingQuantity,
            BigDecimal incomingAmount
    ) {
        BigDecimal oldQty = nvl(oldQuantity);
        BigDecimal newQty = oldQty.add(nvl(incomingQuantity));
        if (newQty.signum() == 0) return BigDecimal.ZERO;
        BigDecimal newAmount = oldQty.multiply(nvl(oldAverageCost)).add(nvl(incomingAmount));
        return newAmount.divide(newQty, MigrationConstants.DECIMAL_CONTEXT);
    }

    private MapSqlParameterSource siteHistoryParams(
            RequestContext context,
            Instant auditTime,
            Map<String, Object> header,
            SiteSyncState state,
            TransactionTransferAccumulator transfer,
            Map<String, Object> oldData,
            String command
    ) {
        return new MapSqlParameterSource()
                .addValue("id", SnowflakeId.getInstance().nextId())
                .addValue("companyId", context.getCompanyId())
                .addValue("requester", context.getRequester())
                .addValue("auditTime", auditTime)
                .addValue("itemSiteId", state.id).addValue("type", state.type)
                .addValue("siteId", state.siteId).addValue("itemId", state.itemId)
                .addValue("headerId", transfer.headerId)
                .addValue("transactionIds", toJson(List.of(transfer.transactionId)))
                .addValue("unit", state.unit).addValue("quantity", transfer.quantity)
                .addValue("available", state.available).addValue("lastCost", state.lastCost)
                .addValue("averageCost", state.averageCost)
                .addValue("standardCost", state.standardCost)
                .addValue("week", weekOf(auditTime))
                .addValue("action", MigrationConstants.TransactionType.TRANSFER)
                .addValue("command", command).addValue("oldData", toJson(oldData));
    }

    private MapSqlParameterSource lotHistoryParams(
            RequestContext context,
            Instant auditTime,
            Map<String, Object> header,
            Map<String, Object> pair,
            Long lotTransactionId,
            LotSyncState lot,
            Map<String, Object> oldData,
            BigDecimal quantity,
            BigDecimal amount,
            String command,
            Long parentLotId
    ) {
        return new MapSqlParameterSource()
                .addValue("id", SnowflakeId.getInstance().nextId())
                .addValue("companyId", context.getCompanyId())
                .addValue("requester", context.getRequester())
                .addValue("auditTime", auditTime)
                .addValue("headerId", requiredLong(pair, "header_id"))
                .addValue("transactionId", requiredLong(pair, "inv_transaction_id"))
                .addValue("lotId", lot.id).addValue("itemId", lot.itemId)
                .addValue("siteId", lot.siteId).addValue("warehouseId", lot.warehouseId)
                .addValue("locationId", lot.locationId)
                .addValue("locationType", lot.locationType)
                .addValue("transDate", movementDate(header))
                .addValue("transCode", stringValue(header.get("trans_code")))
                .addValue("transType", stringValue(header.get("trans_type")))
                .addValue("week", weekOf(auditTime))
                .addValue("action", MigrationConstants.TransactionType.TRANSFER)
                .addValue("command", command).addValue("type", lot.type)
                .addValue("description", "TRANSFER migration sync " + command
                        + " header=" + stringValue(header.get("code"))
                        + ", pair=" + stringValue(pair.get("ref_code")))
                .addValue("parentId", parentLotId)
                .addValue("parentType", parentLotId == null ? null : "LotMaster")
                .addValue("quantity", quantity).addValue("available", lot.available)
                .addValue("transactionRef", stringValue(pair.get("ref_code")))
                .addValue("unit", lot.unit).addValue("unitCost", lot.unitCost)
                .addValue("totalAmount", amount).addValue("oldData", toJson(oldData))
                .addValue("lotTransactionId", lotTransactionId);
    }

    private void validateTransactionAndAccounting(
            Map<String, Object> params,
            List<Map<String, Object>> pairs,
            Map<Long, BigDecimal> transactionAmounts,
            Map<Long, BigDecimal> transactionQuantities
    ) {
        Set<Long> transactionIds = transactionAmounts.keySet();
        Map<String, Object> queryParams = new HashMap<>(params);
        queryParams.put("transactionIds", transactionIds);
        List<Map<String, Object>> accountRows = jdbcTemplate.queryForList("""
                SELECT ia.id, ia.inv_transaction_id, UPPER(ia.type) AS account_type,
                       ia.accounting, ia.amount, ia.coa_id, ia.sob_id
                FROM scm_inv_service.inv_accounting ia
                WHERE ia.company_id=:companyId
                  AND ia.inv_transaction_id IN (:transactionIds) AND ia.status<>0
                ORDER BY ia.inv_transaction_id, ia.id
                FOR UPDATE
                """, queryParams);
        Map<Long, List<Map<String, Object>>> accountsByTransaction = accountRows.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        row -> requiredLong(row, "inv_transaction_id"), LinkedHashMap::new,
                        java.util.stream.Collectors.toList()));
        Map<Long, Map<String, Object>> firstPairByTransaction = pairs.stream().collect(
                java.util.stream.Collectors.toMap(
                        row -> requiredLong(row, "inv_transaction_id"), row -> row,
                        (left, right) -> left, LinkedHashMap::new));
        transactionAmounts.forEach((transactionId, amount) -> {
            Map<String, Object> row = firstPairByTransaction.get(transactionId);
            BigDecimal quantity = transactionQuantities.get(transactionId);
            if (quantity == null || quantity.signum() <= 0 || amount.signum() < 0) {
                throw new IllegalStateException("Số lượng/tiền TRANSFER không hợp lệ: transaction="
                        + transactionId + ", quantity=" + quantity + ", amount=" + amount);
            }
            boolean noCost = ApplicationConstants.PricingMethod.NO_COST.getValue().equals(
                    ApplicationConstants.PricingMethod.canonicalValue(
                            stringValue(row.get("pricing_method"))));
            if (!noCost && amount.signum() == 0) {
                throw new IllegalStateException("TRANSFER có giá trị bằng 0 ngoài phương pháp NO_COST: "
                        + transactionId);
            }
            boolean requiresPosting = !Objects.equals(
                    requiredLong(row, "transaction_site_id"),
                    requiredLong(row, "transaction_to_site_id"));
            List<Map<String, Object>> accounts = accountsByTransaction
                    .getOrDefault(transactionId, List.of());
            if (!requiresPosting) {
                if (!accounts.isEmpty() || !isBlank(stringValue(row.get("debit")))
                        || !isBlank(stringValue(row.get("credit")))) {
                    throw new IllegalStateException("TRANSFER cùng nhà máy không được có bút toán: transaction="
                            + transactionId);
                }
                return;
            }
            String debit = stringValue(row.get("debit"));
            String credit = stringValue(row.get("credit"));
            if (isBlank(debit) || isBlank(credit)
                    || longValue(row.get("coa_id")) == null || longValue(row.get("sob_id")) == null
                    || accounts.size() != 2) {
                throw new IllegalStateException("TRANSFER khác nhà máy phải có COA/SOB và đúng một cặp Nợ/Có: "
                        + transactionId);
            }
            long debitCount = accounts.stream().filter(account -> "DEBIT".equals(
                    stringValue(account.get("account_type")))).count();
            long creditCount = accounts.stream().filter(account -> "CREDIT".equals(
                    stringValue(account.get("account_type")))).count();
            Long transactionCoaId = longValue(row.get("coa_id"));
            Long transactionSobId = longValue(row.get("sob_id"));
            boolean invalid = debitCount != 1 || creditCount != 1 || accounts.stream().anyMatch(account -> {
                String type = stringValue(account.get("account_type"));
                String expected = "DEBIT".equals(type) ? debit : "CREDIT".equals(type) ? credit : null;
                return expected == null || !expected.equals(stringValue(account.get("accounting")))
                        || longValue(account.get("coa_id")) == null
                        || longValue(account.get("sob_id")) == null
                        || !Objects.equals(transactionCoaId, longValue(account.get("coa_id")))
                        || !Objects.equals(transactionSobId, longValue(account.get("sob_id")));
            });
            if (invalid) {
                throw new IllegalStateException("Cặp inv_accounting TRANSFER không hợp lệ: transaction="
                        + transactionId);
            }
        });
    }

    private Map<Long, BigDecimal> transactionAmountsByHeader(
            List<Map<String, Object>> pairs, Map<Long, BigDecimal> transactionAmounts
    ) {
        Map<Long, Long> headerByTransaction = pairs.stream().collect(
                java.util.stream.Collectors.toMap(
                        row -> requiredLong(row, "inv_transaction_id"),
                        row -> requiredLong(row, "header_id"), (left, right) -> left));
        Map<Long, BigDecimal> result = new LinkedHashMap<>();
        transactionAmounts.forEach((transactionId, amount) ->
                result.merge(headerByTransaction.get(transactionId), amount, BigDecimal::add));
        return result;
    }

    private void executeSyncPlan(
            RequestContext context, SyncPlan plan, Map<String, Object> params
    ) {
        String requester = Optional.ofNullable(context.getRequester()).orElse("system");
        Long companyId = context.getCompanyId();
        Instant now = Optional.ofNullable(context.getRequestTime()).orElse(Instant.now());

        batchUpdate("""
                UPDATE scm_inv_service.lot_master
                SET quantity=:quantity, available=:available, unit_cost=:unitCost,
                    total_amount=:totalAmount, status=:status,
                    update_by=:requester, modified_date=:auditTime,
                    version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id=:id
                """, plan.lotStates.stream().filter(state -> !state.isNew && state.dirty)
                .map(state -> state.parameters(companyId, requester, now)).toList());
        batchUpdate("""
                INSERT INTO scm_inv_service.lot_master
                    (id, company_id, create_by, update_by, create_date, modified_date,
                     status, version, code, trans_code, trans_type, type,
                     inv_header_id, inv_transaction_id, index, item_id, site_id,
                     warehouse_id, receiver_date, manufactured_at, expired_date, location_id,
                     location_type, quantity, available, unit, unit_cost,
                     total_amount, description)
                VALUES
                    (:id,:companyId,:requester,:requester,:auditTime,:auditTime,
                     :status,0,:code,:transCode,:transType,:type,
                     :invHeaderId,:invTransactionId,:lotIndex,:itemId,:siteId,
                     :warehouseId,:receiverDate,:manufacturedAt,:expiredDate,:locationId,
                     :locationType,:quantity,:available,:unit,:unitCost,
                     :totalAmount,:description)
                """, plan.lotStates.stream().filter(state -> state.isNew)
                .map(state -> state.parameters(companyId, requester, now)).toList());

        batchUpdate("""
                UPDATE scm_inv_service.item_warehouse
                SET status=1, available=:available, on_hand=:onHand,
                    allocated=:allocated, allocated_so=:allocatedSo,
                    allocated_gi=:allocatedGi, quantity_po=:quantityPo,
                    quantity_pp=:quantityPp, update_by=:requester,
                    modified_date=:auditTime, version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id=:id
                """, plan.warehouseStates.stream().filter(state -> !state.isNew && state.dirty)
                .map(state -> state.parameters(companyId, requester, now)).toList());
        batchUpdate("""
                INSERT INTO scm_inv_service.item_warehouse
                    (id,company_id,create_by,update_by,create_date,modified_date,
                     status,version,warehouse_id,location_id,location_type,site_id,
                     item_id,unit,available,on_hand,allocated,allocated_so,
                     allocated_gi,quantity_po,quantity_pp)
                VALUES
                    (:id,:companyId,:requester,:requester,:auditTime,:auditTime,
                     1,0,:warehouseId,:locationId,:locationType,:siteId,
                     :itemId,:unit,:available,:onHand,:allocated,:allocatedSo,
                     :allocatedGi,:quantityPo,:quantityPp)
                """, plan.warehouseStates.stream().filter(state -> state.isNew && state.dirty)
                .map(state -> state.parameters(companyId, requester, now)).toList());

        batchUpdate("""
                UPDATE scm_inv_service.item_site
                SET status=1, available=:available, last_cost=:lastCost,
                    average_cost=:averageCost, standard_cost=:standardCost,
                    update_by=:requester, modified_date=:auditTime,
                    version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id=:id
                """, plan.siteStates.stream().filter(state -> !state.isNew && state.dirty)
                .map(state -> state.parameters(companyId, requester, now)).toList());
        batchUpdate("""
                INSERT INTO scm_inv_service.item_site
                    (id,company_id,create_by,update_by,create_date,modified_date,
                     status,version,type,site_id,item_id,unit,available,last_cost,
                     average_cost,standard_cost,description)
                VALUES
                    (:id,:companyId,:requester,:requester,:auditTime,:auditTime,
                     1,0,:type,:siteId,:itemId,:unit,:available,:lastCost,
                     :averageCost,:standardCost,:description)
                """, plan.siteStates.stream().filter(state -> state.isNew && state.dirty)
                .map(state -> state.parameters(companyId, requester, now)).toList());

        insertSyncHistories(plan);

        batchUpdate("""
                UPDATE scm_inv_service.lot_transaction
                SET lot_id=:lotId, unit_cost=:unitCost,
                    unit_cost_at_time=:unitCost, status=1,
                    update_by=:requester, modified_date=NOW(),
                    version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id=:id
                """, plan.targetLotTransactionUpdates);
        batchUpdate("""
                UPDATE scm_inv_service.lot_transaction
                SET unit_cost=:unitCost, unit_cost_at_time=:unitCost, status=1,
                    update_by=:requester, modified_date=NOW(),
                    version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id=:id
                """, plan.sourceLotTransactionUpdates);

        List<MapSqlParameterSource> transactionUpdates = plan.transactionAmounts.entrySet().stream()
                .map(entry -> new MapSqlParameterSource()
                        .addValue("id", entry.getKey()).addValue("totalAmount", entry.getValue())
                        .addValue("unitCost", entry.getValue().divide(
                                plan.transactionQuantities.get(entry.getKey()),
                                MigrationConstants.DECIMAL_CONTEXT))
                        .addValue("companyId", companyId).addValue("requester", requester))
                .toList();
        batchUpdate("""
                UPDATE scm_inv_service.inv_transaction
                SET total_amount=:totalAmount, unit_cost=:unitCost,
                    status=1, update_by=:requester, modified_date=NOW(),
                    version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id=:id
                """, transactionUpdates);
        batchUpdate("""
                UPDATE scm_inv_service.inv_accounting
                SET amount=:totalAmount, status=1, update_by=:requester,
                    modified_date=NOW(), version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND inv_transaction_id=:id
                """, transactionUpdates.stream()
                .filter(row -> plan.postingTransactionIds.contains(
                        (Long) row.getValue("id"))).toList());
        List<MapSqlParameterSource> headerUpdates = plan.headerAmounts.entrySet().stream()
                .map(entry -> new MapSqlParameterSource()
                        .addValue("id", entry.getKey()).addValue("totalAmount", entry.getValue())
                        .addValue("companyId", companyId).addValue("requester", requester))
                .toList();
        batchUpdate("""
                UPDATE scm_inv_service.inv_header
                SET total_amount=:totalAmount, status=1, update_by=:requester,
                    modified_date=NOW(), version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND id=:id AND status IN (2,5)
                """, headerUpdates);
    }

    private void insertSyncHistories(SyncPlan plan) {
        batchUpdate("""
                INSERT INTO scm_inv_service.lot_history
                    (id,company_id,create_by,update_by,create_date,modified_date,
                     status,version,inv_header_id,inv_transaction_id,lot_id,item_id,
                     site_id,warehouse_id,location_id,location_type,trans_date,
                     trans_code,trans_type,week,action,command,type,description,
                     parent_id,parent_type,quantity,available,transaction_ref,unit,
                     unit_cost,total_amount,old_data)
                VALUES
                    (:id,:companyId,:requester,:requester,:auditTime,:auditTime,
                     1,0,:headerId,:transactionId,:lotId,:itemId,
                     :siteId,:warehouseId,:locationId,:locationType,:transDate,
                     :transCode,:transType,:week,:action,:command,:type,:description,
                     :parentId,:parentType,:quantity,:available,:transactionRef,:unit,
                     :unitCost,:totalAmount,:oldData)
                """, plan.lotHistoryInserts);
        batchUpdate("""
                INSERT INTO scm_inv_service.item_warehouse_history
                    (id,company_id,create_by,update_by,create_date,modified_date,
                     status,version,item_warehouse_id,location_type,warehouse_id,
                     location_id,site_id,item_id,inv_header_id,inv_transaction_id,
                     lot_transaction_id,trans_date,unit,quantity,available,on_hand,
                     allocated,allocated_so,allocated_gi,type,cancelled,week,action,
                     command,old_data)
                VALUES
                    (:id,:companyId,:requester,:requester,:auditTime,:auditTime,
                     1,0,:itemWarehouseId,:locationType,:warehouseId,
                     :locationId,:siteId,:itemId,:headerId,:transactionId,
                     :lotTransactionId,:transDate,:unit,:quantity,:available,:onHand,
                     :allocated,:allocatedSo,:allocatedGi,:type,false,:week,:action,
                     :command,:oldData)
                """, plan.warehouseHistoryInserts);
        batchUpdate("""
                INSERT INTO scm_inv_service.item_site_history
                    (id,company_id,create_by,update_by,create_date,modified_date,
                     status,version,item_site_id,type,site_id,item_id,inv_header_id,
                     transaction_ids,unit,quantity,available,last_cost,average_cost,
                     standard_cost,week,action,command,old_data)
                VALUES
                    (:id,:companyId,:requester,:requester,:auditTime,:auditTime,
                     1,0,:itemSiteId,:type,:siteId,:itemId,:headerId,
                     CAST(:transactionIds AS text),:unit,:quantity,:available,:lastCost,:averageCost,
                     :standardCost,:week,:action,:command,:oldData)
                """, plan.siteHistoryInserts);
    }

    private void validatePersistedSync(Map<String, Object> params, SyncPlan plan) {
        Map<String, Object> row = jdbcTemplate.queryForMap("""
                SELECT
                    COUNT(DISTINCT h.id) FILTER (WHERE h.status=1) AS approved_headers,
                    COUNT(DISTINCT it.id) FILTER (WHERE it.status=1) AS active_transactions,
                    COUNT(DISTINCT lt.id) FILTER
                        (WHERE lt.status=1 AND lt.lot_id>0) AS posted_lot_rows,
                    (SELECT COUNT(*) FROM scm_inv_service.lot_history
                     WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status=1)
                        AS lot_history_count,
                    (SELECT COUNT(*) FROM scm_inv_service.item_warehouse_history
                     WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status=1)
                        AS warehouse_history_count,
                    (SELECT COUNT(*) FROM scm_inv_service.item_site_history
                     WHERE company_id=:companyId AND inv_header_id IN (:headerIds) AND status=1)
                        AS site_history_count,
                    COUNT(*) FILTER (WHERE lt.status=1 AND
                        (lt.lot_id IS NULL OR lt.lot_id<=0 OR lt.quantity<=0)) AS invalid_lot_rows
                FROM scm_inv_service.inv_header h
                JOIN scm_inv_service.inv_transaction it
                  ON it.company_id=h.company_id AND it.inv_header_id=h.id
                JOIN scm_inv_service.lot_transaction lt
                  ON lt.company_id=it.company_id AND lt.inv_transaction_id=it.id
                WHERE h.company_id=:companyId AND h.id IN (:headerIds)
                """, params);
        long headerCount = plan.headerAmounts.size();
        long transactionCount = plan.transactionAmounts.size();
        long lotRowCount = plan.sourceLotTransactionUpdates.size()
                + plan.targetLotTransactionUpdates.size();
        if (Optional.ofNullable(longValue(row.get("approved_headers"))).orElse(0L) != headerCount
                || Optional.ofNullable(longValue(row.get("active_transactions"))).orElse(0L)
                    != transactionCount
                || Optional.ofNullable(longValue(row.get("posted_lot_rows"))).orElse(0L)
                    != lotRowCount
                || Optional.ofNullable(longValue(row.get("lot_history_count"))).orElse(0L)
                    != plan.lotHistoryInserts.size()
                || Optional.ofNullable(longValue(row.get("warehouse_history_count"))).orElse(0L)
                    != plan.warehouseHistoryInserts.size()
                || Optional.ofNullable(longValue(row.get("site_history_count"))).orElse(0L)
                    != plan.siteHistoryInserts.size()
                || Optional.ofNullable(longValue(row.get("invalid_lot_rows"))).orElse(0L) != 0L) {
            throw new IllegalStateException("Đối soát sau sync TRANSFER không khớp: " + row);
        }
        Map<String, Object> affectedParams = new HashMap<>(params);
        affectedParams.put("itemSiteIds", plan.siteStates.stream()
                .filter(state -> state.dirty).map(state -> state.id).toList());
        affectedParams.put("itemWarehouseIds", plan.warehouseStates.stream()
                .filter(state -> state.dirty).map(state -> state.id).toList());
        affectedParams.put("lotIds", plan.lotStates.stream()
                .filter(state -> state.dirty).map(state -> state.id).toList());
        Integer negativeMasters = jdbcTemplate.queryForObject("""
                SELECT
                    (SELECT COUNT(*) FROM scm_inv_service.item_site
                     WHERE company_id=:companyId AND id IN (:itemSiteIds) AND available<0)
                  + (SELECT COUNT(*) FROM scm_inv_service.item_warehouse
                     WHERE company_id=:companyId AND id IN (:itemWarehouseIds)
                       AND (available<0 OR on_hand<0))
                  + (SELECT COUNT(*) FROM scm_inv_service.lot_master
                     WHERE company_id=:companyId AND id IN (:lotIds)
                       AND (available<0 OR quantity<0))
                """, affectedParams, Integer.class);
        if (negativeMasters != null && negativeMasters > 0) {
            throw new IllegalStateException("Sync TRANSFER tạo tồn âm; toàn bộ transaction sẽ rollback");
        }
        Integer invalidMoney = jdbcTemplate.queryForObject("""
                SELECT
                    (SELECT COUNT(*)
                     FROM scm_inv_service.inv_header h
                     WHERE h.company_id=:companyId AND h.id IN (:headerIds)
                       AND h.total_amount IS DISTINCT FROM (
                           SELECT COALESCE(SUM(it.total_amount),0)
                           FROM scm_inv_service.inv_transaction it
                           WHERE it.company_id=h.company_id
                             AND it.inv_header_id=h.id AND it.status<>0))
                  + (SELECT COUNT(*) FROM (
                       SELECT it.id
                       FROM scm_inv_service.inv_transaction it
                       LEFT JOIN scm_inv_service.inv_accounting ia
                         ON ia.company_id=it.company_id
                        AND ia.inv_transaction_id=it.id AND ia.status<>0
                       WHERE it.company_id=:companyId
                         AND it.inv_header_id IN (:headerIds) AND it.status<>0
                       GROUP BY it.id,it.site_id,it.to_site_id,it.total_amount
                       HAVING (it.site_id=it.to_site_id AND COUNT(ia.id)<>0)
                           OR (it.site_id<>it.to_site_id AND (
                               COUNT(ia.id)<>2
                               OR COUNT(ia.id) FILTER (WHERE UPPER(ia.type)='DEBIT')<>1
                               OR COUNT(ia.id) FILTER (WHERE UPPER(ia.type)='CREDIT')<>1
                               OR MIN(ia.amount) IS DISTINCT FROM it.total_amount
                               OR MAX(ia.amount) IS DISTINCT FROM it.total_amount))
                     ) invalid_accounting)
                """, params, Integer.class);
        if (invalidMoney != null && invalidMoney > 0) {
            throw new IllegalStateException("Đối soát tiền hoặc cặp Nợ/Có sau sync TRANSFER bị lệch");
        }
    }

    private Map<String, Object> buildSyncPreview(
            List<Map<String, Object>> headers, SyncPlan plan
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("operation", MigrationConstants.MigrationMethod.SYNC);
        result.put("checkOnly", true);
        result.put("codes", headers.stream().map(row -> stringValue(row.get("code"))).toList());
        result.put("headerIds", new ArrayList<>(plan.headerAmounts.keySet()));
        result.put("transactionIds", new ArrayList<>(plan.transactionAmounts.keySet()));
        result.put("pairCount", plan.targetLotTransactionUpdates.size());
        result.put("createdTargetLotIds", plan.createdLotIds);
        result.put("lotHistoryRows", plan.lotHistoryInserts.size());
        result.put("itemWarehouseHistoryRows", plan.warehouseHistoryInserts.size());
        result.put("itemSiteHistoryRows", plan.siteHistoryInserts.size());
        result.put("headerAmounts", plan.headerAmounts);
        result.put("message", "TRANSFER sync validation completed; no data changed");
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rollback(
            RequestContext context,
            TransferRollbackRequest request
    ) {
        return rollbackTrial.run(context, request != null && Boolean.TRUE.equals(request.getCheck()),
                () -> executeRollback(context, request));
    }

    private Map<String, Object> executeRollback(RequestContext context, TransferRollbackRequest request) {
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
                SELECT id, code, transaction, status, canceled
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
                SELECT id, code, transaction, status, canceled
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
        acquireSharedStockLocks(context, params);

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

        validateLatestMovement(context, "item_site_history", "item_site_id", siteHistories, params);
        validateLatestMovement(context, "item_warehouse_history", "item_warehouse_id", warehouseHistories, params);
        validateLatestMovement(context, "lot_history", "lot_id", lotHistories, params);
        validateDownstreamLotReferences(context, lotHistories, params);
        validateDownstreamAllocations(context, warehouseHistories, params);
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

        deleteHistories(params);
        if (keepDocument) {
            prepareDocumentForReapproval(params);
        } else {
            deleteDocument(params);
        }

        restoreItemSites(sitePlans, companyId, context.getRequester());
        restoreItemWarehouses(warehousePlans, companyId, context.getRequester());
        restoreLots(lotPlans, companyId, context.getRequester());

        Map<String, Object> result = new LinkedHashMap<>(preview);
        result.put("checkOnly", false);
        result.put("status", "success");
        result.put("message", keepDocument
                ? "TRANSFER đã được hoàn tồn và đưa về nháp để phê duyệt lại"
                : "TRANSFER đã được hoàn tồn và xóa sạch chứng từ");
        return result;
    }

    private void validateRequest(TransferRollbackRequest request) {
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

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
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
    */
    private void validateLatestMovement(
            RequestContext context,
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
        List<Map<String, Object>> later = mdCatalog.enrichCatalogMaps(context, jdbcTemplate.queryForList("""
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
                       h.item_id, h.site_id, %s AS warehouse_id, %s AS location_id, %s AS lot_id, lot.code AS lot_code,
                       COUNT(*) OVER() AS total_later_movements
                FROM scm_inv_service.%s h
                JOIN rollback_boundary boundary ON boundary.parent_id=h.%s
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=h.company_id AND ih.id=h.inv_header_id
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
                lotId, parentColumn), queryParams));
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
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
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

    //*
     * Lớp chặn cuối cho các writer legacy/direct SQL không sinh history. Master
     * hiện tại phải đúng bằng trạng thái sau history cuối của batch TRANSFER;
     * nếu lệch thì tuyệt đối không được ghi đè bằng old_data.

    */
    private void validateDownstreamAllocations(
            RequestContext context,
            List<Map<String, Object>> warehouseHistories,
            Map<String, Object> params
    ) {
        Set<Long> warehouseIds = parentIds(warehouseHistories);
        Map<String, Object> queryParams = new HashMap<>(params);
        queryParams.put("parentIds", warehouseIds);
        List<Map<String, Object>> allocations = mdCatalog.enrichCatalogMaps(context, jdbcTemplate.queryForList("""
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
                       allocation.item_id, allocation.site_id, allocation.warehouse_id, allocation.location_id, ih.code AS inv_header_code, ih.transaction AS inv_header_transaction,
                       COUNT(*) OVER() AS total_allocations
                FROM scm_inv_service.item_warehouse_allocation allocation
                JOIN rollback_boundary boundary
                  ON boundary.item_warehouse_id=allocation.item_warehouse_id
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=allocation.company_id AND ih.id=allocation.header_id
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
                """, queryParams));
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
                OR master.total_amount IS DISTINCT FROM
                   (COALESCE(latest.available,0) * COALESCE(latest.unit_cost,0))
                """, """
                master.available AS current_available, latest.available AS expected_available,
                master.unit_cost AS current_unit_cost, latest.unit_cost AS expected_unit_cost,
                master.total_amount AS current_total_amount,
                (COALESCE(latest.available,0) * COALESCE(latest.unit_cost,0))
                    AS expected_total_amount
                """, params);
    }

    /**
     * Phiếu nháp/chờ duyệt có thể đã chọn lot nhưng chưa sinh history. Không
     * chặn case này sẽ để lot_transaction mồ côi khi rollback xóa lot đích mới.
     */
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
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
    */
    private void validateDownstreamLotReferences(
            RequestContext context,
            List<Map<String, Object>> lotHistories,
            Map<String, Object> params
    ) {
        Set<Long> lotIds = parentIds(lotHistories);
        Map<String, Object> queryParams = new HashMap<>(params);
        queryParams.put("lotIds", lotIds);
        List<Map<String, Object>> references = mdCatalog.enrichCatalogMaps(context, jdbcTemplate.queryForList("""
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
                       tx.item_id,tx.site_id,tx.warehouse_id,tx.location_id,
                       COUNT(*) OVER() AS total_references
                FROM scm_inv_service.lot_transaction tx
                JOIN rollback_boundary boundary ON boundary.lot_id=tx.lot_id
                LEFT JOIN scm_inv_service.inv_header ih
                  ON ih.company_id=tx.company_id AND ih.id=tx.inv_header_id
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id=tx.company_id AND lot.id=tx.lot_id
                WHERE tx.company_id=:companyId AND tx.lot_id IN (:lotIds)
                  AND tx.inv_header_id NOT IN (:headerIds) AND tx.status<>0
                  AND GREATEST(tx.create_date,COALESCE(tx.modified_date,tx.create_date))
                      > boundary.create_date
                ORDER BY tx.create_date, tx.id
                LIMIT 100
                """, queryParams));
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
            boolean createdByTransfer = (oldData.isEmpty() || Boolean.TRUE.equals(oldData.get("rebuildCreated")))
                    && !parentsWithOtherHistory.contains(parentId);
            if (oldData.isEmpty() && !createdByTransfer) {
                throw new IllegalStateException("History của master " + parentId
                        + " thiếu old_data; không thể hoàn nguyên an toàn");
            }
            BigDecimal reverseQuantity = rows.stream().map(row -> {
                BigDecimal quantity = decimalValue(row.get("quantity"));
                return MigrationConstants.Command.DECREASE.equalsIgnoreCase(stringValue(row.get("command")))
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
        // Migration tồn kho không can thiệp invoice_no, metadata hoặc đồng bộ GL.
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
        result.put("mode", MigrationConstants.RollbackMode.of(keepDocument));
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
        result.put("message", "TRANSFER rollback validation completed; no data changed");
        return result;
    }

    private List<Long> createdIds(Map<Long, RestoreSnapshot> plans) {
        return plans.values().stream().filter(RestoreSnapshot::createdByTransfer)
                .map(RestoreSnapshot::parentId).toList();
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
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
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
    */
    private void acquireSharedStockLocks(RequestContext context, Map<String, Object> params) {
        Long companyId = context.getCompanyId();
        List<Map<String, Object>> rows = mdCatalog.enrichCatalogMaps(context, jdbcTemplate.queryForList("""
                SELECT tx.item_id,tx.site_id,tx.warehouse_id,lot.code AS lot_code
                FROM scm_inv_service.lot_transaction tx
                LEFT JOIN scm_inv_service.lot_master lot
                  ON lot.company_id=tx.company_id AND lot.id=tx.lot_id
                WHERE tx.company_id=:companyId
                  AND tx.inv_header_id IN (:headerIds) AND tx.status<>0
                """, params));
        Set<String> keys = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            String itemCode = stringValue(row.get("item_code"));
            String siteCode = stringValue(row.get("site_code"));
            String warehouseCode = stringValue(row.get("warehouse_code"));
            String lotCode = stringValue(row.get("lot_code"));
            if (itemCode == null || siteCode == null || warehouseCode == null) {
                throw new IllegalStateException("Thiếu danh mục MD để khóa tồn TRANSFER.");
            }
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

    private Long requiredLong(Map<String, Object> row, String key) {
        Long value = longValue(row.get(key));
        if (value == null) throw new IllegalStateException("Thiếu " + key + " trong dữ liệu TRANSFER");
        return value;
    }

    private String requiredText(Map<String, Object> row, String key) {
        String value = stringValue(row.get(key));
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Thiếu " + key + " trong dữ liệu TRANSFER");
        }
        return value.trim();
    }

    private BigDecimal positiveDecimal(
            Map<String, Object> row, String key, Long transactionId
    ) {
        BigDecimal value = decimalOrNull(row.get(key));
        if (value == null || value.signum() <= 0) {
            throw new IllegalStateException(key + " phải >0 tại transaction=" + transactionId);
        }
        return value;
    }

    private BigDecimal nvl(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private Long normalizeLocation(Long locationId) {
        return locationId == null || locationId == 0L ? 0L : locationId;
    }

    private boolean equalsUnit(Object left, Object right) {
        String leftUnit = stringValue(left);
        String rightUnit = stringValue(right);
        return leftUnit != null && rightUnit != null
                && leftUnit.trim().equalsIgnoreCase(rightUnit.trim());
    }

    private String storageType(Object raw, Long locationId) {
        String value = stringValue(raw);
        return value == null || value.isBlank()
                ? locationId == null ? "warehouse" : "location"
                : value;
    }

    private String warehouseKey(
            Long siteId, Long warehouseId, Long locationId, Long itemId, String unit
    ) {
        return siteId + "#" + warehouseId + "#" + normalizeLocation(locationId)
                + "#" + itemId + "#" + unit.trim().toUpperCase(Locale.ROOT);
    }

    private String siteKey(Long siteId, Long itemId, String unit) {
        return siteId + "#" + itemId + "#" + unit.trim().toUpperCase(Locale.ROOT);
    }

    private Set<Long> values(List<Map<String, Object>> rows, String key) {
        return rows.stream().map(row -> longValue(row.get(key))).filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    private String migrationTargetLotCode(Long headerId, Long targetRowId) {
        return "MTR-" + headerId + "-" + targetRowId;
    }

    private void ensureTargetLotCodesAvailable(Long companyId, Set<String> codes) {
        if (codes.isEmpty()) return;
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM scm_inv_service.lot_master
                WHERE company_id=:companyId AND code IN (:codes)
                """, Map.of("companyId", companyId, "codes", codes), Integer.class);
        if (count != null && count > 0) {
            throw new IllegalStateException("Mã lot đích migration đã tồn tại trong batch: " + codes
                    + ". Phiếu có thể đã sync dở hoặc dữ liệu chưa rollback sạch.");
        }
    }

    private static Instant sourceInstant(Object value) {
        if (value instanceof Instant instant) return instant;
        if (value instanceof Date date) return date.toInstant();
        if (value == null) return null;
        throw new IllegalStateException("Ngày lô/giao dịch không có kiểu timestamp hợp lệ");
    }

    private Object movementDate(Map<String, Object> header) {
        Object value = header.get("trans_date");
        if (value == null) value = header.get("document_date");
        if (value == null) value = header.get("create_date");
        return value;
    }

    private String weekOf(Instant instant) {
        return String.valueOf(instant.atZone(ZoneId.of("Asia/Ho_Chi_Minh"))
                .get(WeekFields.ISO.weekOfWeekBasedYear()));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (Exception exception) {
            throw new IllegalStateException("Không serialize được snapshot migration", exception);
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static final class SyncPlan {
        private final List<LotSyncState> lotStates = new ArrayList<>();
        private final List<WarehouseSyncState> warehouseStates = new ArrayList<>();
        private final List<SiteSyncState> siteStates = new ArrayList<>();
        private final List<MapSqlParameterSource> lotHistoryInserts = new ArrayList<>();
        private final List<MapSqlParameterSource> warehouseHistoryInserts = new ArrayList<>();
        private final List<MapSqlParameterSource> siteHistoryInserts = new ArrayList<>();
        private final List<MapSqlParameterSource> targetLotTransactionUpdates = new ArrayList<>();
        private final List<MapSqlParameterSource> sourceLotTransactionUpdates = new ArrayList<>();
        private final Map<Long, BigDecimal> transactionAmounts = new LinkedHashMap<>();
        private final Map<Long, BigDecimal> transactionQuantities = new LinkedHashMap<>();
        private final Map<Long, BigDecimal> headerAmounts = new LinkedHashMap<>();
        private final Set<Long> postingTransactionIds = new LinkedHashSet<>();
        private final List<Long> createdLotIds = new ArrayList<>();
        private long sequence;

        private long nextSequence() {
            return ++sequence;
        }
    }

    private static final class LotSyncState {
        private Long id;
        private String code;
        private Integer status;
        private String transCode;
        private String transType;
        private String type;
        private Long invHeaderId;
        private Long invTransactionId;
        private Long index;
        private Long itemId;
        private Long siteId;
        private Long warehouseId;
        private Object receiverDate;
        private Object manufacturedAt;

        private Object expiredDate;
        private Long locationId;
        private String locationType;
        private BigDecimal quantity;
        private BigDecimal available;
        private String unit;
        private BigDecimal unitCost;
        private BigDecimal totalAmount;
        private String description;
        private boolean isNew;
        private boolean dirty;

        private static LotSyncState from(Map<String, Object> row) {
            LotSyncState state = new LotSyncState();
            state.id = number(row.get("id"));
            state.code = text(row.get("code"));
            state.status = intNumber(row.get("status"));
            state.transCode = text(row.get("trans_code"));
            state.transType = text(row.get("trans_type"));
            state.type = text(row.get("type"));
            state.invHeaderId = number(row.get("inv_header_id"));
            state.invTransactionId = number(row.get("inv_transaction_id"));
            state.index = number(row.get("index"));
            state.itemId = number(row.get("item_id"));
            state.siteId = number(row.get("site_id"));
            state.warehouseId = number(row.get("warehouse_id"));
            state.receiverDate = row.get("receiver_date");
            state.manufacturedAt = row.get("manufactured_at");
            state.expiredDate = row.get("expired_date");
            state.locationId = number(row.get("location_id"));
            state.locationType = text(row.get("location_type"));
            state.quantity = decimal(row.get("quantity"));
            state.available = decimal(row.get("available"));
            state.unit = text(row.get("unit"));
            state.unitCost = decimal(row.get("unit_cost"));
            state.totalAmount = decimal(row.get("total_amount"));
            state.description = text(row.get("description"));
            return state;
        }

        private static LotSyncState targetFrom(
                Long id, String code, LotSyncState source, Map<String, Object> pair,
                Long headerId, Long transactionId, BigDecimal quantity, BigDecimal amount
        ) {
            LotSyncState state = new LotSyncState();
            state.id = id;
            state.code = code;
            state.status = ApplicationConstants.STATUS_ACTIVE;
            state.transCode = text(pair.get("header_trans_code"));
            state.transType = text(pair.get("header_trans_type"));
            state.type = source.type;
            state.invHeaderId = headerId;
            state.invTransactionId = transactionId;
            state.index = source.index;
            state.itemId = number(pair.get("target_item_id"));
            state.siteId = number(pair.get("target_site_id"));
            state.warehouseId = number(pair.get("target_warehouse_id"));
            state.receiverDate = source.receiverDate;
            // Điều chuyển giữ ngày của lô nguồn, kể cả null; không áp lại cấu hình Item.
            state.manufacturedAt = source.manufacturedAt;
            state.expiredDate = source.expiredDate;
            state.locationId = number(pair.get("target_location_id"));
            state.locationType = text(pair.get("target_location_type"));
            if (state.locationType == null || state.locationType.isBlank()) {
                state.locationType = state.locationId == null ? "warehouse" : "location";
            }
            state.quantity = quantity;
            state.available = quantity;
            state.unit = text(pair.get("target_unit"));
            state.unitCost = source.unitCost;
            state.totalAmount = amount;
            state.description = "Target lot created by TRANSFER migration, pair="
                    + text(pair.get("ref_code"));
            state.isNew = true;
            state.dirty = true;
            return state;
        }

        private Map<String, Object> oldData() {
            Map<String, Object> old = new LinkedHashMap<>();
            old.put("available", available);
            old.put("unitCost", unitCost);
            old.put("totalAmount", totalAmount);
            old.put("invHeaderId", invHeaderId);
            old.put("invTransactionId", invTransactionId);
            return old;
        }

        private MapSqlParameterSource parameters(
                Long companyId, String requester, Instant auditTime
        ) {
            return new MapSqlParameterSource()
                    .addValue("id", id).addValue("companyId", companyId)
                    .addValue("requester", requester).addValue("auditTime", auditTime)
                    .addValue("status", status).addValue("code", code)
                    .addValue("transCode", transCode).addValue("transType", transType)
                    .addValue("type", type).addValue("invHeaderId", invHeaderId)
                    .addValue("invTransactionId", invTransactionId)
                    .addValue("lotIndex", index).addValue("itemId", itemId)
                    .addValue("siteId", siteId).addValue("warehouseId", warehouseId)
                    .addValue("receiverDate", receiverDate).addValue("expiredDate", expiredDate)
                    .addValue("manufacturedAt", manufacturedAt)
                    .addValue("locationId", locationId).addValue("locationType", locationType)
                    .addValue("quantity", quantity).addValue("available", available)
                    .addValue("unit", unit).addValue("unitCost", unitCost)
                    .addValue("totalAmount", totalAmount).addValue("description", description);
        }
    }

    private static final class WarehouseSyncState {
        private Long id;
        private Long itemId;
        private Long siteId;
        private Long warehouseId;
        private Long locationId;
        private String locationType;
        private String unit;
        private BigDecimal available;
        private BigDecimal onHand;
        private BigDecimal allocated;
        private BigDecimal allocatedSo;
        private BigDecimal allocatedGi;
        private BigDecimal quantityPo;
        private BigDecimal quantityPp;
        private boolean isNew;
        private boolean dirty;

        private static WarehouseSyncState from(Map<String, Object> row) {
            WarehouseSyncState state = new WarehouseSyncState();
            state.id = number(row.get("id"));
            state.itemId = number(row.get("item_id"));
            state.siteId = number(row.get("site_id"));
            state.warehouseId = number(row.get("warehouse_id"));
            state.locationId = number(row.get("location_id"));
            state.locationType = text(row.get("location_type"));
            state.unit = text(row.get("unit"));
            state.available = decimal(row.get("available"));
            state.onHand = decimal(row.get("on_hand"));
            state.allocated = decimal(row.get("allocated"));
            state.allocatedSo = decimal(row.get("allocated_so"));
            state.allocatedGi = decimal(row.get("allocated_gi"));
            state.quantityPo = decimal(row.get("quantity_po"));
            state.quantityPp = decimal(row.get("quantity_pp"));
            return state;
        }

        private static WarehouseSyncState create(
                Long id, Long itemId, Long siteId, Long warehouseId, Long locationId,
                String locationType, String unit
        ) {
            WarehouseSyncState state = new WarehouseSyncState();
            state.id = id;
            state.itemId = itemId;
            state.siteId = siteId;
            state.warehouseId = warehouseId;
            state.locationId = locationId;
            state.locationType = locationType;
            state.unit = unit;
            state.available = BigDecimal.ZERO;
            state.onHand = BigDecimal.ZERO;
            state.allocated = BigDecimal.ZERO;
            state.allocatedSo = BigDecimal.ZERO;
            state.allocatedGi = BigDecimal.ZERO;
            state.quantityPo = BigDecimal.ZERO;
            state.quantityPp = BigDecimal.ZERO;
            state.isNew = true;
            return state;
        }

        private String key() {
            return siteId + "#" + warehouseId + "#" + (locationId == null ? 0L : locationId)
                    + "#" + itemId + "#" + unit.trim().toUpperCase(Locale.ROOT);
        }

        private Map<String, Object> oldData() {
            if (isNew && !dirty) return Map.of();
            Map<String, Object> old = new LinkedHashMap<>();
            old.put("available", available);
            old.put("onHand", onHand);
            old.put("allocated", allocated);
            old.put("allocatedSo", allocatedSo);
            old.put("allocatedGi", allocatedGi);
            old.put("quantityPo", quantityPo);
            old.put("quantityPp", quantityPp);
            return isNew ? Map.of() : old;
        }

        private MapSqlParameterSource parameters(
                Long companyId, String requester, Instant auditTime
        ) {
            return new MapSqlParameterSource().addValue("id", id)
                    .addValue("companyId", companyId).addValue("requester", requester)
                    .addValue("auditTime", auditTime).addValue("itemId", itemId)
                    .addValue("siteId", siteId).addValue("warehouseId", warehouseId)
                    .addValue("locationId", locationId).addValue("locationType", locationType)
                    .addValue("unit", unit).addValue("available", available)
                    .addValue("onHand", onHand).addValue("allocated", allocated)
                    .addValue("allocatedSo", allocatedSo).addValue("allocatedGi", allocatedGi)
                    .addValue("quantityPo", quantityPo).addValue("quantityPp", quantityPp);
        }
    }

    private static final class SiteSyncState {
        private Long id;
        private String type;
        private Long siteId;
        private Long itemId;
        private String unit;
        private BigDecimal available;
        private BigDecimal lastCost;
        private BigDecimal averageCost;
        private BigDecimal standardCost;
        private String description;
        private boolean isNew;
        private boolean dirty;

        private static SiteSyncState from(Map<String, Object> row) {
            SiteSyncState state = new SiteSyncState();
            state.id = number(row.get("id"));
            state.type = text(row.get("type"));
            state.siteId = number(row.get("site_id"));
            state.itemId = number(row.get("item_id"));
            state.unit = text(row.get("unit"));
            state.available = decimal(row.get("available"));
            state.lastCost = decimalNullable(row.get("last_cost"));
            state.averageCost = decimalNullable(row.get("average_cost"));
            state.standardCost = decimalNullable(row.get("standard_cost"));
            state.description = text(row.get("description"));
            return state;
        }

        private static SiteSyncState create(
                Long id, Long siteId, Long itemId, String unit
        ) {
            SiteSyncState state = new SiteSyncState();
            state.id = id;
            state.type = "available";
            state.siteId = siteId;
            state.itemId = itemId;
            state.unit = unit;
            state.available = BigDecimal.ZERO;
            state.averageCost = BigDecimal.ZERO;
            state.standardCost = BigDecimal.ZERO;
            state.description = "Created by TRANSFER migration sync";
            state.isNew = true;
            return state;
        }

        private String key() {
            return siteId + "#" + itemId + "#" + unit.trim().toUpperCase(Locale.ROOT);
        }

        private Map<String, Object> oldData() {
            if (isNew) return Map.of();
            Map<String, Object> old = new LinkedHashMap<>();
            old.put("available", available);
            old.put("lastCost", lastCost);
            old.put("averageCost", averageCost);
            old.put("standardCost", standardCost);
            return old;
        }

        private MapSqlParameterSource parameters(
                Long companyId, String requester, Instant auditTime
        ) {
            return new MapSqlParameterSource().addValue("id", id)
                    .addValue("companyId", companyId).addValue("requester", requester)
                    .addValue("auditTime", auditTime).addValue("type", type)
                    .addValue("siteId", siteId).addValue("itemId", itemId)
                    .addValue("unit", unit).addValue("available", available)
                    .addValue("lastCost", lastCost).addValue("averageCost", averageCost)
                    .addValue("standardCost", standardCost).addValue("description", description);
        }
    }

    private static final class TransactionTransferAccumulator {
        private final Long transactionId;
        private final Long headerId;
        private final Long itemId;
        private final String unit;
        private final Long sourceSiteId;
        private final Long targetSiteId;
        private final String pricingMethod;
        private final BigDecimal standardCost;
        private BigDecimal quantity = BigDecimal.ZERO;
        private BigDecimal amount = BigDecimal.ZERO;

        private TransactionTransferAccumulator(
                Long transactionId, Long headerId, Long itemId, String unit,
                Long sourceSiteId, Long targetSiteId, String pricingMethod,
                BigDecimal standardCost
        ) {
            this.transactionId = transactionId;
            this.headerId = headerId;
            this.itemId = itemId;
            this.unit = unit;
            this.sourceSiteId = sourceSiteId;
            this.targetSiteId = targetSiteId;
            this.pricingMethod = pricingMethod;
            this.standardCost = standardCost;
        }

        private void add(BigDecimal addedQuantity, BigDecimal unitCost) {
            quantity = quantity.add(addedQuantity);
            amount = amount.add(addedQuantity.multiply(
                    unitCost == null ? BigDecimal.ZERO : unitCost));
        }
    }

    private static Long number(Object value) {
        if (value instanceof Number number) return number.longValue();
        if (value == null) return null;
        try { return Long.valueOf(value.toString()); }
        catch (NumberFormatException ignored) { return null; }
    }

    private static Integer intNumber(Object value) {
        if (value instanceof Number number) return number.intValue();
        if (value == null) return null;
        try { return Integer.valueOf(value.toString()); }
        catch (NumberFormatException ignored) { return null; }
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static BigDecimal decimal(Object value) {
        BigDecimal result = decimalNullable(value);
        return result == null ? BigDecimal.ZERO : result;
    }

    private static BigDecimal decimalNullable(Object value) {
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof Number number) return new BigDecimal(number.toString());
        if (value == null) return null;
        try { return new BigDecimal(value.toString()); }
        catch (NumberFormatException ignored) { return null; }
    }

    record RestoreSnapshot(
            Long parentId,
            Map<String, Object> oldData,
            BigDecimal reverseQuantity,
            boolean createdByTransfer,
            int historyRows
    ) { }
}
