package com.xdp.inv.service;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.ItemWarehouseReservationRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseReservationDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ReservationPolicy;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ReservationState;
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
public class ItemWarehouseReservationService {

    static final double EPS = 1e-6;

    final ItemWarehouseReservationRepo reservationRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final LotTransactionRepo lotTransactionRepo;
    final InvTransactionRepo invTransactionRepo;
    final ItemClient itemClient;

    final ItemSiteService itemSiteService;
    final ItemWarehouseService itemWarehouseService;
    final LotService lotService;
    final ItemExchangeService itemExchangeService;
    final ConfigService configService;

    private static double nvl(Double v) {
        return v == null ? 0d : v;
    }

    private boolean isZero(double val) {
        return Math.abs(val) < EPS;
    }

    record ReservationData(
            Long cid, boolean isCompany,
            List<InvTransaction> transactions,
            Map<Long, ItemDTO> itemDTOMap,
            Map<String, ItemWarehouse> itemWarehouseMap,
            Map<String, ItemSite> itemSiteMap,
            Map<Long, LotMasterDTO> lotMasterDTOMap,
            Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap,
            Map<Long, List<LotTransaction>> lotTransactionGroupMap,
            Map<Long, Double> lotQuantityMap,
            List<LotTransaction> lotTransactions
    ) {
    }

    private ReservationData initContext(RequestContext context, InvHeader header) {
        Long cid = context.getCompanyId();
        boolean isCompany = configService.isCompany(context);

        List<InvTransaction> transactions;
        try (Stream<InvTransaction> s = invTransactionRepo.findByCompanyIdAndInvHeaderId(cid, header.getId())) {
            transactions = s.toList();
        }

        if (transactions.isEmpty()) {
            return new ReservationData(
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
                .getItemWarehouseByMap(cid, itemIds, warehouseIds, siteIds);

        Map<String, ItemSite> itemSiteMap = itemSiteService
                .loadItemSiteMap(cid, itemIds, siteIds, isCompany);

        Map<Long, List<LotTransaction>> lotTransactionGroupMap = new HashMap<>();
        Map<Long, Double> lotQuantityMap = new HashMap<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        try (Stream<LotTransaction> s = lotTransactionRepo.findByCompanyIdAndInvTransactionIdIn(cid, transIds)) {
            s.forEach(lot -> {
                if (ObjectUtils.isNotEmpty(lot.getLotId())) {
                    lotIds.add(lot.getLotId());
                }
                lotTransactions.add(lot);
                lotTransactionGroupMap.computeIfAbsent(lot.getInvTransactionId(), k -> new ArrayList<>()).add(lot);

                double qty = nvl(lot.getQuantity());
                lotQuantityMap.merge(lot.getInvTransactionId(), qty, Double::sum);
            });
        }

        // Lot dich danh
        Map<Long, LotMasterDTO> lotMasterDTOMap = lotService.getLotMasterDTOByMap(context, lotIds);

        // Lot theo key (itemId, siteId, warehouseId, locationId) -> de dung cho truong hop khong phai lot method ma van co lot transaction
        Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap = lotService
                .getLotMasterDTOGroupByMap(context, Set.of(-1L), itemIds, siteIds, warehouseIds);

        return new ReservationData(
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

        ReservationData data = initContext(context, header);
        if (ObjectUtils.isEmpty(data.transactions())) return;

        List<ItemWarehouseReservation> reservations = new ArrayList<>();

        for (InvTransaction tran : data.transactions()) {
            // Process LOT va Tinh gia trung binh
            processLotAndCostForTransaction(context, data, tran);

            // Tao key de lay ItemWarehouse, neu LocationId khong co thi se lay theo WarehouseId
            String key = itemWarehouseService.buildItemWarehouseKey(
                    tran.getItemId(),
                    tran.getWarehouseId(),
                    tran.getLocationId(),
                    tran.getSiteId()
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
            reservations.add(ItemWarehouseReservation.ofGI(context, itemWarehouse.getId(), tran, qty));

            // Update Ton kho
            updateWarehouseReservation(itemWarehouse, ApplicationConstants.ReservationType.GI, qty);

            // Ghi nhan gia Trung binh
            // applyAvgCostIfNeeded(data, tran);
        }

        // Luu du lieu
        reservationRepo.saveAll(reservations);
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

        ReservationPolicy reservationPolicy = ReservationPolicy.fromValue(policy);
        if (reservationPolicy != ReservationPolicy.AUTO) {
            return; // NO / MANUAL → khong reserve
        }

        Long cid = context.getCompanyId();

        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();

        for (BaseTransactionDTO so : DTOs) {
            itemIds.add(so.getItemId());
            siteIds.add(so.getSiteId());
            warehouseIds.add(so.getWarehouseId());
        }

        Map<Long, ItemDTO> itemDTOMap = itemClient.getMapByIds(context, itemIds);

        Map<String, ItemWarehouse> itemWarehouseMap =
                itemWarehouseService.getItemWarehouseByMap(cid, itemIds, warehouseIds, siteIds);

        List<ItemWarehouseReservation> reservations = new ArrayList<>();

        for (BaseTransactionDTO dto : DTOs) {
            String key = itemWarehouseService.buildItemWarehouseKey(
                    dto.getItemId(),
                    dto.getWarehouseId(),
                    dto.getWarehouseId(),
                    dto.getSiteId()
            );

            ItemWarehouse itemWarehouse = itemWarehouseMap.get(key);

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            }

            ItemDTO itemDTO = itemDTOMap.get(dto.getItemId());

            double qty = convertToBase(
                    context,
                    dto.getQuantity(),
                    dto.getUnit(),
                    dto.getItemId(),
                    itemDTO
            );

            if (nvl(itemWarehouse.getAvailable()) < qty) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_enough);
            }

            reservations.add(ItemWarehouseReservation.ofSO(context, itemWarehouse.getId(), dto, qty));

            updateWarehouseReservation(itemWarehouse, ApplicationConstants.ReservationType.SO, qty);
        }

        if (ObjectUtils.isNotEmpty(reservations)) {
            reservationRepo.saveAll(reservations);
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

        ReservationPolicy reservationPolicy = ReservationPolicy.fromValue(policy);
        if (reservationPolicy != ReservationPolicy.AUTO) {
            return; // NO / MANUAL -> khong reserve thi cung khong can cancel reserve
        }

        Long cid = context.getCompanyId();

        Set<Long> transactionIds = new HashSet<>();
        Set<Long> headerIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();

        for (BaseTransactionDTO so : DTOs) {
            headerIds.add(so.getHeaderId());
            transactionIds.add(so.getId());
            itemIds.add(so.getItemId());
            siteIds.add(so.getSiteId());
            warehouseIds.add(so.getWarehouseId());
        }

        if (ObjectUtils.isEmpty(transactionIds)) {
            return;
        }

        List<ItemWarehouseReservation> reservations =
                reservationRepo.findReservations(
                        cid,
                        headerIds,
                        transactionIds,
                        ApplicationConstants.ReservationType.SO.getValue(),
                        Set.of(ReservationState.CANCELLED.name(), ReservationState.RELEASED.name())
                ).toList();

        if (ObjectUtils.isEmpty(reservations)) {
            return;
        }

        Map<String, ItemWarehouse> itemWarehouseMap =
                itemWarehouseService.getItemWarehouseByMap(cid, itemIds, warehouseIds, siteIds);

        for (ItemWarehouseReservation reservation : reservations) {
            String key = itemWarehouseService.buildItemWarehouseKey(
                    reservation.getItemId(),
                    reservation.getWarehouseId(),
                    reservation.getWarehouseId(),
                    reservation.getSiteId()
            );

            ItemWarehouse itemWarehouse = itemWarehouseMap.get(key);

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            }

            // So luong ban dau
            double reserved = nvl(reservation.getReservedQuantity());
            double remaining = nvl(reservation.getRemainingQuantity());

            if (remaining - reserved < 0) {
                throw new BusinessException(ValidationCode.item_warehouse_reservation_validate_not_enough);
            }

            cancelWarehouseReservation(
                    itemWarehouse,
                    ApplicationConstants.ReservationType.SO,
                    reserved
            );

            // Update trang thai
            reservation.updateStateCanceled(context);
        }

        itemWarehouseRepo.saveAll(itemWarehouseMap.values());

        // Neu he thong cua ban can luu audit thi nen doi status thay vi delete cung
        reservationRepo.saveAll(reservations);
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

        Map<Long, ItemWarehouseReservation> soReservationMap = getReservationByMap(context, refTransactionIds);

        if (ObjectUtils.isEmpty(soReservationMap)) {
            return;
        }

        List<ItemWarehouseReservation> newReservations = new ArrayList<>();
        List<ItemWarehouseReservation> updatedSoReservations = new ArrayList<>();

        for (BaseTransactionDTO dto : DTOs) {
            ItemWarehouseReservation so = soReservationMap.get(dto.getRefId());

            // SO khong reserve ---> DO bo qua
            if (ObjectUtils.isEmpty(so)) {
                continue;
            }

            double qty = nvl(dto.getQuantity());
            double remaining = nvl(so.getRemainingQuantity());

            if (qty > remaining + EPS) {
                throw new BusinessException(ValidationCode.item_warehouse_reservation_validate_not_enough);
            }

            // consume SO
            so.setRemainingQuantity(remaining - qty);
            so.setExecutedQuantity(nvl(so.getExecutedQuantity()) + qty);

            updateReservationState(so);

            updatedSoReservations.add(so);

            newReservations.add(ItemWarehouseReservation.ofDO(context, so, dto, qty));
        }

        if (ObjectUtils.isNotEmpty(updatedSoReservations)) {
            reservationRepo.saveAll(updatedSoReservations);
        }
        if (ObjectUtils.isNotEmpty(newReservations)) {
            reservationRepo.saveAll(newReservations);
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

        List<ItemWarehouseReservation> doReservations = reservationRepo
                .findReservations(
                        cid,
                        Set.of(-1L),
                        doTransactionIds,
                        ApplicationConstants.ReservationType.DO.getValue(),
                        Set.of(ReservationState.CANCELLED.name(), ReservationState.RELEASED.name())
                ).toList();

        if (ObjectUtils.isEmpty(doReservations)) {
            return;
        }

        Set<Long> soReservationIds = doReservations.stream()
                .map(ItemWarehouseReservation::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (ObjectUtils.isEmpty(soReservationIds)) {
            return;
        }

        Map<Long, ItemWarehouseReservation> soReservationMap = reservationRepo
                .findByCompanyIdAndIdIn(cid, soReservationIds)
                .collect(Collectors.toMap(ItemWarehouseReservation::getId, Function.identity()));

        List<ItemWarehouseReservation> updatedSoReservations = new ArrayList<>();
        List<ItemWarehouseReservation> updatedDoReservations = new ArrayList<>();

        for (ItemWarehouseReservation doReservation : doReservations) {
            ItemWarehouseReservation soReservation = soReservationMap.get(doReservation.getRefId());

            if (ObjectUtils.isEmpty(soReservation)) {
                throw new BusinessException(ValidationCode.item_warehouse_reservation_validate_not_found);
            }

            double qty = nvl(doReservation.getReservedQuantity());

            double executed = nvl(soReservation.getExecutedQuantity());
            double remaining = nvl(soReservation.getRemainingQuantity());

            if (executed < qty - EPS) {
                throw new BusinessException(ValidationCode.item_warehouse_reservation_validate_not_enough);
            }

            soReservation.setExecutedQuantity(executed - qty);
            soReservation.setRemainingQuantity(remaining + qty);

            updateReservationState(soReservation);

            updatedSoReservations.add(soReservation);

            // Update du lieu
            doReservation.updateStateCanceled(context);
            updatedDoReservations.add(doReservation);
        }

        if (ObjectUtils.isNotEmpty(updatedSoReservations)) {
            reservationRepo.saveAll(updatedSoReservations);
        }

        if (ObjectUtils.isNotEmpty(updatedDoReservations)) {
            reservationRepo.saveAll(updatedDoReservations);
        }
    }

    @Transactional
    public void cancelReservation(RequestContext context, Long headerId) {
        List<ItemWarehouseReservation> reservations = getReservations(context, headerId);
        if (reservations.isEmpty()) return;

        Set<Long> warehouseIds = reservations.stream()
                .map(ItemWarehouseReservation::getItemWarehouseId)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouse> itemWarehouseMap = itemWarehouseService.getItemWarehouseByMap(context, warehouseIds);

        for (ItemWarehouseReservation reservation : reservations) {
            double remaining = nvl(reservation.getRemainingQuantity());

            // Da dung het ---> Khong hoan lai
            if (isZero(remaining)) {
                continue;
            }

            ItemWarehouse itemWarehouse = itemWarehouseMap.get(reservation.getItemWarehouseId());

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            }

            // Chi hoan phan chua dung
            updateWarehouseReservation(
                    itemWarehouse,
                    ApplicationConstants.ReservationType.fromValue(reservation.getType()),
                    -remaining
            );

            reservation.updateStateCanceled(context);
        }

        reservationRepo.saveAll(reservations);
        itemWarehouseRepo.saveAll(itemWarehouseMap.values());
    }

    private void processLotAndCostForTransaction(
            RequestContext context,
            ReservationData data,
            InvTransaction tran
    ) {
        ItemDTO item = data.itemDTOMap().get(tran.getItemId());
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
            ReservationData data,
            InvTransaction tran,
            List<LotTransaction> lotTrans,
            double avgCost
    ) {
        List<LotTransaction> newLotTransactions = new ArrayList<>();

        for (LotTransaction lt : lotTrans) {
            double required = nvl(lt.getQuantity());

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
                        remain, currentLot.getId(), avgCost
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
                lt.setLotId(lot.getId());
                lt.setQuantity(used);

                if (avgCost > 0) {
                    lt.setUnitCost(avgCost);
                }

                assigned = true;
            } else {
                // Clone du lieu moi
                LotTransaction cloneLT = LotTransaction.clone(context, lt);
                cloneLT.setLotId(lot.getId());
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
            ReservationData data,
            List<LotTransaction> lotTrans
    ) {
        for (LotTransaction lt : lotTrans) {
            LotMasterDTO lotDTO = data.lotMasterDTOMap().get(lt.getLotId());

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
            Long excludeLotId,
            double avgCost
    ) {
        for (LotMasterDTO lotDTO : lotDTOs) {
            if (lotDTO.getId().equals(excludeLotId)) {
                continue;
            }

            double available = nvl(lotDTO.getAvailable());
            if (available <= 0) continue;

            double used = Math.min(required, available);

            LotTransaction cloneLT = LotTransaction.clone(context, lt);
            cloneLT.setLotId(lotDTO.getId());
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

    private double resolveAvgCost(ReservationData data, InvTransaction tran) {
        ItemDTO item = data.itemDTOMap().get(tran.getItemId());

        if (item == null ||
                !ApplicationConstants.PricingMethod.AVERAGE
                        .getValue()
                        .equals(item.getPricingMethod())) {
            return 0d;
        }

        String key = itemSiteService.buildKey(
                data.isCompany(),
                tran.getItemId(),
                tran.getSiteId()
        );

        ItemSite site = data.itemSiteMap().get(key);

        return site != null ? nvl(site.getAverageCost()) : 0d;
    }

    private void updateTransactionCost(
            ReservationData data,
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

    /*private void applyAvgCostIfNeeded(ReservationData data, InvTransaction tran) {
        ItemDTO item = data.itemDTOMap().get(tran.getItemId());

        if (item == null ||
                !ApplicationConstants.PricingMethod.AVERAGE
                        .getValue()
                        .equals(item.getPricingMethod())) {
            return;
        }

        String key = itemSiteService.buildKey(data.isCompany(), tran.getItemId(), tran.getSiteId());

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

    private void updateWarehouseReservation(
            ItemWarehouse w,
            ApplicationConstants.ReservationType type,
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

    private void cancelWarehouseReservation(
            ItemWarehouse w,
            ApplicationConstants.ReservationType type,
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

    private void updateReservationState(ItemWarehouseReservation r) {
        double reserved = Optional.ofNullable(r.getReservedQuantity()).orElse(0d);
        double executed = Optional.ofNullable(r.getExecutedQuantity()).orElse(0d);
        double remaining = Optional.ofNullable(r.getRemainingQuantity()).orElse(0d);

        if (remaining < -EPS || executed - reserved > EPS) {
            throw new BusinessException(
                    ValidationCode.item_warehouse_reservation_validate_not_enough
            );
        }

        // FULLY USED
        if (isZero(remaining)) {
            r.setState(ReservationState.RELEASED.name());
            return;
        }

        // NOT USED
        if (isZero(executed)) {
            r.setState(ReservationState.HOLD.name());
            return;
        }

        // PARTIAL
        r.setState(ReservationState.CONFIRMED.name());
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

    public Map<Long, ItemWarehouseReservationDTO> getReservationDTOByMap(
            RequestContext context,
            Set<Long> transactionIds,
            String type
    ) {
        if (ObjectUtils.isEmpty(transactionIds)) {
            return Map.of();
        }

        try (Stream<ItemWarehouseReservationDTO> s =
                     reservationRepo.getItemWarehouseReservationDTOsBy(
                             context.getCompanyId(),
                             transactionIds,
                             type,
                             Set.of(ReservationState.CANCELLED.name())
                     )) {

            return s.collect(Collectors.toMap(
                    ItemWarehouseReservationDTO::getTransactionId,
                    Function.identity()
            ));
        }
    }

    public Map<Long, ItemWarehouseReservationDTO> getReservationDTOByMap(
            RequestContext context,
            Set<Long> ids
    ) {
        if (ObjectUtils.isEmpty(ids)) {
            return Map.of();
        }

        try (Stream<ItemWarehouseReservationDTO> s =
                     reservationRepo.getItemWarehouseReservationDTOsByIDs(
                             context.getCompanyId(),
                             ids,
                             ApplicationConstants.Symbol.HASHTAG.getValue(),
                             Set.of(ReservationState.CANCELLED.name())
                     )) {

            return s.collect(Collectors.toMap(
                    ItemWarehouseReservationDTO::getId,
                    Function.identity()
            ));
        }
    }

    private Map<Long, ItemWarehouseReservation> getReservationByMap(
            RequestContext context,
            Set<Long> transactionIds
    ) {
        if (ObjectUtils.isEmpty(transactionIds)) {
            return Map.of();
        }

        try (Stream<ItemWarehouseReservation> s =
                     reservationRepo.findReservations(
                             context.getCompanyId(),
                             Set.of(-1L),
                             transactionIds,
                             ApplicationConstants.ReservationType.SO.getValue(),
                             Set.of(ReservationState.CANCELLED.name(), ReservationState.RELEASED.name())
                     )) {

            return s.collect(Collectors.toMap(
                    ItemWarehouseReservation::getTransactionId,
                    Function.identity()
            ));
        }
    }

    public List<ItemWarehouseReservation> getReservations(RequestContext context, Long headerId) {
        try (Stream<ItemWarehouseReservation> s =
                     reservationRepo.findByCompanyIdAndHeaderIdAndState(
                             context.getCompanyId(),
                             headerId,
                             ReservationState.HOLD.name()
                     )) {
            return s.toList();
        }
    }

    /*private Map<Long, Double> sumReservedByRef(
            RequestContext context,
            Set<Long> refTransactionIds
    ) {

        if (ObjectUtils.isEmpty(refTransactionIds)) {
            return Map.of();
        }

        Map<Long, Double> map = new HashMap<>();
        try (Stream<ReservationSumResponse> s =
                     reservationRepo.sumReservedByRef(
                             context.getCompanyId(),
                             refTransactionIds,
                             ApplicationConstants.ReservationType.DO.getValue(),
                             ApplicationConstants.ReservationState.CANCELLED.name()
                     )) {

            s.forEach(r -> map.put(r.getRefId(), Optional.ofNullable(r.getReservedQuantity()).orElse(0d)));
        }

        return map;
    }*/

}