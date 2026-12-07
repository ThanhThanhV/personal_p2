package com.xdp.inv.service;

import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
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
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Connection;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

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
    final MdItemExchangeService mdItemExchangeService;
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
    final AccountUsageValidator accountUsageValidator;

    final MdInventoryCatalog mdCatalog;
    final DataSource springDataSource;
    final TransactionTemplate transactionTemplate;


    public Object processSync(EventRequest<List<Map<String, Object>>> record, boolean isThrow) {
        RequestContext context = RequestContext.of(record.getCompanyId(), "system");

        List<Map<String, Object>> rawHeaders = record.getPayload();

        HeaderRequest request = prepareData(context, rawHeaders);
        // Giữ contract cũ: batch hoàn tất từng phiếu độc lập. Spring sở hữu commit,
        // không commit connection thủ công làm kết thúc nhầm transaction của caller.
        TransactionTemplate invoiceTransaction = new TransactionTemplate(transactionTemplate.getTransactionManager());
        invoiceTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        for (Map<String, Object> rawHeader : rawHeaders) {
            String refCode = (String) Optional.ofNullable(rawHeader.get("refCode")).orElse("UNKNOWN_CODE");

            logSyncDataService.logProcess(
                    context,
                    refCode,
                    "SyncInvoiceService.processSync",
                    ApplicationConstants.AdjustType.INVOICE.getValue(),
                    () -> invoiceTransaction.execute(status -> {
                        processHeader(context, rawHeader, request, isThrow);
                        return null;
                    }),
                    isThrow
            );
        }

        if (ObjectUtils.isNotEmpty(request.getErrors())) {
            return Map.of(
                    "status", "error",
                    "count", request.getHeaders().size(),
                    "errors", request.getErrors()
            );
        }

        return Map.of(
                "status", "success",
                "count", request.getHeaders().size(),
                "errors", request.getErrors()
        );
    }

    @SuppressWarnings("unchecked")
    private HeaderRequest prepareData(
            RequestContext context,
            List<Map<String, Object>> rawHeaders
    ) {
        // COLLECT CODES & IDS
        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> refIds = new HashSet<>();
        Map<String, TransCoaDTO> transCoaMap = new HashMap<>();

        for (Map<String, Object> mapHeader : rawHeaders) {
            InvHeaderDTO header = JsonObject.mapFrom(mapHeader).mapTo(InvHeaderDTO.class);

            if (ObjectUtils.isNotEmpty(header.getTransCode())) {
                transCoaMap.computeIfAbsent(
                        header.getTransCode(),
                        code -> executeErpMdService.getTransByCode(context, code)
                );
            }

            List<Map<String, Object>> trans = mapHeader.get("transactions") instanceof List<?> list
                    ? (List<Map<String, Object>>) list
                    : Collections.emptyList();

            if (ObjectUtils.isEmpty(trans)) continue;

            for (Map<String, Object> t : trans) {
                InvTransactionDTO dto = JsonObject.mapFrom(t).mapTo(InvTransactionDTO.class);

                Optional.ofNullable(dto.getItemCode()).ifPresent(itemCodes::add);
                Optional.ofNullable(dto.getSiteCode()).ifPresent(siteCodes::add);
                Optional.ofNullable(dto.getWarehouseCode()).ifPresent(warehouseCodes::add);
                Optional.ofNullable(dto.getItemId()).ifPresent(itemIds::add);
                Optional.ofNullable(dto.getSiteId()).ifPresent(siteIds::add);
                Optional.ofNullable(dto.getWarehouseId()).ifPresent(warehouseIds::add);
                Optional.ofNullable(dto.getRefId()).ifPresent(refIds::add);
            }
        }

        // LOAD DATA
        Map<String, SiteDTO> siteDTOMap = mdCatalog.sitesByCodes(context, siteCodes);
        Map<String, WarehouseDTO> warehouseDTOMap = mdCatalog.warehousesByCodes(context, warehouseCodes);
        Map<String, ItemDTO> itemDTOMap = mdCatalog.itemsWithExchangesByCodes(context, itemCodes);
        mdCatalog.itemsWithExchangesByIds(context, itemIds).values().forEach(dto -> itemDTOMap.put(dto.getCode(), dto));
        mdCatalog.sitesByIds(context, siteIds).values().forEach(dto -> siteDTOMap.put(dto.getCode(), dto));
        mdCatalog.warehousesByIds(context, warehouseIds).values().forEach(dto -> warehouseDTOMap.put(dto.getCode(), dto));

        Map<Long, LotMasterDTO> lotMasterMap =
                lotService.getLotMasterMapByRefIds(context, refIds);

        Map<String, ItemWarehouseDTO> itemWarehouseMap =
                itemWarehouseService.getItemWarehouseDTOByMap(context, siteCodes, warehouseCodes, itemCodes);

        Map<String, ItemSiteDTO> itemSiteMap =
                itemSiteService.getItemSiteDTOByMap(context, siteCodes, itemCodes);

        boolean isCompany = configService.isCompany(context);

        // INIT REQUEST CONTEXT
        return HeaderRequest.builder()
                .siteDTOMap(siteDTOMap)
                .warehouseDTOMap(warehouseDTOMap)
                .itemDTOMap(itemDTOMap)
                .lotMasterMap(lotMasterMap)
                .itemWarehouseMap(itemWarehouseMap)
                .itemSiteMap(itemSiteMap)
                .transCoaMap(transCoaMap)
                .postableAccountCodes(accountUsageValidator.loadPostableAccountCodes(
                        context, "SyncInvoiceService.prepareData"))
                .isCompany(isCompany)
                // errors
                .errors(new HashMap<>())
                .build();
    }


    @SuppressWarnings("unchecked")
    private void processHeader(
            RequestContext context,
            Map<String, Object> mapHeader,
            HeaderRequest request,
            boolean isThrow
    ) {
        InvHeaderDTO header = JsonObject.mapFrom(mapHeader).mapTo(InvHeaderDTO.class);

        copyHeader(context, header, false);

        // LOAD DATA
        List<Map<String, Object>> rawTrans = mapHeader.get("transactions") instanceof List<?> list
                ? (List<Map<String, Object>>) list
                : Collections.emptyList();

        if (ObjectUtils.isEmpty(rawTrans)) {
            ValidateUtils.handleErrorByKey(
                    request.getErrors(),
                    header.getCode(),
                    ApplicationConstants.ValidationCode.not_found_data,
                    isThrow
            );
            return;
        }

        // PREPARE RESULT
        AtomicReference<BigDecimal> totalAmountRef = new AtomicReference<>(BigDecimal.ZERO);
        Map<Long, LotTransactionDTO> lotTranMap = new HashMap<>();

        List<InvHeaderDTO> headers = new ArrayList<>();
        List<LotHistoryDTO> lotHistories = new ArrayList<>();
        List<ItemSiteHistoryDTO> itemSiteHistories = new ArrayList<>();
        List<ItemWarehouseHistoryDTO> itemWarehouseHistories = new ArrayList<>();
        List<InvTransactionDTO> invTransactions = new ArrayList<>();
        List<InvAccountingDTO> invAccountings = new ArrayList<>();

        // PROCESS TRANSACTION
        for (Map<String, Object> mapTran : rawTrans) {
            InvTransactionDTO tran = JsonObject.mapFrom(mapTran).mapTo(InvTransactionDTO.class);

            ItemDTO item = findItem(request.getItemDTOMap(), tran);
            SiteDTO site = findSite(request.getSiteDTOMap(), tran);
            WarehouseDTO warehouse = findWarehouse(request.getWarehouseDTOMap(), tran);

            if (tran.getItemId() != null && item == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_not_found_id);
            }
            if (tran.getSiteId() != null && site == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.site_validate_not_found_id);
            }
            if (tran.getWarehouseId() != null && warehouse == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_validate_not_found_id);
            }

            if (item != null) {
                tran.setItemId(item.getId());
                tran.setItemCode(item.getCode());
                // Snapshot theo Item tại thời điểm phát sinh giao dịch.
                tran.setPricingMethod(item.getPricingMethod());
            }
            if (site != null) {
                tran.setSiteId(site.getId());
                tran.setSiteCode(site.getCode());
            }
            if (warehouse != null) {
                tran.setWarehouseId(warehouse.getId());
                tran.setWarehouseCode(warehouse.getCode());
            }

            // Khong dieu chinh so luong
            tran.setQuantity(BigDecimal.ZERO);

            String itemSiteKey = RedisLockService.LockKeyBuilder.itemSite(
                    context.getCompanyId(), tran.getItemCode(), tran.getSiteCode()
            );

            String itemWhKey = RedisLockService.LockKeyBuilder.itemWarehouse(
                    context.getCompanyId(), tran.getItemCode(), tran.getSiteCode(), tran.getWarehouseCode()
            );

            redisLockService.executeMultiLock(
                    List.of(itemSiteKey, itemWhKey),
                    () -> {
                        copyTransaction(context, header, tran, header.getCode(), true);

                        totalAmountRef.updateAndGet(current ->
                                current.add(Optional.ofNullable(tran.getAdjustInvDiffAmount()).orElse(BigDecimal.ZERO))
                        );

                        ItemDTO itemDTO = request.getItemDTOMap().get(tran.getItemCode());
                        if (ObjectUtils.isEmpty(itemDTO)) {
                            ValidateUtils.handleErrorByKey(request.getErrors(), header.getCode(),
                                    ApplicationConstants.ValidationCode.item_validate_not_found, isThrow);
                            return null;
                        }

                        BigDecimal qty = ObjectUtils.getIfNull(tran.getQuantity(), BigDecimal.ZERO);
                        String baseUnit = tran.getUnit();

                        if (itemDTO.getUnit() != null
                                && !itemDTO.getUnit().equals(tran.getUnit())
                                && qty.compareTo(BigDecimal.ZERO) > 0) {

                            qty = mdItemExchangeService.convertQuantity(
                                    context,
                                    tran.getItemCode(),
                                    tran.getUnit(),
                                    itemDTO.getUnit(),
                                    qty, itemDTO
                            );

                            baseUnit = itemDTO.getUnit();
                        }

                        processUpdateLotForInvoice(
                                context, tran, baseUnit, qty, header, request, lotTranMap, isThrow
                        );

                        TransCoaDTO transCoa = request.getTransCoaMap().get(header.getTransCode());

                        invAccountingService.buildInvAccounting(
                                context, request, header, tran, itemDTO, transCoa,
                                invAccountings, isThrow
                        );
                        invAccountingService.validateTransactionPostingAccounts(
                                context, tran, request.getPostableAccountCodes(),
                                "SyncInvoiceService.transaction");

                        invTransactions.add(tran);

                        return null;
                    },
                    3, // retry
                    500 // wait ms
            );
        }

        if (ObjectUtils.isNotEmpty(request.getErrors())) {
            throw new BusinessException("---> Errors: " + request.getErrors());
        }

        header.setTotalAmount(totalAmountRef.get());
        headers.add(header);

        List<LotTransactionDTO> lotTransactions = new ArrayList<>(lotTranMap.values());

        // CALCULATION
        processCalculation(
                context,
                header,
                request,
                lotHistories,
                itemWarehouseHistories,
                itemSiteHistories,
                lotTransactions,
                isThrow
        );

        // Gan du lieu
        request.setHeaders(headers);
        request.setLotHistories(lotHistories);
        request.setItemWarehouseHistories(itemWarehouseHistories);
        request.setItemSiteHistories(itemSiteHistories);
        request.setInvTransactions(invTransactions);
        request.setInvAccountings(invAccountings);
        request.setLotTransactions(lotTransactions);

        if (ObjectUtils.isNotEmpty(request.getErrors())) {
            throw new BusinessException("---> Errors: " + request.getErrors());
        }

        // Luu batch
        saveBatchOptionAll(context, header, request);
    }

    private void processCalculation(
            RequestContext context,
            InvHeaderDTO header,
            HeaderRequest request,
            List<LotHistoryDTO> lotHistories,
            List<ItemWarehouseHistoryDTO> itemWarehouseHistories,
            List<ItemSiteHistoryDTO> itemSiteHistories,
            List<LotTransactionDTO> lotTransactions,
            boolean isThrow
    ) {
        if (ObjectUtils.isEmpty(lotTransactions)) {
            ValidateUtils.handleErrorByKey(
                    request.getErrors(),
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
        Map<String, BigDecimal> totalAvailableMap = new HashMap<>();

        Map<String, LotMasterDTO> lotMasterByKey = new HashMap<>(request.getLotMasterMap().size());

        for (LotMasterDTO lot : request.getLotMasterMap().values()) {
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
                BigDecimal baseQty = mdItemExchangeService.convertQuantity(
                        context, tran.getItemCode(), tran.getUnit(), tran.getUnitBase(), tran.getQuantity(),
                        request.getItemDTOMap().get(tran.getItemCode()));
                tran.setUnit(tran.getUnitBase());
                tran.setQuantity(baseQty);
            }

            String itemSiteKey = tran.buildKeyItemSite(request.isCompany(), tran);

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

            BigDecimal adjustQty = ObjectUtils.getIfNull(tran.getQuantity(), BigDecimal.ZERO);
            BigDecimal adjustCost = ObjectUtils.getIfNull(tran.getUnitCost(), BigDecimal.ZERO);

            if (adjustCost.compareTo(BigDecimal.ZERO) > 0) {
                updated.setUnitCost(adjustCost);
            }

            BigDecimal newAvailable = increase
                    ? updated.getAvailable().add(adjustQty)
                    : updated.getAvailable().subtract(adjustQty);

            if (newAvailable.compareTo(BigDecimal.ZERO) < 0) {
                ValidateUtils.handleErrorByKey(
                        request.getErrors(),
                        header.getCode(),
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity,
                        isThrow
                );
                continue;
            }

            updated.setAvailable(newAvailable);

            if (newAvailable.compareTo(BigDecimal.ZERO) == 0) {
                updated.setStatus(ApplicationConstants.STATUS_INACTIVE);
            } else if (updated.getStatus() == null) {
                updated.setStatus(ApplicationConstants.STATUS_ACTIVE);
            }

            updated.setTotalAmount(
                    newAvailable.multiply(
                            Optional.ofNullable(updated.getUnitCost()).orElse(BigDecimal.ZERO)
                    )
            );

            // history
            lotHistories.add(
                    LotHistoryDTO.buildHistory(updated, old, header, tran,
                            increase
                                    ? ApplicationConstants.Command.INCREASE.name()
                                    : ApplicationConstants.Command.DECREASE.name())
            );

            // Update map
            request.getLotMasterMap().put(updated.getId(), updated);

            // ITEM WAREHOUSE
            BigDecimal adjustQtyWh = allowAdjust
                    ? adjustQty
                    : updated.getAvailable();

            String whKey = updated.buildKeyItemWarehouse(updated);

            ItemWarehouseDTO whDTO = ItemWarehouseDTO.processItemWarehouse(
                    whKey,
                    header,
                    updated,
                    tran,
                    adjustQtyWh,
                    request.getItemWarehouseMap(),
                    itemWarehouseHistories,
                    increase
            );

            request.getItemWarehouseMap().put(whKey, whDTO);

            // ITEM SITE TOTAL AVAILABLE
            String itemSiteKey = updated.buildKeyItemSite(request.isCompany(), updated);

            totalAvailableMap.merge(itemSiteKey, updated.getAvailable(), BigDecimal::add);
        }

        // PROCESS ITEM SITE (O(n))
        for (Map.Entry<String, List<LotTransactionDTO>> entry : groupByItemSite.entrySet()) {
            String itemSiteKey = entry.getKey();
            List<LotTransactionDTO> trans = entry.getValue();

            ItemSiteDTO itemSiteDTO = processItemSiteForAdjust(
                    context,
                    header,
                    itemSiteKey,
                    request.getItemSiteMap(),
                    totalAvailableMap,
                    pricingMethodMap,
                    lastTranMap,
                    trans,
                    itemSiteHistories,
                    increase
            );

            request.getItemSiteMap().put(itemSiteKey, itemSiteDTO);
        }
    }

    private void processUpdateLotForInvoice(
            RequestContext context,
            InvTransactionDTO invTransaction,
            String baseUnit,
            BigDecimal baseQuantity,
            InvHeaderDTO invHeader,
            HeaderRequest request,
            Map<Long, LotTransactionDTO> lotTranMap,
            boolean isThrow
    ) {
        invTransaction.setHeaderId(invHeader.getId());
        invTransaction.setHeaderCode(invHeader.getCode());
        invTransaction.setUnitBase(baseUnit);

        if (ObjectUtils.isEmpty(request.getLotMasterMap())) {
            ValidateUtils.handleErrorByKey(request.getErrors(), invHeader.getCode(),
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found, isThrow);
            return;
        }

        LotMasterDTO lotMasterDTO = request.getLotMasterMap().get(invTransaction.getRefId());
        if (ObjectUtils.isEmpty(lotMasterDTO)) {
            ValidateUtils.handleErrorByKey(request.getErrors(), invHeader.getCode(),
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found, isThrow);
            return;
        }

        String lotKey = RedisLockService.LockKeyBuilder.lot(
                context.getCompanyId(), lotMasterDTO.getCode()
        );

        redisLockService.execute(lotKey, () -> {
            BigDecimal currentAvailable = request.getLotRemainMap().computeIfAbsent(
                    lotMasterDTO.getId(),
                    k -> Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(BigDecimal.ZERO)
            );

            if (currentAvailable.compareTo(BigDecimal.ZERO) <= 0) {
                ValidateUtils.handleErrorByKey(
                        request.getErrors(),
                        invHeader.getCode(),
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity,
                        isThrow
                );
                return null;
            }

            BigDecimal deduct = currentAvailable.min(baseQuantity);

            // update remain
            request.getLotRemainMap().put(
                    lotMasterDTO.getId(),
                    currentAvailable.subtract(deduct)
            );

            BigDecimal currentUnitCost = Optional.ofNullable(lotMasterDTO.getUnitCost())
                    .orElse(BigDecimal.ZERO);

            BigDecimal adjustInvDiffAmount = invTransaction.getAdjustInvDiffAmount();
            if (ObjectUtils.isEmpty(adjustInvDiffAmount)) {
                ValidateUtils.handleErrorByKey(request.getErrors(), invHeader.getCode(),
                        ApplicationConstants.ValidationCode.transaction_validate_not_found_unit_cost_adjust, isThrow);
                return null;
            }

            BigDecimal inputQuantity = Optional.ofNullable(invTransaction.getQuantity()).orElse(BigDecimal.ZERO);

            BigDecimal adjustedValue = inputQuantity.multiply(currentUnitCost);
            BigDecimal differentialValue = adjustedValue.add(adjustInvDiffAmount);

            // Don gia dieu chinh (ADJ-OUT da doi adjustInvDiffAmount sang so duong o copyTransaction)
            boolean isDecrease = ApplicationConstants.TransactionType.ADJ_OUT.getValue()
                    .equals(invHeader.getTransaction());
            BigDecimal currentLotTotal = currentUnitCost.multiply(currentAvailable);
            BigDecimal adjustedLotTotal = isDecrease
                    ? currentLotTotal.subtract(differentialValue)
                    : currentLotTotal.add(differentialValue);
            BigDecimal adjustUnitCost = adjustedLotTotal.divide(currentAvailable, MathContext.DECIMAL128);

            // Gan du lieu
            invTransaction.setUnitCost(adjustUnitCost);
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

            lotTranMap.put(lotTransactionDTO.getId(), lotTransactionDTO);

            invTransaction.setLotCode(lotMasterDTO.getCode());
            invTransaction.setLotId(lotMasterDTO.getId());
            invTransaction.setLocationId(lotMasterDTO.getLocationId());
            invTransaction.setLocationCode(lotMasterDTO.getLocationCode());

            if (baseQuantity.compareTo(currentAvailable) > 0) {
                ValidateUtils.handleErrorByKey(request.getErrors(), invHeader.getCode(),
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity, isThrow);
            }

            return null;
        });
    }

    private ItemDTO findItem(Map<String, ItemDTO> items, InvTransactionDTO transaction) {
        if (transaction.getItemId() != null) {
            return items.values().stream().filter(dto -> transaction.getItemId().equals(dto.getId())).findFirst().orElse(null);
        }
        return items.get(transaction.getItemCode());
    }

    private SiteDTO findSite(Map<String, SiteDTO> sites, InvTransactionDTO transaction) {
        if (transaction.getSiteId() != null) {
            return sites.values().stream().filter(dto -> transaction.getSiteId().equals(dto.getId())).findFirst().orElse(null);
        }
        return sites.get(transaction.getSiteCode());
    }

    private WarehouseDTO findWarehouse(Map<String, WarehouseDTO> warehouses, InvTransactionDTO transaction) {
        if (transaction.getWarehouseId() != null) {
            return warehouses.values().stream().filter(dto -> transaction.getWarehouseId().equals(dto.getId())).findFirst().orElse(null);
        }
        return warehouses.get(transaction.getWarehouseCode());
    }

    public static ItemSiteDTO processItemSiteForAdjust(
            RequestContext context,
            InvHeaderDTO invHeaderDTO,
            String itemSiteKey,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<String, BigDecimal> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, LotTransactionDTO> lastTransactionByMap,
            List<LotTransactionDTO> transactions,
            List<ItemSiteHistoryDTO> itemSiteHistoryDTOs,
            boolean increase
    ) {
        ItemSiteKey itemKey = convertItemKey(itemSiteKey);
        String key = itemKey.toKey();

        // CALC TOTAL
        BigDecimal totalAdjustAmount = BigDecimal.ZERO;
        BigDecimal totalAdjustQty = BigDecimal.ZERO;
        boolean standardCostMethod = ApplicationConstants.PricingMethod.isStandardCost(
                pricingMethodByMap.get(key));

        for (LotTransactionDTO r : transactions) {
            BigDecimal qty = ObjectUtils.getIfNull(r.getQuantity(), BigDecimal.ZERO);
            BigDecimal cost = !increase && standardCostMethod
                    ? ObjectUtils.getIfNull(r.getUnitCostAtTime(), BigDecimal.ZERO)
                    : ObjectUtils.getIfNull(r.getUnitCost(), BigDecimal.ZERO);

            if (Set.of(ApplicationConstants.AdjustType.IN.getValue(),
                            ApplicationConstants.AdjustType.AUDIT.getValue())
                    .contains(invHeaderDTO.getType())) {

                if (qty.compareTo(BigDecimal.ZERO) != 0) {
                    totalAdjustAmount = totalAdjustAmount.add(
                            qty.abs().multiply(cost)
                    );
                }
            } else {
                totalAdjustAmount = totalAdjustAmount.add(
                        Optional.ofNullable(r.getTotalAmount())
                                .orElse(BigDecimal.ZERO)
                );
            }

            totalAdjustQty = totalAdjustQty.add(qty);
        }

        // LOAD / CREATE
        ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(key);
        Map<String, Object> oldData = new HashMap<>();

        if (itemSiteDTO == null) {
            LotTransactionDTO reference = transactions.getFirst();
            ItemSite itemSite = ItemSite.of(context, reference.getSiteId(), reference.getItemId(), itemKey.unit);
            itemSiteDTO = MapperUtils.copy(itemSite, new ItemSiteDTO());

            itemSiteDTO.setAvailable(totalAvailableByMap.getOrDefault(key, BigDecimal.ZERO));
            itemSiteDTO.setDescription("AUTO CREATE FROM ADJUST");
        } else {
            oldData = ItemSiteDTO.buildOldData(itemSiteDTO);
        }

        // CALC COST
        BigDecimal oldAvailable = ObjectUtils.getIfNull(itemSiteDTO.getAvailable(), BigDecimal.ZERO);
        BigDecimal oldAvgCost = ObjectUtils.getIfNull(itemSiteDTO.getAverageCost(), BigDecimal.ZERO);

        BigDecimal oldAmount = oldAvailable.multiply(oldAvgCost);

        BigDecimal newQty = increase
                ? oldAvailable.add(totalAdjustQty)
                : oldAvailable.subtract(totalAdjustQty);

        BigDecimal newAmount = increase
                ? oldAmount.add(totalAdjustAmount)
                : oldAmount.subtract(totalAdjustAmount);

        BigDecimal avgCost = newQty.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO
                : newAmount.divide(newQty, MathContext.DECIMAL128);

        itemSiteDTO.setAverageCost(avgCost);
        itemSiteDTO.setAvailable(newQty);

        // COST METHOD
        LotTransactionDTO lastTran = lastTransactionByMap.get(key);
        String pricingMethod = pricingMethodByMap.get(key);

        if (ObjectUtils.isNotEmpty(lastTran)) {
            if (ObjectUtils.isNotEmpty(lastTran.getUnitCost())) {
                itemSiteDTO.setLastCost(lastTran.getUnitCost());
            }

        }

        if (standardCostMethod) {
            itemSiteDTO.setStandardCost(CalculationBusiness.requireStandardCost(
                    lastTran == null ? null : lastTran.getStandardCost()));
        } else {
            itemSiteDTO.setStandardCost(avgCost);
        }

        if (isNoCost(pricingMethodByMap, itemKey)) {
            itemSiteDTO.setStandardCost(BigDecimal.ZERO);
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

    private void setTransCode(InvHeaderDTO header) {
        // Transaction -> TransCode mapping
        String transaction = header.getTransaction();
        if (Objects.equals(transaction, ApplicationConstants.TransactionType.ADJ_IN.getValue())) {
            header.setTransCode("INV-05");
        } else if (Objects.equals(transaction, ApplicationConstants.TransactionType.ADJ_OUT.getValue())) {
            header.setTransCode("INV-24");
        }
    }

    private void copyHeader(RequestContext context, InvHeaderDTO header, boolean isKeepCode) {
        // Normalize dates
        if (ObjectUtils.isEmpty(header.getDocumentDate())) {
            header.setDocumentDate(header.getTransDate());
        }

        // Transaction -> TransCode mapping
        // setTransCode(header);

        // Context + user
        String uid = header.getCreateBy();
        if (ObjectUtils.isNotEmpty(uid)) {
            context.setRequester(uid);
        }

        // 4. Default values
        header.setId(SnowflakeId.getInstance().nextId());
        header.setCurrency(Optional.ofNullable(header.getCurrency()).orElse("VND"));

        if ("VND".equals(header.getCurrency())) {
            header.setExchangeRate(BigDecimal.ONE);
        }

        header.setTransType(Optional.ofNullable(header.getTransaction()).orElse(header.getTransType()));

        // Static fields
        String invoiceType = ApplicationConstants.AdjustType.INVOICE.getValue();
        header.setRefType(invoiceType);
        header.setType(invoiceType);

        header.setNew(true);
        header.setVersion(0L);
        header.setApplication(ApplicationConstants.Application.scm_invoice_service.getValue());

        // Audit fields
        header.setCreateDate(context.getRequestTime());
        header.setCreateBy(uid);
        header.setModifiedDate(context.getRequestTime());
        header.setUpdateBy(uid);

        header.setStatus(header.getSyncAuto()
                ? ApplicationConstants.STATUS_APPROVED
                : ApplicationConstants.STATUS_NEW);

        // Code generation
        if (!isKeepCode) {
            header.setCode(generateCode(context, header));
        }
        header.setDocumentNo(generateDocumentCode(context, header.getTransDate(), header.getTransaction()));
    }

    private void copyTransaction(RequestContext context, InvHeaderDTO header, InvTransactionDTO tran, String refHeaderCode, boolean keepRef) {
        if (!keepRef) {
            tran.setRefId(tran.getId());
            tran.setRefCode(tran.getCode());
        }
        if (Objects.equals(header.getTransaction(), ApplicationConstants.TransactionType.ADJ_OUT.getValue())) {
            if (tran.getAdjustInvDiffAmount().compareTo(BigDecimal.ZERO) < 0) {
                tran.setAdjustInvDiffAmount(tran.getAdjustInvDiffAmount().abs());
            }
        }
        tran.setRefHeaderCode(Optional.ofNullable(refHeaderCode).orElse(header.getCode()));
        tran.setId(SnowflakeId.getInstance().nextId());
        tran.setCode(null);
        tran.setInvHeaderId(header.getId());
        tran.setLocationCode(Optional.ofNullable(tran.getLocationCode()).orElse(tran.getWarehouseCode()));
        tran.setTransDate(header.getTransDate());
        tran.setCreateDate(context.getRequestTime());
        tran.setCreateBy(header.getCreateBy());
        tran.setModifiedDate(context.getRequestTime());
        tran.setUpdateBy(header.getUpdateBy());
        tran.setNew(true);
        tran.setVersion(0L);
        tran.setTotalAmount(
                Optional.ofNullable(tran.getQuantity())
                        .orElse(BigDecimal.ZERO)
                        .multiply(
                                Optional.ofNullable(tran.getUnitCost())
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

        if (ObjectUtils.isEmpty(parts) || parts.length != 3) {
            throw new IllegalArgumentException("Invalid itemSiteKey: " + itemSiteKey);
        }

        String unit = parts[0];
        String itemCode = parts[1];
        String siteCode = "NULL".equalsIgnoreCase(parts[2])
                ? StringUtils.EMPTY
                : parts[2];

        return new ItemSiteKey(unit, itemCode, siteCode);
    }

    public record ItemSiteKey(
            String unit,
            String itemCode,
            String siteCode
    ) {
        public String toKey() {
            return StringUtils.buildMultiKey(unit, String.valueOf(itemCode), ObjectUtils.isEmpty(siteCode) ? StringUtils.EMPTY : siteCode);
        }
    }

    private void saveBatchOptionAll(RequestContext context, InvHeaderDTO header, HeaderRequest req) {
        List<LotMasterDTO> lotMasters = new ArrayList<>(req.getLotMasterMap().values());
        List<ItemWarehouseDTO> itemWarehouses = new ArrayList<>(req.getItemWarehouseMap().values());
        List<ItemSiteDTO> itemSites = new ArrayList<>(req.getItemSiteMap().values());

        Connection conn = null;
        DataSource ds = null;
        try {
            ds = getDataSource(context);
            conn = DataSourceUtils.getConnection(ds);
            if (!DataSourceUtils.isConnectionTransactional(conn, ds)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_transaction_required);
            }

            // Save InvTransaction
            invTransactionCustomRepo.processSaveAll(conn, context, req.getInvTransactions());

            // Save LotTransaction
            lotTransactionCustomRepo.processSaveAll(conn, context, req.getLotTransactions());

            // Save InvAccounting
            invAccountingCustomRepo.processSaveAll(conn, context, req.getInvAccountings());

            // Save LotMaster
            lotMasterCustomRepo.processSaveAll(conn, context, lotMasters);

            // Save LotHistory
            lotHistoryCustomRepo.processSaveAll(conn, context, req.getLotHistories());

            // Save ItemWarehouse
            itemWarehouseCustomRepo.processSaveAll(conn, context, itemWarehouses);

            // Save ItemWarehouseHistory
            itemWarehouseHistoryCustomRepo.processSaveAll(conn, context, req.getItemWarehouseHistories());

            // Save ItemSite
            itemSiteCustomRepo.processSaveAll(conn, context, itemSites);

            // Save ItemSiteHistory
            itemSiteHistoryCustomRepo.processSaveAll(conn, context, req.getItemSiteHistories());

            // Save Header
            invHeaderCustomRepo.processSaveAll(conn, context, req.getHeaders());

            // Process Sync GL
            if (header != null) {
                if (ObjectUtils.isNotEmpty(req.getInvTransactions())) {
                    header.setTransactions(req.getInvTransactions());
                }
                if (ObjectUtils.isNotEmpty(req.getLotTransactions())) {
                    header.setLotTransactions(req.getLotTransactions());
                }
            }
            List<InvAccountingDTO> accounts = List.copyOf(req.getInvAccountings());
            Set<String> postableCodes = req.getPostableAccountCodes();
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        syncGL(context, header, accounts, postableCodes);
                    } catch (RuntimeException failure) {
                        log.error("Invoice inventory committed but GL sync failed. headerId={}", header.getId(), failure);
                    }
                }
            });
        } catch (Exception e) {
            log.error("---> SyncInvoiceService.saveBatchOptionAll() ---> error: {}", e.getMessage(), e);
            if (e instanceof RuntimeException failure) throw failure;
            throw new BusinessException(e.getMessage(), e);
        } finally {
            DataSourceUtils.releaseConnection(conn, ds);
        }
    }

    public void syncGL(
            RequestContext context, InvHeaderDTO header,
            List<InvAccountingDTO> invAccountings, Set<String> postableAccountCodes
    ) {
        Map<Boolean, List<InvAccountingDTO>> partitioned = invAccountings.stream()
                .collect(Collectors.partitioningBy(acc ->
                        Objects.equals(ApplicationConstants.ItemAccountType.COGS.getValue(), acc.getRefType())
                ));

        List<InvAccountingDTO> cogsAccounts = partitioned.get(true);
        List<InvAccountingDTO> normalAccounts = partitioned.get(false);

        syncByType(context, header, normalAccounts, postableAccountCodes);
        syncByType(context, header, cogsAccounts, postableAccountCodes);
    }

    private void syncByType(
            RequestContext context, InvHeaderDTO header,
            List<InvAccountingDTO> accounts, Set<String> postableAccountCodes
    ) {
        if (accounts == null || accounts.isEmpty()) return;

        List<Long> ids = accounts.stream()
                .map(InvAccountingDTO::getId)
                .toList();

        List<CoElement> elements = coElementService.getByInvAccountIds(context, ids);

        integrationService.syncErpGL(context, header, accounts, elements, postableAccountCodes);
    }

    public DataSource getDataSource(RequestContext context) {
        try {
            TenantManager tenantManager = StaticContextAccessor.getBean(TenantManager.class);
            tenantManager.setCurrentTenant(context.getCompanyId().toString());
            return springDataSource;
        } catch (Exception e) {
            BusinessException failure = new BusinessException(ApplicationConstants.ValidationCode.inv_header_validate_datasource_unavailable);
            failure.initCause(e);
            throw failure;
        }
    }

    private String generateCode(RequestContext context, InvHeaderDTO dto) {
        return supportService.generateCodeDate(
                context,
                ApplicationConstants.EntityType.inv_header,
                null,
                Map.of(ApplicationConstants.GenCodeType.TRANSTYPE.getValue(), dto.getTransType()),
                dto.getTransDate()
        );
    }

    private String generateDocumentCode(RequestContext context, Instant transDate, String transaction) {
        return supportService.generateCodeDate(
                context,
                ApplicationConstants.EntityType.inv_header,
                "document_no",
                Map.of(
                        ApplicationConstants.GenCodeType.INV.getValue(),
                        Optional.ofNullable(transaction).orElse(ApplicationConstants.GenCodeType.INV.getValue())
                ),
                transDate
        );
    }

}
