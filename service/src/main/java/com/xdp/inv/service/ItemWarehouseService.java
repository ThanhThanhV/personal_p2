package com.xdp.inv.service;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.utils.MapUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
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

import java.math.BigDecimal;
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
                search.getWarehouseCodes(),
                search.getLocationCodes(),
                search.getSiteCodes(),
                search.getItemCodes(),
                search.getUnits(),
                pageable
        );
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseResponse> export(RequestContext context, ItemWarehouseSearch search) {
        List<ItemWarehouseResponse> itemWarehouseResponses;
        Set<Long> ids = search.getIds();
        if (ObjectUtils.isNotEmpty(ids) && !ids.contains(-1L)) {
            try (Stream<ItemWarehouseResponse> stream = itemWarehouseRepo.findByIds(context.getCompanyId(), ids)) {
                itemWarehouseResponses = stream.toList();
            }
        } else {
            try (Stream<ItemWarehouseResponse> stream = itemWarehouseRepo.list(
                    context.getCompanyId(),
                    search.getKeyword(),
                    search.getItemCode(),
                    search.getWarehouseCodes(),
                    search.getLocationCodes(),
                    search.getSiteCodes(),
                    search.getItemCodes(),
                    search.getUnits()
            )) {
                itemWarehouseResponses = stream.toList();
            }
        }

        return itemWarehouseResponses;
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> findByItemCode(RequestContext context, String itemCode, Integer status) {
        try (Stream<ItemWarehouseDTO> stream = itemWarehouseRepo.getItemWareHouseDTOsBy(context.getCompanyId(), itemCode, status)) {
            return stream.toList();
        }
    }

    public Stream<ItemWarehouse> findBy(RequestContext context, Set<String> siteCodes, Set<String> warehouseCodes, Set<String> itemCodes) {
        return itemWarehouseRepo.getItemWareHouseBy(context.getCompanyId(), siteCodes, warehouseCodes, itemCodes);
    }

    public Map<String, ItemWarehouse> getItemWarehouseByMap(
            Long cid,
            Set<String> itemCodes,
            Set<String> warehouseCodes,
            Set<String> siteCodes
    ) {
        try (Stream<ItemWarehouse> s =
                     itemWarehouseRepo.findByCompanyIdAndItemCodeInAndWarehouseCodeInAndSiteCodeIn(
                             cid, itemCodes, warehouseCodes, siteCodes)) {

            return s.collect(Collectors.toMap(
                    this::buildItemWarehouseKey,
                    Function.identity(),
                    (a, b) -> a
            ));
        }
    }

    public Map<String, ItemWarehouse> getItemWarehouseByIdsMap(
            Long cid,
            Set<Long> itemIds,
            Set<Long> warehouseIds,
            Set<Long> siteIds
    ) {
        try (Stream<ItemWarehouse> stream =
                     itemWarehouseRepo.findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
                             cid, itemIds, warehouseIds, siteIds)) {
            return stream.collect(Collectors.toMap(
                    this::buildItemWarehouseKey,
                    Function.identity(),
                    (oldValue, newValue) -> oldValue
            ));
        }
    }

    public Map<String, ItemWarehouse> getItemWarehouseByCodesMap(
            Long cid,
            Set<String> itemCodes,
            Set<String> warehouseCodes,
            Set<String> siteCodes
    ) {
        try (Stream<ItemWarehouse> s =
                     itemWarehouseRepo.findByCompanyIdAndItemCodeInAndWarehouseCodeInAndSiteCodeIn(
                             cid, itemCodes, warehouseCodes, siteCodes)) {

            return s.collect(Collectors.toMap(
                    this::buildItemWarehouseKey,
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

            BigDecimal available = itemWarehouseDTOs
                    .stream()
                    .filter(filter)
                    .map(ItemWarehouseDTO::getAvailable)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            dto.setAvailable(available);
            grouped.put(StringUtils.buildMultiKey(siteId, warehouseId, itemId), dto);
        });

        // Luu y: Tim kiem xong du lieu itemCodes se bi xoa di ---> Vi the khong mang itemCodes di tim kiem cai khac duoc
        Set<Long> filterItemIds = new HashSet<>(itemIds);
        Map<Long, ItemDTO> itemDTOByMap = itemClient.getMapByIds(context, filterItemIds);

        List<InfoExchangeDTO> infoExchangeDTOs = new ArrayList<>();

        for (InfoExchangeDTO dto : grouped.values()) {
            ItemDTO itemDTO = itemDTOByMap.get(dto.getItemId());
            if (ObjectUtils.isEmpty(itemDTO)) continue;

            List<ItemExchangeDTO> itemExchangeDTOs = itemDTO.getExchanges();

            if (ObjectUtils.isEmpty(itemExchangeDTOs)) {
                InfoExchangeDTO info = new InfoExchangeDTO();
                info.setItemCode(dto.getItemCode());
                info.setWarehouseCode(dto.getWarehouseCode());
                info.setSiteCode(dto.getSiteCode());
                info.setItemId(dto.getItemId());
                info.setWarehouseId(dto.getWarehouseId());
                info.setSiteId(dto.getSiteId());
                info.setTotalQuantity(dto.getAvailable());
                info.setAvailable(dto.getAvailable());
                info.setUnit(itemDTO.getUnit());
                infoExchangeDTOs.add(info);

                continue;
            }

            Map<String, BigDecimal> unitWithRateByMap = itemExchangeDTOs
                    .stream()
                    .filter(Objects::nonNull)
                    .collect(Collectors.toMap(ItemExchangeDTO::getFromUnit, ItemExchangeDTO::getRate));

            Map<String, BigDecimal> convertedMap = UnitConverter.convertAll(
                    itemDTO,
                    itemDTO.getUnit(),
                    Optional.of(dto.getAvailable()).orElse(BigDecimal.ZERO)
            );

            for (Map.Entry<String, BigDecimal> exchange : convertedMap.entrySet()) {
                InfoExchangeDTO info = new InfoExchangeDTO();
                info.setItemCode(dto.getItemCode());
                info.setWarehouseCode(dto.getWarehouseCode());
                info.setSiteCode(dto.getSiteCode());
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

    @Transactional(readOnly = true)
    public List<ItemWarehouse> restoreItemWarehouse(RequestContext context, List<LotTransaction> lotTransactions) {
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();

        // Du lieu khoi phuc theo key
        Map<String, BigDecimal> restoreQuantityByMap = new HashMap<>();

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
            restoreQuantityByMap.merge(itemItemWarehouseKey, tx.getQuantity(), BigDecimal::add);
        });

        // Lay thong tin Ton kho
        Map<String, ItemWarehouse> itemWarehouseByMap;
        try (Stream<ItemWarehouse> stream = itemWarehouseRepo
                .findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
                        context.getCompanyId(), itemIds, warehouseIds, siteIds)) {
            itemWarehouseByMap = stream.collect(Collectors.toMap(
                    this::buildItemWarehouseKey,
                    Function.identity(),
                    (oldValue, newValue) -> oldValue
            ));
        }

        // Thuc hien tru vao kho
        adjustItemWarehouse(context, itemWarehouseByMap, restoreQuantityByMap);

        return new ArrayList<>(itemWarehouseByMap.values());
    }

    public static void adjustItemWarehouse(RequestContext context,
                                           Map<String, ItemWarehouse> itemWarehouseMap,
                                           Map<String, BigDecimal> quantityMap) {
        if (itemWarehouseMap == null || quantityMap == null) {
            return;
        }

        itemWarehouseMap.forEach((key, itemWarehouse) -> {
            BigDecimal restoreQuantity = quantityMap.getOrDefault(key, BigDecimal.ZERO);

            itemWarehouse.setAllocated(
                    MapUtils.safe(itemWarehouse.getAllocated()).subtract(restoreQuantity)
            );

            itemWarehouse.setAvailable(
                    MapUtils.safe(itemWarehouse.getOnHand())
                            .subtract(MapUtils.safe(itemWarehouse.getAllocated()))
            );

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
            BigDecimal baseQuantity
    ) {
        String itemWarehouseKey = buildItemWarehouseKey(tranDTO);
        ItemWarehouseDTO itemWarehouseDTO = itemWarehouseDTOByMap.get(itemWarehouseKey);

        if (ObjectUtils.isEmpty(itemWarehouseDTO)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_warehouse_validate_not_found);
        }

        // Chênh lệch số lượng cần cập nhật
        if (baseQuantity.compareTo(BigDecimal.ZERO) == 0) {
            return;
        }

        BigDecimal allocated = MapUtils.safe(itemWarehouseDTO.getAllocated())
                .add(baseQuantity);

        BigDecimal available = MapUtils.safe(itemWarehouseDTO.getOnHand())
                .subtract(allocated);

        if (available.compareTo(BigDecimal.ZERO) < 0) {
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
                             context.getCompanyId(), search.getSiteCodes(), search.getWarehouseCodes(), search.getItemCodes())) {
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
                             context.getCompanyId(), search.getSiteCodes(), search.getWarehouseCodes(), search.getItemCodes())) {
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
                             context.getCompanyId(), search.getSiteCodes(), search.getWarehouseCodes(), search.getItemCodes())) {

            return stream.collect(Collectors.toMap(
                    this::buildItemWarehouseKey,
                    Function.identity(),
                    (oldVal, newVal) -> oldVal
            ));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, ItemWarehouseDTO> getItemWarehouseDTOByIdsMap(
            RequestContext context, Set<Long> siteIds, Set<Long> warehouseIds, Set<Long> itemIds) {
        try (Stream<ItemWarehouse> stream = itemWarehouseRepo
                .findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
                        context.getCompanyId(), itemIds, warehouseIds, siteIds)) {
            return stream.map(entity -> MapperUtils.copy(entity, new ItemWarehouseDTO()))
                    .collect(Collectors.toMap(
                            this::buildItemWarehouseKey,
                            Function.identity(),
                            (oldValue, newValue) -> oldValue
                    ));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, ItemWarehouseDTO> getItemWarehouseDTOByIdsMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> locationIds,
            Set<Long> itemIds
    ) {
        if (ObjectUtils.isEmpty(locationIds)) {
            return getItemWarehouseDTOByIdsMap(context, siteIds, warehouseIds, itemIds);
        }

        try (Stream<ItemWarehouse> stream = itemWarehouseRepo
                .findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdInAndLocationIdIn(
                        context.getCompanyId(), itemIds, warehouseIds, siteIds, locationIds)) {
            return stream.map(entity -> MapperUtils.copy(entity, new ItemWarehouseDTO()))
                    .collect(Collectors.toMap(
                            this::buildItemWarehouseKey,
                            Function.identity(),
                            (oldValue, newValue) -> oldValue
                    ));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, ItemWarehouseDTO> getItemWarehouseDTOByMap(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            Set<String> itemCodes
    ) {
        Set<String> defaultValues = Set.of("#");

        siteCodes = ObjectUtils.isEmpty(siteCodes) ? defaultValues : siteCodes;
        warehouseCodes = ObjectUtils.isEmpty(warehouseCodes) ? defaultValues : warehouseCodes;
        itemCodes = ObjectUtils.isEmpty(itemCodes) ? defaultValues : itemCodes;

        try (Stream<ItemWarehouseDTO> stream =
                     itemWarehouseRepo.getItemWareHouseDTOsBy(
                             context.getCompanyId(), siteCodes, warehouseCodes, itemCodes)) {

            return stream.collect(Collectors.toMap(
                    this::buildItemWarehouseKey,
                    Function.identity(),
                    (oldVal, newVal) -> oldVal
            ));
        }
    }

    public Map<String, ItemWarehouse> getItemWarehouseByMap(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            Set<String> itemCodes
    ) {
        Set<String> defaultValues = Set.of("#");
        if (ObjectUtils.isEmpty(siteCodes)) {
            siteCodes = defaultValues;
        }
        if (ObjectUtils.isEmpty(warehouseCodes)) {
            warehouseCodes = defaultValues;
        }
        if (ObjectUtils.isEmpty(itemCodes)) {
            itemCodes = defaultValues;
        }
        return itemWarehouseRepo
                .getItemWareHouseBy(context.getCompanyId(), siteCodes, warehouseCodes, itemCodes)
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

    public String buildItemWarehouseKey(
            String unit,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long locationId
    ) {
        return StringUtils.buildKey(unit, itemId, siteId, warehouseId, locationId);
    }

    public String buildItemWarehouseKey(InvTransaction entity) {
        return StringUtils.buildKey(
                entity.getUnit(),
                entity.getItemId(),
                entity.getSiteId(),
                entity.getWarehouseId(),
                entity.getLocationId()
        );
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

    private static final Set<String> SUPPORTED_STRING_FILTERS =
            Set.of("itemCodes", "warehouseCodes", "siteCodes", "locationCodes");

    private static final Set<String> SUPPORTED_LONG_FILTERS =
            Set.of("goodsGroupIds", "goodsTypeIds");

    private static final Set<String> WILDCARD_STRING = Set.of("#");

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> getItemWarehouseByContext(RequestContext context, Map<String, Object> data) {
        Map<String, Set<String>> stringFilters = data != null ? extractStringFilters(data) : Collections.emptyMap();
        Map<String, Set<Long>> longFilters = data != null ? extractLongFilters(data) : Collections.emptyMap();

        Set<String> itemCodes = wildcardStringIfEmpty(stringFilters.getOrDefault("itemCodes", Collections.emptySet()));
        Set<String> warehouseCodes = wildcardStringIfEmpty(stringFilters.getOrDefault("warehouseCodes", Collections.emptySet()));
        Set<String> siteCodes = wildcardStringIfEmpty(stringFilters.getOrDefault("siteCodes", Collections.emptySet()));
        Set<String> locationCodes = wildcardStringIfEmpty(stringFilters.getOrDefault("locationCodes", Collections.emptySet()));

        Set<Long> goodsGroupIds = wildcardIfEmpty(longFilters.getOrDefault("goodsGroupIds", Collections.emptySet()));
        Set<Long> goodsTypeIds = wildcardIfEmpty(longFilters.getOrDefault("goodsTypeIds", Collections.emptySet()));

        try (Stream<ItemWarehouseResponse> stream =
                     itemWarehouseRepo.findByContext(
                             context.getCompanyId(),
                             itemCodes,
                             warehouseCodes,
                             siteCodes,
                             locationCodes,
                             goodsGroupIds,
                             goodsTypeIds
                     )) {
            return stream
                    .filter(Objects::nonNull)
                    .map(ItemWarehouseDTO::toDTO)
                    .toList();
        }
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> listAll(RequestContext context) {
        Set<String> wildcardString = Set.of("#");
        Set<Long> wildcardLong = Set.of(-1L);
        try (Stream<ItemWarehouseResponse> stream =
                     itemWarehouseRepo.findByContext(context.getCompanyId(), wildcardString, wildcardString, wildcardString, wildcardString, wildcardLong, wildcardLong)) {
            return stream
                    .filter(Objects::nonNull)
                    .map(ItemWarehouseDTO::toDTO)
                    .collect(Collectors.toList());
        }
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> listWarehouseCodes(RequestContext context) {
        return distinctBy(listAll(context), ItemWarehouseDTO::getWarehouseCode);
    }

    @Transactional(readOnly = true)
    public List<ItemWarehouseDTO> listItemCodes(RequestContext context) {
        return distinctBy(listAll(context), ItemWarehouseDTO::getItemCode);
    }

    private List<ItemWarehouseDTO> distinctBy(List<ItemWarehouseDTO> items, Function<ItemWarehouseDTO, String> keyFn) {
        return new ArrayList<>(items.stream()
                .collect(Collectors.toMap(keyFn, Function.identity(), (existing, replacement) -> existing, LinkedHashMap::new))
                .values());
    }

    private Map<String, Set<String>> extractStringFilters(Map<String, Object> data) {
        Map<String, Set<String>> filters = new HashMap<>();
        for (String key : SUPPORTED_STRING_FILTERS) {
            if (data.containsKey(key)) {
                filters.put(key, toStringSet(data.get(key)));
            }
        }
        return filters;
    }

    private Map<String, Set<Long>> extractLongFilters(Map<String, Object> data) {
        Map<String, Set<Long>> filters = new HashMap<>();
        for (String key : SUPPORTED_LONG_FILTERS) {
            if (data.containsKey(key)) {
                filters.put(key, toLongSet(data.get(key)));
            }
        }
        return filters;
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

    private Set<Long> toLongSet(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return Collections.emptySet();
        }
        return list.stream()
                .filter(Objects::nonNull)
                .map(v -> v instanceof Number number ? number.longValue() : Long.parseLong(v.toString()))
                .collect(Collectors.toSet());
    }

    private Set<Long> wildcardIfEmpty(Set<Long> ids) {
        return ids == null || ids.isEmpty() ? Set.of(-1L) : ids;
    }

    private Set<String> wildcardStringIfEmpty(Set<String> codes) {
        return codes == null || codes.isEmpty() ? WILDCARD_STRING : codes;
    }

}
