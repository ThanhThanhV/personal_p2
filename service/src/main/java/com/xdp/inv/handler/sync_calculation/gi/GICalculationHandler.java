package com.xdp.inv.handler.sync_calculation.gi;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.handler.ref_usage.RefUsageSoProcessor;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.handler.sync_calculation.common.CalculationValidator;
import com.xdp.inv.handler.sync_calculation.common.WacCalculator;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.custom.ItemWarehouseAllocationCustomRepo;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.ItemWarehouseAllocationService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationState;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.scm_so.sdk.dto.RefUsageSoDTO;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Connection;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
    private SerialFacade serialFacade;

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

        Map<Long, List<ItemWarehouseAllocationDTO>> giAllocationGroupMap =
                itemWarehouseAllocationService.getAllocationDTOGroupByMap(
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
                .giAllocationGroupMap(giAllocationGroupMap)
                .doAllocationMap(doAllocationMap)
                .soAllocationMap(soAllocationMap)
                .build();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO header,
                                         boolean isThrow) {
        Map<String, Object> validate = CalculationValidator.validate(
                header, prevStatus, getType(), checkApprovedStatuses, isThrow
        );

        // Lay du lieu InvTransaction
        List<InvTransactionDTO> invTransactions = loadPostingTransactions(context, header);

        // Lay du lieu LotTransaction
        List<LotTransactionDTO> lotTransactions = lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), header.getId())
                .toList();

        CalculationResult result = initAllocation(context, invTransactions);
        result.setValidate(validate);
        result.setInvTransactions(invTransactions);
        result.setLotTransactions(lotTransactions);

        // Xu ly tinh toan du lieu
        processCalculation(context, header, result, false, isThrow);

        validate = result.getValidate();

        log.info("[GI][BOM-DEBUG] validate.status={} → about to call saveBatchAll | lots={} lotHistories={}",
                validate.get("status"), result.getLots() != null ? result.getLots().size() : 0,
                result.getLotHistories() != null ? result.getLotHistories().size() : 0);

        if ("error".equals(validate.get("status"))) {
            return validate;
        }

        // Save
        super.saveBatchAll(context, header, result, false);

        serialFacade.approve(context, header);

        return validate;
    }

    @Override
    @Transactional
    public Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow) {
        if (ObjectUtils.isEmpty(request)) {
            return null;
        }

        InvHeaderDTO header = request.getHeader();
        List<InvTransactionDTO> invTransactions = request.getInvTransactions();
        List<InvAccountingDTO> invAccountings = request.getInvAccountings();
        List<LotTransactionDTO> lotTransactions = request.getLotTransactions();

        Map<String, Object> validate = CalculationValidator.validate(
                header, ApplicationConstants.STATUS_NEW, getType(), checkApprovedStatuses, isThrow
        );

        CalculationResult result = initAllocation(context, invTransactions);
        result.setValidate(validate);
        result.setInvTransactions(invTransactions);
        result.setInvAccountings(invAccountings);
        result.setLotTransactions(lotTransactions);
        result.setValidate(validate);

        // Xu ly tinh toan du lieu
        processCalculation(context, header, result, true, isThrow);

        validate = result.getValidate();

        if ("error".equals(validate.get("status"))) {
            return validate;
        }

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
            List<InvTransactionDTO> invTransactions,
            Set<Long> itemIds
    ) {
        if (ObjectUtils.isEmpty(invTransactions)) {
            return Collections.emptyMap();
        }

        Map<Long, InvTransactionDTO> transactionsById = new HashMap<>();
        for (InvTransactionDTO transaction : invTransactions) {
            if (transaction != null && transactionsById.putIfAbsent(transaction.getId(), transaction) == null) {
                if (transaction.getItemId() != null) {
                    itemIds.add(transaction.getItemId());
                }
            }
        }
        return transactionsById;
    }

    private Map<String, Object> prepareLotTransactionData(
            RequestContext context,
            List<LotTransactionDTO> lotTransactions,
            Map<String, Object> validate,
            boolean isThrow,
            boolean isCompany,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> locationIds,
            Set<Long> itemIds,
            Set<Long> lotIds,
            Map<String, List<LotTransactionDTO>> lotTransactionSiteMap,
            Map<String, List<LotTransactionDTO>> lotTransactionWarehouseMap,
            Map<String, LotTransactionDTO> lastLotTransactionMap,
            Map<String, BigDecimal> totalAvailableMap,
            Map<String, String> pricingMethodByMap,
            Map<Long, String> pricingMethodItemByMap,
            Map<Long, InvTransactionDTO> invTransactionMap,
            List<LotTransactionDTO> movements
    ) {
        Map<Long, ItemDTO> items = mdCatalog.itemsWithExchangesByIds(context, itemIds);
        for (LotTransactionDTO tranDTO : lotTransactions) {
            if (tranDTO == null || tranDTO.getQuantity() == null || tranDTO.getQuantity().signum() < 0) {
                return ValidateUtils.handleError(validate,
                        ApplicationConstants.ValidationCode.lot_transaction_validate_quantity_invalid, isThrow);
            }
            // Lọc ngay trong vòng chuẩn bị hiện có; dòng lô 0 không tạo khóa, resolve giá hoặc ghi lại.
            if (tranDTO.getQuantity().signum() == 0) {
                continue;
            }
            ItemDTO item = items.get(tranDTO.getItemId());
            ApplicationConstants.ValidationCode itemError = ValidateUtils.inventoryItemError(item);
            if (itemError != null) {
                return ValidateUtils.handleError(validate,
                        itemError, isThrow, item.getCode());
            }
            // Không quét thêm danh sách: ưu tiên snapshot của giao dịch cha ngay
            // trong vòng lặp đang chuẩn bị dữ liệu lot. Query đã fallback Item cho dữ liệu cũ.
            InvTransactionDTO parentTransaction = invTransactionMap.get(tranDTO.getInvTransactionId());
            if (parentTransaction != null
                    && ObjectUtils.isNotEmpty(parentTransaction.getPricingMethod())) {
                tranDTO.setPricingMethod(parentTransaction.getPricingMethod());
            }

            Map<String, Object> unitValidation =
                    validateAndNormalizeCalculationUnit(tranDTO, validate, isThrow);
            if ("error".equals(unitValidation.get("status"))) {
                return unitValidation;
            }

            Optional.ofNullable(tranDTO.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(tranDTO.getLocationId()).ifPresent(locationIds::add);
            Optional.ofNullable(tranDTO.getItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(tranDTO.getLotId()).ifPresent(lotIds::add);

            if (!Objects.equals(tranDTO.getUnitBase(), tranDTO.getUnit())) {
                BigDecimal baseQty = mdItemExchangeService.convertQuantity(
                        tranDTO.getItemId(),
                        tranDTO.getUnit(),
                        tranDTO.getUnitBase(),
                        tranDTO.getQuantity(),
                        item
                );

                tranDTO.setUnit(tranDTO.getUnitBase());
                tranDTO.setQuantity(baseQty);
            } else if (tranDTO.getUnitBase() != null && mdItemExchangeService != null) {
                mdItemExchangeService.convertQuantity(
                        tranDTO.getItemId(), tranDTO.getUnit(),
                        tranDTO.getUnitBase(), tranDTO.getQuantity(), item);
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
            pricingMethodItemByMap.put(tranDTO.getItemId(), tranDTO.getPricingMethod());

            lastLotTransactionMap.put(itemSiteKey, tranDTO);
            movements.add(tranDTO);
        }
        if (movements.isEmpty()) {
            return ValidateUtils.handleError(validate,
                    ApplicationConstants.ValidationCode.lot_transaction_validate_quantity_invalid, isThrow);
        }
        return validate;
    }

    private Map<String, List<LotMasterDTO>> loadLotMasterData(
            RequestContext context,
            InvHeaderDTO header,
            Set<Long> lotIds,
            Set<Long> itemIds,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> locationIds
    ) {
        boolean checkApp = false;

        if (ObjectUtils.isNotEmpty(header.getApplication())) {
            ApplicationConstants.Application app =
                    ApplicationConstants.Application.fromValue(header.getApplication());

            checkApp = app == ApplicationConstants.Application.scm_po_service;
        }

        if (checkApp) {
            return lotService.getLotMasterDTOByIds(context, lotIds)
                    .values()
                    .stream()
                    .collect(Collectors.groupingBy(CalculationBusiness::buildKeyItemWarehouse));
        }

        return lotService.getLotMasterDTOGroupByIds(
                context,
                itemIds,
                siteIds,
                warehouseIds,
                locationIds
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
            Map<Long, List<ItemWarehouseAllocationDTO>> giAllocationGroupMap,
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
        List<ItemWarehouseAllocationDTO> giAllocations = giAllocationGroupMap.getOrDefault(
                tranId,
                List.of()
        );

        BigDecimal quantityToConsume = qty;

        for (ItemWarehouseAllocationDTO giAllocation : giAllocations) {
            if (quantityToConsume.compareTo(ApplicationConstants.EPSILON) < 0) {
                break;
            }

            BigDecimal allocationRemaining = Optional
                    .ofNullable(giAllocation.getRemainingQuantity())
                    .orElse(BigDecimal.ZERO);

            if (allocationRemaining.compareTo(ApplicationConstants.EPSILON) < 0) {
                continue;
            }

            if (giAllocation.getItemWarehouseId() != null
                    && itemWarehouseDTO.getId() != null
                    && !Objects.equals(
                    giAllocation.getItemWarehouseId(),
                    itemWarehouseDTO.getId()
            )) {
                continue;
            }

            BigDecimal consume = quantityToConsume.min(allocationRemaining);

            updateAllocationQuantity(giAllocation, consume);
            quantityToConsume = quantityToConsume.subtract(consume);

            BigDecimal allocatedGi = Optional
                    .ofNullable(itemWarehouseDTO.getAllocatedGi())
                    .orElse(BigDecimal.ZERO);

            itemWarehouseDTO.setAllocatedGi(
                    allocatedGi.subtract(consume).max(BigDecimal.ZERO)
            );
        }

        // GI đã claim trực tiếp SO khi gửi duyệt (hoặc DO ở dữ liệu lịch sử).
        // Chỉ tiêu thụ child GI một lần; không trừ tiếp giữ DO/SO dù giao dịch tham chiếu DO.
        if (giAllocations.stream().map(ItemWarehouseAllocationDTO::getRefId).anyMatch(Objects::nonNull)) {
            return;
        }

        // Nhánh tương thích cho dữ liệu legacy chưa có claim GI.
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
        BigDecimal onHand = normalizeQuantity(
                Optional.ofNullable(itemWarehouseDTO.getOnHand()).orElse(BigDecimal.ZERO)
        );
        BigDecimal remainingOnHand = onHand.subtract(normalizeQuantity(qty));

        if (remainingOnHand.signum() < 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough);
        }

        itemWarehouseDTO.setOnHand(normalizeQuantity(remainingOnHand));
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
                                MathContext.DECIMAL128
                        )
                );
            }
        });
    }

    /**
     * AVERAGE và MOVING_AVERAGE cùng xuất theo WAC realtime của item_site.
     * Phiếu trả hàng vẫn hoàn nguyên theo giá gốc của lô để không làm sai giá trị tồn.
     */
    static BigDecimal resolveIssueUnitCost(
            String pricingMethod,
            boolean isGiRet,
            BigDecimal lotUnitCost,
            BigDecimal itemSiteAverageCost,
            BigDecimal standardCost
    ) {
        if (ApplicationConstants.PricingMethod.isAverage(pricingMethod) && !isGiRet) {
            return Optional.ofNullable(itemSiteAverageCost).orElse(BigDecimal.ZERO);
        }
        return Optional.ofNullable(lotUnitCost).orElse(BigDecimal.ZERO);
    }

    private void resolveStandardCostFromSourceLayers(
            RequestContext context,
            List<LotTransactionDTO> lotTransactions,
            Map<Long, InvTransactionDTO> invTransactionMap,
            Set<Long> lotIds
    ) {
        if (lotIds.isEmpty()) {
            return;
        }

        Map<Long, BigDecimal> standardCostByLot = new HashMap<>();
        try (Stream<LotTransaction> stream = lotTransactionRepo
                .findStandardCostSnapshotsByLotIds(context.getCompanyId(), lotIds)) {
            stream.forEach(row -> standardCostByLot.putIfAbsent(row.getLotId(), row.getStandardCost()));
        }

        for (LotTransactionDTO row : lotTransactions) {
            InvTransactionDTO parent = invTransactionMap.get(row.getInvTransactionId());
            String pricingMethod = parent != null ? parent.getPricingMethod() : row.getPricingMethod();
            if (!ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)) {
                continue;
            }
            BigDecimal snapshot = standardCostByLot.get(row.getLotId());
            // Tương thích dữ liệu cũ chưa có cột snapshot; dữ liệu mới luôn đi từ cost layer.
            if (snapshot == null) {
                snapshot = Optional.ofNullable(row.getStandardCost())
                        .orElse(parent != null ? parent.getStandardCost() : null);
            }
            row.setStandardCost(CalculationBusiness.requireStandardCost(snapshot));
        }
    }

    static BigDecimal calculateLotAmount(BigDecimal quantity, BigDecimal unitCost) {
        return Optional.ofNullable(quantity).orElse(BigDecimal.ZERO)
                .multiply(Optional.ofNullable(unitCost).orElse(BigDecimal.ZERO));
    }

    private boolean isGiRet(InvHeaderDTO header) {
        return ApplicationConstants.TransactionType.GI_RET.getValue().equals(header.getTransType());
    }

    private String buildItemSiteKey(boolean isCompany, ItemSiteDTO dto) {
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0L)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }

    private void recalculateAvgCostForReturn(
            InvHeaderDTO header,
            boolean isCompany,
            List<ItemSiteDTO> itemSites,
            List<ItemSiteHistoryDTO> itemSiteHistories,
            Map<String, BigDecimal> priorAvgCostByKey,
            Map<String, BigDecimal> returnQtyByKey,
            Map<String, BigDecimal> returnValueByKey,
            Map<String, String> pricingMethodByKey
    ) {
        log.info("---> GICalculationHandler.recalculateAvgCostForReturn() ---> GI_RET headerCode={}, itemSites={}",
                header.getCode(), itemSites.size());

        for (ItemSiteDTO itemSiteDTO : itemSites) {
            String key = buildItemSiteKey(isCompany, itemSiteDTO);

            BigDecimal priorAvgCost = priorAvgCostByKey.getOrDefault(key, BigDecimal.ZERO);
            BigDecimal returnQty = returnQtyByKey.getOrDefault(key, BigDecimal.ZERO);
            BigDecimal returnValue = returnValueByKey.getOrDefault(key, BigDecimal.ZERO);

            if (returnQty.compareTo(BigDecimal.ZERO) == 0) {
                log.debug("---> GICalculationHandler.recalculateAvgCostForReturn() ---> skip key={} (returnQty=0)",
                        key);
                continue;
            }

            BigDecimal newAvailable = Optional.ofNullable(itemSiteDTO.getAvailable()).orElse(BigDecimal.ZERO);
            BigDecimal priorAvailable = newAvailable.add(returnQty);
            BigDecimal newAvgCost = calculateGiReturnAverage(
                    priorAvailable, priorAvgCost, returnQty, returnValue, key);

            log.info(
                    "---> GICalculationHandler.recalculateAvgCostForReturn() ---> key={} | priorAvg={} priorAvailable={} returnQty={} returnValue={} newAvailable={} => newAvgCost={}",
                    key, priorAvgCost, priorAvailable, returnQty, returnValue, newAvailable, newAvgCost);

            itemSiteDTO.setAverageCost(newAvgCost);
            boolean standardCostMethod = ApplicationConstants.PricingMethod.isStandardCost(
                    pricingMethodByKey.get(key));
            if (!standardCostMethod) {
                itemSiteDTO.setStandardCost(newAvgCost);
            }

            // processItemSiteAverageCost creates the GI_RET history before lot-value removal.
            // Keep the history snapshot aligned with the final master WAC of this document.
            for (ItemSiteHistoryDTO history : itemSiteHistories) {
                Long historySiteId = isCompany ? 0L : history.getSiteId();
                String historyKey = new CalculationBusiness.ItemSiteKey(
                        history.getUnit(), history.getItemId(), historySiteId).toKey();
                if (key.equals(historyKey) && Objects.equals(header.getId(), history.getInvHeaderId())) {
                    history.setAvailable(newAvailable);
                    history.setAverageCost(newAvgCost);
                    if (!standardCostMethod) {
                        history.setStandardCost(newAvgCost);
                    }
                }
            }
        }
    }

    static BigDecimal calculateGiReturnAverage(BigDecimal priorAvailable, BigDecimal priorAverageCost,
                                               BigDecimal returnQuantity, BigDecimal returnValue,
                                               String itemSiteKey) {
        BigDecimal newAvailable = priorAvailable.subtract(returnQuantity);
        if (newAvailable.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_site_validate_not_enough_quantity,
                    itemSiteKey, priorAvailable, returnQuantity);
        }
        BigDecimal returnUnitCost = returnValue.divide(returnQuantity, MathContext.DECIMAL128);
        WacCalculator.State result;
        try {
            result = WacCalculator.decrease(
                    WacCalculator.opening(priorAvailable, priorAverageCost),
                    returnQuantity, returnUnitCost);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_transaction_validate_invalid_avg_cost_negative,
                    itemSiteKey, priorAvailable, priorAverageCost, returnQuantity, returnValue, e.getMessage());
        }
        BigDecimal newTotal = result.amount();
        if (newAvailable.compareTo(BigDecimal.ZERO) == 0) {
            if (newTotal.compareTo(BigDecimal.ZERO) != 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.inv_transaction_validate_invalid_avg_cost_negative,
                        itemSiteKey, priorAvailable, priorAverageCost, returnQuantity, returnValue, newTotal);
            }
            return result.averageCost();
        }
        if (newTotal.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_transaction_validate_invalid_avg_cost_negative,
                    itemSiteKey, priorAvailable, priorAverageCost, returnQuantity, returnValue, newTotal);
        }
        return result.averageCost();
    }

    private void processCalculation(
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult result,
            boolean isSourceOther,
            boolean isThrow
    ) {
        if (ObjectUtils.isEmpty(result)) {
            return;
        }

        Map<String, Object> validate = result.getValidate();

        Map<Long, List<ItemWarehouseAllocationDTO>> giAllocationGroupMap = result.getGiAllocationGroupMap();
        Map<Long, ItemWarehouseAllocationDTO> doAllocationMap = result.getDoAllocationMap();
        Map<Long, ItemWarehouseAllocationDTO> soAllocationMap = result.getSoAllocationMap();

        List<InvTransactionDTO> invTransactions = result.getInvTransactions();
        List<LotTransactionDTO> lotTransactions = result.getLotTransactions();

        if (validateInput(validate, invTransactions, lotTransactions, isThrow)) {
            result.setValidate(validate);
            return;
        }

        boolean isGiRet = isGiRet(header);

        Set<Long> itemIds = new HashSet<>();
        Map<Long, InvTransactionDTO> invTransactionMap = buildTransactionMap(invTransactions, itemIds);

        boolean isCompany = configService.isCompany(context);

        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();

        // GI_RET: maps to accumulate per-itemSite return data for avg recalculation
        Map<String, BigDecimal> priorAvgCostByItemSiteKey = new HashMap<>();
        Map<String, BigDecimal> returnQtyByItemSiteKey = new HashMap<>();
        Map<String, BigDecimal> returnValueByItemSiteKey = new HashMap<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        Map<String, List<LotTransactionDTO>> lotTransactionSiteMap = new HashMap<>();
        Map<String, List<LotTransactionDTO>> lotTransactionWarehouseMap = new HashMap<>();
        Map<String, LotTransactionDTO> lastLotTransactionMap = new HashMap<>();

        Map<String, BigDecimal> totalAvailableByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();
        Map<Long, String> pricingMethodItemByMap = new HashMap<>();

        List<LotTransactionDTO> movements = new ArrayList<>();
        Map<String, Object> unitValidation = prepareLotTransactionData(
                context,
                lotTransactions,
                validate,
                isThrow,
                isCompany,
                siteIds,
                warehouseIds,
                locationIds,
                itemIds,
                lotIds,
                lotTransactionSiteMap,
                lotTransactionWarehouseMap,
                lastLotTransactionMap,
                totalAvailableByMap,
                pricingMethodByMap,
                pricingMethodItemByMap,
                invTransactionMap,
                movements);
        lotTransactions = movements;
        result.setLotTransactions(movements);
        result.setValidate(unitValidation);
        if ("error".equals(unitValidation.get("status"))) {
            return;
        }

        resolveStandardCostFromSourceLayers(context, lotTransactions, invTransactionMap, lotIds);

        Map<String, ItemWarehouseDTO> itemWarehouseDTOByMap = itemWarehouseService.getItemWarehouseDTOByIdsMap(
                context, siteIds, warehouseIds, locationIds, itemIds);

        Map<String, ItemSiteDTO> itemSiteDTOByMap = itemSiteService.getItemSiteDTOByIdsMap(context, siteIds, itemIds);

        Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap = loadLotMasterData(
                context, header, lotIds, itemIds, siteIds, warehouseIds, locationIds);

        if (!isGiRet) {
            Set<Long> checkedIds = lotMasterDTOGroupByMap.values().stream().flatMap(List::stream)
                    .map(LotMasterDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet());
            lotService.lockLotDates(context, checkedIds);
            lotMasterDTOGroupByMap = loadLotMasterData(context, header, lotIds, itemIds, siteIds, warehouseIds,
                    locationIds);
            Instant now = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
            lotMasterDTOGroupByMap.replaceAll((key, lots) -> lots.stream()
                    .filter(lot -> LotService.isNotExpired(lot.getExpiredDate(), now)
                            && LotService.isNotExpired(lot.getExpiredDate(), header.getTransDate()))
                    .toList());
        }

        if (ObjectUtils.isEmpty(lotMasterDTOGroupByMap)) {
            ValidateUtils.handleError(
                    validate,
                    ApplicationConstants.ValidationCode.not_support_state,
                    isThrow
            );
            result.setValidate(validate);
            return;
        }

        // GI_RET: snapshot avgCost BEFORE processItemSiteAverageCost modifies available
        if (isGiRet) {
            itemSiteDTOByMap.forEach((key, site) ->
                    priorAvgCostByItemSiteKey.put(
                            key,
                            Optional.ofNullable(site.getAverageCost()).orElse(BigDecimal.ZERO)
                    )
            );
            log.info(
                    "---> GICalculationHandler.processCalculation() ---> GI_RET: snapshot priorAvgCost for {} itemSites: {}",
                    priorAvgCostByItemSiteKey.size(), priorAvgCostByItemSiteKey);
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
        Map<Long, BigDecimal> invTransactionInventoryAmountMap = new HashMap<>();
        Map<Long, BigDecimal> invTransactionStandardAmountMap = new HashMap<>();
        final Map<String, List<LotMasterDTO>> eligibleLots = lotMasterDTOGroupByMap;

        lotTransactionWarehouseMap.forEach((itemWarehouseKey, listDTO) -> {
            List<LotMasterDTO> listLotMasterDTO = eligibleLots.get(itemWarehouseKey);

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

                String pricingMethod = pricingMethodItemByMap.get(dto.getItemId());
                BigDecimal unitCostToUse = Optional.ofNullable(dto.getUnitCost()).orElse(BigDecimal.ZERO);
                BigDecimal lotUnitCostForWac = Optional.ofNullable(dto.getUnitCostAtTime())
                        .orElse(unitCostToUse);

                if (ApplicationConstants.PricingMethod.isAverage(pricingMethod)
                        || ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)) {
                    String itemSiteKeyForAccum = CalculationBusiness.buildKeyItemSite(isCompany, dto);

                    unitCostToUse = resolveIssueUnitCost(
                            pricingMethod,
                            isGiRet,
                            dto.getUnitCost(),
                            itemSiteDTO.getAverageCost(),
                            Optional.ofNullable(dto.getStandardCost())
                                    .orElse(itemSiteDTO.getStandardCost())
                    );

                    if (isGiRet && ApplicationConstants.PricingMethod.isAverage(pricingMethod)) {
                        // GI_RET: dùng giá gốc của lô (unitCost từ lot_master khi nhập hàng)
                        // để tính lại giá trung bình site sau khi trả hàng
                        log.debug("---> GICalculationHandler: GI_RET AVG | lotCode={} lotUnitCost={} qty={}",
                                dto.getLotCode(), unitCostToUse, qty);
                    } else {
                        // GI thông thường: xuất theo giá TB hiện tại -> avg không đổi
                        dto.setUnitCost(unitCostToUse);
                    }

                    if (isGiRet) {
                        // WAC realtime luôn loại đúng giá vốn thực tế của lô; giá trị xuất
                        // STANDARD_COST vẫn được snapshot riêng trên transaction.
                        BigDecimal returnAmount = lotUnitCostForWac.multiply(qty);
                        returnValueByItemSiteKey.merge(itemSiteKeyForAccum, returnAmount, BigDecimal::add);
                        returnQtyByItemSiteKey.merge(itemSiteKeyForAccum, qty, BigDecimal::add);
                    }
                }

                // Mọi pricing method đều roll-up từ từng lot_transaction. AVERAGE dùng WAC
                // tại thời điểm xuất; LOT/FIFO/LIFO/FEFO giữ nguyên giá của lô được chọn.
                BigDecimal lotAmount = calculateLotAmount(qty, unitCostToUse);
                dto.setTotalAmount(lotAmount);
                invTransactionTotalAmountMap.merge(tranId, lotAmount, BigDecimal::add);
                if (ApplicationConstants.PricingMethod.isManualSpecificCost(pricingMethod)) {
                    invTransactionInventoryAmountMap.merge(
                            tranId, calculateLotAmount(qty, lotUnitCostForWac), BigDecimal::add);
                }
                if (ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)) {
                    BigDecimal standardAmount = calculateLotAmount(
                            qty, CalculationBusiness.requireStandardCost(dto.getStandardCost()));
                    invTransactionStandardAmountMap.merge(tranId, standardAmount, BigDecimal::add);
                }

                CalculationBusiness.processTransactionDTO(
                        dto,
                        listLotMasterDTO,
                        header,
                        itemWarehouseKey,
                        isSourceOther,
                        processLotHistories,
                        pricingMethodItemByMap,
                        updateLotMasterDTOByMap
                );

                if (tran != null) {
                    processAllocation(
                            itemWarehouseDTO,
                            tran,
                            qty,
                            giAllocationGroupMap,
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

            if (!isSourceOther) {
                itemWarehouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);
            }
        });

        updateInvTransactionCost(invTransactionMap, invTransactionTotalAmountMap);
        // MANUAL_SPECIFIC_COST:
        // totalAmount đã là SUM(qty * giá xuất thủ công); inventoryAmount là
        // SUM(qty * giá gốc lô). Chỉ lưu chênh lệch tổng tại inv_transaction.
        // Chênh lệch từng lô luôn suy ra được: qty * (unitCost - unitCostAtTime).
        invTransactionInventoryAmountMap.forEach((tranId, inventoryAmount) -> {
            InvTransactionDTO transaction = invTransactionMap.get(tranId);
            if (transaction != null) {
                BigDecimal manualAmount = Optional.ofNullable(transaction.getTotalAmount())
                        .orElse(BigDecimal.ZERO);
                transaction.setCostVarianceAmount(manualAmount.subtract(inventoryAmount));
            }
        });
        invTransactionStandardAmountMap.forEach((tranId, standardAmount) -> {
            InvTransactionDTO tran = invTransactionMap.get(tranId);
            BigDecimal qty = tran == null ? BigDecimal.ZERO
                    : Optional.ofNullable(tran.getQuantity()).orElse(BigDecimal.ZERO).abs();
            if (tran != null && qty.compareTo(BigDecimal.ZERO) > 0) {
                tran.setStandardCost(standardAmount.divide(qty, MathContext.DECIMAL128));
            }
        });

        // Accounting được tạo trước bước phân bổ lô, trong khi totalAmount có thể vừa
        // được tính lại. Đồng bộ lần cuối từ chính inv_transaction.total_amount thực tế;
        // tuyệt đối không dùng standardCost/standardAmount để đẩy sang GL.
        syncAccountingAmountsFromTransactions(result.getInvAccountings(), invTransactionMap);

        if ("error".equals(validate.get("status"))) {
            result.setValidate(validate);
            return;
        }

        // GI_RET: tính lại averageCost cho từng itemSite sau khi xử lý lot
        if (isGiRet && !priorAvgCostByItemSiteKey.isEmpty()) {
            recalculateAvgCostForReturn(
                    header, isCompany, processItemSites, processItemSiteHistories,
                    priorAvgCostByItemSiteKey,
                    returnQtyByItemSiteKey,
                    returnValueByItemSiteKey,
                    pricingMethodByMap
            );
        }

        // GI_RET: collect refHeaderCodes (mã GR gốc) để sync lại PO sau khi commit
        if (isGiRet) {
            Set<String> refHeaderCodes = invTransactions.stream()
                    .map(InvTransactionDTO::getRefHeaderCode)
                    .filter(ObjectUtils::isNotEmpty)
                    .collect(Collectors.toSet());
            result.setRefHeaderCodes(refHeaderCodes);
            log.info("---> GICalculationHandler.processCalculation() ---> GI_RET: refHeaderCodes={}", refHeaderCodes);
        }

        List<ItemWarehouseAllocationDTO> itemWarehouseAllocations = new ArrayList<>();

        if (ObjectUtils.isNotEmpty(giAllocationGroupMap)) {
            giAllocationGroupMap.values().forEach(itemWarehouseAllocations::addAll);
        }
        if (ObjectUtils.isNotEmpty(soAllocationMap)) {
            itemWarehouseAllocations.addAll(soAllocationMap.values());
        }
        if (ObjectUtils.isNotEmpty(doAllocationMap)) {
            itemWarehouseAllocations.addAll(doAllocationMap.values());
        }

        log.info(
                "[GI][BOM-DEBUG] processCalculation DONE | lots={} lotHistories={} itemSites={} itemWarehouses={} itemWarehouseHistories={}",
                updateLotMasterDTOByMap.size(), processLotHistories.size(),
                processItemSites.size(), itemWarehouseDTOByMap.size(), processItemWarehouseHistories.size());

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

    static void syncAccountingAmountsFromTransactions(
            List<InvAccountingDTO> accountings,
            Map<Long, InvTransactionDTO> transactions
    ) {
        if (ObjectUtils.isEmpty(accountings) || ObjectUtils.isEmpty(transactions)) {
            return;
        }
        accountings.stream()
                .filter(account -> account.getRefType() == null)
                .forEach(account -> Optional.ofNullable(transactions.get(account.getInvTransactionId()))
                        .map(InvTransactionDTO::getTotalAmount)
                        .ifPresent(account::setAmount));
    }


    /**
     * Tuyến sync cũ cho Odoo/các loại xuất khác: gom usage toàn phiếu rồi gọi SO một batch.
     * GI kéo DO tại Kho ghi usage ở posting sau khi chốt tồn/header, không gọi nhánh này để tránh ghi hai lần.
     */
    private void syncLegacyDoGiUsage(
            RequestContext context,
            InvHeaderDTO headerDTO,
            List<InvTransactionDTO> DTOs
    ) {
        processRefUsage(
                context,
                headerDTO,
                DTOs,
                ApplicationConstants.Application.scm_so_service,
                this::validRefUsage,
                dto -> {
                    return RefUsageSoDTO.builder()
                            // Nguon du lieu
                            .sourceType(ApplicationConstants.TransactionType.DO.getValue())
                            .sourceCode(dto.getRefHeaderCode())
                            .sourceTransId(dto.getRefId())
                            // Dich du lieu
                            .targetType(ApplicationConstants.TransactionType.INV_GI.getValue())
                            .targetCode(dto.getHeaderCode())
                            .targetTransId(dto.getId())
                            .targetItemId(dto.getItemId())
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
        BigDecimal onHand = normalizeQuantity(
                Optional.ofNullable(itemWarehouseDTO.getOnHand()).orElse(BigDecimal.ZERO)
        );

        BigDecimal allocatedSo = normalizeQuantity(
                Optional.ofNullable(itemWarehouseDTO.getAllocatedSo()).orElse(BigDecimal.ZERO)
        );

        BigDecimal allocatedGi = normalizeQuantity(
                Optional.ofNullable(itemWarehouseDTO.getAllocatedGi()).orElse(BigDecimal.ZERO)
        );

        BigDecimal allocatedTransfer = normalizeQuantity(
                Optional.ofNullable(itemWarehouseDTO.getAllocatedTransfer())
                        .orElse(BigDecimal.ZERO)
        );

        BigDecimal allocated = normalizeQuantity(
                allocatedSo.add(allocatedGi).add(allocatedTransfer)
        );
        BigDecimal available = onHand.subtract(allocated);

        if (available.signum() < 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough);
        }

        itemWarehouseDTO.setOnHand(onHand);
        itemWarehouseDTO.setAllocatedSo(allocatedSo);
        itemWarehouseDTO.setAllocatedGi(allocatedGi);
        itemWarehouseDTO.setAllocatedTransfer(allocatedTransfer);
        itemWarehouseDTO.setAllocated(allocated);
        itemWarehouseDTO.setAvailable(normalizeQuantity(available));
    }

    private static BigDecimal normalizeQuantity(BigDecimal value) {
        return value == null || value.signum() == 0 ? BigDecimal.ZERO : value;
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
            boolean isSourceOther
    ) {
        if (isSourceOther) {
            // Luu du lieu Giao dich
            log.info("---> [GI][SAVE-OPT][6a] inv_transaction: save {} records",
                    rs.getInvTransactions() != null ? rs.getInvTransactions().size() : 0);
            invTransactionCustomRepo.processSaveAll(connection, context, rs.getInvTransactions());

            // Luu du lieu Giao dich Lot
            log.info("---> [GI][SAVE-OPT][6b] lot_transaction: save {} records",
                    rs.getLotTransactions() != null ? rs.getLotTransactions().size() : 0);
            lotTransactionCustomRepo.processSaveAll(connection, context, rs.getLotTransactions());

            // Luu du lieu Tai khoan
            log.info("---> [GI][SAVE-OPT][6c] inv_accounting: save {} records",
                    rs.getInvAccountings() != null ? rs.getInvAccountings().size() : 0);
            invAccountingCustomRepo.processSaveAll(connection, context, rs.getInvAccountings());

            // Tong tien
            BigDecimal totalAmount = rs.getInvTransactions().stream()
                    .map(InvTransactionDTO::getTotalAmount)
                    .filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            header.setTotalAmount(totalAmount);

        }

        // Cap nhap du lieu Ton kho
        log.info("---> [GI][SAVE-OPT][6e] item_warehouse: save {} records",
                rs.getItemWarehouses() != null ? rs.getItemWarehouses().size() : 0);
        itemWarehouseCustomRepo.processSaveAll(connection, context, rs.getItemWarehouses());

        if (ObjectUtils.isNotEmpty(rs.getItemWarehouseAllocations())) {
            log.info("---> [GI][SAVE-OPT][6f] item_warehouse_allocation: save {} records",
                    rs.getItemWarehouseAllocations().size());
            // Cap nhap du lieu dat hang truoc
            itemWarehouseAllocationCustomRepo.processSaveAll(connection, context, rs.getItemWarehouseAllocations());
        }

        // Luu du lieu ghi nhan So luong (sync ref_usage sang SO)
        if (isSourceOther || !ApplicationConstants.TransactionType.GI_SO.getValue().equals(header.getTransType())) {
            // Odoo sync giữ tuyến cũ. GI kéo DO ghi usage ở posting sau kiểm DO/SO/tồn.
            log.info("---> [GI][SAVE-OPT][6g] syncLegacyDoGiUsage() → sync ref_usage sang SO | {} transactions",
                    rs.getInvTransactions() != null ? rs.getInvTransactions().size() : 0);
            syncLegacyDoGiUsage(context, header, rs.getInvTransactions());
        }
    }

}
