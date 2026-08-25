package com.xdp.inv.service;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationPolicy;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseAllocationService {

    final ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final LotTransactionRepo lotTransactionRepo;
    final InvTransactionRepo invTransactionRepo;
    final ItemClient itemClient;

    final ItemSiteService itemSiteService;
    final ItemWarehouseService itemWarehouseService;
    final LotService lotService;
    final ItemExchangeService itemExchangeService;
    final ConfigService configService;

    private boolean isZero(BigDecimal val) {
        return val == null || val.abs().compareTo(ApplicationConstants.EPSILON) < 0;
    }

    record AllocationData(
            Long cid, boolean isCompany,
            List<InvTransaction> transactions,
            Map<Long, ItemDTO> itemDTOMap,
            Map<String, ItemWarehouse> itemWarehouseMap,
            Map<String, ItemSite> itemSiteMap,
            Map<Long, LotMasterDTO> lotMasterDTOMap,
            Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap,
            Map<Long, List<LotTransaction>> lotTransactionGroupMap,
            Map<Long, BigDecimal> lotQuantityMap,
            List<LotTransaction> lotTransactions
    ) {
    }

    private AllocationData initContext(RequestContext context, InvHeader header) {
        Long cid = context.getCompanyId();
        boolean isCompany = configService.isCompany(context);

        List<InvTransaction> transactions;
        try (Stream<InvTransaction> s = invTransactionRepo.findByCompanyIdAndInvHeaderId(cid, header.getId())) {
            transactions = s.toList();
        }

        if (transactions.isEmpty()) {
            return new AllocationData(
                    cid, isCompany, List.of(),
                    Map.of(), Map.of(), Map.of(), Map.of(),
                    Map.of(), Map.of(), Map.of(), List.of()
            );
        }

        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> transIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (InvTransaction t : transactions) {
            itemIds.add(t.getItemId());
            siteIds.add(t.getSiteId());
            warehouseIds.add(t.getWarehouseId());
            transIds.add(t.getId());
        }

        Map<Long, ItemDTO> itemDTOMap = itemClient.getMapByIds(context, itemIds);

        Map<String, ItemWarehouse> itemWarehouseMap = itemWarehouseService
                .getItemWarehouseByIdsMap(cid, itemIds, warehouseIds, siteIds);

        Map<String, ItemSite> itemSiteMap = itemSiteService
                .loadItemSiteMapByIds(cid, itemIds, siteIds, isCompany);

        Map<Long, List<LotTransaction>> lotTransactionGroupMap = new HashMap<>();
        Map<Long, BigDecimal> lotQuantityMap = new HashMap<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        try (Stream<LotTransaction> s = lotTransactionRepo.findByCompanyIdAndInvTransactionIdIn(cid, transIds)) {
            s.forEach(lot -> {
                if (ObjectUtils.isNotEmpty(lot.getLotId())) {
                    lotIds.add(lot.getLotId());
                }
                lotTransactions.add(lot);
                lotTransactionGroupMap.computeIfAbsent(lot.getInvTransactionId(), k -> new ArrayList<>()).add(lot);

                BigDecimal qty = MapUtils.safe(lot.getQuantity());
                lotQuantityMap.merge(lot.getInvTransactionId(), qty, BigDecimal::add);
            });
        }

        // Lot dich danh
        Map<Long, LotMasterDTO> lotMasterDTOMap = lotService.getLotMasterDTOByIds(context, lotIds);

        // Lot theo key (itemId, siteId, warehouseId, locationId) -> de dung cho truong hop khong phai lot method ma van co lot transaction
        Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap = lotService
                .getLotMasterDTOGroupByIds(context, itemIds, siteIds, warehouseIds);

        return new AllocationData(
                cid, isCompany, transactions,
                itemDTOMap, itemWarehouseMap, itemSiteMap,
                lotMasterDTOMap, lotMasterDTOGroupByMap,
                lotTransactionGroupMap, lotQuantityMap, lotTransactions
        );
    }

    @Transactional
    public void processGI(RequestContext context, InvHeader header) {
        if (ObjectUtils.isEmpty(header)) return;

        boolean isCancelDocument = ValidateUtils.isCancelDocument(
                header.getTransaction(),
                header.getRefType()
        );
        if (isCancelDocument) return;

        AllocationData data = initContext(context, header);
        if (ObjectUtils.isEmpty(data.transactions())) return;

        List<ItemWarehouseAllocation> allocations = new ArrayList<>();

        for (InvTransaction tran : data.transactions()) {
            // Process LOT va Tinh gia trung binh
            processLotAndCostForTransaction(context, data, tran);

            // Tao key de lay ItemWarehouse, neu LocationId khong co thi se lay theo WarehouseId
            String key = itemWarehouseService.buildItemWarehouseKey(tran);

            ItemWarehouse itemWarehouse = data.itemWarehouseMap().get(key);

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                ItemDTO item = data.itemDTOMap().get(tran.getItemId());
                String itemCode = item != null ? item.getCode() : String.valueOf(tran.getItemId());
                if (itemCode == null) {
                    itemCode = "";
                }
                String itemName = item != null ? item.getName() : "";
                throw new BusinessException(
                        ValidationCode.item_warehouse_validate_not_found_detail,
                        itemCode, itemName, tran.getWarehouseId()
                );
            }

            // Tinh quantity tu LotTransaction, neu khong co LotTransaction thi lay quantity tu InvTransaction
            List<LotTransaction> lotTrans =
                    data.lotTransactionGroupMap().get(tran.getId());

            BigDecimal qty = ObjectUtils.isEmpty(lotTrans)
                    ? MapUtils.safe(tran.getQuantity())
                    : lotTrans.stream()
                    .map(LotTransaction::getQuantity)
                    .map(MapUtils::safe)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal available = MapUtils.safe(itemWarehouse.getAvailable());

            if (available.compareTo(qty) < 0) {
                ItemDTO item = data.itemDTOMap().get(tran.getItemId());
                String itemCode = item != null ? item.getCode() : String.valueOf(tran.getItemId());
                if (itemCode == null) {
                    itemCode = "";
                }
                String itemName = item != null ? item.getName() : "";
                throw new BusinessException(
                        ValidationCode.item_warehouse_validate_not_enough_detail,
                        itemCode, itemName, available, qty
                );
            }

            // Tao thong tin Giu Kho
            allocations.add(ItemWarehouseAllocation.ofGI(context, itemWarehouse.getId(), tran, qty));

            // Update Ton kho
            updateWarehouseAllocation(itemWarehouse, ApplicationConstants.AllocationType.GI, qty);

            // Ghi nhan gia Trung binh
            // applyAvgCostIfNeeded(data, tran);
        }

        // Luu du lieu
        itemWarehouseAllocationRepo.saveAll(allocations);
        itemWarehouseRepo.saveAll(data.itemWarehouseMap().values());
        lotTransactionRepo.saveAll(data.lotTransactions());
        invTransactionRepo.saveAll(data.transactions());
    }

    @Transactional
    public void processSO(
            RequestContext context,
            String policy,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) return;

        AllocationPolicy allocationPolicy = AllocationPolicy.fromValue(policy);
        if (allocationPolicy != AllocationPolicy.AUTO) {
            return; // NO / MANUAL → khong reserve
        }

        Long cid = context.getCompanyId();

        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();

        for (BaseTransactionDTO so : DTOs) {
            itemCodes.add(so.getItemCode());
            siteCodes.add(so.getSiteCode());
            warehouseCodes.add(so.getWarehouseCode());
        }

        Map<String, ItemDTO> itemDTOMap = itemClient.getMapByCodes(context, itemCodes);

        Map<String, ItemWarehouse> itemWarehouseMap =
                itemWarehouseService.getItemWarehouseByCodesMap(cid, itemCodes, warehouseCodes, siteCodes);

        if (ObjectUtils.isEmpty(itemWarehouseMap)) {
            throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
        }

        List<ItemWarehouseAllocation> allocations = new ArrayList<>();

        for (BaseTransactionDTO dto : DTOs) {
            ItemDTO itemDTO = itemDTOMap.get(dto.getItemCode());
            String key = itemWarehouseService.buildItemWarehouseKey(
                    itemDTO == null ? dto.getUnit() : itemDTO.getUnit(),
                    itemDTO == null ? dto.getItemId() : itemDTO.getId(),
                    dto.getSiteId(), dto.getWarehouseId(), dto.getLocationId()
            );

            ItemWarehouse itemWarehouse = itemWarehouseMap.get(key);

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                String itemCode = itemDTO != null ? itemDTO.getCode() : dto.getItemCode();
                if (itemCode == null) {
                    itemCode = "";
                }
                String itemName = itemDTO != null ? itemDTO.getName() : "";
                throw new BusinessException(
                        ValidationCode.item_warehouse_validate_not_found_detail,
                        itemCode, itemName, dto.getWarehouseCode()
                );
            }

            BigDecimal qty = convertToBase(
                    context,
                    dto.getQuantity(),
                    dto.getUnit(),
                    dto.getItemCode(),
                    itemDTO
            );

            if (MapUtils.safe(itemWarehouse.getAvailable()).compareTo(qty) < 0) {
                String itemCode = itemDTO != null ? itemDTO.getCode() : dto.getItemCode();
                if (itemCode == null) {
                    itemCode = "";
                }
                String itemName = itemDTO != null ? itemDTO.getName() : "";
                throw new BusinessException(
                        ValidationCode.item_warehouse_validate_not_enough_detail,
                        itemCode, itemName, MapUtils.safe(itemWarehouse.getAvailable()), qty
                );
            }

            allocations.add(ItemWarehouseAllocation.ofSO(context, itemWarehouse, dto, qty));

            updateWarehouseAllocation(itemWarehouse, ApplicationConstants.AllocationType.SO, qty);
        }

        if (ObjectUtils.isNotEmpty(allocations)) {
            itemWarehouseAllocationRepo.saveAll(allocations);
            itemWarehouseRepo.saveAll(itemWarehouseMap.values());
        }
    }

    @Transactional
    public void processCancelSO(
            RequestContext context,
            String policy,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) {
            return;
        }

        AllocationPolicy allocationPolicy = AllocationPolicy.fromValue(policy);
        if (allocationPolicy != AllocationPolicy.AUTO) {
            return; // NO / MANUAL -> khong reserve thi cung khong can cancel reserve
        }

        Long cid = context.getCompanyId();

        Set<Long> transactionIds = new HashSet<>();
        Set<Long> headerIds = new HashSet<>();
        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();

        for (BaseTransactionDTO so : DTOs) {
            headerIds.add(so.getHeaderId());
            transactionIds.add(so.getId());
            itemCodes.add(so.getItemCode());
            siteCodes.add(so.getSiteCode());
            warehouseCodes.add(so.getWarehouseCode());
        }

        if (ObjectUtils.isEmpty(transactionIds)) {
            return;
        }

        List<ItemWarehouseAllocation> allocations =
                itemWarehouseAllocationRepo.findData(
                        cid,
                        headerIds,
                        transactionIds,
                        ApplicationConstants.AllocationType.SO.getValue(),
                        Set.of(AllocationState.CANCELLED.name(), AllocationState.RELEASED.name())
                ).toList();

        if (ObjectUtils.isEmpty(allocations)) {
            return;
        }

        Map<String, ItemWarehouse> itemWarehouseMap =
                itemWarehouseService.getItemWarehouseByCodesMap(cid, itemCodes, warehouseCodes, siteCodes);

        for (ItemWarehouseAllocation allocation : allocations) {
            String key = itemWarehouseService.buildItemWarehouseKey(
                    allocation.getItemId(),
                    allocation.getWarehouseId(),
                    allocation.getLocationId(),
                    allocation.getSiteId()
            );

            ItemWarehouse itemWarehouse = itemWarehouseMap.get(key);

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            }

            // So luong ban dau
            BigDecimal reserved = MapUtils.safe(allocation.getReservedQuantity());
            BigDecimal remaining = MapUtils.safe(allocation.getRemainingQuantity());

            if (remaining.subtract(reserved).compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException(ValidationCode.item_warehouse_allocation_validate_not_enough);
            }

            cancelWarehouseAllocation(
                    itemWarehouse,
                    ApplicationConstants.AllocationType.SO,
                    reserved
            );

            // Update trang thai
            allocation.updateStateCanceled(context);
        }

        itemWarehouseRepo.saveAll(itemWarehouseMap.values());

        // Neu he thong cua ban can luu audit thi nen doi status thay vi delete cung
        itemWarehouseAllocationRepo.saveAll(allocations);
    }

    @Transactional
    public void processDO(
            RequestContext context,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) return;

        Set<Long> refTransactionIds = DTOs.stream()
                .map(BaseTransactionDTO::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseAllocation> soAllocationMap = getAllocationByMap(context, refTransactionIds);

        if (ObjectUtils.isEmpty(soAllocationMap)) {
            return;
        }

        List<ItemWarehouseAllocation> newAllocations = new ArrayList<>();
        List<ItemWarehouseAllocation> updatedSoAllocations = new ArrayList<>();

        for (BaseTransactionDTO dto : DTOs) {
            ItemWarehouseAllocation so = soAllocationMap.get(dto.getRefId());

            // SO khong reserve ---> DO bo qua
            if (ObjectUtils.isEmpty(so)) {
                continue;
            }

            BigDecimal qty = MapUtils.safe(dto.getQuantity());
            BigDecimal remaining = MapUtils.safe(so.getRemainingQuantity());

            if (qty.compareTo(remaining.add(ApplicationConstants.EPSILON)) > 0) {
                String itemCode = dto.getItemCode();
                String itemName = dto.getItemName();
                throw new BusinessException(
                        ValidationCode.item_warehouse_allocation_validate_not_enough_detail,
                        itemCode, itemName, remaining, qty
                );
            }

            // consume SO
            so.setRemainingQuantity(remaining.subtract(qty));
            so.setExecutedQuantity(MapUtils.safe(so.getExecutedQuantity()).add(qty));

            updateAllocationState(so);

            updatedSoAllocations.add(so);

            newAllocations.add(ItemWarehouseAllocation.ofDO(context, so, dto, qty));
        }

        if (ObjectUtils.isNotEmpty(updatedSoAllocations)) {
            itemWarehouseAllocationRepo.saveAll(updatedSoAllocations);
        }
        if (ObjectUtils.isNotEmpty(newAllocations)) {
            itemWarehouseAllocationRepo.saveAll(newAllocations);
        }
    }

    @Transactional
    public void processCancelDO(
            RequestContext context,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) return;

        Long cid = context.getCompanyId();

        Set<Long> doTransactionIds = DTOs.stream()
                .map(BaseTransactionDTO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (ObjectUtils.isEmpty(doTransactionIds)) {
            return;
        }

        List<ItemWarehouseAllocation> doAllocations = itemWarehouseAllocationRepo
                .findData(
                        cid,
                        Set.of(-1L),
                        doTransactionIds,
                        ApplicationConstants.AllocationType.DO.getValue(),
                        Set.of(AllocationState.CANCELLED.name(), AllocationState.RELEASED.name())
                ).toList();

        if (ObjectUtils.isEmpty(doAllocations)) {
            return;
        }

        Set<Long> soAllocationIds = doAllocations.stream()
                .map(ItemWarehouseAllocation::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (ObjectUtils.isEmpty(soAllocationIds)) {
            return;
        }

        Map<Long, ItemWarehouseAllocation> soAllocationMap = itemWarehouseAllocationRepo
                .findByCompanyIdAndIdIn(cid, soAllocationIds)
                .collect(Collectors.toMap(ItemWarehouseAllocation::getId, Function.identity()));

        List<ItemWarehouseAllocation> updatedSoAllocations = new ArrayList<>();
        List<ItemWarehouseAllocation> updatedDoAllocations = new ArrayList<>();

        for (ItemWarehouseAllocation doAllocation : doAllocations) {
            ItemWarehouseAllocation soAllocation = soAllocationMap.get(doAllocation.getRefId());

            if (ObjectUtils.isEmpty(soAllocation)) {
                throw new BusinessException(ValidationCode.item_warehouse_allocation_validate_not_found);
            }

            BigDecimal qty = MapUtils.safe(doAllocation.getReservedQuantity());

            BigDecimal executed = MapUtils.safe(soAllocation.getExecutedQuantity());
            BigDecimal remaining = MapUtils.safe(soAllocation.getRemainingQuantity());

            if (executed.compareTo(qty.subtract(ApplicationConstants.EPSILON)) < 0) {
                throw new BusinessException(ValidationCode.item_warehouse_allocation_validate_not_enough);
            }

            soAllocation.setExecutedQuantity(executed.subtract(qty));
            soAllocation.setRemainingQuantity(remaining.add(qty));

            updateAllocationState(soAllocation);

            updatedSoAllocations.add(soAllocation);

            // Update du lieu
            doAllocation.updateStateCanceled(context);
            updatedDoAllocations.add(doAllocation);
        }

        if (ObjectUtils.isNotEmpty(updatedSoAllocations)) {
            itemWarehouseAllocationRepo.saveAll(updatedSoAllocations);
        }

        if (ObjectUtils.isNotEmpty(updatedDoAllocations)) {
            itemWarehouseAllocationRepo.saveAll(updatedDoAllocations);
        }
    }

    @Transactional
    public void cancelAllocation(RequestContext context, Long headerId) {
        List<ItemWarehouseAllocation> allocations = getAllocations(context, headerId);
        if (allocations.isEmpty()) return;

        Set<Long> warehouseIds = allocations.stream()
                .map(ItemWarehouseAllocation::getItemWarehouseId)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouse> itemWarehouseMap = itemWarehouseService.getItemWarehouseByMap(context, warehouseIds);

        for (ItemWarehouseAllocation allocation : allocations) {
            BigDecimal remaining = MapUtils.safe(allocation.getRemainingQuantity());

            // Da dung het ---> Khong hoan lai
            if (isZero(remaining)) {
                continue;
            }

            ItemWarehouse itemWarehouse = itemWarehouseMap.get(allocation.getItemWarehouseId());

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            }

            // Chi hoan phan chua dung
            updateWarehouseAllocation(
                    itemWarehouse,
                    ApplicationConstants.AllocationType.fromValue(allocation.getType()),
                    remaining.negate()
            );

            allocation.updateStateCanceled(context);
        }

        itemWarehouseAllocationRepo.saveAll(allocations);
        itemWarehouseRepo.saveAll(itemWarehouseMap.values());
    }

    private void processLotAndCostForTransaction(
            RequestContext context,
            AllocationData data,
            InvTransaction tran
    ) {
        ItemDTO item = data.itemDTOMap().get(tran.getItemId());
        if (item == null) return;

        List<LotTransaction> lotTrans = data.lotTransactionGroupMap().get(tran.getId());

        if (ObjectUtils.isEmpty(lotTrans)) return;

        String pricingMethod = Optional.ofNullable(tran.getPricingMethod())
                .orElse(item.getPricingMethod());
        boolean isLotMethod = ApplicationConstants.PricingMethod.isSpecificLotSelection(pricingMethod);
        boolean manualSpecificCost = ApplicationConstants.PricingMethod.isManualSpecificCost(pricingMethod);

        BigDecimal manualCost = MapUtils.safe(tran.getUnitCost());

        BigDecimal avgCost = resolveAvgCost(data, tran);

        if (isLotMethod) {
            validateLotTransaction(data, lotTrans);
            if (manualSpecificCost && manualCost.compareTo(BigDecimal.ZERO) > 0) {
                lotTrans.forEach(lot -> {
                    lot.setUnitCost(manualCost);
                });
            }
        } else {
            adjustLotTransaction(context, data, tran, lotTrans, avgCost);
        }

        // Update total amount
        if (manualSpecificCost && manualCost.compareTo(BigDecimal.ZERO) <= 0) {
            updateTransactionCostFromLotSnapshots(tran, lotTrans);
        } else {
            updateTransactionCost(data, tran, manualSpecificCost ? manualCost : avgCost);
        }
        if (manualSpecificCost) {
            BigDecimal inventoryAmount = lotTrans.stream()
                    .map(lot -> MapUtils.safe(lot.getQuantity()).multiply(
                            Optional.ofNullable(lot.getUnitCostAtTime())
                                    .orElse(MapUtils.safe(lot.getUnitCost()))))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            tran.setCostVarianceAmount(MapUtils.safe(tran.getTotalAmount()).subtract(inventoryAmount));
        }
    }

    private void adjustLotTransaction(
            RequestContext context,
            AllocationData data,
            InvTransaction tran,
            List<LotTransaction> lotTrans,
            BigDecimal avgCost
    ) {
        List<LotTransaction> newLotTransactions = new ArrayList<>();

        for (LotTransaction lt : lotTrans) {
            BigDecimal required = MapUtils.safe(lt.getQuantity());

            LotMasterDTO currentLot = data.lotMasterDTOMap().get(lt.getLotId());

            String key = lotService.buildLotGroupKey(lt);
            List<LotMasterDTO> candidateLots = data.lotMasterDTOGroupByMap().get(key);

            if (ObjectUtils.isEmpty(candidateLots)) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_found);
            }

            // FIFO
            candidateLots.sort(
                    Comparator.comparing(
                            LotMasterDTO::getCreateDate,
                            Comparator.nullsLast(Comparator.naturalOrder())
                    )
            );

            BigDecimal available = currentLot != null ? MapUtils.safe(currentLot.getAvailable()) : BigDecimal.ZERO;

            // CASE 1: lot null hoac da su dung het
            if (currentLot == null || available.compareTo(BigDecimal.ZERO) <= 0) {
                required = reassignLot(
                        context, candidateLots, lt,
                        required, newLotTransactions, avgCost
                );

                if (required.compareTo(BigDecimal.ZERO) > 0) {
                    throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
                }
            }
            // CASE 2: Lot du so luong
            else if (available.compareTo(required) >= 0) {
                consumeLot(currentLot, required);

                if (avgCost.compareTo(BigDecimal.ZERO) > 0) {
                    lt.setUnitCost(avgCost);
                }
            }
            // CASE 3: Lot khong du so luong ---> Split sang Lot khac
            else {
                lt.setQuantity(available);
                consumeLot(currentLot, available);

                if (avgCost.compareTo(BigDecimal.ZERO) > 0) {
                    lt.setUnitCost(avgCost);
                }

                BigDecimal remain = required.subtract(available);

                remain = allocateRemainToNewLot(
                        context, candidateLots, lt, newLotTransactions,
                        remain, currentLot.getId(), avgCost
                );

                if (remain.compareTo(BigDecimal.ZERO) > 0) {
                    throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
                }
            }
        }

        // Add du lieu moi
        data.lotTransactions().addAll(newLotTransactions);

        // Update lai Group
        List<LotTransaction> updated = data.lotTransactions().stream()
                .filter(x -> x.getInvTransactionId().equals(tran.getId()))
                .collect(Collectors.toList());

        data.lotTransactionGroupMap().put(tran.getId(), updated);
    }

    private BigDecimal reassignLot(
            RequestContext context,
            List<LotMasterDTO> lotDTOs,
            LotTransaction lt,
            BigDecimal required,
            List<LotTransaction> newLotTransactions,
            BigDecimal avgCost
    ) {
        boolean assigned = false;

        for (LotMasterDTO lot : lotDTOs) {
            BigDecimal available = MapUtils.safe(lot.getAvailable());
            if (available.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            BigDecimal used = required.min(available);

            if (!assigned) {
                lt.setLotId(lot.getId());
                lt.setQuantity(used);

                if (avgCost.compareTo(BigDecimal.ZERO) > 0) {
                    lt.setUnitCost(avgCost);
                }

                assigned = true;
            } else {
                LotTransaction cloneLT = LotTransaction.clone(context, lt);
                cloneLT.setLotId(lot.getId());
                cloneLT.setQuantity(used);

                if (avgCost.compareTo(BigDecimal.ZERO) > 0) {
                    cloneLT.setUnitCost(avgCost);
                }

                newLotTransactions.add(cloneLT);
            }

            consumeLot(lot, used);

            required = required.subtract(used);

            if (required.compareTo(BigDecimal.ZERO) <= 0) {
                return BigDecimal.ZERO;
            }
        }

        return required;
    }

    private void validateLotTransaction(
            AllocationData data,
            List<LotTransaction> lotTrans
    ) {
        for (LotTransaction lt : lotTrans) {
            LotMasterDTO lotDTO = data.lotMasterDTOMap().get(lt.getLotId());

            if (ObjectUtils.isEmpty(lotDTO)) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_found);
            }

            BigDecimal qty = MapUtils.safe(lt.getQuantity());

            consumeLot(lotDTO, qty);
        }
    }

    private BigDecimal allocateRemainToNewLot(
            RequestContext context,
            List<LotMasterDTO> lotDTOs,
            LotTransaction lt,
            List<LotTransaction> newLotTransactions,
            BigDecimal required,
            Long excludeLotId,
            BigDecimal avgCost
    ) {
        for (LotMasterDTO lotDTO : lotDTOs) {
            if (lotDTO.getId().equals(excludeLotId)) {
                continue;
            }

            BigDecimal available = MapUtils.safe(lotDTO.getAvailable());
            if (available.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            BigDecimal used = required.min(available);

            LotTransaction cloneLT = LotTransaction.clone(context, lt);
            cloneLT.setLotId(lotDTO.getId());
            cloneLT.setQuantity(used);

            if (avgCost.compareTo(BigDecimal.ZERO) > 0) {
                cloneLT.setUnitCost(avgCost);
            }

            newLotTransactions.add(cloneLT);

            consumeLot(lotDTO, used);
            required = required.subtract(used);

            if (required.compareTo(BigDecimal.ZERO) <= 0) {
                return BigDecimal.ZERO;
            }
        }

        return required;
    }

    private BigDecimal resolveAvgCost(AllocationData data, InvTransaction tran) {
        ItemDTO item = data.itemDTOMap().get(tran.getItemId());

        if (item == null
                || !ApplicationConstants.PricingMethod.isAverage(item.getPricingMethod())) {
            return BigDecimal.ZERO;
        }

        String key = itemSiteService.buildKey(
                data.isCompany(),
                tran.getItemId(),
                tran.getSiteId()
        );

        ItemSite site = data.itemSiteMap().get(key);

        return site != null ? MapUtils.safe(site.getAverageCost()) : BigDecimal.ZERO;
    }

    private void updateTransactionCost(
            AllocationData data,
            InvTransaction tran,
            BigDecimal cost
    ) {
        if (cost.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        List<LotTransaction> lots = data.lotTransactionGroupMap().get(tran.getId());
        if (ObjectUtils.isEmpty(lots)) {
            return;
        }

        BigDecimal total = lots.stream()
                .map(x -> MapUtils.safe(x.getQuantity()).multiply(cost))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        tran.setUnitCost(cost);
        tran.setTotalAmount(total);
    }

    private void updateTransactionCostFromLotSnapshots(
            InvTransaction transaction,
            List<LotTransaction> lots
    ) {
        BigDecimal quantity = lots.stream()
                .map(lot -> MapUtils.safe(lot.getQuantity()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        BigDecimal amount = lots.stream()
                .map(lot -> MapUtils.safe(lot.getQuantity()).multiply(MapUtils.safe(lot.getUnitCost())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        transaction.setTotalAmount(amount);
        transaction.setUnitCost(amount.divide(quantity, MathContext.DECIMAL128));
    }

    private void consumeLot(LotMasterDTO lotDTO, BigDecimal qty) {
        BigDecimal available = MapUtils.safe(lotDTO.getAvailable());

        if (available.compareTo(qty) < 0) {
            throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
        }

        lotDTO.setAvailable(available.subtract(qty));
    }

    private void updateWarehouseAllocation(
            ItemWarehouse w,
            ApplicationConstants.AllocationType type,
            BigDecimal qty
    ) {
        BigDecimal so = MapUtils.safe(w.getAllocatedSo());
        BigDecimal gi = MapUtils.safe(w.getAllocatedGi());
        BigDecimal onHand = MapUtils.safe(w.getOnHand());

        switch (type) {
            case SO -> so = so.add(qty);
            case GI -> gi = gi.add(qty);
        }

        so = so.max(BigDecimal.ZERO);
        gi = gi.max(BigDecimal.ZERO);

        w.setAllocatedSo(so);
        w.setAllocatedGi(gi);

        BigDecimal allocated = so.add(gi);

        w.setAllocated(allocated);
        w.setAvailable(onHand.subtract(allocated));
    }

    private void cancelWarehouseAllocation(
            ItemWarehouse w,
            ApplicationConstants.AllocationType type,
            BigDecimal qty
    ) {
        BigDecimal so = MapUtils.safe(w.getAllocatedSo());
        BigDecimal gi = MapUtils.safe(w.getAllocatedGi());
        BigDecimal onHand = MapUtils.safe(w.getOnHand());

        switch (type) {
            case SO -> so = so.subtract(qty);
            case GI -> gi = gi.subtract(qty);
        }

        so = so.max(BigDecimal.ZERO);
        gi = gi.max(BigDecimal.ZERO);

        w.setAllocatedSo(so);
        w.setAllocatedGi(gi);

        BigDecimal allocated = so.add(gi);

        w.setAllocated(allocated);
        w.setAvailable(onHand.subtract(allocated));
    }

    private void updateAllocationState(ItemWarehouseAllocation r) {
        BigDecimal reserved = Optional.ofNullable(r.getReservedQuantity()).orElse(BigDecimal.ZERO);
        BigDecimal executed = Optional.ofNullable(r.getExecutedQuantity()).orElse(BigDecimal.ZERO);
        BigDecimal remaining = Optional.ofNullable(r.getRemainingQuantity()).orElse(BigDecimal.ZERO);

        if (remaining.compareTo(ApplicationConstants.EPSILON.negate()) < 0
                || executed.subtract(reserved).compareTo(ApplicationConstants.EPSILON) > 0) {
            throw new BusinessException(
                    ValidationCode.item_warehouse_allocation_validate_not_enough
            );
        }

        // FULLY USED
        if (isZero(remaining)) {
            r.setState(AllocationState.RELEASED.name());
            return;
        }

        // NOT USED
        if (isZero(executed)) {
            r.setState(AllocationState.HOLD.name());
            return;
        }

        // PARTIAL
        r.setState(AllocationState.CONFIRMED.name());
    }

    private BigDecimal convertToBase(
            RequestContext context,
            BigDecimal quantity,
            String unit,
            String itemCode,
            ItemDTO itemDTO
    ) {
        if (ObjectUtils.isEmpty(itemDTO)) {
            throw new BusinessException(ValidationCode.item_validate_not_found);
        }

        String unitBase = itemDTO.getUnit();

        if (ObjectUtils.isEmpty(unitBase)) {
            throw new BusinessException(ValidationCode.item_validate_not_found_unit_base);
        }

        BigDecimal qty = Optional.ofNullable(quantity).orElse(BigDecimal.ZERO);

        if (Objects.equals(unitBase, unit)) {
            return qty;
        }

        return itemExchangeService.convertQuantity(context, itemCode, unit, unitBase, qty);
    }

    public Map<Long, ItemWarehouseAllocationDTO> getAllocationDTOByMap(
            RequestContext context,
            Set<Long> transactionIds,
            String type
    ) {
        if (ObjectUtils.isEmpty(transactionIds)) {
            return Map.of();
        }

        try (Stream<ItemWarehouseAllocationDTO> s =
                     itemWarehouseAllocationRepo.getItemWarehouseAllocationDTOsBy(
                             context.getCompanyId(),
                             transactionIds,
                             type,
                             Set.of(AllocationState.CANCELLED.name())
                     )) {

            return s.collect(Collectors.toMap(
                    ItemWarehouseAllocationDTO::getTransactionId,
                    Function.identity()
            ));
        }
    }

    public Map<Long, ItemWarehouseAllocationDTO> getAllocationDTOByMap(
            RequestContext context,
            Set<Long> ids
    ) {
        if (ObjectUtils.isEmpty(ids)) {
            return Map.of();
        }

        try (Stream<ItemWarehouseAllocationDTO> s =
                     itemWarehouseAllocationRepo.getItemWarehouseAllocationDTOsByIDs(
                             context.getCompanyId(),
                             ids,
                             ApplicationConstants.Symbol.HASHTAG.getValue(),
                             Set.of(AllocationState.CANCELLED.name())
                     )) {

            return s.collect(Collectors.toMap(
                    ItemWarehouseAllocationDTO::getId,
                    Function.identity()
            ));
        }
    }

    private Map<Long, ItemWarehouseAllocation> getAllocationByMap(
            RequestContext context,
            Set<Long> transactionIds
    ) {
        if (ObjectUtils.isEmpty(transactionIds)) {
            return Map.of();
        }

        try (Stream<ItemWarehouseAllocation> s =
                     itemWarehouseAllocationRepo.findData(
                             context.getCompanyId(),
                             Set.of(-1L),
                             transactionIds,
                             ApplicationConstants.AllocationType.SO.getValue(),
                             Set.of(AllocationState.CANCELLED.name(), AllocationState.RELEASED.name())
                     )) {

            return s.collect(Collectors.toMap(
                    ItemWarehouseAllocation::getTransactionId,
                    Function.identity()
            ));
        }
    }

    public List<ItemWarehouseAllocation> getAllocations(RequestContext context, Long headerId) {
        try (Stream<ItemWarehouseAllocation> s =
                     itemWarehouseAllocationRepo.findByCompanyIdAndHeaderIdAndState(
                             context.getCompanyId(),
                             headerId,
                             AllocationState.HOLD.name()
                     )) {
            return s.toList();
        }
    }

}
