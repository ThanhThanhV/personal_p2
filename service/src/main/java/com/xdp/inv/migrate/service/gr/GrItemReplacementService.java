package com.xdp.inv.migrate.service.gr;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.constant.MigrationConstants;
import com.xdp.inv.migrate.dto.gr.GrReplaceItemsRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.grpo.GrPoMigrationReferenceSupport;
import com.xdp.inv.migrate.service.inventory.InventoryResyncErrors;
import com.xdp.inv.migrate.service.inventory.InventoryResyncLockService;
import com.xdp.inv.migrate.service.inventory.InventoryResyncReplayService;
import com.xdp.inv.migrate.service.inventory.InventoryResyncScope;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.migrate.service.support.MigrationPricingSupport;
import com.xdp.inv.serial.support.SerialPolicySnapshot;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.support.ItemExchangeConversionEngine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Sửa định danh hàng ở nguồn GR, rồi dựng lại cả hàng cũ/mới; không cập nhật trực tiếp số dư tồn. */
@Service
@RequiredArgsConstructor
public class GrItemReplacementService {
    private static final TypeReference<Map<String, Object>> DATA_TYPE = new TypeReference<>() { };
    private static final String AUDIT_KEY = "migrationItemReplacements";
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final RedisLockService locks;
    private final InventoryResyncLockService stockLocks;
    private final InventoryResyncReplayService replay;
    private final GrItemReplacementGuard guard;
    private final GrPoMigrationReferenceSupport po;
    private final AccountUsageValidator accounts;
    private final HistoricalStockValidator historicalStock;
    private final MdInventoryCatalog mdCatalog;

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> replace(RequestContext context, GrReplaceItemsRequest request) {
        validateRequest(context, request);
        try {
            return execute(context, request);
        } catch (InventoryWorkspaceValidationException exception) {
            InventoryWorkspaceValidationException failure = InventoryResyncErrors.from(exception.getReport(),
                    GrItemReplacementErrors.PREFIX);
            failure.initCause(exception);
            throw failure;
        } catch (DataAccessException exception) {
            InventoryWorkspaceValidationException failure = GrItemReplacementErrors.failure(context, "inventory",
                    "database_failed", Map.of("header_code", request.getCode()));
            failure.initCause(exception);
            throw failure;
        }
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    private Map<String, Object> execute(RequestContext context, GrReplaceItemsRequest request) {
        boolean check = !Boolean.FALSE.equals(request.getCheck());
        String code = request.getCode().trim();
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("companyId", context.getCompanyId());
        params.put("code", code);
        params.put("requester", context.getRequester());
        // Cùng thứ tự migration/ref lock với GR-PO resync/rollback, trước header/item/stock.
        locks.acquireItemLocksUntilTransactionCompletion(List.of(
                RedisLockService.LockKeyBuilder.grPoMigration(context.getCompanyId())));
        po.lock(context);
        Map<String, Object> header = header(context, params);
        Long headerId = id(header.get("id"));
        params.put("headerId", headerId);
        locks.acquireItemLocksUntilTransactionCompletion(List.of(
                RedisLockService.LockKeyBuilder.invHeader(context.getCompanyId(), headerId)));
        header = header(context, params);
        validateHeader(context, header, request, check);
        List<Long> transactionIds = request.getItems().stream().map(GrReplaceItemsRequest.Row::transactionId).toList();
        params.put("transactionIds", transactionIds);
        List<Map<String, Object>> source = source(params);
        if (source.size() != transactionIds.size()) {
            throw GrItemReplacementErrors.failure(context, "inv_transaction", "line_missing",
                    Map.of("header_code", code));
        }
        Set<String> newCodes = new LinkedHashSet<>();
        request.getItems().forEach(row -> newCodes.add(normalize(row.newItemCode())));
        Map<String, Object> itemParams = new LinkedHashMap<>(params);
        itemParams.put("newCodes", newCodes);
        List<Map<String, Object>> newItems = jdbc.queryForList("""
                SELECT i.*,c.account_id replacement_debit FROM scm_inv_service.item i
                LEFT JOIN scm_inv_service.category c ON c.company_id=i.company_id AND c.id=i.goods_group_id
                  AND c.type='goods-group' AND c.status=1
                WHERE i.company_id=:companyId AND UPPER(i.code) IN (:newCodes) ORDER BY i.id
                """, itemParams);
        Map<Long, String> itemCodes = new LinkedHashMap<>();
        for (Map<String, Object> row : source) {
            itemCodes.put(id(row.get("item_id")), text(row.get("item_code")));
        }
        for (Map<String, Object> row : newItems) {
            itemCodes.put(id(row.get("id")), text(row.get("code")));
        }
        stockLocks.acquire(context, itemCodes);
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:companyId)", params);
        // Giữ khóa nguồn tới commit, đọc lại version và cấu hình sau khi đã giữ khóa Item.
        jdbc.queryForList("SELECT id FROM scm_inv_service.inv_header WHERE company_id=:companyId"
                + " AND id=:headerId FOR UPDATE", params);
        header = header(context, params);
        validateHeader(context, header, request, check);
        jdbc.queryForList("SELECT id FROM scm_inv_service.inv_transaction WHERE company_id=:companyId"
                + " AND id IN (:transactionIds) ORDER BY id FOR UPDATE", params);
        source = source(params);
        if (source.size() != transactionIds.size()) {
            throw GrItemReplacementErrors.failure(context, "inv_transaction", "line_missing", Map.of("header_code", code));
        }
        newItems = jdbc.queryForList("""
                SELECT i.*,c.account_id replacement_debit FROM scm_inv_service.item i
                LEFT JOIN scm_inv_service.category c ON c.company_id=i.company_id AND c.id=i.goods_group_id
                  AND c.type='goods-group' AND c.status=1
                WHERE i.company_id=:companyId AND UPPER(i.code) IN (:newCodes) ORDER BY i.id FOR SHARE OF i
                """, itemParams);
        Map<String, Map<String, Object>> itemsByCode = new LinkedHashMap<>();
        for (Map<String, Object> item : newItems) {
            if (itemsByCode.putIfAbsent(normalize(text(item.get("code"))), item) != null) {
                throw GrItemReplacementErrors.failure(context, "item", "item_invalid", item);
            }
        }
        Map<Long, Map<String, Object>> rowsById = new HashMap<>();
        Set<Long> oldLots = new LinkedHashSet<>();
        for (Map<String, Object> row : source) {
            rowsById.put(id(row.get("id")), row);
            if (id(row.get("lot_id")) != null && id(row.get("lot_id")) > 0) {
                oldLots.add(id(row.get("lot_id")));
            }
        }
        params.put("oldLotIds", InventoryResyncScope.bindIds(oldLots));
        guard.validate(context, params);
        List<Long> newIds = newItems.stream().map(item -> id(item.get("id"))).toList();
        Map<String, Object> exchangeParams = Map.of("companyId", context.getCompanyId(),
                "itemIds", InventoryResyncScope.bindIds(newIds));
        Map<Long, List<ItemExchangeDTO>> exchanges = new HashMap<>();
        for (Map<String, Object> exchange : jdbc.queryForList("""
                SELECT id,item_id,from_unit,to_unit,rate,whole_quantity_only,status FROM scm_inv_service.item_exchange
                WHERE company_id=:companyId AND item_id = ANY(CAST(:itemIds AS bigint[])) AND status=1 ORDER BY id
                """, exchangeParams)) {
            ItemExchangeDTO dto = ItemExchangeDTO.builder().id(id(exchange.get("id")))
                    .itemId(id(exchange.get("item_id"))).fromUnit(text(exchange.get("from_unit")))
                    .toUnit(text(exchange.get("to_unit"))).rate(decimal(exchange.get("rate")))
                    .wholeQuantityOnly(Boolean.TRUE.equals(exchange.get("whole_quantity_only"))).status(1).build();
            exchanges.computeIfAbsent(dto.getItemId(), ignored -> new ArrayList<>()).add(dto);
        }
        validateAccounting(context, params);
        boolean fromPo = MigrationConstants.TransactionType.GR_PO.equals(header.get("trans_type"))
                || MigrationConstants.Application.PO_SERVICE.equals(header.get("application"));
        Map<Long, Map<String, Object>> poLines = fromPo ? poLines(context, code) : Map.of();
        List<MapSqlParameterSource> changes = new ArrayList<>();
        List<Map<String, Object>> details = new ArrayList<>();
        Set<String> accountCodes = new LinkedHashSet<>();
        Instant transactionDate = instant(header.get("trans_date"));
        Instant now = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
        for (GrReplaceItemsRequest.Row requested : request.getItems()) {
            Map<String, Object> old = rowsById.get(requested.transactionId());
            Map<String, Object> target = itemsByCode.get(normalize(requested.newItemCode()));
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("header_code", code);
            detail.put("transactionId", requested.transactionId());
            detail.put("trans_date", header.get("trans_date"));
            detail.put("item_code", old == null ? requested.expectedItemCode() : old.get("item_code"));
            detail.put("item_name", old == null ? null : old.get("item_name"));
            detail.put("newItemCode", requested.newItemCode());
            if (old == null || target == null) {
                detail.put("requestedItemCode", requested.newItemCode());
                throw GrItemReplacementErrors.failure(context, "item / inv_transaction", "item_invalid", detail);
            }
            detail.put("item_code", old.get("item_code"));
            detail.put("item_name", old.get("item_name"));
            detail.put("newItemCode", target.get("code"));
            detail.put("newItemName", target.get("name"));
            detail.put("expectedVersion", old.get("version"));
            detail.put("oldLotId", old.get("lot_id"));
            detail.put("lot_code", old.get("lot_code"));
            if (!Objects.equals(normalize(text(old.get("item_code"))), normalize(requested.expectedItemCode()))
                    || Objects.equals(old.get("item_id"), target.get("id"))
                    || requested.expectedVersion() != null && !Objects.equals(requested.expectedVersion(), id(old.get("version")))
                    || !check && requested.expectedVersion() == null) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction", "stale", detail);
            }
            if (id(old.get("lot_id")) == null || id(old.get("lot_id")) <= 0
                    || ((Number) old.get("lot_count")).intValue() > 1
                    || !Boolean.TRUE.equals(old.get("lot_matches")) || !Objects.equals(1L, id(old.get("status")))) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction / lot_transaction", "lot_source", detail);
            }
            if (Boolean.TRUE.equals(old.get("use_manual_lot")) || old.get("selected_lot_catalog_id") != null
                    || old.get("master_lot_catalog_id") != null || "MANUAL".equals(old.get("master_lot_type"))
                    || Boolean.TRUE.equals(target.get("use_manual_lot"))
                    || Boolean.TRUE.equals(old.get("serial_required")) || Boolean.TRUE.equals(target.get("serial_required"))
                    || Boolean.TRUE.equals(target.get("serial_supplier_required"))) {
                throw GrItemReplacementErrors.failure(context, "item / inv_transaction", "manual_serial", detail);
            }
            if (!Objects.equals(1L, id(target.get("status"))) || !Boolean.TRUE.equals(target.get("stock"))
                    || !ApplicationConstants.PricingMethod.isSupported(text(target.get("pricing_method")))
                    || text(target.get("replacement_debit")) == null || text(target.get("replacement_debit")).isBlank()) {
                throw GrItemReplacementErrors.failure(context, "item / category", "item_invalid", detail);
            }
            if (fromPo) {
                Map<String, Object> poLine = poLines.get(requested.transactionId());
                if (poLine == null || !Objects.equals(id(poLine.get("source_item_id")), id(target.get("id")))
                        || !equal(poLine.get("source_quantity"), old.get("quantity"))
                        || !equal(poLine.get("source_total_amount"), old.get("total_amount"))
                        || !equal(poLine.get("source_unit_cost"), old.get("unit_cost"))
                            && !equal(poLine.get("source_final_unit_cost"), old.get("unit_cost"))
                        || !Objects.equals(instant(poLine.get("source_receipt_date")), transactionDate)
                        || !Objects.equals(id(poLine.get("source_site_id")), id(old.get("site_id")))
                        || !Objects.equals(id(poLine.get("source_warehouse_id")), id(old.get("warehouse_id")))
                        || !Objects.equals(normalize(text(poLine.get("source_unit"))), normalize(text(old.get("unit"))))) {
                    throw GrItemReplacementErrors.failure(context, "PO gr_transaction / inv_transaction", "po_source", detail);
                }
            } else if (old.get("ref_id") != null || text(old.get("ref_header_code")) != null
                    || old.get("prd_ord_id") != null) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction", "external_source", detail);
            }
            BigDecimal quantity = decimal(old.get("quantity"));
            BigDecimal total = decimal(old.get("total_amount"));
            BigDecimal unitCost = decimal(old.get("unit_cost"));
            if (quantity == null || quantity.signum() <= 0 || unitCost == null || unitCost.signum() < 0
                    || total == null || total.signum() < 0
                    || quantity.multiply(unitCost).setScale(6, RoundingMode.HALF_UP).compareTo(total) != 0) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction", "amount", detail);
            }
            ItemDTO item = item(target, exchanges.getOrDefault(id(target.get("id")), List.of()));
            InvTransactionDTO line = InvTransactionDTO.builder().id(requested.transactionId()).itemId(item.getId())
                    .itemCode(item.getCode()).itemName(item.getName())
                    .quantity(quantity).unit(text(old.get("unit")))
                    .manufacturedAt(requested.manufacturedAt() == null ? instant(old.get("manufactured_at")) : requested.manufacturedAt())
                    .expiredAt(requested.expiredAt()).build();
            Map<String, Object> data = data(context, old, detail);
            if (data.get(SerialPolicySnapshot.DATA_KEY) instanceof Map<?, ?> serial
                    && Boolean.TRUE.equals(serial.get("required"))) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction.data", "manual_serial", detail);
            }
            BigDecimal baseQuantity;
            BigDecimal standardCost;
            try {
                baseQuantity = ItemExchangeConversionEngine.convert(item.getCode(), line.getUnit(), item.getUnit(), quantity, item);
                ReceiptExpiryPolicy.capture(line, null, item, transactionDate);
                ReceiptExpiryPolicy.validateDates(line, transactionDate, now);
                ReceiptExpiryPolicy.freeze(line);
                standardCost = MigrationPricingSupport.valuationUnitCost(item.getPricingMethod(),
                        item.getStandardCost(), unitCost, item.getId());
            } catch (BusinessException exception) {
                detail.put("message", MessageContext.getMessage(exception.getMessage(), exception.getArgs()));
                throw GrItemReplacementErrors.details(context, "item_exchange / inv_transaction", "policy", List.of(detail));
            }
            if (baseQuantity.stripTrailingZeros().scale() > 12) {
                throw GrItemReplacementErrors.failure(context, "item_exchange", "conversion_precision", detail);
            }
            data.remove(ReceiptExpiryPolicy.KEY);
            data.putAll(line.getData());
            data.put(SerialPolicySnapshot.DATA_KEY, Map.of("version", SerialPolicySnapshot.CURRENT_VERSION,
                    "required", false, "sourceType", ApplicationConstants.SerialSourceType.SYSTEM.getValue(), "frozen", true));
            Map<String, Object> audit = new LinkedHashMap<>(detail);
            audit.put("reason", request.getReason().trim());
            audit.put("requester", context.getRequester());
            audit.put("at", now.toString());
            List<Object> history = new ArrayList<>();
            if (data.get(AUDIT_KEY) instanceof List<?> previous) {
                history.addAll(previous);
            }
            history.add(audit);
            data.put(AUDIT_KEY, history);
            Long lotId = SnowflakeId.getInstance().nextId();
            String debit = text(target.get("replacement_debit")).trim();
            accountCodes.add(debit);
            accountCodes.add(text(old.get("credit")));
            changes.add(new MapSqlParameterSource().addValues(params)
                    .addValue("id", requested.transactionId()).addValue("oldItemId", old.get("item_id"))
                    .addValue("expectedVersion", old.get("version")).addValue("itemId", item.getId())
                    .addValue("lotId", lotId).addValue("lotTransactionId", SnowflakeId.getInstance().nextId())
                    .addValue("quantity", quantity).addValue("baseQuantity", baseQuantity).addValue("unit", item.getUnit())
                    .addValue("unitCost", total.divide(baseQuantity, MigrationConstants.DECIMAL_CONTEXT))
                    .addValue("standardCost", ApplicationConstants.PricingMethod.isStandardCost(item.getPricingMethod())
                            ? standardCost : null)
                    .addValue("pricingMethod", item.getPricingMethod()).addValue("debit", debit)
                    .addValue("manufacturedAt", timestamp(line.getManufacturedAt())).addValue("expiredAt", timestamp(line.getExpiredAt()))
                    .addValue("data", json(context, data, detail)));
            detail.put("newLotId", lotId);
            detail.put("baseQuantity", baseQuantity);
            detail.put("baseUnit", item.getUnit());
            detail.put("newDebit", debit);
            details.add(detail);
        }
        try {
            accounts.validateCodes(context, accountCodes, "GR_ITEM_REPLACEMENT");
        } catch (BusinessException exception) {
            Map<String, Object> detail = new LinkedHashMap<>(details.getFirst());
            detail.put("message", MessageContext.getMessage(exception.getMessage(), exception.getArgs()));
            throw GrItemReplacementErrors.details(context, "category / inv_accounting", "accounting", List.of(detail));
        }
        List<Long> affectedItems = new ArrayList<>(itemCodes.keySet());
        params.put("affectedItemIds", InventoryResyncScope.bindIds(affectedItems));
        params.put("fromDate", timestamp(transactionDate));
        Runnable stageChanges = () -> {
            stage(context, params, changes);
            validateHistoricalStock(context, params, affectedItems);
        };
        Map<String, Object> calculation = replay.replayRollback(context, affectedItems, true, stageChanges);
        if (!check) {
            calculation = replay.replayRollback(context, affectedItems, false, stageChanges);
            if (fromPo) {
                try {
                    po.refreshUsage(context, Set.of(headerId));
                    po.reportAfterCommit(context, List.of(code), true);
                } catch (RuntimeException exception) {
                    throw poFailure(context, code, exception);
                }
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", code);
        result.put("checkOnly", check);
        result.put("expectedVersion", header.get("version"));
        result.put("changedTransactions", details);
        result.put("replayAllPeriods", true);
        result.put("inventoryReplay", calculation);
        result.put("message", MessageContext.getMessage(GrItemReplacementErrors.PREFIX + (check ? ".checked" : ".completed")));
        return result;
    }
    */
    private Map<String, Object> execute(RequestContext context, GrReplaceItemsRequest request) {
        boolean check = !Boolean.FALSE.equals(request.getCheck());
        String code = request.getCode().trim();
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("companyId", context.getCompanyId());
        params.put("code", code);
        params.put("requester", context.getRequester());
        // Cùng thứ tự migration/ref lock với GR-PO resync/rollback, trước header/item/stock.
        locks.acquireItemLocksUntilTransactionCompletion(List.of(
                RedisLockService.LockKeyBuilder.grPoMigration(context.getCompanyId())));
        po.lock(context);
        Map<String, Object> header = header(context, params);
        Long headerId = id(header.get("id"));
        params.put("headerId", headerId);
        locks.acquireItemLocksUntilTransactionCompletion(List.of(
                RedisLockService.LockKeyBuilder.invHeader(context.getCompanyId(), headerId)));
        header = header(context, params);
        validateHeader(context, header, request, check);
        List<Long> transactionIds = request.getItems().stream().map(GrReplaceItemsRequest.Row::transactionId).toList();
        params.put("transactionIds", transactionIds);
        List<Map<String, Object>> source = source(context, params);
        if (source.size() != transactionIds.size()) {
            throw GrItemReplacementErrors.failure(context, "inv_transaction", "line_missing",
                    Map.of("header_code", code));
        }
        Set<String> newCodes = new LinkedHashSet<>();
        request.getItems().forEach(row -> newCodes.add(normalize(row.newItemCode())));
        Map<String, ItemDTO> targetCatalog = mdCatalog.itemsByCodes(context, newCodes, true);
        List<Map<String, Object>> newItems = mdCatalog.itemConfigurations(targetCatalog.values());
        Map<Long, String> itemCodes = new LinkedHashMap<>();
        for (Map<String, Object> row : source) {
            itemCodes.put(id(row.get("item_id")), text(row.get("item_code")));
        }
        for (Map<String, Object> row : newItems) {
            itemCodes.put(id(row.get("id")), text(row.get("code")));
        }
        stockLocks.acquire(context, itemCodes);
        jdbc.queryForList("SELECT pg_advisory_xact_lock(:companyId)", params);
        // Giữ khóa nguồn tới commit; nạp lại cấu hình MD theo batch sau khóa tồn trước khi lập kế hoạch.
        jdbc.queryForList("SELECT id FROM scm_inv_service.inv_header WHERE company_id=:companyId"
                + " AND id=:headerId FOR UPDATE", params);
        header = header(context, params);
        validateHeader(context, header, request, check);
        jdbc.queryForList("SELECT id FROM scm_inv_service.inv_transaction WHERE company_id=:companyId"
                + " AND id IN (:transactionIds) ORDER BY id FOR UPDATE", params);
        source = source(context, params);
        if (source.size() != transactionIds.size()) {
            throw GrItemReplacementErrors.failure(context, "inv_transaction", "line_missing", Map.of("header_code", code));
        }
        targetCatalog = mdCatalog.itemsByCodes(context, newCodes, true);
        mdCatalog.loadExchanges(context, targetCatalog.values());
        newItems = mdCatalog.itemConfigurations(targetCatalog.values());
        Set<Long> groupIds = new LinkedHashSet<>();
        for (ItemDTO target : targetCatalog.values()) {
            if (target.getGoodsGroupId() != null) {
                groupIds.add(target.getGoodsGroupId());
            }
        }
        Map<Long, CategoryDetailsDTO> groups = mdCatalog.categoriesByIds(context, groupIds);
        for (Map<String, Object> target : newItems) {
            CategoryDetailsDTO group = groups.get(id(target.get("goods_group_id")));
            String debit = group != null && "goods-group".equals(group.getType())
                    && Integer.valueOf(1).equals(group.getStatus()) && group.getInfo() != null
                    ? group.getInfo().getAccountId() : null;
            target.put("replacement_debit", debit);
        }
        Map<String, Map<String, Object>> itemsByCode = new LinkedHashMap<>();
        for (Map<String, Object> item : newItems) {
            if (itemsByCode.putIfAbsent(normalize(text(item.get("code"))), item) != null) {
                throw GrItemReplacementErrors.failure(context, "item", "item_invalid", item);
            }
        }
        Map<Long, Map<String, Object>> rowsById = new HashMap<>();
        Set<Long> oldLots = new LinkedHashSet<>();
        for (Map<String, Object> row : source) {
            rowsById.put(id(row.get("id")), row);
            if (id(row.get("lot_id")) != null && id(row.get("lot_id")) > 0) {
                oldLots.add(id(row.get("lot_id")));
            }
        }
        params.put("oldLotIds", InventoryResyncScope.bindIds(oldLots));
        guard.validate(context, params);
        Map<Long, List<ItemExchangeDTO>> exchanges = new HashMap<>();
        for (ItemDTO target : targetCatalog.values()) {
            exchanges.put(target.getId(), target.getExchanges());
        }
        validateAccounting(context, params);
        boolean fromPo = MigrationConstants.TransactionType.GR_PO.equals(header.get("trans_type"))
                || MigrationConstants.Application.PO_SERVICE.equals(header.get("application"));
        Map<Long, Map<String, Object>> poLines = fromPo ? poLines(context, code) : Map.of();
        List<MapSqlParameterSource> changes = new ArrayList<>();
        List<Map<String, Object>> details = new ArrayList<>();
        Set<String> accountCodes = new LinkedHashSet<>();
        Instant transactionDate = instant(header.get("trans_date"));
        Instant now = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
        for (GrReplaceItemsRequest.Row requested : request.getItems()) {
            Map<String, Object> old = rowsById.get(requested.transactionId());
            Map<String, Object> target = itemsByCode.get(normalize(requested.newItemCode()));
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("header_code", code);
            detail.put("transactionId", requested.transactionId());
            detail.put("trans_date", header.get("trans_date"));
            detail.put("item_code", old == null ? requested.expectedItemCode() : old.get("item_code"));
            detail.put("item_name", old == null ? null : old.get("item_name"));
            detail.put("newItemCode", requested.newItemCode());
            if (old == null || target == null) {
                detail.put("requestedItemCode", requested.newItemCode());
                throw GrItemReplacementErrors.failure(context, "item / inv_transaction", "item_invalid", detail);
            }
            detail.put("item_code", old.get("item_code"));
            detail.put("item_name", old.get("item_name"));
            detail.put("newItemCode", target.get("code"));
            detail.put("newItemName", target.get("name"));
            detail.put("expectedVersion", old.get("version"));
            detail.put("oldLotId", old.get("lot_id"));
            detail.put("lot_code", old.get("lot_code"));
            if (!Objects.equals(normalize(text(old.get("item_code"))), normalize(requested.expectedItemCode()))
                    || Objects.equals(old.get("item_id"), target.get("id"))
                    || requested.expectedVersion() != null && !Objects.equals(requested.expectedVersion(), id(old.get("version")))
                    || !check && requested.expectedVersion() == null) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction", "stale", detail);
            }
            if (id(old.get("lot_id")) == null || id(old.get("lot_id")) <= 0
                    || ((Number) old.get("lot_count")).intValue() > 1
                    || !Boolean.TRUE.equals(old.get("lot_matches")) || !Objects.equals(1L, id(old.get("status")))) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction / lot_transaction", "lot_source", detail);
            }
            if (Boolean.TRUE.equals(old.get("use_manual_lot")) || old.get("selected_lot_catalog_id") != null
                    || old.get("master_lot_catalog_id") != null || "MANUAL".equals(old.get("master_lot_type"))
                    || Boolean.TRUE.equals(target.get("use_manual_lot"))
                    || Boolean.TRUE.equals(old.get("serial_required")) || Boolean.TRUE.equals(target.get("serial_required"))
                    || Boolean.TRUE.equals(target.get("serial_supplier_required"))) {
                throw GrItemReplacementErrors.failure(context, "item / inv_transaction", "manual_serial", detail);
            }
            if (!Objects.equals(1L, id(target.get("status"))) || !Boolean.TRUE.equals(target.get("stock"))
                    || !ApplicationConstants.PricingMethod.isSupported(text(target.get("pricing_method")))
                    || text(target.get("replacement_debit")) == null || text(target.get("replacement_debit")).isBlank()) {
                throw GrItemReplacementErrors.failure(context, "item / category", "item_invalid", detail);
            }
            if (fromPo) {
                Map<String, Object> poLine = poLines.get(requested.transactionId());
                if (poLine == null || !Objects.equals(id(poLine.get("source_item_id")), id(target.get("id")))
                        || !equal(poLine.get("source_quantity"), old.get("quantity"))
                        || !equal(poLine.get("source_total_amount"), old.get("total_amount"))
                        || !equal(poLine.get("source_unit_cost"), old.get("unit_cost"))
                            && !equal(poLine.get("source_final_unit_cost"), old.get("unit_cost"))
                        || !Objects.equals(instant(poLine.get("source_receipt_date")), transactionDate)
                        || !Objects.equals(id(poLine.get("source_site_id")), id(old.get("site_id")))
                        || !Objects.equals(id(poLine.get("source_warehouse_id")), id(old.get("warehouse_id")))
                        || !Objects.equals(normalize(text(poLine.get("source_unit"))), normalize(text(old.get("unit"))))) {
                    throw GrItemReplacementErrors.failure(context, "PO gr_transaction / inv_transaction", "po_source", detail);
                }
            } else if (old.get("ref_id") != null || text(old.get("ref_header_code")) != null
                    || old.get("prd_ord_id") != null) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction", "external_source", detail);
            }
            BigDecimal quantity = decimal(old.get("quantity"));
            BigDecimal total = decimal(old.get("total_amount"));
            BigDecimal unitCost = decimal(old.get("unit_cost"));
            if (quantity == null || quantity.signum() <= 0 || unitCost == null || unitCost.signum() < 0
                    || total == null || total.signum() < 0
                    || quantity.multiply(unitCost).setScale(6, RoundingMode.HALF_UP).compareTo(total) != 0) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction", "amount", detail);
            }
            ItemDTO item = item(target, exchanges.getOrDefault(id(target.get("id")), List.of()));
            InvTransactionDTO line = InvTransactionDTO.builder().id(requested.transactionId()).itemId(item.getId())
                    .itemCode(item.getCode()).itemName(item.getName())
                    .quantity(quantity).unit(text(old.get("unit")))
                    .manufacturedAt(requested.manufacturedAt() == null ? instant(old.get("manufactured_at")) : requested.manufacturedAt())
                    .expiredAt(requested.expiredAt()).build();
            Map<String, Object> data = data(context, old, detail);
            if (data.get(SerialPolicySnapshot.DATA_KEY) instanceof Map<?, ?> serial
                    && Boolean.TRUE.equals(serial.get("required"))) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction.data", "manual_serial", detail);
            }
            BigDecimal baseQuantity;
            BigDecimal standardCost;
            try {
                baseQuantity = ItemExchangeConversionEngine.convert(item.getCode(), line.getUnit(), item.getUnit(), quantity, item);
                ReceiptExpiryPolicy.capture(line, null, item, transactionDate);
                ReceiptExpiryPolicy.validateDates(line, transactionDate, now);
                ReceiptExpiryPolicy.freeze(line);
                standardCost = MigrationPricingSupport.valuationUnitCost(item.getPricingMethod(),
                        item.getStandardCost(), unitCost, item.getId());
            } catch (BusinessException exception) {
                detail.put("message", MessageContext.getMessage(exception.getMessage(), exception.getArgs()));
                throw GrItemReplacementErrors.details(context, "item_exchange / inv_transaction", "policy", List.of(detail));
            }
            if (baseQuantity.stripTrailingZeros().scale() > 12) {
                throw GrItemReplacementErrors.failure(context, "item_exchange", "conversion_precision", detail);
            }
            data.remove(ReceiptExpiryPolicy.KEY);
            data.putAll(line.getData());
            data.put(SerialPolicySnapshot.DATA_KEY, Map.of("version", SerialPolicySnapshot.CURRENT_VERSION,
                    "required", false, "sourceType", ApplicationConstants.SerialSourceType.SYSTEM.getValue(), "frozen", true));
            Map<String, Object> audit = new LinkedHashMap<>(detail);
            audit.put("reason", request.getReason().trim());
            audit.put("requester", context.getRequester());
            audit.put("at", now.toString());
            List<Object> history = new ArrayList<>();
            if (data.get(AUDIT_KEY) instanceof List<?> previous) {
                history.addAll(previous);
            }
            history.add(audit);
            data.put(AUDIT_KEY, history);
            Long lotId = SnowflakeId.getInstance().nextId();
            String debit = text(target.get("replacement_debit")).trim();
            accountCodes.add(debit);
            accountCodes.add(text(old.get("credit")));
            changes.add(new MapSqlParameterSource().addValues(params)
                    .addValue("id", requested.transactionId()).addValue("oldItemId", old.get("item_id"))
                    .addValue("expectedVersion", old.get("version")).addValue("itemId", item.getId())
                    .addValue("lotId", lotId).addValue("lotTransactionId", SnowflakeId.getInstance().nextId())
                    .addValue("quantity", quantity).addValue("baseQuantity", baseQuantity).addValue("unit", item.getUnit())
                    .addValue("unitCost", total.divide(baseQuantity, MigrationConstants.DECIMAL_CONTEXT))
                    .addValue("standardCost", ApplicationConstants.PricingMethod.isStandardCost(item.getPricingMethod())
                            ? standardCost : null)
                    .addValue("pricingMethod", item.getPricingMethod()).addValue("debit", debit)
                    .addValue("manufacturedAt", timestamp(line.getManufacturedAt())).addValue("expiredAt", timestamp(line.getExpiredAt()))
                    .addValue("data", json(context, data, detail)));
            detail.put("newLotId", lotId);
            detail.put("baseQuantity", baseQuantity);
            detail.put("baseUnit", item.getUnit());
            detail.put("newDebit", debit);
            details.add(detail);
        }
        try {
            accounts.validateCodes(context, accountCodes, "GR_ITEM_REPLACEMENT");
        } catch (BusinessException exception) {
            Map<String, Object> detail = new LinkedHashMap<>(details.getFirst());
            detail.put("message", MessageContext.getMessage(exception.getMessage(), exception.getArgs()));
            throw GrItemReplacementErrors.details(context, "category / inv_accounting", "accounting", List.of(detail));
        }
        List<Long> affectedItems = new ArrayList<>(itemCodes.keySet());
        params.put("affectedItemIds", InventoryResyncScope.bindIds(affectedItems));
        params.put("fromDate", timestamp(transactionDate));
        Runnable stageChanges = () -> {
            stage(context, params, changes);
            validateHistoricalStock(context, params, affectedItems);
        };
        Map<String, Object> calculation = replay.replayRollback(context, affectedItems, true, stageChanges);
        if (!check) {
            calculation = replay.replayRollback(context, affectedItems, false, stageChanges);
            if (fromPo) {
                try {
                    po.refreshUsage(context, Set.of(headerId));
                    po.reportAfterCommit(context, List.of(code), true);
                } catch (RuntimeException exception) {
                    throw poFailure(context, code, exception);
                }
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", code);
        result.put("checkOnly", check);
        result.put("expectedVersion", header.get("version"));
        result.put("changedTransactions", details);
        result.put("replayAllPeriods", true);
        result.put("inventoryReplay", calculation);
        result.put("message", MessageContext.getMessage(GrItemReplacementErrors.PREFIX + (check ? ".checked" : ".completed")));
        return result;
    }

    private void validateHistoricalStock(RequestContext context, Map<String, Object> params, List<Long> itemIds) {
        List<HistoricalStockValidator.Document> documents = jdbc.queryForList("""
                SELECT h.id,h.code,h.transaction,h.trans_type,h.ref_type,h.trans_date
                FROM scm_inv_service.inv_header h WHERE h.company_id=:companyId AND h.status=1
                  AND h.trans_date>=:fromDate
                  AND COALESCE(h.data::text,'') !~ '"wms(Gi|Transfer)ExecutionState"[[:space:]]*:[[:space:]]*"RELEASED"'
                  AND (EXISTS (SELECT 1 FROM scm_inv_service.inv_transaction t
                    WHERE t.company_id=h.company_id AND t.inv_header_id=h.id AND t.status<>0
                      AND t.item_id=ANY(CAST(:affectedItemIds AS bigint[])))
                    OR EXISTS (SELECT 1 FROM scm_inv_service.lot_transaction t
                    WHERE t.company_id=h.company_id AND t.inv_header_id=h.id AND t.status<>0
                      AND t.item_id=ANY(CAST(:affectedItemIds AS bigint[])))) ORDER BY h.trans_date,h.id
                """, params).stream().map(row -> new HistoricalStockValidator.Document(id(row.get("id")),
                        text(row.get("code")), text(row.get("transaction")), text(row.get("trans_type")),
                        text(row.get("ref_type")), instant(row.get("trans_date")))).toList();
        Connection connection = DataSourceUtils.getConnection(jdbc.getJdbcTemplate().getDataSource());
        try {
            historicalStock.validate(connection, context, documents, itemIds);
        } catch (BusinessException cause) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("requestedHeaderCode", params.get("code"));
            detail.put("message", MessageContext.getMessage(cause.getMessage(), cause.getArgs()));
            detail.put("validationKey", cause.getMessage());
            Object[] args = cause.getArgs();
            if (args != null && args.length == 14) {
                detail.put("source_table", args[0]);
                detail.put("item_code", args[2]);
                detail.put("item_name", args[3]);
                detail.put("site_code", args[4]);
                detail.put("warehouse_code", args[5]);
                detail.put("location_code", args[6]);
                detail.put("lot_code", args[7]);
                detail.put("trans_date", args[8]);
                detail.put("header_code", args[9]);
                detail.put("quantity", args[10]);
                detail.put("unit", args[13]);
                if (!"-".equals(args[12])) {
                    detail.put("balance_before", args[11]);
                    detail.put("balance_after", args[12]);
                }
            }
            InventoryWorkspaceValidationException failure = GrItemReplacementErrors.details(context,
                    "inv_transaction / lot_transaction → item_warehouse_history / lot_history", "historical_stock",
                    List.of(detail));
            failure.initCause(cause);
            throw failure;
        } finally {
            DataSourceUtils.releaseConnection(connection, jdbc.getJdbcTemplate().getDataSource());
        }
    }

    private void stage(RequestContext context, Map<String, Object> params, List<MapSqlParameterSource> changes) {
        SqlParameterSource[] rows = changes.toArray(SqlParameterSource[]::new);
        // Chỉ loại lịch sử/thực thi của các dòng được đổi; giữ nguyên các dòng còn lại của cùng phiếu.
        for (String table : List.of("item_warehouse_history", "lot_history")) {
            jdbc.update("DELETE FROM scm_inv_service." + table
                    + " WHERE company_id=:companyId AND inv_header_id=:headerId AND inv_transaction_id IN (:transactionIds)", params);
        }
        jdbc.update("DELETE FROM scm_inv_service.lot_transaction WHERE company_id=:companyId"
                + " AND inv_header_id=:headerId AND inv_transaction_id IN (:transactionIds)", params);
        int[] updated = jdbc.batchUpdate("""
                UPDATE scm_inv_service.inv_transaction SET item_id=:itemId,lot_id=:lotId,pricing_method=:pricingMethod,
                  base_quantity=:baseQuantity,base_unit=:unit,standard_cost=:standardCost,debit=:debit,cost_variance_amount=NULL,
                  use_manual_lot=false,selected_lot_catalog_id=NULL,manufactured_at=:manufacturedAt,expired_at=:expiredAt,
                  item_packaging_id=NULL,packaging_code=NULL,packaging_barcode=NULL,packaging_selection_source='NONE',
                  data=:data,update_by=:requester,modified_date=NOW(),version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND inv_header_id=:headerId AND id=:id AND item_id=:oldItemId
                  AND version IS NOT DISTINCT FROM :expectedVersion AND status<>0
                """, rows);
        for (int count : updated) {
            if (count != 1) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction", "stale", Map.of("header_code", params.get("code")));
            }
        }
        jdbc.batchUpdate("""
                INSERT INTO scm_inv_service.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,
                  item_id,site_id,warehouse_id,location_id,location_type,lot_id,quantity,unit,unit_cost,unit_cost_at_time,
                  standard_cost,expired_date,trans_code,action,status,version,create_by,update_by,create_date,modified_date)
                SELECT :lotTransactionId,t.company_id,t.inv_header_id,t.id,t.item_id,t.site_id,t.warehouse_id,
                  t.location_id,t.location_type,:lotId,:baseQuantity,:unit,:unitCost,:unitCost,:standardCost,
                  :expiredAt,h.trans_code,'GR',1,0,:requester,:requester,NOW(),NOW()
                FROM scm_inv_service.inv_transaction t JOIN scm_inv_service.inv_header h
                  ON h.company_id=t.company_id AND h.id=t.inv_header_id
                WHERE t.company_id=:companyId AND t.id=:id
                """, rows);
        jdbc.batchUpdate("""
                UPDATE scm_inv_service.inv_accounting SET accounting=CASE WHEN UPPER(type)='DEBIT' THEN :debit ELSE accounting END,
                  hash=CONCAT_WS('#',company_id::text,
                    COALESCE((CASE WHEN lot_transaction_id IS NULL THEN inv_transaction_id ELSE :lotTransactionId END)::text,'null'),
                    COALESCE(type,'null'),COALESCE(CASE WHEN UPPER(type)='DEBIT' THEN :debit ELSE accounting END,'null'),
                    COALESCE(segment_id,'null')),
                  lot_transaction_id=CASE WHEN lot_transaction_id IS NULL THEN NULL ELSE :lotTransactionId END,
                  update_by=:requester,modified_date=NOW(),version=COALESCE(version,0)+1
                WHERE company_id=:companyId AND inv_transaction_id=:id AND status<>0
                """, rows);
        jdbc.update("UPDATE scm_inv_service.inv_header SET update_by=:requester,modified_date=NOW(),"
                + " version=COALESCE(version,0)+1 WHERE company_id=:companyId AND id=:headerId", params);
    }

    private Map<String, Object> header(RequestContext context, Map<String, Object> params) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM scm_inv_service.inv_header"
                + " WHERE company_id=:companyId AND code=:code", params);
        if (rows.size() != 1) {
            throw GrItemReplacementErrors.failure(context, "inv_header", "header_invalid", Map.of("header_code", params.get("code")));
        }
        return rows.getFirst();
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
    private List<Map<String, Object>> source(Map<String, Object> params) {
        return jdbc.queryForList("""
                SELECT t.*,i.code item_code,i.name item_name,i.serial_required,lm.code lot_code,
                  lm.type master_lot_type,lm.lot_catalog_id master_lot_catalog_id,
                  (SELECT COUNT(*) FROM scm_inv_service.lot_transaction l WHERE l.company_id=t.company_id
                    AND l.inv_transaction_id=t.id AND l.status<>0) lot_count,
                  NOT EXISTS(SELECT 1 FROM scm_inv_service.lot_transaction l WHERE l.company_id=t.company_id
                    AND l.inv_transaction_id=t.id AND l.status<>0 AND (l.lot_id IS DISTINCT FROM t.lot_id
                      OR l.item_id IS DISTINCT FROM t.item_id OR l.inv_header_id IS DISTINCT FROM t.inv_header_id
                      OR l.site_id IS DISTINCT FROM t.site_id OR l.warehouse_id IS DISTINCT FROM t.warehouse_id
                      OR l.location_id IS DISTINCT FROM t.location_id)) lot_matches
                FROM scm_inv_service.inv_transaction t LEFT JOIN scm_inv_service.item i
                  ON i.company_id=t.company_id AND i.id=t.item_id
                LEFT JOIN scm_inv_service.lot_master lm ON lm.company_id=t.company_id AND lm.id=t.lot_id
                WHERE t.company_id=:companyId AND t.inv_header_id=:headerId AND t.id IN (:transactionIds)
                  AND t.status<>0 ORDER BY t.id
                """, params);
    }
    */
    private List<Map<String, Object>> source(RequestContext context, Map<String, Object> params) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT t.*,lm.code lot_code,
                  lm.type master_lot_type,lm.lot_catalog_id master_lot_catalog_id,
                  (SELECT COUNT(*) FROM scm_inv_service.lot_transaction l WHERE l.company_id=t.company_id
                    AND l.inv_transaction_id=t.id AND l.status<>0) lot_count,
                  NOT EXISTS(SELECT 1 FROM scm_inv_service.lot_transaction l WHERE l.company_id=t.company_id
                    AND l.inv_transaction_id=t.id AND l.status<>0 AND (l.lot_id IS DISTINCT FROM t.lot_id
                      OR l.item_id IS DISTINCT FROM t.item_id OR l.inv_header_id IS DISTINCT FROM t.inv_header_id
                      OR l.site_id IS DISTINCT FROM t.site_id OR l.warehouse_id IS DISTINCT FROM t.warehouse_id
                      OR l.location_id IS DISTINCT FROM t.location_id)) lot_matches
                FROM scm_inv_service.inv_transaction t
                LEFT JOIN scm_inv_service.lot_master lm ON lm.company_id=t.company_id AND lm.id=t.lot_id
                WHERE t.company_id=:companyId AND t.inv_header_id=:headerId AND t.id IN (:transactionIds)
                  AND t.status<>0 ORDER BY t.id
                """, params);
        Set<Long> ids = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            if (id(row.get("item_id")) != null) {
                ids.add(id(row.get("item_id")));
            }
        }
        Map<Long, ItemDTO> catalog = mdCatalog.itemsByIds(context, ids);
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            ItemDTO item = catalog.get(id(row.get("item_id")));
            if (item == null) {
                throw GrItemReplacementErrors.failure(context, "item", "item_invalid", row);
            }
            Map<String, Object> value = new LinkedHashMap<>(row);
            value.put("item_code", item.getCode());
            value.put("item_name", item.getName());
            value.put("serial_required", item.getSerialRequired());
            result.add(value);
        }
        return result;
    }

    private void validateHeader(RequestContext context, Map<String, Object> header, GrReplaceItemsRequest request, boolean check) {
        boolean poReceipt = MigrationConstants.TransactionType.GR_PO.equals(header.get("trans_type"))
                || MigrationConstants.Application.PO_SERVICE.equals(header.get("application"));
        String app = text(header.get("application"));
        if (!Objects.equals(1L, id(header.get("status"))) || !MigrationConstants.TransactionType.GR.equals(header.get("transaction"))
                || Boolean.TRUE.equals(header.get("canceled")) || header.get("trans_date") == null
                || MigrationConstants.ReferenceType.DOCUMENT_CANCEL.equals(header.get("ref_type"))
                || !poReceipt && app != null && !app.isBlank()
                    && !MigrationConstants.Application.INV_SERVICE.equalsIgnoreCase(app.replace('_', '-'))) {
            throw GrItemReplacementErrors.failure(context, "inv_header", "header_invalid", Map.of("header_code", request.getCode()));
        }
        if (request.getExpectedVersion() != null && !Objects.equals(request.getExpectedVersion(), id(header.get("version")))
                || !check && request.getExpectedVersion() == null) {
            throw GrItemReplacementErrors.failure(context, "inv_header", "stale", Map.of("header_code", request.getCode()));
        }
        // Phiếu đã đẩy kế toán vẫn được sửa phía Kho; giữ liên kết và dựng lại hạch toán Kho trong replay.
        if (!poReceipt && (text(header.get("ref_code")) != null && !text(header.get("ref_code")).isBlank()
                || header.get("production_order_id") != null
                || ApplicationConstants.TransactionType.GR_PROD.getValue().equals(header.get("trans_type"))
                || ApplicationConstants.TransactionType.GR_MATERIAL.getValue().equals(header.get("trans_type"))
                || ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode().equals(header.get("request_source_type")))) {
            throw GrItemReplacementErrors.failure(context, "inv_header", "external_source", Map.of("header_code", request.getCode()));
        }
    }

    private Map<Long, Map<String, Object>> poLines(RequestContext context, String code) {
        GrPoMigrationReferenceSupport.Comparison comparison;
        try {
            comparison = po.compare(context, List.of(code));
        } catch (RuntimeException exception) {
            throw poFailure(context, code, exception);
        }
        if (!comparison.extraRows().isEmpty() || !comparison.skipped().isEmpty() || comparison.rows().isEmpty()) {
            throw GrItemReplacementErrors.failure(context, "PO gr_header / gr_transaction", "po_source", Map.of("header_code", code));
        }
        Map<Long, Map<String, Object>> rows = new HashMap<>();
        for (Map<String, Object> row : comparison.rows()) {
            Long id = id(row.get("inv_transaction_id"));
            if (id == null || rows.putIfAbsent(id, row) != null) {
                throw GrItemReplacementErrors.failure(context, "PO gr_transaction", "po_source", Map.of("header_code", code));
            }
        }
        return rows;
    }

    private InventoryWorkspaceValidationException poFailure(RequestContext context, String code, RuntimeException cause) {
        InventoryWorkspaceValidationException failure = GrItemReplacementErrors.failure(context,
                "PO gr_header / ref_usage_po", "po_unavailable", Map.of("header_code", code));
        failure.initCause(cause);
        return failure;
    }

    private void validateAccounting(RequestContext context, Map<String, Object> params) {
        List<Map<String, Object>> invalid = jdbc.queryForList("""
                SELECT t.id transaction_id,COUNT(a.id) accounting_count,t.total_amount
                FROM scm_inv_service.inv_transaction t LEFT JOIN scm_inv_service.inv_accounting a
                  ON a.company_id=t.company_id AND a.inv_transaction_id=t.id AND a.status<>0
                WHERE t.company_id=:companyId AND t.id IN (:transactionIds)
                GROUP BY t.id,t.total_amount,t.debit,t.credit,t.coa_id,t.sob_id HAVING COUNT(a.id)<>2
                  OR COUNT(a.id) FILTER(WHERE UPPER(a.type)='DEBIT')<>1
                  OR COUNT(a.id) FILTER(WHERE UPPER(a.type)='CREDIT')<>1
                  OR BOOL_OR(a.accounting IS NULL OR a.coa_id IS NULL OR a.sob_id IS NULL
                    OR a.coa_id IS DISTINCT FROM t.coa_id OR a.sob_id IS DISTINCT FROM t.sob_id
                    OR a.amount IS DISTINCT FROM t.total_amount
                    OR UPPER(a.type)='DEBIT' AND a.accounting IS DISTINCT FROM t.debit
                    OR UPPER(a.type)='CREDIT' AND a.accounting IS DISTINCT FROM t.credit)
                """, params);
        if (!invalid.isEmpty()) {
            throw GrItemReplacementErrors.details(context, "inv_accounting", "accounting", invalid);
        }
    }

    private ItemDTO item(Map<String, Object> row, List<ItemExchangeDTO> exchanges) {
        return ItemDTO.builder().id(id(row.get("id"))).code(text(row.get("code"))).name(text(row.get("name")))
                .unit(text(row.get("unit"))).pricingMethod(text(row.get("pricing_method")))
                .standardCost(decimal(row.get("standard_cost"))).serialRequired(false).useManualLot(false)
                .expiryManaged((Boolean) row.get("expiry_managed"))
                .expiryCalculationMethod(text(row.get("expiry_calculation_method")))
                .expiryDays(row.get("expiry_days") == null ? null : ((Number) row.get("expiry_days")).intValue())
                .expiryPolicyVersion(id(row.get("expiry_policy_version"))).exchanges(exchanges).build();
    }

    private void validateRequest(RequestContext context, GrReplaceItemsRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new IllegalArgumentException("Company ID is required");
        }
        if (request == null || request.getKey() == null
                || !MigrationKeyPolicy.allowedKeys().contains(request.getKey().trim())) {
            throw new IllegalArgumentException("Unauthorized: Invalid or missing migration key");
        }
        Set<Long> ids = new LinkedHashSet<>();
        if (request == null || request.getCode() == null || request.getCode().isBlank()
                || request.getReason() == null || request.getReason().isBlank() || request.getReason().length() > 2000
                || request.getItems() == null || request.getItems().isEmpty() || request.getItems().size() > 200
                || request.getItems().stream().anyMatch(row -> row == null || row.transactionId() == null
                    || row.transactionId() <= 0 || !ids.add(row.transactionId()) || row.expectedItemCode() == null
                    || row.expectedItemCode().isBlank() || row.newItemCode() == null || row.newItemCode().isBlank())) {
            throw GrItemReplacementErrors.failure(context, "request", "request", Map.of());
        }
    }

    private Map<String, Object> data(RequestContext context, Map<String, Object> old, Map<String, Object> detail) {
        if (old.get("data") == null || old.get("data").toString().isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> value = mapper.readValue(old.get("data").toString(), DATA_TYPE);
            if (value == null) {
                throw GrItemReplacementErrors.failure(context, "inv_transaction.data", "data_invalid", detail);
            }
            return value;
        } catch (JsonProcessingException exception) {
            throw GrItemReplacementErrors.failure(context, "inv_transaction.data", "data_invalid", detail);
        }
    }

    private String json(RequestContext context, Map<String, Object> value, Map<String, Object> detail) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw GrItemReplacementErrors.failure(context, "inv_transaction.data", "data_invalid", detail);
        }
    }

    private static boolean equal(Object a, Object b) {
        return decimal(a) != null && decimal(b) != null && decimal(a).compareTo(decimal(b)) == 0;
    }

    private static Long id(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private static BigDecimal decimal(Object value) {
        return value == null ? null : new BigDecimal(value.toString());
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static String normalize(String value) {
        return value == null ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private static Instant instant(Object value) {
        return value == null ? null : value instanceof Instant date ? date : ((Date) value).toInstant();
    }

    private static Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }
}
