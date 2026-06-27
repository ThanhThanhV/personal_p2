package com.xdp.inv.service;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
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
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseAllocationService {

    static final double EPS = 1e-6;

    final ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final LotTransactionRepo lotTransactionRepo;
    final InvTransactionRepo invTransactionRepo;
    final ItemClient itemClient;

    final ItemSiteService itemSiteService;
    final ItemWarehouseService itemWarehouseService;
    final ItemService itemService;
    final LotService lotService;
    final ItemExchangeService itemExchangeService;
    final ConfigService configService;

    private static double nvl(Double v) {
        return v == null ? 0d : v;
    }

    private boolean isZero(double val) {
        return Math.abs(val) < EPS;
    }

    record AllocationData(
            Long cid, boolean isCompany,
            List<InvTransaction> transactions,
            Map<String, ItemDTO> itemDTOMap,
            Map<String, ItemWarehouse> itemWarehouseMap,
            Map<String, ItemSite> itemSiteMap,
            Map<String, LotMasterDTO> lotMasterDTOMap,
            Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap,
            Map<Long, List<LotTransaction>> lotTransactionGroupMap,
            Map<Long, Double> lotQuantityMap,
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

        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<Long> transIds = new HashSet<>();
        Set<String> lotCodes = new HashSet<>();

        for (InvTransaction t : transactions) {
            itemCodes.add(t.getItemCode());
            siteCodes.add(t.getSiteCode());
            warehouseCodes.add(t.getWarehouseCode());
            transIds.add(t.getId());
        }

        Map<String, ItemDTO> itemDTOMap = itemService.findByCodes(context, itemCodes).stream()
                .collect(Collectors.toMap(ItemDTO::getCode, Function.identity()));

        Map<String, ItemWarehouse> itemWarehouseMap = itemWarehouseService
                .getItemWarehouseByMap(context, siteCodes, warehouseCodes, itemCodes);

        Map<String, ItemSite> itemSiteMap = itemSiteService
                .loadItemSiteMap(cid, itemCodes, siteCodes, isCompany);

        Map<Long, List<LotTransaction>> lotTransactionGroupMap = new HashMap<>();
        Map<Long, Double> lotQuantityMap = new HashMap<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        try (Stream<LotTransaction> s = lotTransactionRepo.findByCompanyIdAndInvTransactionIdIn(cid, transIds)) {
            s.forEach(lot -> {
                if (ObjectUtils.isNotEmpty(lot.getLotCode())) {
                    lotCodes.add(lot.getLotCode());
                }
                lotTransactions.add(lot);
                lotTransactionGroupMap.computeIfAbsent(lot.getInvTransactionId(), k -> new ArrayList<>()).add(lot);

                double qty = nvl(lot.getQuantity());
                lotQuantityMap.merge(lot.getInvTransactionId(), qty, Double::sum);
            });
        }

        // Lot dich danh
        Map<String, LotMasterDTO> lotMasterDTOMap = lotService.getLotMasterDTOByMap(context, lotCodes);

        // Lot theo key (itemId, siteId, warehouseId, locationId) -> de dung cho truong hop khong phai lot method ma van co lot transaction
        Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap = lotService
                .getLotMasterDTOGroupByMap(context, Set.of("#"), itemCodes, siteCodes, warehouseCodes);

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
            String key = itemWarehouseService.buildItemWarehouseKey(
                    tran.getItemCode(),
                    tran.getWarehouseCode(),
                    tran.getLocationCode(),
                    tran.getSiteCode()
            );

            ItemWarehouse itemWarehouse = data.itemWarehouseMap().get(key);

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(
                        ValidationCode.item_warehouse_validate_not_found
                );
            }

            // Tinh quantity tu LotTransaction, neu khong co LotTransaction thi lay quantity tu InvTransaction
            List<LotTransaction> lotTrans =
                    data.lotTransactionGroupMap().get(tran.getId());

            double qty = ObjectUtils.isEmpty(lotTrans)
                    ? nvl(tran.getQuantity())
                    : lotTrans.stream().mapToDouble(x -> nvl(x.getQuantity())).sum();

            if (nvl(itemWarehouse.getAvailable()) < qty) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_enough);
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
            String key = itemWarehouseService.buildItemWarehouseKey(
                    dto.getItemCode(),
                    dto.getWarehouseCode(),
                    dto.getWarehouseCode(),
                    dto.getSiteCode()
            );

            ItemWarehouse itemWarehouse = itemWarehouseMap.get(key);

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            }

            ItemDTO itemDTO = itemDTOMap.get(dto.getItemCode());

            double qty = convertToBase(
                    context,
                    dto.getQuantity(),
                    dto.getUnit(),
                    dto.getItemCode(),
                    itemDTO
            );

            if (nvl(itemWarehouse.getAvailable()) < qty) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_enough);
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
                    allocation.getItemCode(),
                    allocation.getWarehouseCode(),
                    allocation.getWarehouseCode(),
                    allocation.getSiteCode()
            );

            ItemWarehouse itemWarehouse = itemWarehouseMap.get(key);

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            }

            // So luong ban dau
            double reserved = nvl(allocation.getReservedQuantity());
            double remaining = nvl(allocation.getRemainingQuantity());

            if (remaining - reserved < 0) {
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

            double qty = nvl(dto.getQuantity());
            double remaining = nvl(so.getRemainingQuantity());

            if (qty > remaining + EPS) {
                throw new BusinessException(ValidationCode.item_warehouse_allocation_validate_not_enough);
            }

            // consume SO
            so.setRemainingQuantity(remaining - qty);
            so.setExecutedQuantity(nvl(so.getExecutedQuantity()) + qty);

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

            double qty = nvl(doAllocation.getReservedQuantity());

            double executed = nvl(soAllocation.getExecutedQuantity());
            double remaining = nvl(soAllocation.getRemainingQuantity());

            if (executed < qty - EPS) {
                throw new BusinessException(ValidationCode.item_warehouse_allocation_validate_not_enough);
            }

            soAllocation.setExecutedQuantity(executed - qty);
            soAllocation.setRemainingQuantity(remaining + qty);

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
            double remaining = nvl(allocation.getRemainingQuantity());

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
                    -remaining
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
        ItemDTO item = data.itemDTOMap().get(tran.getItemCode());
        if (item == null) return;

        List<LotTransaction> lotTrans = data.lotTransactionGroupMap().get(tran.getId());

        if (ObjectUtils.isEmpty(lotTrans)) return;

        boolean isLotMethod = ApplicationConstants.PricingMethod.LOT
                .getValue()
                .equals(item.getPricingMethod());

        double avgCost = resolveAvgCost(data, tran);

        if (isLotMethod) {
            validateLotTransaction(data, lotTrans);
        } else {
            adjustLotTransaction(context, data, tran, lotTrans, avgCost);
        }

        // Update total amount
        updateTransactionCost(data, tran, avgCost);
    }

    private void adjustLotTransaction(
            RequestContext context,
            AllocationData data,
            InvTransaction tran,
            List<LotTransaction> lotTrans,
            double avgCost
    ) {
        List<LotTransaction> newLotTransactions = new ArrayList<>();

        for (LotTransaction lt : lotTrans) {
            double required = nvl(lt.getQuantity());

            LotMasterDTO currentLot = data.lotMasterDTOMap().get(lt.getLotCode());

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

            double available = currentLot != null ? nvl(currentLot.getAvailable()) : 0;

            // CASE 1: lot null hoac da su dung het
            if (currentLot == null || available <= 0) {
                required = reassignLot(
                        context, candidateLots, lt,
                        required, newLotTransactions, avgCost
                );

                if (required > 0) {
                    throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
                }
            }
            // CASE 2: Lot du so luong
            else if (available >= required) {
                consumeLot(currentLot, required);

                if (avgCost > 0) {
                    lt.setUnitCost(avgCost);
                }
            }
            // CASE 3: Lot khong du so luong ---> Split sang Lot khac
            else {
                lt.setQuantity(available);
                consumeLot(currentLot, available);

                if (avgCost > 0) {
                    lt.setUnitCost(avgCost);
                }

                double remain = required - available;

                remain = allocateRemainToNewLot(
                        context, candidateLots, lt, newLotTransactions,
                        remain, currentLot.getCode(), avgCost
                );

                if (remain > 0) {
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

    private double reassignLot(
            RequestContext context,
            List<LotMasterDTO> lotDTOs,
            LotTransaction lt,
            double required,
            List<LotTransaction> newLotTransactions,
            double avgCost
    ) {
        boolean assigned = false;

        for (LotMasterDTO lot : lotDTOs) {
            double available = nvl(lot.getAvailable());
            if (available <= 0) continue;

            double used = Math.min(required, available);

            if (!assigned) {
                // Update truc tiep tren LotTransaction cu
                lt.setLotCode(lot.getCode());
                lt.setQuantity(used);

                if (avgCost > 0) {
                    lt.setUnitCost(avgCost);
                }

                assigned = true;
            } else {
                // Clone du lieu moi
                LotTransaction cloneLT = LotTransaction.clone(context, lt);
                cloneLT.setLotCode(lot.getCode());
                cloneLT.setQuantity(used);

                if (avgCost > 0) {
                    cloneLT.setUnitCost(avgCost);
                }

                newLotTransactions.add(cloneLT);
            }

            consumeLot(lot, used);

            required -= used;

            if (required <= 0) return 0;
        }

        return required;
    }

    private void validateLotTransaction(
            AllocationData data,
            List<LotTransaction> lotTrans
    ) {
        for (LotTransaction lt : lotTrans) {
            LotMasterDTO lotDTO = data.lotMasterDTOMap().get(lt.getLotCode());

            if (ObjectUtils.isEmpty(lotDTO)) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_found);
            }

            double qty = nvl(lt.getQuantity());

            consumeLot(lotDTO, qty);
        }
    }

    private double allocateRemainToNewLot(
            RequestContext context,
            List<LotMasterDTO> lotDTOs,
            LotTransaction lt,
            List<LotTransaction> newLotTransactions,
            double required,
            String excludeLotCode,
            double avgCost
    ) {
        for (LotMasterDTO lotDTO : lotDTOs) {
            if (lotDTO.getCode().equals(excludeLotCode)) {
                continue;
            }

            double available = nvl(lotDTO.getAvailable());
            if (available <= 0) continue;

            double used = Math.min(required, available);

            LotTransaction cloneLT = LotTransaction.clone(context, lt);
            cloneLT.setLotCode(lotDTO.getCode());
            cloneLT.setQuantity(used);

            if (avgCost > 0) {
                cloneLT.setUnitCost(avgCost);
            }

            newLotTransactions.add(cloneLT);

            consumeLot(lotDTO, used);
            required -= used;

            if (required <= 0) return 0;
        }

        return required;
    }

    private double resolveAvgCost(AllocationData data, InvTransaction tran) {
        ItemDTO item = data.itemDTOMap().get(tran.getItemCode());

        if (item == null ||
                !ApplicationConstants.PricingMethod.AVERAGE
                        .getValue()
                        .equals(item.getPricingMethod())) {
            return 0d;
        }

        String key = itemSiteService.buildKey(
                data.isCompany(),
                tran.getItemCode(),
                tran.getSiteCode()
        );

        ItemSite site = data.itemSiteMap().get(key);

        return site != null ? nvl(site.getAverageCost()) : 0d;
    }

    private void updateTransactionCost(
            AllocationData data,
            InvTransaction tran,
            double cost
    ) {
        if (cost <= 0) return;

        List<LotTransaction> lots = data.lotTransactionGroupMap().get(tran.getId());
        if (ObjectUtils.isEmpty(lots)) return;

        double total = lots.stream()
                .mapToDouble(x -> nvl(x.getQuantity()) * cost)
                .sum();

        tran.setUnitCost(cost);
        tran.setTotalAmount(BigDecimal.valueOf(total));
    }

    private void consumeLot(LotMasterDTO lotDTO, double qty) {
        double available = nvl(lotDTO.getAvailable());
        if (available < qty) {
            throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
        }
        lotDTO.setAvailable(available - qty);
    }

    /*private void applyAvgCostIfNeeded(AllocationData data, InvTransaction tran) {
        ItemDTO item = data.itemDTOMap().get(tran.getItemCode());

        if (item == null ||
                !ApplicationConstants.PricingMethod.AVERAGE
                        .getValue()
                        .equals(item.getPricingMethod())) {
            return;
        }

        String key = itemSiteService.buildKey(data.isCompany(), tran.getItemCode(), tran.getSiteCode());

        ItemSite site = data.itemSiteMap().get(key);

        if (ObjectUtils.isEmpty(site)) {
            return;
        }

        double cost = nvl(site.getAverageCost());

        List<LotTransaction> lotTransactions = data.lotTransactionGroupMap().get(tran.getId());

        if (ObjectUtils.isEmpty(lotTransactions)) return;

        double total = 0;

        for (LotTransaction lot : lotTransactions) {
            double qty = nvl(lot.getQuantity());
            if (ObjectUtils.isEmpty(qty) || qty == 0) continue;

            lot.setUnitCost(cost);

            total += cost * qty;
        }

        tran.setUnitCost(cost);
        tran.setTotalAmount(BigDecimal.valueOf(total));
    }*/

    private void updateWarehouseAllocation(
            ItemWarehouse w,
            ApplicationConstants.AllocationType type,
            double qty
    ) {
        double so = nvl(w.getAllocatedSo());
        double gi = nvl(w.getAllocatedGi());
        double onHand = nvl(w.getOnHand());

        switch (type) {
            case SO -> so += qty;
            case GI -> gi += qty;
        }

        so = Math.max(0, so);
        gi = Math.max(0, gi);

        w.setAllocatedSo(so);
        w.setAllocatedGi(gi);

        double allocated = so + gi;

        w.setAllocated(allocated);
        w.setAvailable(onHand - allocated);
    }

    private void cancelWarehouseAllocation(
            ItemWarehouse w,
            ApplicationConstants.AllocationType type,
            double qty
    ) {
        double so = nvl(w.getAllocatedSo());
        double gi = nvl(w.getAllocatedGi());
        double onHand = nvl(w.getOnHand());

        switch (type) {
            case SO -> so -= qty;
            case GI -> gi -= qty;
        }

        so = Math.max(0, so);
        gi = Math.max(0, gi);

        w.setAllocatedSo(so);
        w.setAllocatedGi(gi);

        double allocated = so + gi;

        w.setAllocated(allocated);
        w.setAvailable(onHand - allocated);
    }

    private void updateAllocationState(ItemWarehouseAllocation r) {
        double reserved = Optional.ofNullable(r.getReservedQuantity()).orElse(0d);
        double executed = Optional.ofNullable(r.getExecutedQuantity()).orElse(0d);
        double remaining = Optional.ofNullable(r.getRemainingQuantity()).orElse(0d);

        if (remaining < -EPS || executed - reserved > EPS) {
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

    private double convertToBase(
            RequestContext context,
            Double quantity,
            String unit,
            Long itemId,
            ItemDTO itemDTO
    ) {
        if (ObjectUtils.isEmpty(itemDTO)) {
            throw new BusinessException(ValidationCode.item_validate_not_found);
        }

        String unitBase = itemDTO.getUnit();

        if (ObjectUtils.isEmpty(unitBase)) {
            throw new BusinessException(ValidationCode.item_validate_not_found_unit_base);
        }

        double qty = Optional.ofNullable(quantity).orElse(0d);

        if (Objects.equals(unitBase, unit)) {
            return qty;
        }

        return itemExchangeService.convertQuantity(context, itemId, unit, unitBase, qty);
    }

    private double convertToBase(
            RequestContext context,
            Double quantity,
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

        double qty = Optional.ofNullable(quantity).orElse(0d);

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