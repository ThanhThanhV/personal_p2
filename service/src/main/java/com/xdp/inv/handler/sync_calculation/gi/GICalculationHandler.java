package com.xdp.inv.handler.sync_calculation.gi;

import com.xdp.inv.handler.ref_usage.RefUsageSoProcessor;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.handler.sync_calculation.common.CalculationValidator;
import com.xdp.inv.repository.custom.ItemWarehouseAllocationCustomRepo;
import com.xdp.inv.service.ItemWarehouseAllocationService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationState;
import com.xdp.scm_so.sdk.dto.RefUsageSoDTO;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * GI - Goods Issues: Xuat hang
 * Khi phe duyet:
 * - Tinh toan lai So luong hang theo Don vi tinh tren tung Warehouse (ItemWarehouse)
 * - Tinh toan lai gia cua So luong LotMaster theo Pricing method (AVG, FIFO, LIFO , FEFO)
 */
@Component
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GICalculationHandler
        extends AbstractCalculationHandler
        implements CalculationHandler<InvHeaderDTO> {

    @Autowired
    private RefUsageSoProcessor refUsageSoProcessor;

    @Autowired
    private ItemWarehouseAllocationService itemWarehouseAllocationService;

    @Autowired
    private ItemWarehouseAllocationCustomRepo itemWarehouseAllocationCustomRepo;

    @Autowired
    private com.xdp.inv.service.WmsConfigService wmsConfigService;

    @Autowired
    @org.springframework.context.annotation.Lazy
    private com.xdp.inv.handler.pipeline.GIPipelineExecutor giPipelineExecutor;

    private static final ThreadLocal<Boolean> pipelineActive = ThreadLocal.withInitial(() -> false);


    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
    }

    private CalculationResult initAllocation(
            RequestContext context,
            List<InvTransactionDTO> invTransactions
    ) {
        Set<Long> transactionIds = invTransactions.stream()
                .map(InvTransactionDTO::getId)
                .collect(Collectors.toSet());

        // RefId cua InvTransaction se la TransactionId trong ItemWarehouseAllocation
        Set<Long> doTransactionIds = invTransactions.stream()
                .map(InvTransactionDTO::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseAllocationDTO> giAllocationMap =
                itemWarehouseAllocationService.getAllocationDTOByMap(
                        context,
                        transactionIds,
                        ApplicationConstants.AllocationType.GI.getValue()
                );

        Map<Long, ItemWarehouseAllocationDTO> doAllocationMap =
                itemWarehouseAllocationService.getAllocationDTOByMap(
                        context,
                        doTransactionIds,
                        ApplicationConstants.AllocationType.DO.getValue()
                );

        Set<Long> soAllocationIds = doAllocationMap.values()
                .stream()
                .map(ItemWarehouseAllocationDTO::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseAllocationDTO> soAllocationMap =
                itemWarehouseAllocationService.getAllocationDTOByMap(context, soAllocationIds);

        return CalculationResult.builder()
                .giAllocationMap(giAllocationMap)
                .doAllocationMap(doAllocationMap)
                .soAllocationMap(soAllocationMap)
                .build();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        if (pipelineActive.get()) {
            return executeCoreCalculate(context, prevStatus, header, isThrow);
        }

        try {
            pipelineActive.set(true);

            // Lay du lieu InvTransaction
            List<InvTransactionDTO> invTransactions = invTransactionRepo
                    .getInvTransactionDTOsBy(context.getCompanyId(), header.getId(), true)
                    .toList();

            com.xdp.inv.dto.GIVoucherContext voContext = com.xdp.inv.dto.GIVoucherContext.builder()
                    .header(header)
                    .transactions(invTransactions)
                    .build();

            giPipelineExecutor.execute(context, voContext);

            return Map.of("status", "success");
        } finally {
            pipelineActive.remove();
        }
    }

    private Map<String, Object> executeCoreCalculate(RequestContext context, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        Map<String, Object> validate = CalculationValidator.validate(
                header, prevStatus, getType(), checkApprovedStatuses, isThrow
        );

        // Lay du lieu InvTransaction
        List<InvTransactionDTO> invTransactions = invTransactionRepo
                .getInvTransactionDTOsBy(context.getCompanyId(), header.getId(), true)
                .toList();

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), header.getId())
                .toList();

        com.xdp.scm_inv.sdk.dto.TenantWmsConfig wmsConfig = wmsConfigService.getWmsConfig(context);
        CalculationResult result = wmsConfig.isEnableAllocation() ?
                initAllocation(context, invTransactions) :
                CalculationResult.builder().build();

        result.setValidate(validate);
        result.setInvTransactions(invTransactions);
        result.setLotTransactions(lotTransactions);
        result.setValidate(validate);

        // Xu ly tinh toan du lieu
        processCalculation(context, header, result, false, isThrow);

        validate = result.getValidate();

        if ("error".equals(validate.get("status"))) return validate;

        // Save
        super.saveBatchAll(context, header, result, false);

        return validate;
    }

    @Override
    @Transactional
    public Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow) {
        if (ObjectUtils.isEmpty(request)) return null;

        InvHeaderDTO header = request.getHeader();
        List<InvTransactionDTO> invTransactions = request.getInvTransactions();
        List<InvAccountingDTO> invAccountings = request.getInvAccountings();
        List<LotTransactionDTO> lotTransactions = request.getLotTransactions();

        Map<String, Object> validate = CalculationValidator.validate(
                header, ApplicationConstants.STATUS_NEW, getType(), checkApprovedStatuses, isThrow
        );

        com.xdp.scm_inv.sdk.dto.TenantWmsConfig wmsConfig = wmsConfigService.getWmsConfig(context);
        CalculationResult result = wmsConfig.isEnableAllocation() ?
                initAllocation(context, invTransactions) :
                CalculationResult.builder().build();

        result.setValidate(validate);
        result.setInvTransactions(invTransactions);
        result.setInvAccountings(invAccountings);
        result.setLotTransactions(lotTransactions);
        result.setValidate(validate);

        // Xu ly tinh toan du lieu
        processCalculation(context, header, result, true, isThrow);

        validate = result.getValidate();

        if ("error".equals(validate.get("status"))) return validate;

        // Save
        super.saveBatchAll(context, header, result, true);

        return validate;
    }

    private boolean validateInput(
            Map<String, Object> validate,
            List<InvTransactionDTO> invTransactions,
            List<LotTransactionDTO> lotTransactions,
            boolean isThrow
    ) {
        if (ObjectUtils.isEmpty(invTransactions) || ObjectUtils.isEmpty(lotTransactions)) {
            ValidateUtils.handleError(
                    validate,
                    ApplicationConstants.ValidationCode.not_found_data,
                    isThrow
            );
            return true;
        }
        return false;
    }

    private Map<Long, InvTransactionDTO> buildTransactionMap(
            List<InvTransactionDTO> invTransactions
    ) {
        if (ObjectUtils.isEmpty(invTransactions)) {
            return Collections.emptyMap();
        }

        return invTransactions.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(
                        InvTransactionDTO::getId,
                        Function.identity(),
                        (a, b) -> a
                ));
    }

    private void prepareLotTransactionData(
            RequestContext context,
            List<LotTransactionDTO> lotTransactions,
            boolean isCompany,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            Set<String> itemCodes,
            Set<String> lotCodes,
            Map<String, List<LotTransactionDTO>> lotTransactionSiteMap,
            Map<String, List<LotTransactionDTO>> lotTransactionWarehouseMap,
            Map<String, LotTransactionDTO> lastLotTransactionMap,
            Map<String, BigDecimal> totalAvailableMap,
            Map<String, String> pricingMethodByMap,
            Map<String, String> pricingMethodItemByMap
    ) {
        for (LotTransactionDTO tranDTO : lotTransactions) {
            Optional.ofNullable(tranDTO.getSiteCode()).ifPresent(siteCodes::add);
            Optional.ofNullable(tranDTO.getWarehouseCode()).ifPresent(warehouseCodes::add);
            Optional.ofNullable(tranDTO.getItemCode()).ifPresent(itemCodes::add);
            Optional.ofNullable(tranDTO.getLotCode()).ifPresent(lotCodes::add);

            if (!Objects.equals(tranDTO.getUnitBase(), tranDTO.getUnit())) {
                BigDecimal baseQty = itemExchangeService.convertQuantity(
                        context,
                        tranDTO.getItemCode(),
                        tranDTO.getUnit(),
                        tranDTO.getUnitBase(),
                        tranDTO.getQuantity()
                );

                tranDTO.setUnit(tranDTO.getUnitBase());
                tranDTO.setQuantity(baseQty);
            }

            String itemWarehouseKey = CalculationBusiness.buildKeyItemWarehouse(tranDTO);

            lotTransactionWarehouseMap
                    .computeIfAbsent(itemWarehouseKey, k -> new ArrayList<>())
                    .add(tranDTO);

            String itemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, tranDTO);

            lotTransactionSiteMap
                    .computeIfAbsent(itemSiteKey, k -> new ArrayList<>())
                    .add(tranDTO);

            pricingMethodByMap.put(itemSiteKey, tranDTO.getPricingMethod());
            pricingMethodItemByMap.put(tranDTO.getItemCode(), tranDTO.getPricingMethod());

            lastLotTransactionMap.put(itemSiteKey, tranDTO);
        }
    }

    private Map<String, List<LotMasterDTO>> loadLotMasterData(
            RequestContext context,
            InvHeaderDTO header,
            Set<String> lotCodes,
            Set<String> itemCodes,
            Set<String> siteCodes,
            Set<String> warehouseCodes
    ) {
        boolean checkApp = false;

        if (ObjectUtils.isNotEmpty(header.getApplication())) {
            ApplicationConstants.Application app =
                    ApplicationConstants.Application.fromValue(header.getApplication());

            checkApp = app == ApplicationConstants.Application.scm_po_service;
        }

        return checkApp
                ? lotService.getLotMasterDTOGroupByMap(context, lotCodes)
                : lotService.getLotMasterDTOGroupByMap(
                context,
                Set.of("#"),
                itemCodes,
                siteCodes,
                warehouseCodes
        );
    }

    private List<ItemSiteDTO> processItemSiteAverageCost(
            RequestContext context,
            InvHeaderDTO header,
            boolean isCompany,
            Map<String, List<LotTransactionDTO>> lotTransactionSiteMap,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<String, BigDecimal> totalAvailableByMap,
            Map<String, String> pricingMethodByMap,
            Map<String, LotTransactionDTO> lastLotTransactionDTOByMap,
            List<ItemSiteHistoryDTO> processItemSiteHistories
    ) {
        List<ItemSiteDTO> processItemSites = new ArrayList<>();

        lotTransactionSiteMap.forEach((itemSiteKey, list) -> {
            ItemSiteDTO itemSiteDTO = CalculationBusiness.processItemSiteForGI(
                    context,
                    itemSiteKey,
                    header,
                    itemSiteDTOByMap,
                    totalAvailableByMap,
                    pricingMethodByMap,
                    lastLotTransactionDTOByMap,
                    list,
                    processItemSiteHistories,
                    LotTransactionDTO::getQuantity,
                    LotTransactionDTO::getUnitCost,
                    LotTransactionDTO::getStandardCost,
                    LotTransactionDTO::getInvTransactionId
            );

            processItemSites.add(itemSiteDTO);
        });

        return processItemSites;
    }

    private void processAllocation(
            ItemWarehouseDTO itemWarehouseDTO,
            InvTransactionDTO tran,
            BigDecimal qty,
            Map<Long, ItemWarehouseAllocationDTO> giAllocationMap,
            Map<Long, ItemWarehouseAllocationDTO> doAllocationMap,
            Map<Long, ItemWarehouseAllocationDTO> soAllocationMap,
            Map<Long, BigDecimal> remainingAllocationGi,
            Map<Long, BigDecimal> remainingAllocationDo
    ) {
        if (tran == null) {
            return;
        }

        Long tranId = tran.getId();

        // GI RESERVATION
        ItemWarehouseAllocationDTO giAllocation = giAllocationMap.get(tranId);

        if (giAllocation != null) {
            remainingAllocationGi.computeIfAbsent(
                    tranId,
                    k -> Optional.ofNullable(giAllocation.getRemainingQuantity()).orElse(BigDecimal.ZERO)
            );

            BigDecimal remain = remainingAllocationGi.get(tranId);

            if (remain.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal consume = qty.min(remain);

                remain = remain.subtract(consume);

                remainingAllocationGi.put(tranId, remain);

                updateAllocationQuantity(giAllocation, consume);

                BigDecimal allocatedGi = Optional
                        .ofNullable(itemWarehouseDTO.getAllocatedGi())
                        .orElse(BigDecimal.ZERO);

                allocatedGi = allocatedGi.subtract(consume);

                itemWarehouseDTO.setAllocatedGi(allocatedGi.max(BigDecimal.ZERO));
            }
        }

        // DO -> SO RESERVATION
        Long refId = tran.getRefId();

        if (refId == null) {
            return;
        }

        ItemWarehouseAllocationDTO doAllocation = doAllocationMap.get(refId);

        if (doAllocation == null) {
            return;
        }

        remainingAllocationDo.computeIfAbsent(
                refId,
                k -> Optional.ofNullable(doAllocation.getRemainingQuantity()).orElse(BigDecimal.ZERO)
        );

        BigDecimal remain = remainingAllocationDo.getOrDefault(refId, BigDecimal.ZERO);

        if (remain.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        BigDecimal consume = qty.min(remain);

        remain = remain.subtract(consume);

        remainingAllocationDo.put(refId, remain);

        updateAllocationQuantity(doAllocation, consume);

        // SO allocation
        Long soRefId = doAllocation.getRefId();

        if (soRefId != null) {
            ItemWarehouseAllocationDTO soAllocation = soAllocationMap.get(soRefId);

            if (soAllocation != null) {
                BigDecimal soRemain = Optional.ofNullable(soAllocation.getRemainingQuantity()).orElse(BigDecimal.ZERO);
                if (soRemain.compareTo(BigDecimal.ZERO) == 0) {
                    updateAllocationState(soAllocation);
                }
            }
        }

        BigDecimal allocatedSo = Optional
                .ofNullable(itemWarehouseDTO.getAllocatedSo())
                .orElse(BigDecimal.ZERO);

        allocatedSo = allocatedSo.subtract(consume);

        itemWarehouseDTO.setAllocatedSo(allocatedSo.max(BigDecimal.ZERO));
    }

    private void updateWarehouseStock(
            ItemWarehouseDTO itemWarehouseDTO,
            BigDecimal qty
    ) {
        BigDecimal onHand = Optional.ofNullable(itemWarehouseDTO.getOnHand()).orElse(BigDecimal.ZERO);
        onHand = onHand.subtract(qty);

        itemWarehouseDTO.setOnHand(onHand);
        updateItemWarehouseQuantity(itemWarehouseDTO);
    }

    private void updateInvTransactionCost(
            Map<Long, InvTransactionDTO> invTransactionMap,
            Map<Long, BigDecimal> invTransactionTotalAmountMap
    ) {
        if (ObjectUtils.isEmpty(invTransactionTotalAmountMap)) {
            return;
        }

        invTransactionTotalAmountMap.forEach((tranId, totalAmount) -> {
            InvTransactionDTO tran = invTransactionMap.get(tranId);

            if (ObjectUtils.isEmpty(tran)) {
                return;
            }

            tran.setTotalAmount(totalAmount);

            BigDecimal qty = Optional.ofNullable(tran.getQuantity()).orElse(BigDecimal.ZERO);
            if (qty.compareTo(BigDecimal.ZERO) > 0) {
                tran.setUnitCost(
                        totalAmount.divide(
                                qty,
                                6,
                                RoundingMode.HALF_UP
                        )
                );
            }
        });
    }

    private void processCalculation(
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult result,
            boolean isSync,
            boolean isThrow
    ) {
        if (ObjectUtils.isEmpty(result)) {
            return;
        }

        Map<String, Object> validate = result.getValidate();

        Map<Long, ItemWarehouseAllocationDTO> giAllocationMap = result.getGiAllocationMap();
        Map<Long, ItemWarehouseAllocationDTO> doAllocationMap = result.getDoAllocationMap();
        Map<Long, ItemWarehouseAllocationDTO> soAllocationMap = result.getSoAllocationMap();

        List<InvTransactionDTO> invTransactions = result.getInvTransactions();
        List<LotTransactionDTO> lotTransactions = result.getLotTransactions();

        if (validateInput(validate, invTransactions, lotTransactions, isThrow)) {
            result.setValidate(validate);
            return;
        }

        Map<Long, InvTransactionDTO> invTransactionMap = buildTransactionMap(invTransactions);

        boolean isCompany = configService.isCompany(context);

        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();

        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> itemCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        Map<String, List<LotTransactionDTO>> lotTransactionSiteMap = new HashMap<>();
        Map<String, List<LotTransactionDTO>> lotTransactionWarehouseMap = new HashMap<>();
        Map<String, LotTransactionDTO> lastLotTransactionMap = new HashMap<>();

        Map<String, BigDecimal> totalAvailableByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();
        Map<String, String> pricingMethodItemByMap = new HashMap<>();

        prepareLotTransactionData(
                context,
                lotTransactions,
                isCompany,
                siteCodes,
                warehouseCodes,
                itemCodes,
                lotCodes,
                lotTransactionSiteMap,
                lotTransactionWarehouseMap,
                lastLotTransactionMap,
                totalAvailableByMap,
                pricingMethodByMap,
                pricingMethodItemByMap
        );

        Map<String, ItemWarehouseDTO> itemWarehouseDTOByMap =
                itemWarehouseService.getItemWarehouseDTOByMap(context, siteCodes, warehouseCodes, itemCodes);

        Map<String, ItemSiteDTO> itemSiteDTOByMap =
                itemSiteService.getItemSiteDTOByMap(context, siteCodes, itemCodes);

        Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap =
                loadLotMasterData(context, header, lotCodes, itemCodes, siteCodes, warehouseCodes);

        if (ObjectUtils.isEmpty(lotMasterDTOGroupByMap)) {
            ValidateUtils.handleError(
                    validate,
                    ApplicationConstants.ValidationCode.not_support_state,
                    isThrow
            );
            result.setValidate(validate);
            return;
        }

        processItemSites = processItemSiteAverageCost(
                context,
                header,
                isCompany,
                lotTransactionSiteMap,
                itemSiteDTOByMap,
                totalAvailableByMap,
                pricingMethodByMap,
                lastLotTransactionMap,
                processItemSiteHistories
        );

        Map<Long, LotMasterDTO> updateLotMasterDTOByMap = new HashMap<>();
        Map<Long, BigDecimal> remainingAllocationGi = new HashMap<>();
        Map<Long, BigDecimal> remainingAllocationDo = new HashMap<>();
        Map<Long, BigDecimal> invTransactionTotalAmountMap = new HashMap<>();

        lotTransactionWarehouseMap.forEach((itemWarehouseKey, listDTO) -> {
            List<LotMasterDTO> listLotMasterDTO = lotMasterDTOGroupByMap.get(itemWarehouseKey);

            if (ObjectUtils.isEmpty(listLotMasterDTO)) {
                ValidateUtils.handleError(
                        validate,
                        ApplicationConstants.ValidationCode.lot_master_validate_not_found,
                        isThrow
                );
                return;
            }

            ItemWarehouseDTO itemWarehouseDTO = itemWarehouseDTOByMap.get(itemWarehouseKey);

            if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
                ValidateUtils.handleError(
                        validate,
                        ApplicationConstants.ValidationCode.item_warehouse_validate_not_found,
                        isThrow
                );
                return;
            }

            ItemWarehouseDTO oldItemWarehouseDTO =
                    MapperUtils.copy(itemWarehouseDTO, new ItemWarehouseDTO());

            for (LotTransactionDTO dto : listDTO) {
                BigDecimal qty = Optional.ofNullable(dto.getQuantity()).orElse(BigDecimal.ZERO);

                Long tranId = dto.getInvTransactionId();
                InvTransactionDTO tran = invTransactionMap.get(tranId);

                String itemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, dto);
                ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(itemSiteKey);

                String pricingMethod = pricingMethodItemByMap.get(dto.getItemCode());

                if (ApplicationConstants.PricingMethod.AVERAGE.name().equals(pricingMethod)) {
                    BigDecimal avgCost = Optional.ofNullable(itemSiteDTO.getAverageCost()).orElse(BigDecimal.ZERO);
                    dto.setUnitCost(avgCost);

                    BigDecimal totalAmount = avgCost.multiply(qty);

                    dto.setTotalAmount(totalAmount);

                    invTransactionTotalAmountMap.merge(
                            tranId,
                            totalAmount,
                            BigDecimal::add
                    );
                }

                CalculationBusiness.processTransactionDTO(
                        dto,
                        listLotMasterDTO,
                        header,
                        itemWarehouseKey,
                        isSync,
                        processLotHistories,
                        pricingMethodItemByMap,
                        updateLotMasterDTOByMap
                );

                if (tran != null) {
                    processAllocation(
                            itemWarehouseDTO,
                            tran,
                            qty,
                            giAllocationMap,
                            doAllocationMap,
                            soAllocationMap,
                            remainingAllocationGi,
                            remainingAllocationDo
                    );
                }

                updateWarehouseStock(itemWarehouseDTO, qty);

                processItemWarehouseHistories.add(
                        ItemWarehouseHistoryDTO.buildHistory(
                                header,
                                dto,
                                itemWarehouseDTO,
                                oldItemWarehouseDTO
                        )
                );

                oldItemWarehouseDTO =
                        MapperUtils.copy(itemWarehouseDTO, new ItemWarehouseDTO());
            }

            if (!isSync) {
                itemWarehouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);
            }
        });

        updateInvTransactionCost(invTransactionMap, invTransactionTotalAmountMap);

        if ("error".equals(validate.get("status"))) {
            result.setValidate(validate);
            return;
        }

        List<ItemWarehouseAllocationDTO> itemWarehouseAllocations = new ArrayList<>();

        if (ObjectUtils.isNotEmpty(giAllocationMap)) {
            itemWarehouseAllocations.addAll(giAllocationMap.values());
        }
        if (ObjectUtils.isNotEmpty(soAllocationMap)) {
            itemWarehouseAllocations.addAll(soAllocationMap.values());
        }
        if (ObjectUtils.isNotEmpty(doAllocationMap)) {
            itemWarehouseAllocations.addAll(doAllocationMap.values());
        }

        result.setValidate(validate);
        result.setItemWarehouses(new ArrayList<>(itemWarehouseDTOByMap.values()));
        result.setItemWarehouseAllocations(itemWarehouseAllocations);
        result.setItemWarehouseHistories(processItemWarehouseHistories);
        result.setItemSites(processItemSites);
        result.setItemSiteHistories(processItemSiteHistories);
        result.setLots(new ArrayList<>(updateLotMasterDTOByMap.values()));
        result.setLotHistories(processLotHistories);
        result.setLotTransactions(lotTransactions);
    }

    /*private void processCalculation(
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult result,
            boolean isSync,
            boolean isThrow
    ) {
        if (ObjectUtils.isEmpty(result)) {
            return;
        }

        Map<String, Object> validate = result.getValidate();

        Map<Long, ItemWarehouseAllocationDTO> giAllocationMap = result.getGiAllocationMap();
        Map<Long, ItemWarehouseAllocationDTO> doAllocationMap = result.getDoAllocationMap();
        Map<Long, ItemWarehouseAllocationDTO> soAllocationMap = result.getSoAllocationMap();

        List<InvTransactionDTO> invTransactions = result.getInvTransactions();
        List<LotTransactionDTO> lotTransactions = result.getLotTransactions();

        if (ObjectUtils.isEmpty(lotTransactions) || ObjectUtils.isEmpty(invTransactions)) {
            ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_found_data, isThrow);
            result.setValidate(validate);
            return;
        }

        Map<Long, InvTransactionDTO> invTransactionMap =
                invTransactions.stream()
                        .collect(Collectors.toMap(
                                InvTransactionDTO::getId,
                                Function.identity()
                        ));

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);

        // INIT DATA
        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();

        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> itemCodes = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        // Lay danh sach va Map Item tu LotTransaction
        Map<String, List<LotTransactionDTO>> lotTransactionDTOSiteGroupByMap = new HashMap<>();
        Map<String, List<LotTransactionDTO>> lotTransactionDTOWareshouseGroupByMap = new HashMap<>();
        Map<String, LotTransactionDTO> lastLotTransactionDTOByMap = new HashMap<>();
        Map<String, Double> totalAvailableByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();
        Map<String, String> pricingMethodItemByMap = new HashMap<>();

        for (LotTransactionDTO tranDTO : lotTransactions) {
            Optional.ofNullable(tranDTO.getSiteCode()).ifPresent(siteCodes::add);
            Optional.ofNullable(tranDTO.getWarehouseCode()).ifPresent(warehouseCodes::add);
            Optional.ofNullable(tranDTO.getItemCode()).ifPresent(itemCodes::add);
            Optional.ofNullable(tranDTO.getLotCode()).ifPresent(lotCodes::add);

            // Neu khac don vi co so thi quy doi
            if (!Objects.equals(tranDTO.getUnitBase(), tranDTO.getUnit())) {
                // Gan cho TransactionDTO
                Double baseQuantity = itemExchangeService.convertQuantity(context, tranDTO.getItemCode(), tranDTO.getUnit(), tranDTO.getUnitBase(), tranDTO.getQuantity());
                tranDTO.setUnit(tranDTO.getUnitBase());
                tranDTO.setQuantity(baseQuantity);
            }

            String itemWarehouseKey = CalculationBusiness.buildKeyItemWarehouse(tranDTO);

            // Gom group theo key
            lotTransactionDTOWareshouseGroupByMap
                    .computeIfAbsent(itemWarehouseKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Group by unit + itemCode + siteCode
            String itemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, tranDTO);

            // Gom group theo key
            lotTransactionDTOSiteGroupByMap
                    .computeIfAbsent(itemSiteKey, k -> new ArrayList<>())
                    .add(tranDTO);

            // Lay pricing method
            pricingMethodByMap.put(itemSiteKey, tranDTO.getPricingMethod());
            pricingMethodItemByMap.put(tranDTO.getItemCode(), tranDTO.getPricingMethod());

            // Cap nhap transaction cuoi cung theo ngay
            lastLotTransactionDTOByMap.put(itemSiteKey, tranDTO);
        }

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWarehouseDTOByMap = itemWarehouseService
                .getItemWarehouseDTOByMap(context, siteCodes, warehouseCodes, itemCodes);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap = itemSiteService.getItemSiteDTOByMap(context, siteCodes, itemCodes);

        // Neu nguon la app scm_po_service thi check theo kieu khac
        boolean checkApp = false;
        if (ObjectUtils.isNotEmpty(header.getApplication())) {
            ApplicationConstants.Application app =
                    ApplicationConstants.Application.fromValue(header.getApplication());

            checkApp = app == ApplicationConstants.Application.scm_po_service;
        }

        // Map thong tin LotMasterDTO theo key: unit + itemId + siteId + warehouseId
        Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap = checkApp
                ? lotService.getLotMasterDTOGroupByMap(context, lotCodes)
                : lotService.getLotMasterDTOGroupByMap(context, Set.of("#"), itemCodes, siteCodes, warehouseCodes);

        if (ObjectUtils.isEmpty(lotMasterDTOGroupByMap)) {
            ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_support_state, isThrow);
            result.setValidate(validate);
            return;
        }

        // Xu ly InvTransaction de tinh gia trung binh
        lotTransactionDTOSiteGroupByMap.forEach((itemSiteKey, list) -> {
            ItemSiteDTO itemSiteDTO = CalculationBusiness.processItemSiteForGI(
                    context,
                    itemSiteKey,
                    header,
                    itemSiteDTOByMap,
                    totalAvailableByMap,
                    pricingMethodByMap,
                    lastLotTransactionDTOByMap,
                    list,
                    processItemSiteHistories,
                    LotTransactionDTO::getQuantity,
                    LotTransactionDTO::getUnitCost,
                    LotTransactionDTO::getStandardCost,
                    LotTransactionDTO::getInvTransactionId
            );
            processItemSites.add(itemSiteDTO);
        });

        Map<Long, LotMasterDTO> updateLotMasterDTOByMap = new HashMap<>();
        Map<Long, Double> remainingAllocationGi = new HashMap<>();
        Map<Long, Double> remainingAllocationSo = new HashMap<>();
        Map<Long, BigDecimal> invTransactionTotalAmountMap = new HashMap<>();

        lotTransactionDTOWareshouseGroupByMap.forEach((itemWarehouseKey, listDTO) -> {
            List<LotMasterDTO> listLotMasterDTO = lotMasterDTOGroupByMap.get(itemWarehouseKey);

            if (ObjectUtils.isEmpty(listLotMasterDTO)) {
                ValidateUtils.handleError(
                        validate,
                        ApplicationConstants.ValidationCode.lot_master_validate_not_found,
                        isThrow
                );
                return;
            }

            ItemWarehouseDTO itemWarehouseDTO = itemWarehouseDTOByMap.get(itemWarehouseKey);

            if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
                ValidateUtils.handleError(
                        validate,
                        ApplicationConstants.ValidationCode.item_warehouse_validate_not_found,
                        isThrow
                );
                return;
            }

            ItemWarehouseDTO oldItemWarehouseDTO = MapperUtils.copy(itemWarehouseDTO, new ItemWarehouseDTO());

            for (LotTransactionDTO dto : listDTO) {
                double qty = Optional.ofNullable(dto.getQuantity()).orElse(0D);

                Long tranId = dto.getInvTransactionId();
                InvTransactionDTO tran = invTransactionMap.get(tranId);

                String itemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, dto);
                ItemSiteDTO itemSiteDTO = itemSiteDTOByMap.get(itemSiteKey);

                String pricingMethod = pricingMethodItemByMap.get(dto.getItemCode());

                // AVG Cost
                if (ApplicationConstants.PricingMethod.AVERAGE.name().equals(pricingMethod)) {
                    double avgCost = Optional.ofNullable(itemSiteDTO.getAverageCost()).orElse(0D);
                    dto.setUnitCost(avgCost);

                    BigDecimal totalAmount = BigDecimal.valueOf(avgCost).multiply(BigDecimal.valueOf(qty));
                    dto.setTotalAmount(totalAmount);

                    invTransactionTotalAmountMap.merge(
                            tranId,
                            totalAmount,
                            BigDecimal::add
                    );
                }

                // Process Lot
                CalculationBusiness.processTransactionDTO(
                        dto,
                        listLotMasterDTO,
                        header,
                        itemWarehouseKey,
                        isSync,
                        processLotHistories,
                        pricingMethodItemByMap,
                        updateLotMasterDTOByMap
                );

                if (tran != null) {
                    // GI RESERVATION
                    ItemWarehouseAllocationDTO giAllocation = giAllocationMap.get(tranId);

                    if (giAllocation != null) {
                        remainingAllocationGi.computeIfAbsent(
                                tranId,
                                k -> Optional.ofNullable(giAllocation.getRemainingQuantity()).orElse(0D)
                        );

                        double remain = remainingAllocationGi.get(tranId);
                        if (remain > 0) {
                            double consume = Math.min(qty, remain);
                            remain -= consume;
                            remainingAllocationGi.put(tranId, remain);

                            updateAllocationQuantity(giAllocation, consume);

                            double allocatedGi = Optional.ofNullable(itemWarehouseDTO.getAllocatedGi()).orElse(0D);
                            allocatedGi -= consume;
                            itemWarehouseDTO.setAllocatedGi(Math.max(allocatedGi, 0D));
                        }
                    }

                    // DO -> SO RESERVATION
                    Long refId = tran.getRefId();

                    if (refId != null) {
                        ItemWarehouseAllocationDTO doAllocation = doAllocationMap.get(refId);

                        if (doAllocation != null) {
                            remainingAllocationSo.computeIfAbsent(
                                    refId,
                                    k -> Optional.ofNullable(doAllocation.getRemainingQuantity()).orElse(0D)
                            );

                            double remain = remainingAllocationSo.get(refId);
                            if (remain > 0) {
                                double consume = Math.min(qty, remain);
                                remain -= consume;
                                remainingAllocationSo.put(refId, remain);

                                updateAllocationQuantity(doAllocation, consume);

                                Long soRefId = doAllocation.getRefId();
                                if (soRefId != null) {
                                    ItemWarehouseAllocationDTO soAllocation = soAllocationMap.get(soRefId);

                                    if (soAllocation != null) {
                                        updateAllocationQuantity(soAllocation, consume);
                                    }
                                }

                                double allocatedSo = Optional.ofNullable(itemWarehouseDTO.getAllocatedSo()).orElse(0D);
                                allocatedSo -= consume;
                                itemWarehouseDTO.setAllocatedSo(Math.max(allocatedSo, 0D));
                            }
                        }
                    }
                }

                // Update warehouse
                double onHand = Optional.ofNullable(itemWarehouseDTO.getOnHand()).orElse(0D);
                onHand -= qty;
                itemWarehouseDTO.setOnHand(onHand);
                updateItemWarehouseQuantity(itemWarehouseDTO);

                // Build History
                processItemWarehouseHistories.add(
                        ItemWarehouseHistoryDTO.buildHistory(
                                header,
                                dto,
                                itemWarehouseDTO,
                                oldItemWarehouseDTO
                        )
                );

                oldItemWarehouseDTO = MapperUtils.copy(itemWarehouseDTO, new ItemWarehouseDTO());
            }

            if (!isSync) {
                itemWarehouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);
            }
        });

        invTransactionTotalAmountMap.forEach((tranId, totalAmount) -> {
            InvTransactionDTO tran = invTransactionMap.get(tranId);
            if (ObjectUtils.isNotEmpty(tran)) {
                tran.setTotalAmount(totalAmount);
                double qty = Optional.ofNullable(tran.getQuantity()).orElse(0D);

                if (qty > 0) {
                    tran.setUnitCost(totalAmount.doubleValue() / qty);
                }
            }
        });

        boolean isError = validate.get("status").equals("error");
        if (isError) {
            result.setValidate(validate);
            return;
        }

        // Du lieu LotMaster can xu ly
        List<LotMasterDTO> processLotMasters = new ArrayList<>(updateLotMasterDTOByMap.values());

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWarehouseDTOByMap.values());

        // Du lieu ghi nhan giu hang dat truoc
        List<ItemWarehouseAllocationDTO> itemWarehouseAllocations = new ArrayList<>();
        if (ObjectUtils.isNotEmpty(giAllocationMap)) {
            itemWarehouseAllocations.addAll(giAllocationMap.values());
        }
        if (ObjectUtils.isNotEmpty(soAllocationMap)) {
            itemWarehouseAllocations.addAll(soAllocationMap.values());
        }
        if (ObjectUtils.isNotEmpty(doAllocationMap)) {
            itemWarehouseAllocations.addAll(doAllocationMap.values());
        }

        result.setValidate(validate);
        result.setItemWarehouses(processItemWarehouses);
        result.setItemWarehouseAllocations(itemWarehouseAllocations);
        result.setItemWarehouseHistories(processItemWarehouseHistories);
        result.setItemSites(processItemSites);
        result.setItemSiteHistories(processItemSiteHistories);
        result.setLots(processLotMasters);
        result.setLotHistories(processLotHistories);
        result.setLotTransactions(lotTransactions);
    }*/

    private void processQuantityGIDO(
            RequestContext context,
            InvHeaderDTO headerDTO,
            List<InvTransactionDTO> DTOs
    ) {
        Set<String> itemCodes = DTOs.stream().map(InvTransactionDTO::getItemCode).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, ItemDTO> itemMap = itemClient.getMapByCodes(context, itemCodes);

        processRefUsage(
                context,
                headerDTO,
                DTOs,
                ApplicationConstants.Application.scm_so_service,
                this::validRefUsage,
                dto -> {
                    ItemDTO item = itemMap.get(dto.getItemCode());
                    Long targetItemId = item != null ? item.getId() : null;
                    return RefUsageSoDTO.builder()
                            // Nguon du lieu
                            .sourceType(ApplicationConstants.TransactionType.DO.getValue())
                            .sourceCode(dto.getRefHeaderCode())
                            .sourceTransId(dto.getRefId())
                            // Dich du lieu
                            .targetType(ApplicationConstants.TransactionType.INV_GI.getValue())
                            .targetCode(dto.getHeaderCode())
                            .targetTransId(dto.getId())
                            .targetItemId(targetItemId)
                            // Thong tin du lieu Dich
                            .quantity(dto.getQuantity())
                            .unit(dto.getUnit())
                            .build();
                },
                refUsageSoProcessor,
                false
        );
    }

    private void updateAllocationQuantity(
            ItemWarehouseAllocationDTO allocation,
            BigDecimal executeQty
    ) {
        BigDecimal reserved = Optional.ofNullable(allocation.getReservedQuantity()).orElse(BigDecimal.ZERO);
        BigDecimal executed = Optional.ofNullable(allocation.getExecutedQuantity()).orElse(BigDecimal.ZERO);

        executed = executed.add(executeQty);

        if (executed.compareTo(reserved) > 0) {
            executed = reserved;
        }

        allocation.setExecutedQuantity(executed);

        BigDecimal remain = reserved.subtract(executed);

        allocation.setRemainingQuantity(remain.max(BigDecimal.ZERO));

        updateAllocationState(allocation);
    }

    private void updateItemWarehouseQuantity(ItemWarehouseDTO itemWarehouseDTO) {
        BigDecimal onHand = Optional.ofNullable(itemWarehouseDTO.getOnHand())
                .orElse(BigDecimal.ZERO);

        BigDecimal allocatedSo = Optional.ofNullable(itemWarehouseDTO.getAllocatedSo())
                .orElse(BigDecimal.ZERO);

        BigDecimal allocatedGi = Optional.ofNullable(itemWarehouseDTO.getAllocatedGi())
                .orElse(BigDecimal.ZERO);

        BigDecimal allocated = allocatedSo.add(allocatedGi);

        itemWarehouseDTO.setAllocated(allocated);
        itemWarehouseDTO.setAvailable(onHand.subtract(allocated));
    }

    private void updateAllocationState(ItemWarehouseAllocationDTO allocation) {
        BigDecimal reserved = Optional.ofNullable(allocation.getReservedQuantity())
                .orElse(BigDecimal.ZERO);

        BigDecimal executed = Optional.ofNullable(allocation.getExecutedQuantity())
                .orElse(BigDecimal.ZERO);

        if (executed.compareTo(BigDecimal.ZERO) == 0) {
            allocation.setState(AllocationState.HOLD.name());
            return;
        }

        if (executed.compareTo(reserved) < 0) {
            allocation.setState(AllocationState.CONFIRMED.name());
            return;
        }

        allocation.setState(AllocationState.RELEASED.name());
    }

    @Override
    public void saveBatchOptionAll(
            Connection connection,
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult rs,
            boolean isSync
    ) {
        if (isSync) {
            // Luu du lieu Giao dich
            invTransactionCustomRepo.processSaveAll(connection, context, rs.getInvTransactions());

            // Luu du lieu Giao dich Lot
            lotTransactionCustomRepo.processSaveAll(connection, context, rs.getLotTransactions());

            // Luu du lieu Tai khoan
            invAccountingCustomRepo.processSaveAll(connection, context, rs.getInvAccountings());

            // Tong tien
            BigDecimal totalAmount = rs.getInvTransactions().stream()
                    .map(InvTransactionDTO::getTotalAmount)
                    .filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            header.setTotalAmount(totalAmount);

            invHeaderCustomRepo.processSave(connection, context, header);
        } else {
            invHeaderCustomRepo.updateStatus(connection, context, header);
        }

        // Cap nhap du lieu Ton kho
        itemWarehouseCustomRepo.processSaveAll(connection, context, rs.getItemWarehouses());

        if (ObjectUtils.isNotEmpty(rs.getItemWarehouseAllocations())) {
            // Cap nhap du lieu dat hang truoc
            itemWarehouseAllocationCustomRepo.processSaveAll(connection, context, rs.getItemWarehouseAllocations());
        }

        // Luu du lieu ghi nhan So luong
        processQuantityGIDO(context, header, rs.getInvTransactions());
    }

}
