package com.xdp.inv.service;

import com.xdp.inv.cache.ItemCacheService;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.ItemWarehouseHistory;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.StringUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.UnitConverter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ItemWarehouseService {

    final ItemWarehouseRepo itemWarehouseRepo;
    final ItemCacheService itemCacheService;

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> findByItemId(RequestContext context, Long itemId, Integer status) {
        try (Stream<ItemWarehouseDTO> stream = itemWarehouseRepo.getItemWareHouseDTOsBy(context.getCompanyId(), itemId, status)) {
            return stream.toList();
        }
    }

    public Stream<ItemWarehouse> findBy(RequestContext context, Set<Long> siteIds, Set<Long> warehouseIds, Set<Long> itemIds) {
        return itemWarehouseRepo.getItemWareHouseBy(context.getCompanyId(), siteIds, warehouseIds, itemIds);
    }

    @Transactional(readOnly = true)
    public List<InfoExchangeDTO> getInfoExchangeDTO(
            RequestContext context,
            InfoExchangeDTO dto
    ) {
        return getInfoExchangeDTOs(context, List.of(dto));
    }

    @Transactional(readOnly = true)
    public List<InfoExchangeDTO> getInfoExchangeDTOs(
            RequestContext context,
            List<InfoExchangeDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) return List.of();

        Set<Long> itemIds = DTOs.stream()
                .map(InfoExchangeDTO::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        List<ItemWarehouseDTO> itemWarehouseDTOs =
                itemWarehouseRepo.getItemWareHouseDTOsBy(context.getCompanyId(), itemIds).toList();

        Map<String, Double> availableByKey = new HashMap<>();
        Map<String, Double> availableBySiteWarehouse = new HashMap<>();
        Map<String, Double> availableByItem = new HashMap<>();

        for (ItemWarehouseDTO o : itemWarehouseDTOs) {
            double available = Optional.ofNullable(o.getAvailable()).orElse(0.0);

            String key3 = StringUtils.buildMultiKey(o.getSiteId(), o.getWarehouseId(), o.getItemId());
            String key2 = StringUtils.buildMultiKey(o.getSiteId(), o.getWarehouseId(), null);
            String key1 = StringUtils.buildMultiKey(null, null, o.getItemId());

            availableByKey.merge(key3, available, Double::sum);
            availableBySiteWarehouse.merge(key2, available, Double::sum);
            availableByItem.merge(key1, available, Double::sum);
        }

        Map<String, InfoExchangeDTO> grouped = new HashMap<>();

        DTOs.forEach(dto -> {
            Long siteId = dto.getSiteId();
            Long warehouseId = dto.getWarehouseId();
            Long itemId = dto.getItemId();
            double available = 0.0;

            if (ObjectUtils.isNotEmpty(siteId) && ObjectUtils.isNotEmpty(warehouseId) && ObjectUtils.isNotEmpty(itemId)) {
                available = availableByKey.getOrDefault(StringUtils.buildMultiKey(siteId, warehouseId, itemId), 0.0);
            } else if (ObjectUtils.isNotEmpty(siteId) && ObjectUtils.isNotEmpty(warehouseId)) {
                available = availableBySiteWarehouse.getOrDefault(StringUtils.buildMultiKey(siteId, warehouseId, null), 0.0);
            } else if (ObjectUtils.isNotEmpty(itemId)) {
                available = availableByItem.getOrDefault(StringUtils.buildMultiKey(null, null, itemId), 0.0);
            }

            dto.setAvailable(available);
            grouped.put(StringUtils.buildMultiKey(siteId, warehouseId, itemId), dto);
        });

        Map<Long, ItemDTO> itemDTOByMap = itemCacheService.getMapDTOByIds(context, itemIds);

        List<InfoExchangeDTO> infoExchangeDTOs = new ArrayList<>();

        for (InfoExchangeDTO dto : grouped.values()) {
            ItemDTO itemDTO = itemDTOByMap.get(dto.getItemId());
            if (ObjectUtils.isEmpty(itemDTO)) continue;

            if (ObjectUtils.isEmpty(itemDTO.getItemExchangeDTOs())) {
                InfoExchangeDTO info = new InfoExchangeDTO();
                info.setItemId(dto.getItemId());
                info.setWarehouseId(dto.getWarehouseId());
                info.setSiteId(dto.getSiteId());
                info.setTotalQuantity(dto.getAvailable());
                info.setAvailable(dto.getAvailable());
                info.setUnit(itemDTO.getUnit());
                infoExchangeDTOs.add(info);
                continue;
            }

            List<ItemExchangeDTO> itemExchangeDTOs = itemDTO.getItemExchangeDTOs();
            Map<String, Double> unitWithRateByMap = itemExchangeDTOs
                    .stream()
                    .filter(Objects::nonNull)
                    .collect(Collectors.toMap(ItemExchangeDTO::getFromUnit, ItemExchangeDTO::getRate));

            Map<String, Double> convertedMap = UnitConverter.convertAll(
                    itemDTO,
                    itemDTO.getUnit(),
                    Optional.of(dto.getAvailable()).orElse(0.0)
            );

            for (Map.Entry<String, Double> exchange : convertedMap.entrySet()) {
                InfoExchangeDTO info = new InfoExchangeDTO();
                info.setItemId(dto.getItemId());
                info.setWarehouseId(dto.getWarehouseId());
                info.setSiteId(dto.getSiteId());
                info.setTotalQuantity(dto.getAvailable());
                info.setUnit(exchange.getKey());
                info.setAvailable(exchange.getValue());
                info.setRate(unitWithRateByMap.get(exchange.getKey()));
                infoExchangeDTOs.add(info);
            }
        }

        return infoExchangeDTOs;
    }

    public void updateWarehouseQuantity(
            RequestContext context,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            Map<String, ItemWarehouse> itemWarehouseByMap,
            Long id,
            String baseUnit,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Double baseQuantity,
            Double oldQuantity,
            List<ItemWarehouseHistory> itemWarehouseHistories
    ) {
        String itemWarehouseKey = StringUtils.buildMultiKey(baseUnit, itemId, siteId, warehouseId);
        ItemWarehouse itemWarehouse = itemWarehouseByMap.get(itemWarehouseKey);

        if (ObjectUtils.isEmpty(itemWarehouse)) {
            handleInfoMessages(
                    showError, infoMessages, id, "itemWarehouse",
                    ApplicationConstants.ValidationCode.item_warehouse_validate_not_found
            );
            return;
        }

        // Chenh lech so luong can cap nhat
        double diffQuantity = baseQuantity - oldQuantity;
        if (diffQuantity == 0) {
            return;
        }

        // Tao ra Lich su truoc khi thay doi
        itemWarehouseHistories.add(ItemWarehouseHistory.buildHistory(context, itemWarehouse, true));

        double allocated = itemWarehouse.getAllocated() + diffQuantity;
        double available = itemWarehouse.getOnHand() - allocated;

        if (available < 0) {
            handleInfoMessages(
                    showError, infoMessages, id, "available",
                    ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough
            );
            return;
        }

        log.debug("---> ItemWarehouseService.updateWarehouseQuantity() ---> Key: {}, diffQuantity: {}, oldQuantity: {}, baseQuantity: {}, allocated: {}, available: {}",
                itemWarehouseKey, diffQuantity, oldQuantity, baseQuantity, allocated, available);

        itemWarehouse.setAllocated(allocated);
        itemWarehouse.setAvailable(available);
        itemWarehouse.setUpdateBy(context.getRequester());
        itemWarehouse.setModifiedDate(context.getRequestTime());
        itemWarehouseByMap.put(itemWarehouseKey, itemWarehouse);

        // Tao ra Lich su sau khi thay doi
        itemWarehouseHistories.add(ItemWarehouseHistory.buildHistory(context, itemWarehouse, false));

    }

    public Map<String, ItemWarehouseDTO> getItemWarehouseDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> itemIds
    ) {
        Set<Long> defaultValues = Set.of(-1L);
        if (ObjectUtils.isEmpty(siteIds)) {
            siteIds = defaultValues;
        }
        if (ObjectUtils.isEmpty(warehouseIds)) {
            warehouseIds = defaultValues;
        }
        if (ObjectUtils.isEmpty(itemIds)) {
            itemIds = defaultValues;
        }
        return itemWarehouseRepo
                .getItemWareHouseDTOsBy(context.getCompanyId(), siteIds, warehouseIds, itemIds)
                .collect(Collectors.toMap(
                        iw -> StringUtils.buildMultiKey(iw.getUnit(), iw.getItemId(), iw.getSiteId(), iw.getWarehouseId()),
                        iw -> iw
                ));
    }

    public Map<String, ItemWarehouse> getItemWarehouseByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> itemIds
    ) {
        Set<Long> defaultValues = Set.of(-1L);
        if (ObjectUtils.isEmpty(siteIds)) {
            siteIds = defaultValues;
        }
        if (ObjectUtils.isEmpty(warehouseIds)) {
            warehouseIds = defaultValues;
        }
        if (ObjectUtils.isEmpty(itemIds)) {
            itemIds = defaultValues;
        }
        return itemWarehouseRepo
                .getItemWareHouseBy(context.getCompanyId(), siteIds, warehouseIds, itemIds)
                .collect(Collectors.toMap(
                        iw -> StringUtils.buildMultiKey(iw.getUnit(), iw.getItemId(), iw.getSiteId(), iw.getWarehouseId()),
                        iw -> iw
                ));
    }

}