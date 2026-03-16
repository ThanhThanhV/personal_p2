package com.xdp.inv.service;

import com.xdp.inv.dto.response.ReservationSumResponse;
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
                    Map.of(), Map.of(), Map.of(),
                    Map.of(), Map.of(), List.of()
            );
        }

        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> transIds = new HashSet<>();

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
                lotTransactions.add(lot);
                lotTransactionGroupMap.computeIfAbsent(lot.getInvTransactionId(), k -> new ArrayList<>()).add(lot);

                double qty = nvl(lot.getQuantity());
                lotQuantityMap.merge(lot.getInvTransactionId(), qty, Double::sum);
            });
        }

        return new ReservationData(
                cid, isCompany, transactions,
                itemDTOMap, itemWarehouseMap, itemSiteMap,
                lotTransactionGroupMap, lotQuantityMap, lotTransactions
        );
    }

    @Transactional
    public void processGI(RequestContext context, InvHeader header) {
        ReservationData data = initContext(context, header);
        boolean isCancelDocument = ValidateUtils.isCancelDocument(header.getTransaction(), header.getRefType());

        if (data.transactions().isEmpty()) return;

        List<ItemWarehouseReservation> reservations = new ArrayList<>();

        for (InvTransaction tran : data.transactions()) {
            if (!isCancelDocument) {
                String key = itemWarehouseService.buildItemWarehouseKey(
                        tran.getItemId(),
                        tran.getWarehouseId(),
                        tran.getLocationId(),
                        tran.getSiteId()
                );
                ItemWarehouse itemWarehouse = data.itemWarehouseMap().get(key);

                if (ObjectUtils.isEmpty(itemWarehouse)) {
                    throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
                }

                double qty = data.lotQuantityMap().getOrDefault(tran.getId(), 0d);

                if (nvl(itemWarehouse.getAvailable()) < qty) {
                    throw new BusinessException(ValidationCode.item_warehouse_validate_not_enough);
                }

                reservations.add(ItemWarehouseReservation.ofGI(context, itemWarehouse.getId(), tran, qty));

                // Cap nhap Ton kho
                updateWarehouseReservation(itemWarehouse, ApplicationConstants.ReservationType.GI, qty);
            }

            applyAvgCostIfNeeded(data, tran);
        }

        if (isCancelDocument) {
            lotTransactionRepo.saveAll(data.lotTransactions());
            invTransactionRepo.saveAll(data.transactions());
            return;
        }

        reservationRepo.saveAll(reservations);
        itemWarehouseRepo.saveAll(data.itemWarehouseMap().values());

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

    private void applyAvgCostIfNeeded(ReservationData data, InvTransaction tran) {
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
    }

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

    private Map<Long, Double> sumReservedByRef(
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
    }

}