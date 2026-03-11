package com.xdp.inv.service;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ItemWarehouseReservationService {

    @Autowired
    ItemWarehouseReservationRepo itemWarehouseReservationRepo;

    @Autowired
    ItemWarehouseRepo itemWarehouseRepo;

    @Autowired
    ItemSiteRepo itemSiteRepo;

    @Autowired
    LotTransactionRepo lotTransactionRepo;

    @Autowired
    InvTransactionRepo invTransactionRepo;

    @Autowired
    ItemClient itemClient;

    private ReservationData initContext(RequestContext context, InvHeader header) {
        Long cid = context.getCompanyId();

        List<InvTransaction> transactions;

        try (Stream<InvTransaction> stream =
                     invTransactionRepo.findByCompanyIdAndInvHeaderId(cid, header.getId())) {
            transactions = stream.toList();
        }

        if (CollectionUtils.isEmpty(transactions)) {
            return new ReservationData(
                    cid, Collections.emptyList(),
                    Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of()
            );
        }

        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> transIds = new HashSet<>();

        for (InvTransaction tran : transactions) {
            if (tran.getItemId() != null) itemIds.add(tran.getItemId());
            if (tran.getSiteId() != null) siteIds.add(tran.getSiteId());
            if (tran.getWarehouseId() != null) warehouseIds.add(tran.getWarehouseId());
            if (tran.getId() != null) transIds.add(tran.getId());
        }

        Map<Long, ItemDTO> itemDTOMap = itemClient.getMapByIds(context, itemIds);

        Map<String, ItemWarehouse> warehouseMap;
        try (Stream<ItemWarehouse> stream =
                     itemWarehouseRepo.findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
                             cid, itemIds, warehouseIds, siteIds)) {
            warehouseMap = stream.collect(Collectors.toMap(
                    w -> buildKey(w.getItemId(), w.getWarehouseId(), w.getSiteId()),
                    Function.identity()
            ));
        }

        Map<String, ItemSite> itemSiteMap;
        try (Stream<ItemSite> stream =
                     itemSiteRepo.findByCompanyIdAndItemIdInAndSiteIdIn(cid, itemIds, siteIds)) {
            itemSiteMap = stream.collect(Collectors.toMap(
                    s -> buildKey(s.getItemId(), s.getSiteId()),
                    Function.identity()
            ));
        }

        Map<Long, List<LotTransaction>> lotMap = new HashMap<>();
        Map<Long, Double> lotQuantityMap = new HashMap<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        try (Stream<LotTransaction> stream =
                     lotTransactionRepo.findByCompanyIdAndInvTransactionIdIn(cid, transIds)) {
            stream.forEach(lot -> {
                lotTransactions.add(lot);
                lotMap.computeIfAbsent(lot.getInvTransactionId(), k -> new ArrayList<>()).add(lot);
                lotQuantityMap.merge(
                        lot.getInvTransactionId(),
                        Optional.ofNullable(lot.getQuantity()).orElse(0d),
                        Double::sum
                );
            });
        }

        return new ReservationData(
                cid, transactions,
                itemDTOMap, warehouseMap, itemSiteMap, lotMap,
                lotQuantityMap, lotTransactions
        );
    }

    @Transactional
    public void processGiReservation(RequestContext context, InvHeader header) {
        ReservationData data = initContext(context, header);

        if (CollectionUtils.isEmpty(data.transactions())) {
            return;
        }

        List<ItemWarehouseReservation> reservations = new ArrayList<>();

        for (InvTransaction tran : data.transactions()) {

            String key = buildKey(tran.getItemId(), tran.getWarehouseId(), tran.getSiteId());

            ItemWarehouse itemWarehouse = data.warehouseMap().get(key);

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_warehouse_validate_not_found
                );
            }

            double qty = data.lotQuantityMap().getOrDefault(tran.getId(), 0d);

            double available = Optional.ofNullable(itemWarehouse.getAvailable()).orElse(0d);

            if (available < qty) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough
                );
            }

            ItemWarehouseReservation reservation =
                    ItemWarehouseReservation.ofGI(context, itemWarehouse.getId(), tran, qty);

            reservations.add(reservation);

            double allocated = Optional.ofNullable(itemWarehouse.getAllocated()).orElse(0d);
            double onHand = Optional.ofNullable(itemWarehouse.getOnHand()).orElse(0d);

            itemWarehouse.setAllocated(allocated + qty);
            itemWarehouse.setAvailable(onHand - itemWarehouse.getAllocated());

            ItemDTO itemDTO = data.itemMap().get(tran.getItemId());

            if (itemDTO != null &&
                    ApplicationConstants.PricingMethod.AVERAGE.getValue()
                            .equals(itemDTO.getPricingMethod())) {
                applyAvgPricing(tran, data.lotMap(), data.itemSiteMap());
            }
        }

        itemWarehouseReservationRepo.saveAll(reservations);
        itemWarehouseRepo.saveAll(data.warehouseMap().values());
        lotTransactionRepo.saveAll(data.lotTransactions());
        invTransactionRepo.saveAll(data.transactions());
    }

    private void applyAvgPricing(
            InvTransaction tran,
            Map<Long, List<LotTransaction>> lotMap,
            Map<String, ItemSite> itemSiteMap
    ) {
        String priceKey = buildKey(tran.getItemId(), tran.getSiteId());

        ItemSite site = itemSiteMap.get(priceKey);

        double cost = Optional.ofNullable(site)
                .map(ItemSite::getAverageCost)
                .orElse(0d);

        List<LotTransaction> lots =
                lotMap.getOrDefault(tran.getId(), Collections.emptyList());

        double totalAmount = 0;

        for (LotTransaction lot : lots) {
            double lotQty =
                    Optional.ofNullable(lot.getQuantity()).orElse(0d);

            lot.setUnitCost(cost);
            lot.setUnitCostAtTime(cost);

            totalAmount += cost * lotQty;
        }

        tran.setUnitCost(cost);
        tran.setTotalAmount(BigDecimal.valueOf(totalAmount));
    }

    private String buildKey(Long itemId, Long warehouseId, Long siteId) {
        return itemId + ApplicationConstants.Symbol.HASHTAG.getValue() + warehouseId + ApplicationConstants.Symbol.HASHTAG.getValue() + siteId;
    }

    private String buildKey(Long itemId, Long siteId) {
        return itemId + ApplicationConstants.Symbol.HASHTAG.getValue() + siteId;
    }

    public record ReservationData(
            Long cid,
            List<InvTransaction> transactions,
            Map<Long, ItemDTO> itemMap,
            Map<String, ItemWarehouse> warehouseMap,
            Map<String, ItemSite> itemSiteMap,
            Map<Long, List<LotTransaction>> lotMap,
            Map<Long, Double> lotQuantityMap,
            List<LotTransaction> lotTransactions
    ) {
    }

}