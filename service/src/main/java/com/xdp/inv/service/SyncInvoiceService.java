package com.xdp.inv.service;

import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.model.CoElement;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.repository.custom.*;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ItemAccountType;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.sql.Connection;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Service
@RequiredArgsConstructor
public class SyncInvoiceService {

    final InvHeaderCustomRepo invHeaderCustomRepo;
    final InvTransactionCustomRepo invTransactionCustomRepo;
    final LotTransactionCustomRepo lotTransactionCustomRepo;
    final InvAccountingCustomRepo invAccountingCustomRepo;
    final LotMasterCustomRepo lotMasterCustomRepo;
    final LotHistoryCustomRepo lotHistoryCustomRepo;
    final ItemWarehouseCustomRepo itemWarehouseCustomRepo;
    final ItemWarehouseHistoryCustomRepo itemWarehouseHistoryCustomRepo;
    final ItemSiteCustomRepo itemSiteCustomRepo;
    final ItemSiteHistoryCustomRepo itemSiteHistoryCustomRepo;

    final LogSyncDataService logSyncDataService;
    final ItemExchangeService itemExchangeService;
    final LotService lotService;
    final ItemWarehouseService itemWarehouseService;
    final CoElementService coElementService;
    final IntegrationService integrationService;
    final InvAccountingService invAccountingService;
    final ExecuteErpMdService executeErpMdService;
    final SupportService supportService;
    final ItemSiteService itemSiteService;
    final ConfigService configService;
    final RedisLockService redisLockService;

    final ItemClient itemClient;

    @Transactional
    @SuppressWarnings("unchecked")
    public Object processSync(EventRequest<Map<String, Object>> record, boolean isThrow) {
        RequestContext context = RequestContext.of(record.getCompanyId(), "system");
        Map<String, Object> payload = record.getPayload();
        List<Map<String, Object>> rawHeaders = (List<Map<String, Object>>) payload.get("headers");

        Map<String, List<String>> errors = new HashMap<>();
        List<Object> results = new ArrayList<>();

        try {
            for (Map<String, Object> mapHeader : rawHeaders) {
                InvHeaderDTO rawHeader = JsonObject.mapFrom(mapHeader).mapTo(InvHeaderDTO.class);

                String refCode = Optional.ofNullable(rawHeader.getRefCode()).orElse(rawHeader.getCode());

                logSyncDataService.logProcess(
                        context,
                        refCode,
                        "SyncInvoiceService.processSync",
                        ApplicationConstants.AdjustType.INVOICE.getValue(),
                        () -> {
                            Object result = processHeader(context, mapHeader, isThrow, errors);
                            results.add(result);
                        },
                        isThrow
                );
            }

            return Map.of(
                    "status", "success",
                    "count", results.size(),
                    "errors", errors
            );

        } catch (Exception e) {
            log.error("---> SyncInvoiceService.processSync() ---> error: {}", e.getMessage(), e);
            return Map.of("status", "error", "message", e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private Object processHeader(
            RequestContext context,
            Map<String, Object> mapHeader,
            boolean isThrow,
            Map<String, List<String>> errors
    ) {
        InvHeaderDTO header = JsonObject.mapFrom(mapHeader).mapTo(InvHeaderDTO.class);

        copyHeader(context, header, false);
        header.setType(ApplicationConstants.AdjustType.INVOICE.getValue());

        // LOAD DATA
        List<Map<String, Object>> rawTrans = (List<Map<String, Object>>) mapHeader.get("transactions");

        if (ObjectUtils.isEmpty(rawTrans)) {
            return Map.of("status", "empty");
        }

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> refIds = new HashSet<>();

        for (Map<String, Object> mapTran : rawTrans) {
            InvTransactionDTO tran = JsonObject.mapFrom(mapTran).mapTo(InvTransactionDTO.class);
            if (tran.getSiteId() != null) siteIds.add(tran.getSiteId());
            if (tran.getWarehouseId() != null) warehouseIds.add(tran.getWarehouseId());
            if (tran.getItemId() != null) itemIds.add(tran.getItemId());
            if (tran.getRefId() != null) refIds.add(tran.getRefId());
        }

        Map<Long, ItemDTO> itemDTOMap = itemClient.getMapByID(context, itemIds);
        Map<Long, LotMasterDTO> lotMasterMap = lotService.getLotMasterMapByRefIds(context, refIds);

        Map<String, TransCoaDTO> transCoaMap = new HashMap<>();
        if (header.getTransCode() != null) {
            transCoaMap.put(header.getTransCode(),
                    executeErpMdService.getTransByCode(context, header.getTransCode()));
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWarehouseMap = itemWarehouseService
                .getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteMap = itemSiteService.getItemSiteDTOByMap(context, siteIds, itemIds);

        boolean isCompany = configService.isCompany(context);

        // PREPARE RESULT
        AtomicReference<BigDecimal> totalAmountRef = new AtomicReference<>(BigDecimal.ZERO);

        List<InvTransactionDTO> transList = new ArrayList<>();
        List<InvAccountingDTO> accList = new ArrayList<>();
        Map<Long, LotTransactionDTO> lotTranMap = new HashMap<>();
        Map<Long, Double> lotRemainMap = new HashMap<>();

        List<ItemWarehouseHistoryDTO> itemWarehouseHistories = new ArrayList<>();
        List<ItemSiteHistoryDTO> itemSiteHistories = new ArrayList<>();
        List<LotHistoryDTO> lotHistories = new ArrayList<>();

        // PROCESS TRANSACTION
        for (Map<String, Object> mapTran : rawTrans) {
            InvTransactionDTO tran = JsonObject.mapFrom(mapTran).mapTo(InvTransactionDTO.class);

            Long itemId = tran.getItemId();
            Long siteId = Optional.ofNullable(tran.getSiteId()).orElse(tran.getLocationId());
            Long warehouseId = tran.getWarehouseId();

            String itemSiteKey = RedisLockService.LockKeyBuilder.itemSite(
                    context.getCompanyId(), itemId, siteId
            );

            String itemWhKey = RedisLockService.LockKeyBuilder.itemWarehouse(
                    context.getCompanyId(), itemId, siteId, warehouseId
            );

            redisLockService.executeMultiLock(
                    List.of(itemSiteKey, itemWhKey),
                    () -> {
                        copyTransaction(context, header, tran, header.getCode(), true);

                        totalAmountRef.updateAndGet(current ->
                                current.add(Optional.ofNullable(tran.getAdjustDiffAmount()).orElse(BigDecimal.ZERO))
                        );

                        transList.add(tran);

                        ItemDTO itemDTO = itemDTOMap.get(tran.getItemId());
                        if (ObjectUtils.isEmpty(itemDTO)) {
                            ValidateUtils.handleErrorByKey(errors, header.getCode(),
                                    ApplicationConstants.ValidationCode.item_validate_not_found, isThrow);
                            return null;
                        }

                        double qty = ObjectUtils.defaultIfNull(tran.getQuantity(), 0D);
                        String baseUnit = tran.getUnit();

                        if (itemDTO.getUnit() != null && !itemDTO.getUnit().equals(tran.getUnit()) && qty > 0) {
                            qty = itemExchangeService.convertQuantity(
                                    context, tran.getItemId(), tran.getUnit(), itemDTO.getUnit(), qty
                            );
                            baseUnit = itemDTO.getUnit();
                        }

                        processUpdateLotForInvoice(
                                context, tran, baseUnit, qty, header,
                                lotMasterMap, lotTranMap, lotRemainMap, errors, isThrow
                        );

                        TransCoaDTO transCoa = transCoaMap.get(header.getTransCode());

                        invAccountingService.buildInvAccounting(
                                context, header, tran, itemDTO, transCoa, accList, ItemAccountType.COGS
                        );

                        return null;
                    },
                    3, // retry
                    500 // wait ms
            );
        }

        header.setTotalAmount(totalAmountRef.get().doubleValue());

        // CALCULATION
        processCalculation(
                context,
                header,
                new ArrayList<>(lotTranMap.values()),
                itemWarehouseMap,
                itemWarehouseHistories,
                itemSiteMap,
                itemSiteHistories,
                lotMasterMap,
                lotHistories,
                isCompany,
                isThrow,
                errors
        );

        // SAVE
        HeaderRequest request = HeaderRequest.builder()
                .headers(List.of(header))
                .invTransactions(transList)
                .invAccountings(accList)
                .lotTransactions(new ArrayList<>(lotTranMap.values()))
                .itemWarehouses(new ArrayList<>(itemWarehouseMap.values()))
                .itemWarehouseHistories(itemWarehouseHistories)
                .itemSites(new ArrayList<>(itemSiteMap.values()))
                .itemSiteHistories(itemSiteHistories)
                .lotMasters(new ArrayList<>(lotMasterMap.values()))
                .lotHistories(lotHistories)
                .build();

        saveBatchOptionAll(context, request);

        // SYNC GL
        List<Long> ids = accList.stream().map(InvAccountingDTO::getId).toList();
        List<CoElement> elements = coElementService.getByInvAccountIds(context, ids);

        integrationService.syncErpGL(context, header, accList, elements);

        return Map.of("status", "success", "header", header.getCode());
    }

    private void processCalculation(
            RequestContext context,
            InvHeaderDTO header,
            List<LotTransactionDTO> lotTransactions,
            Map<String, ItemWarehouseDTO> itemWarehouseMap,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistories,
            Map<String, ItemSiteDTO> itemSiteMap,
            List<ItemSiteHistoryDTO> itemSiteHistories,
            Map<Long, LotMasterDTO> lotMasterMap,
            List<LotHistoryDTO> lotHistories,
            boolean isCompany,
            boolean isThrow,
            Map<String, List<String>> errors
    ) {
        if (ObjectUtils.isEmpty(lotTransactions)) {
            ValidateUtils.handleErrorByKey(
                    errors,
                    header.getCode(),
                    ApplicationConstants.ValidationCode.not_found_data,
                    isThrow
            );
            return;
        }

        // PREPARE MAP (O(n))
        Map<String, List<LotTransactionDTO>> groupByItemSite = new HashMap<>(lotTransactions.size());
        Map<String, LotTransactionDTO> lastTranMap = new HashMap<>();
        Map<String, String> pricingMethodMap = new HashMap<>();
        Map<String, Double> totalAvailableMap = new HashMap<>();

        Map<String, LotMasterDTO> lotMasterByKey = new HashMap<>(lotMasterMap.size());

        for (LotMasterDTO lot : lotMasterMap.values()) {
            lotMasterByKey.put(lot.buildKeyLotMaster(lot), lot);
        }

        boolean allowAdjust = Set.of(
                ApplicationConstants.AdjustType.AUDIT.getValue(),
                ApplicationConstants.AdjustType.DIRECT.getValue(),
                ApplicationConstants.AdjustType.INVOICE.getValue()
        ).contains(header.getType());

        boolean increase = ApplicationConstants.Command.INCREASE.name().equals(
                ApplicationConstants.AdjustmentType.fromCode(header.getTransaction())
                        .map(t -> t == ApplicationConstants.AdjustmentType.ADJ_IN
                                ? ApplicationConstants.Command.INCREASE.name()
                                : ApplicationConstants.Command.DECREASE.name())
                        .orElse(StringUtils.EMPTY)
        );

        // NORMALIZE + GROUP
        for (LotTransactionDTO tran : lotTransactions) {
            // convert ve base unit neu can
            if (!Objects.equals(tran.getUnitBase(), tran.getUnit()) && tran.getUnitBase() != null) {
                double baseQty = itemExchangeService.convertQuantity(
                        context, tran.getItemId(), tran.getUnit(), tran.getUnitBase(), tran.getQuantity());
                tran.setUnit(tran.getUnitBase());
                tran.setQuantity(baseQty);
            }

            String itemSiteKey = tran.buildKeyItemSite(isCompany, tran);

            groupByItemSite.computeIfAbsent(itemSiteKey, k -> new ArrayList<>()).add(tran);

            lastTranMap.put(itemSiteKey, tran);
            pricingMethodMap.put(itemSiteKey, tran.getPricingMethod());
        }

        // PROCESS LOT MASTER (O(n))
        for (LotTransactionDTO tran : lotTransactions) {
            String lotKey = tran.buildKeyLotTransaction(tran);
            LotMasterDTO lot = lotMasterByKey.get(lotKey);

            if (lot == null) continue;

            LotMasterDTO old = LotMasterDTO.copy(lot);
            LotMasterDTO updated = LotMasterDTO.copy(lot);

            double adjustQty = ObjectUtils.defaultIfNull(tran.getQuantity(), 0D);
            double adjustCost = ObjectUtils.defaultIfNull(tran.getUnitCost(), 0D);

            if (adjustCost > 0) {
                updated.setUnitCost(adjustCost);
            }

            double newAvailable = updated.getAvailable() + (increase ? adjustQty : -adjustQty);

            if (newAvailable < 0) {
                ValidateUtils.handleErrorByKey(
                        errors,
                        header.getCode(),
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity,
                        isThrow
                );
                continue;
            }

            updated.setAvailable(newAvailable);

            if (newAvailable == 0) {
                updated.setStatus(ApplicationConstants.STATUS_INACTIVE);
            } else if (updated.getStatus() == null) {
                updated.setStatus(ApplicationConstants.STATUS_ACTIVE);
            }

            updated.setTotalAmount(
                    BigDecimal.valueOf(newAvailable * updated.getUnitCost())
            );

            // history
            lotHistories.add(
                    LotHistoryDTO.buildHistory(updated, old, header, tran,
                            increase
                                    ? ApplicationConstants.Command.INCREASE.name()
                                    : ApplicationConstants.Command.DECREASE.name())
            );

            // Update map
            lotMasterMap.put(updated.getId(), updated);

            // ITEM WAREHOUSE
            double adjustQtyWh = allowAdjust ? adjustQty : updated.getAvailable();

            String whKey = updated.buildKeyItemWarehouse(updated);

            ItemWarehouseDTO whDTO = ItemWarehouseDTO.processItemWarehouse(
                    whKey,
                    header,
                    updated,
                    tran,
                    adjustQtyWh,
                    itemWarehouseMap,
                    itemWarehouseHistories,
                    increase
            );

            itemWarehouseMap.put(whKey, whDTO);

            // ITEM SITE TOTAL AVAILABLE
            String itemSiteKey = updated.buildKeyItemSite(isCompany, updated);

            totalAvailableMap.merge(itemSiteKey, updated.getAvailable(), Double::sum);
        }

        // PROCESS ITEM SITE (O(n))
        for (Map.Entry<String, List<LotTransactionDTO>> entry : groupByItemSite.entrySet()) {
            String itemSiteKey = entry.getKey();
            List<LotTransactionDTO> trans = entry.getValue();

            ItemSiteDTO itemSiteDTO = processItemSiteForAdjust(
                    context,
                    header,
                    itemSiteKey,
                    itemSiteMap,
                    totalAvailableMap,
                    pricingMethodMap,
                    lastTranMap,
                    trans,
                    itemSiteHistories,
                    increase
            );

            itemSiteMap.put(itemSiteKey, itemSiteDTO);
        }
    }

    private void processUpdateLotForInvoice(
            RequestContext context,
            InvTransactionDTO invTransaction,
            String baseUnit,
            double baseQuantity,
            InvHeaderDTO invHeader,
            Map<Long, LotMasterDTO> lotMasterDTOByMap,
            Map<Long, LotTransactionDTO> lotTransactionDTOByMap,
            Map<Long, Double> lotRemainMap,
            Map<String, List<String>> errors,
            boolean isThrow
    ) {
        invTransaction.setHeaderId(invHeader.getId());
        invTransaction.setHeaderCode(invHeader.getCode());
        invTransaction.setUnitBase(baseUnit);

        if (ObjectUtils.isEmpty(lotMasterDTOByMap)) {
            ValidateUtils.handleErrorByKey(errors, invHeader.getCode(),
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found, isThrow);
            return;
        }

        LotMasterDTO lotMasterDTO = lotMasterDTOByMap.get(invTransaction.getRefId());
        if (ObjectUtils.isEmpty(lotMasterDTO)) {
            ValidateUtils.handleErrorByKey(errors, invHeader.getCode(),
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found, isThrow);
            return;
        }

        String lotKey = RedisLockService.LockKeyBuilder.lot(
                context.getCompanyId(), lotMasterDTO.getId()
        );

        redisLockService.execute(lotKey, () -> {
            double currentAvailable = lotRemainMap.computeIfAbsent(
                    lotMasterDTO.getId(),
                    k -> Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(0D)
            );

            if (currentAvailable <= 0) {
                ValidateUtils.handleErrorByKey(errors, invHeader.getCode(),
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity, isThrow);
                return null;
            }

            double deduct = Math.min(currentAvailable, baseQuantity);

            // update remain
            lotRemainMap.put(lotMasterDTO.getId(), currentAvailable - deduct);

            double currentUnitCost = Optional.ofNullable(lotMasterDTO.getUnitCost()).orElse(0D);

            BigDecimal adjustDiffAmount = invTransaction.getAdjustDiffAmount();
            if (ObjectUtils.isEmpty(adjustDiffAmount)) {
                ValidateUtils.handleErrorByKey(errors, invHeader.getCode(),
                        ApplicationConstants.ValidationCode.transaction_validate_not_found_unit_cost_adjust, isThrow);
                return null;
            }

            double inputQuantity = Optional.ofNullable(invTransaction.getQuantity()).orElse(0.0);

            BigDecimal adjustedValue = BigDecimal.valueOf(inputQuantity * currentUnitCost);
            BigDecimal differentialValue = adjustedValue.add(adjustDiffAmount);

            // Don gia dieu chinh
            BigDecimal adjustUnitCost =
                    BigDecimal.valueOf(currentUnitCost)
                            .multiply(BigDecimal.valueOf(currentAvailable))
                            .add(differentialValue)
                            .divide(BigDecimal.valueOf(currentAvailable), RoundingMode.HALF_UP);

            // Gan du lieu
            invTransaction.setUnitCost(adjustUnitCost.doubleValue());
            invTransaction.setTotalAmount(differentialValue);

            LotTransactionDTO lotTransactionDTO = LotTransactionDTO.create(
                    context,
                    invHeader.getId(),
                    invHeader.getTransCode(),
                    invHeader.getTransaction(),
                    invTransaction,
                    lotMasterDTO,
                    deduct
            );

            lotTransactionDTO.setUnitBase(baseUnit);
            lotTransactionDTO.setTotalAmount(differentialValue);

            lotTransactionDTOByMap.put(lotTransactionDTO.getId(), lotTransactionDTO);

            invTransaction.setLotId(lotMasterDTO.getId());

            if (baseQuantity > currentAvailable) {
                ValidateUtils.handleErrorByKey(errors, invHeader.getCode(),
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity, isThrow);
            }

            return null;
        });
    }

    public static ItemSiteDTO processItemSiteForAdjust(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            String itemSiteKey,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<String, Double> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, LotTransactionDTO> lastTransactionByMap,
            List<LotTransactionDTO> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs,
            boolean increase
    ) {
        ItemSiteKey itemKey = convertItemKey(itemSiteKey);
        String key = itemKey.toKey();

        // CALC TOTAL
        double totalAdjustAmount = 0D;
        double totalAdjustQty = 0D;

        for (LotTransactionDTO r : transactions) {
            double qty = ObjectUtils.defaultIfNull(r.getQuantity(), 0D);
            double cost = ObjectUtils.defaultIfNull(r.getUnitCost(), 0D);

            if (Set.of(ApplicationConstants.AdjustType.IN.getValue(),
                            ApplicationConstants.AdjustType.AUDIT.getValue())
                    .contains(invHeaderDTO.getType())) {

                if (qty != 0) {
                    totalAdjustAmount += Math.abs(qty) * cost;
                }
            } else {
                totalAdjustAmount += Optional.ofNullable(r.getTotalAmount())
                        .map(BigDecimal::doubleValue)
                        .orElse(0D);
            }

            totalAdjustQty += qty;
        }

        // LOAD / CREATE
        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(key);
        Map<String, Object> oldData = new HashMap<>();

        if (itemSiteDTO == null) {
            ItemSite itemSite = ItemSite.of(context, itemKey.siteId, itemKey.itemId, itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());

            itemSiteDTO.setAvailable(totalAvailableByMap.getOrDefault(key, 0D));
            itemSiteDTO.setDescription("AUTO CREATE FROM ADJUST");
        } else {
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);
        }

        // CALC COST
        double oldAvailable = ObjectUtils.defaultIfNull(itemSiteDTO.getAvailable(), 0D);
        double oldAvgCost = ObjectUtils.defaultIfNull(itemSiteDTO.getAverageCost(), 0D);

        double oldAmount = oldAvailable * oldAvgCost;

        double newQty = oldAvailable + (increase ? totalAdjustQty : -totalAdjustQty);
        double newAmount = oldAmount + (increase ? totalAdjustAmount : -totalAdjustAmount);

        double avgCost = newQty == 0 ? 0 :
                BigDecimal.valueOf(newAmount)
                        .divide(BigDecimal.valueOf(newQty), MathContext.DECIMAL128)
                        .doubleValue();

        itemSiteDTO.setAverageCost(avgCost);
        itemSiteDTO.setStandardCost(avgCost);
        itemSiteDTO.setAvailable(newQty);

        // COST METHOD
        LotTransactionDTO lastTran = lastTransactionByMap.get(key);
        String pricingMethod = pricingMethodByMap.get(key);

        if (ObjectUtils.isNotEmpty(lastTran)) {
            if (ObjectUtils.isNotEmpty(lastTran.getUnitCost())) {
                itemSiteDTO.setLastCost(lastTran.getUnitCost());
            }

            if (increase && ApplicationConstants.PricingMethod.SC.name().equals(pricingMethod)) {
                itemSiteDTO.setStandardCost(lastTran.getStandardCost());
            }
        }

        if (isNoCost(pricingMethodByMap, itemKey)) {
            itemSiteDTO.setAverageCost(0D);
            itemSiteDTO.setStandardCost(0D);
        }

        // HISTORY
        ItemSiteHistoryDTO history = ItemSiteHistoryDTO.buildHistory(invHeaderDTO, itemSiteDTO, oldData);
        history.setQuantity(totalAdjustQty);
        history.setTransactionIds(
                transactions.stream().map(LotTransactionDTO::getInvTransactionId).toList()
        );

        itemSiteHistoryDTOs.add(history);

        return itemSiteDTO;
    }

    private void copyHeader(RequestContext context, InvHeaderDTO header, boolean isKeepCode) {
        String uid = header.getCreateBy();
        if (ObjectUtils.isNotEmpty(uid)) context.setRequester(uid);
        header.setId(SnowflakeId.getInstance().nextId());
        header.setCode(isKeepCode ? header.getCode() : supportService.generateCode(context, ApplicationConstants.EntityType.inv_header, Map.of(ApplicationConstants.GenCodeType.TRANSTYPE.getValue(), header.getTransType())));
        header.setDocumentNo(supportService.generateCode(context, ApplicationConstants.EntityType.inv_header, "document_no"));
        header.setCurrency(Optional.ofNullable(header.getCurrency()).orElse("VND"));
        header.setExchangeRate(Objects.equals(header.getCurrency(), "VND") ? 1 : header.getExchangeRate());
        header.setNew(true);
        header.setVersion(0L);
        header.setApplication(ApplicationConstants.Application.scm_invoice_service.getValue());
        header.setCreateDate(context.getRequestTime());
        header.setCreateBy(uid);
        header.setModifiedDate(context.getRequestTime());
        header.setUpdateBy(uid);
        header.setStatus(header.isSyncAuto() ? ApplicationConstants.STATUS_APPROVED : ApplicationConstants.STATUS_NEW);
    }

    private void copyTransaction(RequestContext context, InvHeaderDTO header, InvTransactionDTO tran, String refHeaderCode, boolean keepRef) {
        if (!keepRef) {
            tran.setRefId(tran.getId());
            tran.setRefCode(tran.getCode());
        }
        tran.setRefHeaderCode(Optional.ofNullable(refHeaderCode).orElse(header.getCode()));
        tran.setId(SnowflakeId.getInstance().nextId());
        tran.setCode(null);
        tran.setInvHeaderId(header.getId());
        tran.setLocationId(Optional.ofNullable(tran.getLocationId()).orElse(tran.getWarehouseId()));
        tran.setTransDate(header.getTransDate());
        tran.setCreateDate(context.getRequestTime());
        tran.setCreateBy(header.getCreateBy());
        tran.setModifiedDate(context.getRequestTime());
        tran.setUpdateBy(header.getUpdateBy());
        tran.setNew(true);
        tran.setVersion(0L);
        tran.setTotalAmount(
                Optional.ofNullable(tran.getQuantity())
                        .map(BigDecimal::valueOf)
                        .orElse(BigDecimal.ZERO)
                        .multiply(
                                Optional.ofNullable(tran.getUnitCost())
                                        .map(BigDecimal::valueOf)
                                        .orElse(BigDecimal.ZERO)
                        )
        );
    }

    public static boolean isNoCost(Map<String, String> pricingMethodByMap, ItemSiteKey itemKey) {
        return Optional.ofNullable(pricingMethodByMap.get(itemKey.toKey()))
                .map(ApplicationConstants.PricingMethod::fromValue)
                .filter(ApplicationConstants.PricingMethod.NO_COST::equals)
                .isPresent();
    }

    public static ItemSiteKey convertItemKey(String itemSiteKey) {
        String[] parts = StringUtils.splitKey(itemSiteKey, 3);
        String unit = parts[0];
        Long itemId = Long.valueOf(parts[1]);
        Long siteId = Long.valueOf(parts[2]);

        return new ItemSiteKey(unit, itemId, siteId);
    }

    public record ItemSiteKey(
            String unit,
            Long itemId,
            Long siteId
    ) {
        public String toKey() {
            return StringUtils.buildMultiKey(unit, String.valueOf(itemId), String.valueOf(siteId));
        }
    }

    private void saveBatchOptionAll(RequestContext context, HeaderRequest req) {
        Connection conn = null;
        DataSource ds = null;
        try {
            ds = getDataSource(context);
            conn = DataSourceUtils.getConnection(ds);
            conn.setAutoCommit(false);

            // Save InvTransaction
            invTransactionCustomRepo.processSaveAll(conn, context, req.getInvTransactions());

            // Save LotTransaction
            lotTransactionCustomRepo.processSaveAll(conn, context, req.getLotTransactions());

            // Save InvAccounting
            invAccountingCustomRepo.processSaveAll(conn, context, req.getInvAccountings());

            // Save LotMaster
            lotMasterCustomRepo.processSaveAll(conn, context, req.getLotMasters());

            // Save LotHistory
            lotHistoryCustomRepo.processSaveAll(conn, context, req.getLotHistories());

            // Save ItemWarehouse
            itemWarehouseCustomRepo.processSaveAll(conn, context, req.getItemWarehouses());

            // Save ItemWarehouseHistory
            itemWarehouseHistoryCustomRepo.processSaveAll(conn, context, req.getItemWarehouseHistories());

            // Save ItemSite
            itemSiteCustomRepo.processSaveAll(conn, context, req.getItemSites());

            // Save ItemSiteHistory
            itemSiteHistoryCustomRepo.processSaveAll(conn, context, req.getItemSiteHistories());

            // Save Header
            invHeaderCustomRepo.processSaveAll(conn, context, req.getHeaders());

            conn.commit();
        } catch (Exception e) {
            log.error("---> saveBatchOptionAll error", e);
            try {
                if (conn != null) conn.rollback();
            } catch (Exception ex) {
            }
            throw new BusinessException(e.getMessage(), e);
        } finally {
            DataSourceUtils.releaseConnection(conn, ds);
        }
    }

    public DataSource getDataSource(RequestContext context) {
        try {
            TenantManager tenantManager = StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            return tenantManager.getCurrentDataSource();
        } catch (Exception e) {
            log.error("---> SyncInvoiceService.getDataSource() ---> Error: {}", e.getMessage(), e);
        }
        return null;
    }

}