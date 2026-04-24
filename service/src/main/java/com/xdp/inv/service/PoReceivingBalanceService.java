package com.xdp.inv.service;

import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.PoReceivingBalance;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.PoReceivingBalanceRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.PoGrInvUsageDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PoReceivingBalanceService {

    static final double EPS = 0.000001D;

    final PoReceivingBalanceRepo poReceivingBalanceRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final ItemWarehouseService itemWarehouseService;
    final ItemExchangeService itemExchangeService;
    final SharedRefUsagePoAPI sharedRefUsagePoAPI;
    final ItemClient itemClient;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void syncFromGrHeaderCodes(
            RequestContext context,
            Set<String> grHeaderCodes
    ) {
        if (ObjectUtils.isEmpty(grHeaderCodes)) {
            return;
        }

        Long cid = context.getCompanyId();

        List<PoGrInvUsageDTO> poGrInvUsageDTOs = sharedRefUsagePoAPI.getPoGrInvUsages(context, grHeaderCodes);
        if (ObjectUtils.isEmpty(poGrInvUsageDTOs)) {
            return;
        }

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> poTransactionIds = new HashSet<>();

        poGrInvUsageDTOs.forEach(data -> {
            Optional.ofNullable(data.getPoSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(data.getPoWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(data.getPoItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(data.getPoTransactionId()).ifPresent(poTransactionIds::add);
        });

        // Du lieu cu
        Map<Long, PoReceivingBalance> oldBalanceMap = loadBalanceMap(cid, poTransactionIds);

        // Du lieu Ton kho
        Map<String, ItemWarehouse> itemWarehouseMap = itemWarehouseService
                .getItemWarehouseByMap(cid, itemIds, warehouseIds, siteIds);

        if (ObjectUtils.isEmpty(itemWarehouseMap)) {
            return;
        }

        // Du lieu Hang hoa
        Map<Long, ItemDTO> itemDTOMap = itemClient.getMapByID(context, itemIds);

        List<PoReceivingBalance> balances = new ArrayList<>();
        Map<String, ItemWarehouse> updatedWarehouseMap = new HashMap<>();

        for (PoGrInvUsageDTO dto : poGrInvUsageDTOs) {
            ItemDTO item = itemDTOMap.get(dto.getPoItemId());
            if (ObjectUtils.isEmpty(item)) {
                continue;
            }

            PoReceivingBalance oldBalance = oldBalanceMap.get(dto.getPoTransactionId());

            double oldQuantity = oldBalance != null ? nvl(oldBalance.getQuantity()) : 0D;

            double poQuantity = convertPoQuantity(context, dto, item);
            double grQuantity = nvl(dto.getGrBaseQuantity());
            double invQuantity = nvl(dto.getInvBaseQuantity());

            double newQuantity = poQuantity - invQuantity;
            double delta = newQuantity - oldQuantity;

            PoReceivingBalance balance = buildBalance(
                    context, oldBalance, dto, item,
                    poQuantity, grQuantity, invQuantity, newQuantity
            );

            balances.add(balance);

            if (Math.abs(delta) > EPS) {
                updateWarehouseQuantityPo(
                        dto,
                        delta,
                        itemWarehouseMap,
                        updatedWarehouseMap
                );
            }
        }

        if (ObjectUtils.isNotEmpty(balances)) {
            poReceivingBalanceRepo.saveAll(balances);
        }

        if (ObjectUtils.isNotEmpty(updatedWarehouseMap)) {
            itemWarehouseRepo.saveAll(updatedWarehouseMap.values());
        }
    }

    private Map<Long, PoReceivingBalance> loadBalanceMap(
            Long cid,
            Set<Long> poTransactionIds
    ) {
        if (ObjectUtils.isEmpty(poTransactionIds)) {
            return Map.of();
        }

        try (Stream<PoReceivingBalance> stream = poReceivingBalanceRepo
                .findByCompanyIdAndPoTransactionIdIn(cid, poTransactionIds)) {

            return stream.collect(Collectors.toMap(
                    PoReceivingBalance::getPoTransactionId,
                    Function.identity(),
                    (a, b) -> b
            ));
        }
    }

    private PoReceivingBalance buildBalance(
            RequestContext context,
            PoReceivingBalance old,
            PoGrInvUsageDTO usageDTO,
            ItemDTO itemDTO,
            double poQuantity,
            double grQuantity,
            double invQuantity,
            double quantity
    ) {
        PoReceivingBalance balance = old != null ? old : PoReceivingBalance.of(context, usageDTO);

        balance.setUnit(itemDTO.getUnit());
        balance.setQuantity(quantity);
        balance.setPoQuantity(poQuantity);
        balance.setGrQuantity(grQuantity);
        balance.setInvQuantity(invQuantity);

        return balance;
    }


    private double convertPoQuantity(
            RequestContext context,
            PoGrInvUsageDTO dto,
            ItemDTO item
    ) {
        double quantity = nvl(dto.getPoQuantity());

        if (quantity == 0D) {
            return 0D;
        }

        if (Objects.equals(item.getUnit(), dto.getPoUnit())) {
            return quantity;
        }

        Double converted = itemExchangeService.convertQuantity(
                context,
                dto.getPoItemId(),
                item.getUnit(),
                dto.getPoUnit(),
                quantity
        );

        return nvl(converted);
    }

    private void updateWarehouseQuantityPo(
            PoGrInvUsageDTO dto,
            double delta,
            Map<String, ItemWarehouse> itemWarehouseMap,
            Map<String, ItemWarehouse> updatedWarehouseMap
    ) {
        String key = itemWarehouseService.buildItemWarehouseKey(
                dto.getPoItemId(),
                dto.getPoWarehouseId(),
                dto.getPoWarehouseId(),
                dto.getPoSiteId()
        );

        ItemWarehouse itemWarehouse = itemWarehouseMap.get(key);
        if (ObjectUtils.isEmpty(itemWarehouse)) {
            return;
        }

        itemWarehouse.setQuantityPo(nvl(itemWarehouse.getQuantityPo()) + delta);
        updatedWarehouseMap.put(key, itemWarehouse);
    }

    private double nvl(Double value) {
        return value == null ? 0D : value;
    }

}