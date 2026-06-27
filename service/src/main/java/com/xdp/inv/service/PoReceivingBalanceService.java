package com.xdp.inv.service;

import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.PoReceivingBalance;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.PoReceivingBalanceRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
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
    final SiteService siteService;
    final WarehouseService warehouseService;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void syncFromGrHeaderCodes(
            RequestContext context,
            Set<String> grHeaderCodes
    ) {
        if (ObjectUtils.isEmpty(grHeaderCodes)) {
            return;
        }

        Long cid = context.getCompanyId();

        // Lay snapshot moi nhat tu PO
        List<PoGrInvUsageDTO> usageDTOs = sharedRefUsagePoAPI.getPoGrInvUsages(context, grHeaderCodes);

        if (ObjectUtils.isEmpty(usageDTOs)) {
            return;
        }

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> poTransactionIds = new HashSet<>();

        for (PoGrInvUsageDTO dto : usageDTOs) {
            Optional.ofNullable(dto.getPoSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(dto.getPoWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(dto.getPoItemId()).ifPresent(itemIds::add);
            Optional.ofNullable(dto.getPoTransactionId()).ifPresent(poTransactionIds::add);
        }

        if (ObjectUtils.isEmpty(poTransactionIds)) {
            return;
        }

        // Load du lieu cu
        Map<Long, PoReceivingBalance> oldBalanceMap = loadBalanceMap(cid, poTransactionIds);

        // Load site and warehouse map by IDs to resolve their codes
        Map<Long, SiteDTO> siteDTOMap = siteService.getMapByIds(context, siteIds);
        Map<Long, WarehouseDTO> warehouseDTOMap = warehouseService.getMapByIds(context, warehouseIds);
        Map<Long, ItemDTO> itemDTOMap = itemClient.getMapByID(context, itemIds);

        Set<String> siteCodes = siteDTOMap.values().stream().map(SiteDTO::getCode).collect(Collectors.toSet());
        Set<String> warehouseCodes = warehouseDTOMap.values().stream().map(WarehouseDTO::getCode).collect(Collectors.toSet());
        Set<String> itemCodes = itemDTOMap.values().stream().map(ItemDTO::getCode).collect(Collectors.toSet());

        // Load ton kho
        Map<String, ItemWarehouse> itemWarehouseMap =
                itemWarehouseService.getItemWarehouseByMap(cid, itemCodes, warehouseCodes, siteCodes);

        if (ObjectUtils.isEmpty(itemWarehouseMap)) {
            return;
        }

        List<PoReceivingBalance> balances = new ArrayList<>();
        Map<String, ItemWarehouse> updatedWarehouseMap = new HashMap<>();

        for (PoGrInvUsageDTO dto : usageDTOs) {
            if (dto.getPoTransactionId() == null) {
                continue;
            }

            ItemDTO item = itemDTOMap.get(dto.getPoItemId());
            if (ObjectUtils.isEmpty(item)) {
                continue;
            }

            PoReceivingBalance oldBalance = oldBalanceMap.get(dto.getPoTransactionId());

            // old = quantity da sync lan truoc cua PO transaction
            double oldQuantity = oldBalance != null ? nvl(oldBalance.getQuantity()) : 0D;

            // PO tu PO service la quantity/unit goc => quy doi ve item.unit
            double poQuantity = convertPoQuantity(context, dto, item);

            // GR/INV tu PO service da la so da quy doi
            double grQuantity = nvl(dto.getGrQuantity());
            double invQuantity = nvl(dto.getInvQuantity());

            // So PO con treo kho
            double newQuantity = poQuantity - invQuantity;

            // delta là phan chenh lech cong/tru vao itemWarehouse.quantityPo
            double delta = newQuantity - oldQuantity;

            String siteCode = siteDTOMap.containsKey(dto.getPoSiteId()) ? siteDTOMap.get(dto.getPoSiteId()).getCode() : null;
            String warehouseCode = warehouseDTOMap.containsKey(dto.getPoWarehouseId()) ? warehouseDTOMap.get(dto.getPoWarehouseId()).getCode() : null;

            PoReceivingBalance balance = buildBalance(
                    context, oldBalance, dto, item, siteCode, warehouseCode,
                    poQuantity, grQuantity, invQuantity, newQuantity
            );

            balances.add(balance);

            if (Math.abs(delta) > EPS) {
                updateWarehouseQuantityPo(
                        item.getCode(),
                        warehouseCode,
                        warehouseCode,
                        siteCode,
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

        try (Stream<PoReceivingBalance> stream =
                     poReceivingBalanceRepo.findByCompanyIdAndPoTransactionIdIn(cid, poTransactionIds)) {

            return stream.collect(Collectors.toMap(
                     PoReceivingBalance::getPoTransactionId,
                     Function.identity(),
                     (a, b) -> b
            ));
        }
    }

    private PoReceivingBalance buildBalance(
            RequestContext context,
            PoReceivingBalance oldBalance,
            PoGrInvUsageDTO dto,
            ItemDTO item,
            String siteCode,
            String warehouseCode,
            double poQuantity,
            double grQuantity,
            double invQuantity,
            double quantity
    ) {
        if (oldBalance == null) {
            return PoReceivingBalance.create(context, dto, item, siteCode, warehouseCode, poQuantity, grQuantity, invQuantity, quantity);
        }

        oldBalance.update(context, dto, item, siteCode, warehouseCode, poQuantity, grQuantity, invQuantity, quantity);

        return oldBalance;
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
                item.getCode(),
                item.getUnit(),
                dto.getPoUnit(),
                quantity
        );

        return nvl(converted);
    }

    private void updateWarehouseQuantityPo(
            String itemCode,
            String warehouseCode,
            String locationCode,
            String siteCode,
            double delta,
            Map<String, ItemWarehouse> itemWarehouseMap,
            Map<String, ItemWarehouse> updatedWarehouseMap
    ) {
        String key = itemWarehouseService.buildItemWarehouseKey(
                itemCode,
                warehouseCode,
                locationCode,
                siteCode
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