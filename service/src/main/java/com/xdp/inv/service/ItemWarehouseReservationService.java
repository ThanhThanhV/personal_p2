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
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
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

    record ReservationData(
            Long cid, boolean isCompany,
            List<InvTransaction> transactions,
            Map<Long, ItemDTO> itemDTOMap,
            Map<String, ItemWarehouse> itemWarehouseMap,
            Map<String, ItemSite> itemSiteMap,
            Map<Long, LotMaster> lotMasterMap,
            Map<String, List<LotMaster>> lotMasterByKeyMap,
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
        Map<Long, LotMaster> lotMasterMap = lotService.getLotMasterByMap(context, lotIds);

        // Lot theo key (itemId, siteId, warehouseId, locationId) -> de dung cho truong hop khong phai lot method ma van co lot transaction
        Map<String, List<LotMaster>> lotMasterByKeyMap = lotService
                .getLotMasterGroupByMap(context, Set.of(-1L), itemIds, siteIds, warehouseIds);

        return new ReservationData(
                cid, isCompany, transactions,
                itemDTOMap, itemWarehouseMap, itemSiteMap,
                lotMasterMap, lotMasterByKeyMap,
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
                    ? 0d
                    : lotTrans.stream()
                    .mapToDouble(x -> nvl(x.getQuantity()))
                    .sum();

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
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) return;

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

        Map<String, ItemWarehouse> itemWarehouseMap = itemWarehouseService
                .getItemWarehouseByMap(cid, itemIds, warehouseIds, siteIds);

        List<ItemWarehouseReservation> reservations = new ArrayList<>();

        for (BaseTransactionDTO dto : DTOs) {
            // So khong co LocationId -> key se la WarehouseId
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
            double qty = convertToBase(context, dto.getQuantity(), dto.getUnit(), dto.getItemId(), itemDTO);

            if (nvl(itemWarehouse.getAvailable()) < qty) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_enough);
            }

            ItemWarehouseReservation reservation = ItemWarehouseReservation.ofSO(
                    context, itemWarehouse.getId(), dto, qty
            );

            reservations.add(reservation);

            // Update warehouse
            updateWarehouseReservation(itemWarehouse, ApplicationConstants.ReservationType.SO, qty);
        }

        reservationRepo.saveAll(reservations);
        itemWarehouseRepo.saveAll(itemWarehouseMap.values());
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

        List<ItemWarehouseReservation> reservations = new ArrayList<>();

        for (BaseTransactionDTO dto : DTOs) {
            ItemWarehouseReservation so = soReservationMap.get(dto.getRefId());

            if (ObjectUtils.isEmpty(so)) {
                throw new BusinessException(ValidationCode.item_warehouse_reservation_validate_not_found);
            }

            double qty = Optional.ofNullable(dto.getQuantity()).orElse(0d);

            double remaining = Optional.ofNullable(so.getRemainingQuantity()).orElse(0d);

            if (qty > remaining) {
                throw new BusinessException(ValidationCode.item_warehouse_reservation_validate_not_enough);
            }

            // consume reservation
            so.setRemainingQuantity(remaining - qty);
            so.setExecutedQuantity(
                    Optional.ofNullable(so.getExecutedQuantity()).orElse(0d) + qty
            );

            reservations.add(ItemWarehouseReservation.ofDO(context, so, dto, qty));
        }

        reservationRepo.saveAll(reservations);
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
            ItemWarehouse itemWarehouse = itemWarehouseMap.get(reservation.getItemWarehouseId());

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            }

            double qty = nvl(reservation.getReservedQuantity());

            // Cap nhap hoan lai so luong ton kho
            updateWarehouseReservation(
                    itemWarehouse,
                    ApplicationConstants.ReservationType.fromValue(reservation.getType()),
                    -qty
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

            LotMaster currentLot = data.lotMasterMap().get(lt.getLotId());

            String key = lotService.buildLotGroupKey(lt);
            List<LotMaster> candidateLots = data.lotMasterByKeyMap().get(key);

            if (ObjectUtils.isEmpty(candidateLots)) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_found);
            }

            candidateLots.sort(Comparator.comparing(LotMaster::getExpiredDate));

            double available = currentLot != null ? nvl(currentLot.getAvailable()) : 0;

            // CASE 1: lot null hoac da su dung het
            if (currentLot == null || available <= 0) {
                required = reassignLot(
                        context,
                        candidateLots,
                        lt,
                        required,
                        newLotTransactions,
                        avgCost
                );

                if (required > 0) {
                    throw new BusinessException(
                            ValidationCode.lot_master_validate_not_enough_quantity
                    );
                }
            }

            // CASE 2: Lot du so luong
            else if (available >= required) {
                currentLot.setAvailable(available - required);

                if (avgCost > 0) {
                    lt.setUnitCost(avgCost);
                }
            }

            // CASE 3: Lot khong du so luong ---> Split sang Lot khac
            else {
                lt.setQuantity(available);
                currentLot.setAvailable(0D);

                if (avgCost > 0) {
                    lt.setUnitCost(avgCost);
                }

                double remain = required - available;

                remain = allocateRemainToNewLot(
                        candidateLots,
                        tran,
                        newLotTransactions,
                        remain,
                        currentLot.getId(),
                        avgCost
                );

                if (remain > 0) {
                    throw new BusinessException(
                            ValidationCode.lot_master_validate_not_enough_quantity
                    );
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
            List<LotMaster> lots,
            LotTransaction lt,
            double required,
            List<LotTransaction> newLotTransactions,
            double avgCost
    ) {
        boolean assigned = false;

        for (LotMaster lot : lots) {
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

            lot.setAvailable(available - used);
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
            LotMaster lot = data.lotMasterMap().get(lt.getLotId());

            if (ObjectUtils.isEmpty(lot)) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_found);
            }

            double available = nvl(lot.getAvailable());
            double qty = nvl(lt.getQuantity());

            if (available < qty) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
            }

            // tru tam du lieu, den khi xac nhan het thi moi cap nhat lai
            lot.setAvailable(available - qty);
        }
    }

    private double allocateRemainToNewLot(
            List<LotMaster> lots,
            InvTransaction tran,
            List<LotTransaction> newLotTransactions,
            double required,
            Long excludeLotId,
            double avgCost
    ) {
        for (LotMaster lot : lots) {
            assert lot.getId() != null;
            if (lot.getId().equals(excludeLotId)) {
                continue;
            }

            double available = nvl(lot.getAvailable());
            if (available <= 0) continue;

            double used = Math.min(required, available);

            LotTransaction newLt = new LotTransaction();
            newLt.setInvTransactionId(tran.getId());
            newLt.setLotId(lot.getId());
            newLt.setQuantity(used);

            if (avgCost > 0) {
                newLt.setUnitCost(avgCost);
            }

            newLotTransactions.add(newLt);

            lot.setAvailable(available - used);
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
                             Set.of(ApplicationConstants.ReservationState.CANCELLED.name())
                     )) {

            return s.collect(Collectors.toMap(
                    ItemWarehouseReservationDTO::getTransactionId,
                    Function.identity()
            ));
        }
    }

    public Map<Long, ItemWarehouseReservationDTO> getReservationDTOByMap(
            RequestContext context,
            Set<Long> transactionIds
    ) {
        if (ObjectUtils.isEmpty(transactionIds)) {
            return Map.of();
        }

        try (Stream<ItemWarehouseReservationDTO> s =
                     reservationRepo.getItemWarehouseReservationDTOsBy(
                             context.getCompanyId(),
                             transactionIds,
                             ApplicationConstants.Symbol.HASHTAG.getValue(),
                             Set.of(ApplicationConstants.ReservationState.CANCELLED.name())
                     )) {

            return s.collect(Collectors.toMap(
                    ItemWarehouseReservationDTO::getTransactionId,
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
                     reservationRepo.findByCompanyIdAndTransactionIdInAndTypeAndStateNotIn(
                             context.getCompanyId(),
                             transactionIds,
                             ApplicationConstants.ReservationType.SO.getValue(),
                             Set.of(ApplicationConstants.ReservationState.CANCELLED.name())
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
                             ApplicationConstants.ReservationState.HOLD.name()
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

    private String buildLotKey(InvTransaction tran) {
        return tran.getItemId() + "_" +
                tran.getSiteId() + "_" +
                tran.getWarehouseId() + "_" +
                tran.getLocationId();
    }

}