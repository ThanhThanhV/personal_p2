package com.xdp.inv.service;

import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.scm_inv.sdk.utils.UnitConverter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ItemWarehouseService {

    final ItemWarehouseRepo itemWarehouseRepo;
    // final LotTransactionRepo lotTransactionRepo;
    private final ItemClient itemClient;

    @Transactional(readOnly = true)
    public Page<ItemWarehouseResponse> search(RequestContext context, ItemWarehouseSearch search, Pageable pageable) {
        return itemWarehouseRepo.search(
                context.getCompanyId(),
                search.getKeyword(),
                search.getItemCode(),
                search.getWarehouseIds(),
                search.getLocationIds(),
                search.getSiteIds(),
                search.getItemIds(),
                search.getUnits(),
                pageable
        );
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseResponse> export(RequestContext context, ItemWarehouseSearch search) {
        List<ItemWarehouseResponse> itemWarehouseResponses;
        Set<Long> ids = search.getIds();
        if (ObjectUtils.isNotEmpty(ids) && !ids.contains(-1L)) {
            itemWarehouseResponses = itemWarehouseRepo.findByIds(context.getCompanyId(), ids).toList();
        } else {
            itemWarehouseResponses = itemWarehouseRepo.list(
                    context.getCompanyId(),
                    search.getKeyword(),
                    search.getItemCode(),
                    search.getWarehouseIds(),
                    search.getLocationIds(),
                    search.getSiteIds(),
                    search.getItemIds(),
                    search.getUnits()
            ).toList();
        }

        return itemWarehouseResponses;
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> findByItemId(RequestContext context, Long itemId, Integer status) {
        try (Stream<ItemWarehouseDTO> stream = itemWarehouseRepo.getItemWareHouseDTOsBy(context.getCompanyId(), itemId, status)) {
            return stream.toList();
        }
    }

    public Stream<ItemWarehouse> findBy(RequestContext context, Set<Long> siteIds, Set<Long> warehouseIds, Set<Long> itemIds) {
        return itemWarehouseRepo.getItemWareHouseBy(context.getCompanyId(), siteIds, warehouseIds, itemIds);
    }

    public Map<String, ItemWarehouse> getItemWarehouseByMap(
            Long cid,
            Set<Long> itemIds,
            Set<Long> warehouseIds,
            Set<Long> siteIds
    ) {
        try (Stream<ItemWarehouse> s =
                     itemWarehouseRepo.findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
                             cid, itemIds, warehouseIds, siteIds)) {

            return s.collect(Collectors.toMap(
                    w -> buildItemWarehouseKey(
                            w.getItemId(),
                            w.getWarehouseId(),
                            w.getLocationId(),
                            w.getSiteId()
                    ),
                    Function.identity(),
                    (a, b) -> a
            ));
        }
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

        Map<String, InfoExchangeDTO> grouped = new HashMap<>();

        DTOs.forEach(dto -> {
            Long siteId = dto.getSiteId();
            Long warehouseId = dto.getWarehouseId();
            Long itemId = dto.getItemId();

            Predicate<ItemWarehouseDTO> filter = o -> true;

            if (ObjectUtils.isNotEmpty(siteId) && ObjectUtils.isNotEmpty(warehouseId) && ObjectUtils.isNotEmpty(itemId)) {
                filter = filter.and(o -> Objects.equals(o.getSiteId(), siteId) && Objects.equals(o.getWarehouseId(), warehouseId) && Objects.equals(o.getItemId(), itemId));
            } else if (ObjectUtils.isNotEmpty(siteId) && ObjectUtils.isNotEmpty(itemId)) {
                filter = filter.and(o -> Objects.equals(o.getSiteId(), siteId) && Objects.equals(o.getItemId(), itemId));
            } else if (ObjectUtils.isNotEmpty(itemId)) {
                filter = filter.and(o -> Objects.equals(o.getItemId(), itemId));
            }

            double available = itemWarehouseDTOs
                    .stream()
                    .filter(filter)
                    .map(ItemWarehouseDTO::getAvailable)
                    .reduce(0.0, Double::sum);

            dto.setAvailable(available);
            grouped.put(StringUtils.buildMultiKey(siteId, warehouseId, itemId), dto);
        });

        // Luu y: Tim kiem xong du lieu itemIds se bi xoa di ---> Vi the khong mang itemIds di tim kiem cai khac duoc
        Set<Long> filterItemIds = new HashSet<>(itemIds);
        Map<Long, ItemDTO> itemDTOByMap = itemClient.getMapByIds(context, filterItemIds);

        List<InfoExchangeDTO> infoExchangeDTOs = new ArrayList<>();

        for (InfoExchangeDTO dto : grouped.values()) {
            ItemDTO itemDTO = itemDTOByMap.get(dto.getItemId());
            if (ObjectUtils.isEmpty(itemDTO)) continue;

            List<ItemExchangeDTO> itemExchangeDTOs = itemDTO.getExchanges();

            if (ObjectUtils.isEmpty(itemExchangeDTOs)) {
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
                info.setBase(Objects.equals(exchange.getKey(), itemDTO.getUnit()));
                infoExchangeDTOs.add(info);
            }
        }

        return infoExchangeDTOs;
    }

   /* @Transactional(readOnly = true)
    public void deleteWarehouseQuantity(RequestContext context,
                                        Set<Long> deleteIds,
                                        Map<String, ItemWarehouseDTO> itemWarehouseDTOByMap
    ) {
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();

        // Du lieu khoi phuc theo key
        Map<String, Double> restoreQuantityByMap = new HashMap<>();
        lotTransactionRepo
                .getLotTransactionBy(context.getCompanyId(), deleteIds)
                .forEach(item -> {
                    String itemItemWarehouseKey = buildItemWarehouseKey(item);

                    // Cong don theo key trung
                    restoreQuantityByMap.merge(itemItemWarehouseKey, item.getQuantity(), Double::sum);

                    if (!itemWarehouseDTOByMap.containsKey(itemItemWarehouseKey)) {
                        // Ghi nhận các ID
                        itemIds.add(item.getItemId());
                        siteIds.add(item.getSiteId());
                        warehouseIds.add(item.getWarehouseId());
                    }
                });

        // Lay du lieu ItemWarehouse tu DB theo cac ID
        Map<String, ItemWarehouseDTO> filterItemWarehouseDTOByMap = getItemWarehouseDTOByMap(context, siteIds, warehouseIds, itemIds);

        // Merge vao itemWarehouseDTOByMap neu key chua co
        filterItemWarehouseDTOByMap.forEach(itemWarehouseDTOByMap::putIfAbsent);

        // Thuc hien tru vao kho
        adjustItemWarehouseDTO(itemWarehouseDTOByMap, restoreQuantityByMap);
    }*/

    @Transactional(readOnly = true)
    public List<ItemWarehouse> restoreItemWarehouse(RequestContext context, List<LotTransaction> lotTransactions) {
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();

        // Du lieu khoi phuc theo key
        Map<String, Double> restoreQuantityByMap = new HashMap<>();

        lotTransactions.forEach(tx -> {
            if (ObjectUtils.isNotEmpty(tx.getSiteId())) {
                siteIds.add(tx.getSiteId());
            }
            if (ObjectUtils.isNotEmpty(tx.getWarehouseId())) {
                warehouseIds.add(tx.getWarehouseId());
            }
            if (ObjectUtils.isNotEmpty(tx.getItemId())) {
                itemIds.add(tx.getItemId());
            }

            String itemItemWarehouseKey = buildItemWarehouseKey(tx);

            // Cong don theo key trung
            restoreQuantityByMap.merge(itemItemWarehouseKey, tx.getQuantity(), Double::sum);
        });

        // Lay thong tin Ton kho
        Map<String, ItemWarehouse> itemWarehouseByMap = getItemWarehouseByMap(context, siteIds, warehouseIds, itemIds);

        // Thuc hien tru vao kho
        adjustItemWarehouse(context, itemWarehouseByMap, restoreQuantityByMap);

        return new ArrayList<>(itemWarehouseByMap.values());
    }

    public static void adjustItemWarehouse(RequestContext context,
                                           Map<String, ItemWarehouse> itemWarehouseMap,
                                           Map<String, Double> quantityMap) {
        if (itemWarehouseMap == null || quantityMap == null) return;

        itemWarehouseMap.forEach((key, itemWarehouse) -> {
            Double restoreQuantity = quantityMap.getOrDefault(key, 0.0);

            itemWarehouse.setAllocated(itemWarehouse.getAllocated() - restoreQuantity);
            itemWarehouse.setAvailable(itemWarehouse.getOnHand() - itemWarehouse.getAllocated());
            itemWarehouse.setModifiedDate(Instant.now());
            itemWarehouse.setUpdateBy(context.getRequester());
        });
    }

    /*public static void adjustItemWarehouseDTO(Map<String, ItemWarehouseDTO> itemWarehouseMap,
                                              Map<String, Double> quantityMap) {
        if (itemWarehouseMap == null || quantityMap == null) return;

        itemWarehouseMap.forEach((key, itemWarehouseDTO) -> {
            Double restoreQuantity = quantityMap.getOrDefault(key, 0.0);

            itemWarehouseDTO.setAllocated(itemWarehouseDTO.getAllocated() - restoreQuantity);
            itemWarehouseDTO.setAvailable(itemWarehouseDTO.getOnHand() - itemWarehouseDTO.getAllocated());
        });
    }*/

    /*public static void adjustAllocatedItemWarehouse(
            Map<String, ItemWarehouseDTO> itemWarehouseMap,
            Map<String, Double> quantityMap,
            boolean increase
    ) {
        if (itemWarehouseMap == null || quantityMap == null) {
            return;
        }

        double factor = increase ? 1.0 : -1.0;

        itemWarehouseMap.forEach((key, itemWarehouseDTO) -> {
            double adjustQty = quantityMap.getOrDefault(key, 0.0) * factor;

            itemWarehouseDTO.setAllocated(
                    itemWarehouseDTO.getAllocated() + adjustQty
            );

            itemWarehouseDTO.setAvailable(
                    itemWarehouseDTO.getOnHand() - itemWarehouseDTO.getAllocated()
            );
        });
    }*/

    /*public void updateWarehouseQuantity(
            RequestContext context,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            Map<String, ItemWarehouseDTO> itemWarehouseDTOByMap,
            InvTransactionDTO transactionDTO,
            Double baseQuantity,
            Double oldQuantity
    ) {
        String itemWarehouseKey = buildItemWarehouseKey(transactionDTO);
        ItemWarehouseDTO itemWarehouseDTO = itemWarehouseDTOByMap.get(itemWarehouseKey);

        if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
            handleInfoMessages(
                    showError, infoMessages, transactionDTO.getCheckId(), "itemWarehouse",
                    ApplicationConstants.ValidationCode.item_warehouse_validate_not_found
            );
            return;
        }

        // Chenh lech so luong can cap nhat
        double diffQuantity = baseQuantity;
        if (diffQuantity == 0) {
            return;
        }

        double allocated = itemWarehouseDTO.getAllocated() + diffQuantity;
        double available = itemWarehouseDTO.getOnHand() - allocated;

        if (available < 0) {
            handleInfoMessages(
                    showError, infoMessages, transactionDTO.getCheckId(), "available",
                    ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough
            );
            return;
        }

        log.debug("---> ItemWarehouseService.updateWarehouseQuantity() ---> Key: {}, diffQuantity: {}, oldQuantity: {}, baseQuantity: {}, allocated: {}, available: {}",
                itemWarehouseKey, diffQuantity, oldQuantity, baseQuantity, allocated, available);

        itemWarehouseDTO.setAllocated(allocated);
        itemWarehouseDTO.setAvailable(available);
        itemWarehouseDTO.setUpdateBy(context.getRequester());
        itemWarehouseDTO.setModifiedDate(context.getRequestTime());
        itemWarehouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);
    }*/

    public void updateWarehouseQuantity(
            RequestContext context,
            Map<String, ItemWarehouseDTO> itemWarehouseDTOByMap,
            InvTransactionDTO tranDTO,
            Double baseQuantity
    ) {
        String itemWarehouseKey = buildItemWarehouseKey(tranDTO);
        ItemWarehouseDTO itemWarehouseDTO = itemWarehouseDTOByMap.get(itemWarehouseKey);

        if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_warehouse_validate_not_found);
        }

        // Chenh lech so luong can cap nhat
        double diffQuantity = baseQuantity;
        if (diffQuantity == 0) {
            return;
        }

        double allocated = itemWarehouseDTO.getAllocated() + diffQuantity;
        double available = itemWarehouseDTO.getOnHand() - allocated;

        if (available < 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough);
        }

        itemWarehouseDTO.setAllocated(allocated);
        itemWarehouseDTO.setAvailable(available);
        itemWarehouseDTO.setUpdateBy(context.getRequester());
        itemWarehouseDTO.setModifiedDate(context.getRequestTime());
        itemWarehouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> getListBy(
            RequestContext context,
            ItemWarehouseSearch search
    ) {
        try (Stream<ItemWarehouseDTO> stream =
                     itemWarehouseRepo.getItemWareHouseDTOsBy(
                             context.getCompanyId(), search.getSiteIds(), search.getWarehouseIds(), search.getItemIds())) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> getWarehouseAndStockUnits(
            RequestContext context,
            ItemWarehouseSearch search
    ) {
        try (Stream<ItemWarehouseResponse> stream =
                     itemWarehouseRepo.getItemWarehouseBy(
                             context.getCompanyId(), search.getSiteIds(), search.getWarehouseIds(), search.getItemIds())) {
            return stream.map(ItemWarehouseDTO::toDTO).toList();
        }
    }

    public Map<Long, ItemWarehouse> getItemWarehouseByMap(RequestContext context, Set<Long> ids) {
        try (Stream<ItemWarehouse> s = itemWarehouseRepo.findByCompanyIdAndIdIn(context.getCompanyId(), ids)) {
            return s.collect(Collectors.toMap(
                    ItemWarehouse::getId,
                    Function.identity()
            ));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, ItemWarehouseDTO> getItemWarehouseDTOByMap(
            RequestContext context,
            ItemWarehouseSearch search
    ) {
        try (Stream<ItemWarehouseDTO> stream =
                     itemWarehouseRepo.getItemWareHouseDTOsBy(
                             context.getCompanyId(), search.getSiteIds(), search.getWarehouseIds(), search.getItemIds())) {

            return stream.collect(Collectors.toMap(
                    this::buildItemWarehouseKey,
                    Function.identity(),
                    (oldVal, newVal) -> oldVal
            ));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, ItemWarehouseDTO> getItemWarehouseDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> itemIds
    ) {
        Set<Long> defaultValues = Set.of(-1L);

        siteIds = ObjectUtils.isEmpty(siteIds) ? defaultValues : siteIds;
        warehouseIds = ObjectUtils.isEmpty(warehouseIds) ? defaultValues : warehouseIds;
        itemIds = ObjectUtils.isEmpty(itemIds) ? defaultValues : itemIds;

        try (Stream<ItemWarehouseDTO> stream =
                     itemWarehouseRepo.getItemWareHouseDTOsBy(
                             context.getCompanyId(), siteIds, warehouseIds, itemIds)) {

            return stream.collect(Collectors.toMap(
                    this::buildItemWarehouseKey,
                    Function.identity(),
                    (oldVal, newVal) -> oldVal
            ));
        }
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
                        this::buildItemWarehouseKey,
                        Function.identity(),
                        (oldVal, newVal) -> oldVal
                ));
    }

    public String buildItemWarehouseKey(
            Long itemId,
            Long warehouseId,
            Long locationId,
            Long siteId
    ) {
        return StringUtils.buildKey(itemId, warehouseId, locationId, siteId);
    }

    public String buildItemWarehouseKey(InvTransactionDTO dto) {
        return StringUtils.buildKey(
                dto.getUnitBase(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }

    /*public String buildItemWarehouseKey(LotTransactionDTO dto) {
        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }*/

    public String buildItemWarehouseKey(LotTransaction entity) {
        return StringUtils.buildKey(
                entity.getUnit(),
                entity.getItemId(),
                entity.getSiteId(),
                entity.getWarehouseId(),
                entity.getLocationId()
        );
    }

    public String buildItemWarehouseKey(ItemWarehouseDTO dto) {
        return StringUtils.buildKey(
                dto.getUnit(),
                dto.getItemId(),
                dto.getSiteId(),
                dto.getWarehouseId(),
                dto.getLocationId()
        );
    }

    public String buildItemWarehouseKey(ItemWarehouse entity) {
        return StringUtils.buildKey(
                entity.getUnit(),
                entity.getItemId(),
                entity.getSiteId(),
                entity.getWarehouseId(),
                entity.getLocationId()
        );
    }

    // -------------------------------------------------------------------------
    // Price data source — context APIs
    // -------------------------------------------------------------------------

    private static final Set<String> SUPPORTED_LIST_FILTERS =
            Set.of("itemIds", "warehouseIds", "siteIds", "locationIds", "goodsGroupIds", "goodsTypeIds");

    private static final Set<String> WILDCARD_STRING = Set.of("#");

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> getItemWarehouseByContext(RequestContext context, Map<String, Object> data) {
        Map<String, Set<Long>> filters = data != null ? extractListFilters(data) : Collections.emptyMap();

        Set<Long> itemIds       = wildcardIfEmpty(filters.getOrDefault("itemIds",       Collections.emptySet()));
        Set<String> itemCodes   = wildcardStringIfEmpty(data != null ? toStringSet(data.get("itemCodes")) : Collections.emptySet());
        Set<Long> warehouseIds  = wildcardIfEmpty(filters.getOrDefault("warehouseIds",  Collections.emptySet()));
        Set<Long> siteIds       = wildcardIfEmpty(filters.getOrDefault("siteIds",       Collections.emptySet()));
        Set<Long> locationIds   = wildcardIfEmpty(filters.getOrDefault("locationIds",   Collections.emptySet()));
        Set<Long> goodsGroupIds = wildcardIfEmpty(filters.getOrDefault("goodsGroupIds", Collections.emptySet()));
        Set<Long> goodsTypeIds  = wildcardIfEmpty(filters.getOrDefault("goodsTypeIds",  Collections.emptySet()));

        try (Stream<ItemWarehouseResponse> stream =
                     itemWarehouseRepo.findByContext(context.getCompanyId(), itemIds, itemCodes, warehouseIds, siteIds, locationIds, goodsGroupIds, goodsTypeIds)) {
            return stream
                    .filter(Objects::nonNull)
                    .map(ItemWarehouseDTO::toDTO)
                    .collect(Collectors.toList());
        }
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> listAll(RequestContext context) {
        Set<Long> wildcard = Set.of(-1L);
        try (Stream<ItemWarehouseResponse> stream =
                     itemWarehouseRepo.findByContext(context.getCompanyId(), wildcard, WILDCARD_STRING, wildcard, wildcard, wildcard, wildcard, wildcard)) {
            return stream
                    .filter(Objects::nonNull)
                    .map(ItemWarehouseDTO::toDTO)
                    .collect(Collectors.toList());
        }
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> listWarehouseIds(RequestContext context) {
        return distinctBy(listAll(context), ItemWarehouseDTO::getWarehouseId);
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> listItemIds(RequestContext context) {
        return distinctBy(listAll(context), ItemWarehouseDTO::getItemId);
    }

    private List<ItemWarehouseDTO> distinctBy(List<ItemWarehouseDTO> items, Function<ItemWarehouseDTO, Long> keyFn) {
        return items.stream()
                .collect(Collectors.toMap(keyFn, Function.identity(), (existing, replacement) -> existing, LinkedHashMap::new))
                .values()
                .stream()
                .collect(Collectors.toList());
    }

    private Map<String, Set<Long>> extractListFilters(Map<String, Object> data) {
        Map<String, Set<Long>> filters = new HashMap<>();
        for (String key : SUPPORTED_LIST_FILTERS) {
            if (data.containsKey(key)) {
                filters.put(key, toLongSet(data.get(key)));
            }
        }
        return filters;
    }

    private Set<Long> toLongSet(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return Collections.emptySet();
        }
        return list.stream()
                .filter(Objects::nonNull)
                .map(v -> v instanceof Number number ? number.longValue() : Long.parseLong(v.toString()))
                .collect(Collectors.toSet());
    }

    private Set<String> toStringSet(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return Collections.emptySet();
        }
        return list.stream()
                .filter(Objects::nonNull)
                .map(Object::toString)
                .collect(Collectors.toSet());
    }

    private Set<Long> wildcardIfEmpty(Set<Long> ids) {
        return ids == null || ids.isEmpty() ? Set.of(-1L) : ids;
    }

    private Set<String> wildcardStringIfEmpty(Set<String> codes) {
        return codes == null || codes.isEmpty() ? WILDCARD_STRING : codes;
    }

}