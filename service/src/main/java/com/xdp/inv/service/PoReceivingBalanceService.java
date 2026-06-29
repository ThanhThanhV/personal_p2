package com.xdp.inv.service;

import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.PoReceivingBalance;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.PoReceivingBalanceRepo;
import com.xdp.inv.utils.MapUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.PoGrInvUsageDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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

    final SiteClient siteClient;
    final WarehouseClient warehouseClient;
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

        // Lay snapshot moi nhat tu PO
        List<PoGrInvUsageDTO> usageDTOs = sharedRefUsagePoAPI.getPoGrInvUsages(context, grHeaderCodes);

        if (ObjectUtils.isEmpty(usageDTOs)) {
            return;
        }

        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<String> itemCodes = new HashSet<>();
        Set<Long> poTransactionIds = new HashSet<>();

        for (PoGrInvUsageDTO dto : usageDTOs) {
            Optional.ofNullable(dto.getPoSiteCode()).ifPresent(siteCodes::add);
            Optional.ofNullable(dto.getPoWarehouseCode()).ifPresent(warehouseCodes::add);
            Optional.ofNullable(dto.getPoItemCode()).ifPresent(itemCodes::add);
            Optional.ofNullable(dto.getPoTransactionId()).ifPresent(poTransactionIds::add);
        }

        if (ObjectUtils.isEmpty(poTransactionIds)) {
            return;
        }

        // Load du lieu cu
        Map<Long, PoReceivingBalance> oldBalanceMap = loadBalanceMap(cid, poTransactionIds);

        // Load site and warehouse map by IDs to resolve their codes
        Map<String, SiteDTO> siteDTOMap = siteClient.getMapByCodes(context, siteCodes);
        Map<String, WarehouseDTO> warehouseDTOMap = warehouseClient.getMapByCodes(context, warehouseCodes);
        Map<String, ItemDTO> itemDTOMap = itemClient.getMapByCodes(context, itemCodes);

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

            ItemDTO item = itemDTOMap.get(dto.getPoItemCode());
            if (ObjectUtils.isEmpty(item)) {
                continue;
            }

            PoReceivingBalance oldBalance = oldBalanceMap.get(dto.getPoTransactionId());

            // old = quantity da sync lan truoc cua PO transaction
            BigDecimal oldQuantity = oldBalance != null ? MapUtils.safe(oldBalance.getQuantity()) : BigDecimal.ZERO;

            // PO tu PO service la quantity/unit goc => quy doi ve item.unit
            BigDecimal poQuantity = convertPoQuantity(context, dto, item);

            // GR/INV tu PO service da la so da quy doi
            BigDecimal grQuantity = MapUtils.safe((dto.getGrQuantity()));
            BigDecimal invQuantity = MapUtils.safe((dto.getInvQuantity()));

            // So PO con treo kho
            BigDecimal newQuantity = poQuantity.subtract(invQuantity);

            // delta là phan chenh lech cong/tru vao itemWarehouse.quantityPo
            BigDecimal delta = newQuantity.subtract(oldQuantity);

            String siteCode = siteDTOMap.containsKey(dto.getPoSiteCode()) ? siteDTOMap.get(dto.getPoSiteCode()).getCode() : null;
            String warehouseCode = warehouseDTOMap.containsKey(dto.getPoWarehouseCode()) ? warehouseDTOMap.get(dto.getPoWarehouseCode()).getCode() : null;

            PoReceivingBalance balance = buildBalance(
                    context, oldBalance, dto, item, siteCode, warehouseCode,
                    poQuantity, grQuantity, invQuantity, newQuantity
            );

            balances.add(balance);

            if (delta.abs().compareTo(ApplicationConstants.EPSILON) > 0) {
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
            BigDecimal poQuantity,
            BigDecimal grQuantity,
            BigDecimal invQuantity,
            BigDecimal quantity
    ) {
        if (oldBalance == null) {
            return PoReceivingBalance.create(context, dto, item, siteCode, warehouseCode, poQuantity, grQuantity, invQuantity, quantity);
        }

        oldBalance.update(context, dto, item, siteCode, warehouseCode, poQuantity, grQuantity, invQuantity, quantity);

        return oldBalance;
    }

    private BigDecimal convertPoQuantity(
            RequestContext context,
            PoGrInvUsageDTO dto,
            ItemDTO item
    ) {
        BigDecimal quantity = MapUtils.safe(dto.getPoQuantity());

        if (quantity.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }

        if (Objects.equals(item.getUnit(), dto.getPoUnit())) {
            return quantity;
        }

        BigDecimal converted = itemExchangeService.convertQuantity(
                context,
                item.getCode(),
                item.getUnit(),
                dto.getPoUnit(),
                quantity
        );

        return MapUtils.safe(converted);
    }

    private void updateWarehouseQuantityPo(
            String itemCode,
            String warehouseCode,
            String locationCode,
            String siteCode,
            BigDecimal delta,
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

        itemWarehouse.setQuantityPo(MapUtils.safe(itemWarehouse.getQuantityPo()).add(delta));
        updatedWarehouseMap.put(key, itemWarehouse);
    }

}