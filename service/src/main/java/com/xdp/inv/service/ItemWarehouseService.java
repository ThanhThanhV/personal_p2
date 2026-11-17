package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog.CatalogReferences;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.service.support.MdUnitConverter;
import com.xdp.inv.utils.MapUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.InfoExchangeDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.vertx.core.json.JsonArray;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.projection.ProjectionFactory;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.beans.PropertyDescriptor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RegisterReflectionForBinding(ItemWarehouseDTO.class)
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseService {

    final ItemWarehouseRepo itemWarehouseRepo;
    private final ProjectionFactory stockProjectionFactory = new SpelAwareProxyProjectionFactory();
    // final LotTransactionRepo lotTransactionRepo;
    private final MdInventoryCatalog mdCatalog;

    public record SuggestionStock(List<Long> itemIds, long total, List<ItemWarehouseResponse> buckets) {
    }

    /** Đọc trang hàng và bucket trên cùng snapshot; mọi lần gọi MD đã hoàn tất trước transaction này. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SuggestionStock findSuggestionStock(Long companyId, List<Long> itemIds, Set<Long> siteIds,
            Set<Long> warehouseIds, Set<Long> locationIds, Pageable pageable, boolean physical) {
        if (itemIds.isEmpty() || warehouseIds.isEmpty()) {
            return new SuggestionStock(List.of(), 0, List.of());
        }
        String candidates = "{" + itemIds.stream().map(String::valueOf).collect(Collectors.joining(",")) + "}";
        Set<Long> sites = siteIds.isEmpty() ? Set.of(-1L) : siteIds;
        Set<Long> locations = locationIds.isEmpty() ? Set.of(-1L) : locationIds;
        // Thứ tự theo kết quả tìm MD, không nhận sort SQL tùy ý từ request.
        Page<Long> selected = itemWarehouseRepo.findSuggestionItemIds(companyId, candidates, sites,
                warehouseIds, locations, physical, PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        if (selected.isEmpty()) {
            return new SuggestionStock(List.of(), selected.getTotalElements(), List.of());
        }
        List<ItemWarehouseResponse> buckets = itemWarehouseRepo.findSuggestionBuckets(companyId,
                new HashSet<>(selected.getContent()), sites, warehouseIds, locations, physical);
        if (buckets.size() > 20000) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        return new SuggestionStock(List.copyOf(selected.getContent()), selected.getTotalElements(), buckets);
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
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
     */
    public Page<ItemWarehouseResponse> search(RequestContext context, ItemWarehouseSearch search, Pageable pageable) {
        List<ItemWarehouseResponse> rows = matchingRows(context, search, false);
        sortCatalogRows(rows, pageable);
        int from = (int) Math.min(pageable.isPaged() ? pageable.getOffset() : 0, rows.size());
        int to = pageable.isPaged() ? (int) Math.min((long) from + pageable.getPageSize(), rows.size()) : rows.size();
        return new PageImpl<>(rows.subList(from, to), pageable, rows.size());
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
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
     */
    public List<ItemWarehouseResponse> export(RequestContext context, ItemWarehouseSearch search) {
        return matchingRows(context, search, true);
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
    public List<ItemWarehouseDTO> findByItemCode(RequestContext context, String itemCode, Integer status) {
        try (Stream<ItemWarehouseDTO> stream = itemWarehouseRepo.getItemWareHouseDTOsBy(context.getCompanyId(), itemCode, status)) {
            return stream.toList();
        }
    }
     */
    public List<ItemWarehouseDTO> findByItemCode(RequestContext context, String itemCode, Integer status) {
        return readCatalogStocks(context, Set.of(-1L), Set.of("#"), Set.of("#"),
                Set.of(itemCode), Set.of("#"), Set.of("#"), status == null ? -1 : status, null);
    }

    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    public Stream<ItemWarehouse> findBy(RequestContext context, Set<String> siteCodes, Set<String> warehouseCodes, Set<String> itemCodes) {
        return itemWarehouseRepo.getItemWareHouseBy(context.getCompanyId(), siteCodes, warehouseCodes, itemCodes);
    }
     */
    public Stream<ItemWarehouse> findBy(RequestContext context, Set<String> siteCodes,
            Set<String> warehouseCodes, Set<String> itemCodes) {
        return stockEntities(context, siteCodes, warehouseCodes, itemCodes, 1).stream();
    }

    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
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
     */
    public Map<String, ItemWarehouse> getItemWarehouseByMap(Long cid, Set<String> itemCodes,
            Set<String> warehouseCodes, Set<String> siteCodes) {
        return stockEntities(RequestContext.of(cid, "system"), siteCodes, warehouseCodes, itemCodes, -1).stream()
                .collect(Collectors.toMap(this::buildItemWarehouseKey, Function.identity(), (first, replacement) -> first));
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

    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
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
     */
    public Map<String, ItemWarehouse> getItemWarehouseByCodesMap(Long cid, Set<String> itemCodes,
            Set<String> warehouseCodes, Set<String> siteCodes) {
        return stockEntities(RequestContext.of(cid, "system"), siteCodes, warehouseCodes, itemCodes, -1).stream()
                .collect(Collectors.toMap(this::buildItemWarehouseKey, Function.identity(), (first, replacement) -> first));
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

        Set<String> itemCodes = DTOs.stream()
                .map(InfoExchangeDTO::getItemCode)
                .filter(StringUtils::isNotEmpty)
                .collect(Collectors.toSet());

        Set<Long> itemIds = DTOs.stream()
                .map(InfoExchangeDTO::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, ItemDTO> itemByCodeMap = mdCatalog.itemsByCodes(context, itemCodes);
        Map<Long, ItemDTO> itemByIdMap = mdCatalog.itemsByIds(context, itemIds);

        DTOs.forEach(dto -> {
            if (dto.getItemId() == null && StringUtils.isNotEmpty(dto.getItemCode())) {
                ItemDTO item = itemByCodeMap.get(dto.getItemCode());
                if (item != null) {
                    dto.setItemId(item.getId());
                }
            } else if (dto.getItemCode() == null && dto.getItemId() != null) {
                ItemDTO item = itemByIdMap.get(dto.getItemId());
                if (item != null) {
                    dto.setItemCode(item.getCode());
                }
            }
        });

        Set<Long> allItemIds = DTOs.stream()
                .map(InfoExchangeDTO::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (allItemIds.isEmpty()) return List.of();

        List<ItemWarehouseDTO> itemWarehouseDTOs = readCatalogStocks(context, Set.of(-1L),
                Set.of("#"), Set.of("#"), Set.of("#"), Set.of("#"), Set.of("#"), 1, allItemIds);

        Map<String, InfoExchangeDTO> grouped = new HashMap<>();

        DTOs.forEach(dto -> {
            Long siteId = dto.getSiteId();
            String siteCode = dto.getSiteCode();
            Long warehouseId = dto.getWarehouseId();
            String warehouseCode = dto.getWarehouseCode();
            Long itemId = dto.getItemId();
            String itemCode = dto.getItemCode();

            Predicate<ItemWarehouseDTO> filter = o -> Objects.equals(o.getItemId(), itemId);

            if (ObjectUtils.isNotEmpty(siteId)) {
                filter = filter.and(o -> Objects.equals(o.getSiteId(), siteId));
            } else if (StringUtils.isNotEmpty(siteCode)) {
                filter = filter.and(o -> Objects.equals(o.getSiteCode(), siteCode));
            }

            if (ObjectUtils.isNotEmpty(warehouseId)) {
                filter = filter.and(o -> Objects.equals(o.getWarehouseId(), warehouseId));
            } else if (StringUtils.isNotEmpty(warehouseCode)) {
                filter = filter.and(o -> Objects.equals(o.getWarehouseCode(), warehouseCode));
            }

            BigDecimal available = itemWarehouseDTOs
                    .stream()
                    .filter(filter)
                    .map(ItemWarehouseDTO::getAvailable)
                    .filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            dto.setAvailable(available);
            String groupKey = (siteId != null ? siteId : (siteCode != null ? siteCode : "")) + "_" +
                    (warehouseId != null ? warehouseId : (warehouseCode != null ? warehouseCode : "")) + "_" +
                    (itemId != null ? itemId : (itemCode != null ? itemCode : ""));
            grouped.put(groupKey, dto);
        });

        List<InfoExchangeDTO> infoExchangeDTOs = new ArrayList<>();

        for (InfoExchangeDTO dto : grouped.values()) {
            ItemDTO itemDTO = dto.getItemId() != null ? itemByIdMap.get(dto.getItemId()) : null;
            if (itemDTO == null && StringUtils.isNotEmpty(dto.getItemCode())) {
                itemDTO = itemByCodeMap.get(dto.getItemCode());
            }
            if (itemDTO == null) continue;

            List<ItemExchangeDTO> exchanges = itemDTO.getExchanges();
            BigDecimal baseAvailable = dto.getAvailable() != null ? dto.getAvailable() : BigDecimal.ZERO;

            if (ObjectUtils.isEmpty(exchanges)) {
                InfoExchangeDTO info = InfoExchangeDTO.builder()
                        .itemId(itemDTO.getId())
                        .itemCode(itemDTO.getCode())
                        .siteId(dto.getSiteId())
                        .siteCode(dto.getSiteCode())
                        .warehouseId(dto.getWarehouseId())
                        .warehouseCode(dto.getWarehouseCode())
                        .unit(itemDTO.getUnit())
                        .available(baseAvailable)
                        .totalQuantity(baseAvailable)
                        .rate(BigDecimal.ONE)
                        .base(true)
                        .build();
                infoExchangeDTOs.add(info);
                continue;
            }

            Map<String, BigDecimal> unitWithRateByMap = exchanges
                    .stream()
                    .filter(Objects::nonNull)
                    .filter(e -> e.getFromUnit() != null && e.getRate() != null)
                    .collect(Collectors.toMap(ItemExchangeDTO::getFromUnit, ItemExchangeDTO::getRate, (a, b) -> a));

            Map<String, BigDecimal> convertedMap = MdUnitConverter.convertAll(
                    itemDTO,
                    itemDTO.getUnit(),
                    baseAvailable
            );

            for (Map.Entry<String, BigDecimal> exchange : convertedMap.entrySet()) {
                String unitKey = exchange.getKey();
                BigDecimal convertedQty = exchange.getValue();
                BigDecimal rate = unitWithRateByMap.get(unitKey);
                if (rate == null && Objects.equals(unitKey, itemDTO.getUnit())) {
                    rate = BigDecimal.ONE;
                }

                InfoExchangeDTO info = InfoExchangeDTO.builder()
                        .itemId(itemDTO.getId())
                        .itemCode(itemDTO.getCode())
                        .siteId(dto.getSiteId())
                        .siteCode(dto.getSiteCode())
                        .warehouseId(dto.getWarehouseId())
                        .warehouseCode(dto.getWarehouseCode())
                        .unit(unitKey)
                        .available(convertedQty)
                        .totalQuantity(baseAvailable)
                        .rate(rate)
                        .base(Objects.equals(unitKey, itemDTO.getUnit()))
                        .build();
                infoExchangeDTOs.add(info);
            }
        }

        return infoExchangeDTOs;
    }

    @Transactional(readOnly = true)
    public List<InfoExchangeDTO> getInfoExchangeDTOsBySearch(
            RequestContext context,
            ItemWarehouseSearch search
    ) {
        if (search == null) return List.of();

        List<InfoExchangeDTO> dtos = new ArrayList<>();

        if (ObjectUtils.isNotEmpty(search.getItemIds())) {
            for (Long itemId : search.getItemIds()) {
                dtos.add(InfoExchangeDTO.builder()
                        .itemId(itemId)
                        .siteCode(search.getSiteCode())
                        .warehouseCode(search.getWarehouseCode())
                        .build());
            }
        } else if (ObjectUtils.isNotEmpty(search.getItemCodes())) {
            for (String itemCode : search.getItemCodes()) {
                dtos.add(InfoExchangeDTO.builder()
                        .itemCode(itemCode)
                        .siteCode(search.getSiteCode())
                        .warehouseCode(search.getWarehouseCode())
                        .build());
            }
        }

        return getInfoExchangeDTOs(context, dtos);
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

    /**
     * Kiểm tra tồn khả dụng khi lưu/import phiếu GI. Chỉ trừ trên DTO trong request để cộng dồn
     * nhiều dòng cùng kho; không ghi allocated vào DB. Allocation thật được tạo khi gửi duyệt.
     */
    public void validateAndConsumeAvailableInMemory(
            Map<String, ItemWarehouseDTO> itemWarehouseDTOByMap,
            InvTransactionDTO transaction,
            BigDecimal quantity
    ) {
        String key = buildItemWarehouseKey(transaction);
        ItemWarehouseDTO warehouse = itemWarehouseDTOByMap.get(key);
        if (warehouse == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_warehouse_validate_not_found);
        }
        BigDecimal requested = MapUtils.safe(quantity);
        BigDecimal available = MapUtils.safe(warehouse.getAvailable());
        if (requested.compareTo(BigDecimal.ZERO) < 0 || available.compareTo(requested) < 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough);
        }
        warehouse.setAvailable(available.subtract(requested));
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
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
     */
    public List<ItemWarehouseDTO> getListBy(RequestContext context, ItemWarehouseSearch search) {
        return readCatalogStocks(context, Set.of(-1L), search.getSiteCodes(), search.getWarehouseCodes(),
                search.getItemCodes(), Set.of("#"), Set.of("#"), 1, null);
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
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
     */
    public List<ItemWarehouseDTO> getWarehouseAndStockUnits(RequestContext context, ItemWarehouseSearch search) {
        return readCatalogStocks(context, Set.of(-1L), search.getSiteCodes(), search.getWarehouseCodes(),
                search.getItemCodes(), Set.of("#"), Set.of("#"), 1, null, true);
    }

    private List<ItemWarehouseDTO> warehouseTotals(List<ItemWarehouseDTO> rows) {
        Map<String, ItemWarehouseDTO> grouped = new LinkedHashMap<>();
        for (ItemWarehouseDTO row : rows) {
            String key = StringUtils.buildMultiKey(row.getItemId(), row.getSiteId(), row.getWarehouseId());
            ItemWarehouseDTO sum = grouped.get(key);
            if (sum == null) {
                sum = MapperUtils.copy(row, new ItemWarehouseDTO());
                sum.setLocationId(null);
                sum.setLocationCode(null);
                sum.setLocationName(null);
                grouped.put(key, sum);
            } else {
                sum.setAvailable(MapUtils.safe(sum.getAvailable()).add(MapUtils.safe(row.getAvailable())));
                sum.setOnHand(MapUtils.safe(sum.getOnHand()).add(MapUtils.safe(row.getOnHand())));
                sum.setAllocated(MapUtils.safe(sum.getAllocated()).add(MapUtils.safe(row.getAllocated())));
                sum.setAllocatedSo(MapUtils.safe(sum.getAllocatedSo()).add(MapUtils.safe(row.getAllocatedSo())));
                sum.setAllocatedGi(MapUtils.safe(sum.getAllocatedGi()).add(MapUtils.safe(row.getAllocatedGi())));
                sum.setAllocatedTransfer(MapUtils.safe(sum.getAllocatedTransfer())
                        .add(MapUtils.safe(row.getAllocatedTransfer())));
                sum.setQuantityPo(MapUtils.safe(sum.getQuantityPo()).add(MapUtils.safe(row.getQuantityPo())));
                sum.setQuantityPp(MapUtils.safe(sum.getQuantityPp()).add(MapUtils.safe(row.getQuantityPp())));
            }
        }
        return new ArrayList<>(grouped.values());
    }

    private void applyStockUnits(List<ItemWarehouseDTO> rows, Map<Long, ItemDTO> items) {
        for (ItemWarehouseDTO row : rows) {
            ItemDTO item = items.get(row.getItemId());
            if (item == null) {
                continue;
            }
            List<Map<String, Object>> stockUnits = new ArrayList<>();
            Map<String, BigDecimal> converted = MdUnitConverter.convertAll(
                    item, item.getUnit(), MapUtils.safe(row.getAvailable()));
            converted.forEach((unit, quantity) -> {
                Map<String, Object> value = new LinkedHashMap<>();
                value.put("unit", unit);
                value.put("available", quantity);
                value.put("rate", unit.equals(item.getUnit()) ? BigDecimal.ONE : item.getExchanges().stream()
                        .filter(exchange -> unit.equals(exchange.getFromUnit())).map(ItemExchangeDTO::getRate)
                        .findFirst().orElse(null));
                stockUnits.add(value);
            });
            row.setStockUnits(stockUnits);
        }
    }

    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    public Map<Long, ItemWarehouse> getItemWarehouseByMap(RequestContext context, Set<Long> ids) {
        try (Stream<ItemWarehouse> s = itemWarehouseRepo.findByCompanyIdAndIdIn(context.getCompanyId(), ids)) {
            return s.collect(Collectors.toMap(
                    ItemWarehouse::getId,
                    Function.identity()
            ));
        }
    }
     */
    public Map<Long, ItemWarehouse> getItemWarehouseByMap(RequestContext context, Set<Long> ids) {
        try (Stream<ItemWarehouse> s = itemWarehouseRepo.findByCompanyIdAndIdIn(context.getCompanyId(), ids)) {
            return s.collect(Collectors.toMap(
                    ItemWarehouse::getId,
                    Function.identity()
            ));
        }
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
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
     */
    public Map<String, ItemWarehouseDTO> getItemWarehouseDTOByMap(RequestContext context, ItemWarehouseSearch search) {
        return getItemWarehouseDTOByMap(context, search.getSiteCodes(), search.getWarehouseCodes(), search.getItemCodes());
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
    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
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
     */
    public Map<String, ItemWarehouseDTO> getItemWarehouseDTOByMap(
            RequestContext context, Set<String> siteCodes, Set<String> warehouseCodes, Set<String> itemCodes) {
        return readCatalogStocks(context, Set.of(-1L), siteCodes, warehouseCodes, itemCodes,
                Set.of("#"), Set.of("#"), 1, null).stream().collect(Collectors.toMap(
                        this::buildItemWarehouseKey, Function.identity(), (first, replacement) -> first));
    }

    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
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
     */
    public Map<String, ItemWarehouse> getItemWarehouseByMap(RequestContext context, Set<String> siteCodes,
            Set<String> warehouseCodes, Set<String> itemCodes) {
        return stockEntities(context, siteCodes, warehouseCodes, itemCodes, 1).stream()
                .collect(Collectors.toMap(this::buildItemWarehouseKey, Function.identity(), (first, replacement) -> first));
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
    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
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
     */
    public List<ItemWarehouseDTO> getItemWarehouseByContext(RequestContext context, Map<String, Object> data) {
        Map<String, Set<String>> text = data == null ? Map.of() : extractStringFilters(data);
        Map<String, Set<Long>> ids = data == null ? Map.of() : extractLongFilters(data);
        List<ItemWarehouseDTO> rows = readCatalogStocks(context, Set.of(-1L),
                wildcardStringIfEmpty(text.get("siteCodes")), wildcardStringIfEmpty(text.get("warehouseCodes")),
                wildcardStringIfEmpty(text.get("itemCodes")), wildcardStringIfEmpty(text.get("locationCodes")),
                Set.of("#"), 1, null);
        Set<Long> groups = wildcardIfEmpty(ids.get("goodsGroupIds"));
        Set<Long> types = wildcardIfEmpty(ids.get("goodsTypeIds"));
        return rows.stream().filter(row -> (groups.contains(-1L) || groups.contains(row.getGoodsGroupId()))
                && (types.contains(-1L) || types.contains(row.getGoodsTypeId()))).toList();
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: hàm cũ JOIN danh mục, giữ để đối chiếu.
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
     */
    public List<ItemWarehouseDTO> listAll(RequestContext context) {
        return readCatalogStocks(context, Set.of(-1L), Set.of("#"), Set.of("#"), Set.of("#"),
                Set.of("#"), Set.of("#"), 1, null);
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


    /** Resolve exact code trước SQL; null là không lọc, tập rỗng là không có dữ liệu phù hợp. */
    private List<ItemWarehouseDTO> readCatalogStocks(RequestContext context, Set<Long> ids,
            Set<String> siteCodes, Set<String> warehouseCodes, Set<String> itemCodes,
            Set<String> locationCodes, Set<String> units, int status, Set<Long> requestedItems) {
        return readCatalogStocks(context, ids, siteCodes, warehouseCodes, itemCodes,
                locationCodes, units, status, requestedItems, false);
    }

    private List<ItemWarehouseDTO> readCatalogStocks(RequestContext context, Set<Long> ids,
            Set<String> siteCodes, Set<String> warehouseCodes, Set<String> itemCodes,
            Set<String> locationCodes, Set<String> units, int status, Set<Long> requestedItems,
            boolean warehouseStockUnits) {
        Map<Long, SiteDTO> resolvedSites = wildcardCodes(siteCodes) ? Map.of()
                : mdCatalog.sitesByCodes(context, siteCodes).values().stream()
                        .collect(Collectors.toMap(SiteDTO::getId, Function.identity()));
        Map<Long, WarehouseDTO> resolvedWarehouses = wildcardCodes(warehouseCodes) ? Map.of()
                : mdCatalog.warehousesByCodes(context, warehouseCodes).values().stream()
                        .collect(Collectors.toMap(WarehouseDTO::getId, Function.identity()));
        Map<Long, ItemDTO> resolvedItems = wildcardCodes(itemCodes) ? Map.of()
                : mdCatalog.itemsByCodes(context, itemCodes).values().stream()
                        .collect(Collectors.toMap(ItemDTO::getId, Function.identity()));
        Map<Long, WarehouseLocationDTO> resolvedLocations = wildcardCodes(locationCodes) ? Map.of()
                : mdCatalog.physicalLocationsByCodes(context, locationCodes).values().stream()
                        .collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity()));
        Set<Long> sites = wildcardCodes(siteCodes) ? Set.of(-1L) : resolvedSites.keySet();
        Set<Long> warehouses = wildcardCodes(warehouseCodes) ? Set.of(-1L) : resolvedWarehouses.keySet();
        Set<Long> items = wildcardCodes(itemCodes) ? Set.of(-1L) : resolvedItems.keySet();
        Set<Long> locations = wildcardCodes(locationCodes) ? Set.of(-1L) : resolvedLocations.keySet();
        if (requestedItems != null && !requestedItems.contains(-1L)) {
            Set<Long> intersection = new HashSet<>(requestedItems);
            if (!items.contains(-1L)) {
                intersection.retainAll(items);
            }
            items = intersection;
        }
        if (sites.isEmpty() || warehouses.isEmpty() || items.isEmpty() || locations.isEmpty() || ids.isEmpty()) {
            return List.of();
        }
        List<ItemWarehouseDTO> rows;
        try (Stream<ItemWarehouseRepo.RawStockView> stream = itemWarehouseRepo.streamRawStock(context.getCompanyId(),
                ids, items, sites, warehouses, locations, wildcardStringIfEmpty(units), status)) {
            rows = stream.map(raw -> {
                ItemWarehouseDTO dto = new ItemWarehouseDTO();
                BeanUtils.copyProperties(raw, dto, "stockUnits");
                return dto;
            }).toList();
        }
        if (warehouseStockUnits) {
            // Cộng bucket trước khi nạp nhãn: không cần metadata vị trí cho kết quả cấp kho.
            rows = warehouseTotals(rows);
        }
        Map<Long, ItemDTO> itemsById = mdCatalog.enrichWithReferences(context, rows,
                new CatalogReferences(resolvedItems, resolvedSites, resolvedWarehouses, resolvedLocations));
        if (warehouseStockUnits) {
            mdCatalog.loadExchanges(context, itemsById.values());
            applyStockUnits(rows, itemsById);
        }
        for (ItemWarehouseDTO row : rows) {
            row.setCode(row.getItemCode());
            row.setName(row.getItemName());
        }
        return rows;
    }

    private boolean wildcardCodes(Set<String> codes) {
        return codes == null || codes.isEmpty() || codes.contains("#");
    }

    private ItemWarehouseResponse stockResponse(ItemWarehouseDTO row) {
        BeanWrapper bean = new BeanWrapperImpl(row);
        Map<String, Object> values = new LinkedHashMap<>();
        for (PropertyDescriptor property : BeanUtils.getPropertyDescriptors(ItemWarehouseResponse.class)) {
            String name = property.getName();
            if ("stockUnits".equals(name)) {
                values.put(name, row.getStockUnits() == null || row.getStockUnits().isEmpty()
                        ? null : new JsonArray(row.getStockUnits()).encode());
            } else {
                values.put(name, bean.getPropertyValue(name));
            }
        }
        return stockProjectionFactory.createProjection(ItemWarehouseResponse.class, values);
    }

    private List<ItemWarehouseResponse> matchingRows(RequestContext context, ItemWarehouseSearch search, boolean export) {
        Set<Long> ids = export && search.getIds() != null && !search.getIds().isEmpty()
                ? search.getIds() : Set.of(-1L);
        boolean selectedIds = export && !ids.contains(-1L);
        List<ItemWarehouseDTO> rows = readCatalogStocks(context, ids,
                selectedIds ? Set.of("#") : search.getSiteCodes(), selectedIds ? Set.of("#") : search.getWarehouseCodes(),
                selectedIds ? Set.of("#") : search.getItemCodes(), selectedIds ? Set.of("#") : search.getLocationCodes(),
                selectedIds ? Set.of("#") : search.getUnits(), -1, null);
        return rows.stream().filter(row -> selectedIds || (
                (mdCatalog.unfilteredText(search.getKeyword()) || mdCatalog.sqlContains(
                        Objects.toString(row.getWarehouseCode(), "") + Objects.toString(row.getWarehouseName(), "")
                                + Objects.toString(row.getSiteCode(), "") + Objects.toString(row.getSiteName(), "")
                                + Objects.toString(row.getItemCode(), "") + Objects.toString(row.getItemName(), ""), search.getKeyword()))
                && (mdCatalog.unfilteredText(search.getItemCode()) || mdCatalog.sqlContains(
                        Objects.toString(row.getItemCode(), "") + Objects.toString(row.getItemName(), ""), search.getItemCode()))))
                .map(this::stockResponse).collect(Collectors.toCollection(ArrayList::new));
    }

    private void sortCatalogRows(List<ItemWarehouseResponse> rows, Pageable pageable) {
        Comparator<ItemWarehouseResponse> order = (left, right) -> 0;
        for (Sort.Order sort : pageable.getSort()) {
            String property = sort.getProperty();
            Comparator<ItemWarehouseResponse> next = (left, right) -> {
                BeanWrapper l = new BeanWrapperImpl(left);
                BeanWrapper r = new BeanWrapperImpl(right);
                if (!l.isReadableProperty(property)) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
                }
                Object a = l.getPropertyValue(property);
                Object b = r.getPropertyValue(property);
                if (a == null || b == null) {
                    return a == b ? 0 : a == null ? 1 : -1;
                }
                if (a instanceof Number leftNumber && b instanceof Number rightNumber) {
                    return new BigDecimal(leftNumber.toString()).compareTo(new BigDecimal(rightNumber.toString()));
                }
                if (a instanceof Instant leftTime && b instanceof Instant rightTime) {
                    return leftTime.compareTo(rightTime);
                }
                return sort.isIgnoreCase() ? a.toString().compareToIgnoreCase(b.toString())
                        : a.toString().compareTo(b.toString());
            };
            order = sort.isDescending() ? order.thenComparing(next.reversed()) : order.thenComparing(next);
        }
        rows.sort(order.thenComparing(ItemWarehouseResponse::getId));
    }

    private List<ItemWarehouse> stockEntities(RequestContext context, Set<String> siteCodes,
            Set<String> warehouseCodes, Set<String> itemCodes, int status) {
        Set<Long> sites=wildcardCodes(siteCodes) ? Set.of(-1L) : mdCatalog.sitesByCodes(context,siteCodes).values()
                .stream().map(SiteDTO::getId).collect(Collectors.toSet());
        Set<Long> warehouses=wildcardCodes(warehouseCodes) ? Set.of(-1L) : mdCatalog.warehousesByCodes(context,warehouseCodes)
                .values().stream().map(WarehouseDTO::getId).collect(Collectors.toSet());
        Set<Long> items=wildcardCodes(itemCodes) ? Set.of(-1L) : mdCatalog.itemsByCodes(context,itemCodes).values()
                .stream().map(ItemDTO::getId).collect(Collectors.toSet());
        if (sites.isEmpty() || warehouses.isEmpty() || items.isEmpty()) {
            return List.of();
        }
        try (Stream<ItemWarehouse> stream=itemWarehouseRepo.streamEntitiesByCatalogIds(context.getCompanyId(),
                sites,warehouses,items,status)) {
            return stream.toList();
        }
    }
}
