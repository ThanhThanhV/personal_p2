package com.xdp.inv.service.stock;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.ItemWarehouseService.SuggestionStock;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExportDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.record.ItemRecords.SuggestionsRecord;
import com.xdp.md.sdk.dto.request.ItemSuggestionRequest;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseSuggestionDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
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
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Tìm hàng trên MD trước, lọc số dư và phân trang tại Kho sau; không phân trang MD rồi lọc mất dòng tồn. */
@Service
@RequiredArgsConstructor
@RegisterReflectionForBinding(ItemWarehouseSuggestionDTO.class)
public class ItemWarehouseSuggestionService {

    private final ItemSharedService itemSharedService;

    private final MdInventoryCatalog mdCatalog;

    private final ItemWarehouseService itemWarehouseService;

    public Page<ItemWarehouseSuggestionDTO> suggest(RequestContext context, BasicSearch search,
                                                   Pageable pageable, boolean physical) {
        if (search == null || pageable.isUnpaged() || pageable.getPageSize() > 200
                || pageable.getPageNumber() < 0 || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new BusinessException(ValidationCode.request_invalid);
        }
        Set<Long> itemIds = ids(search.getIds(), search.getItemIds(), Collections.singleton(search.getItemId()));
        Set<String> itemCodes = codes(search.getItemCodes(), search.getCodes(), search.getKeyWord(), Collections.singleton(search.getItemCode()));
        if (!itemCodes.isEmpty()) {
            Set<Long> resolved = mdCatalog.itemsByCodes(context, itemCodes).values().stream()
                    .map(ItemDTO::getId).collect(Collectors.toSet());
            if (resolved.isEmpty()) return Page.empty(pageable);
            if (itemIds.isEmpty()) itemIds.addAll(resolved);
            else itemIds.retainAll(resolved);
            if (itemIds.isEmpty()) return Page.empty(pageable);
        }
        Set<Long> siteIds = ids(search.getSiteIds(), Collections.singleton(search.getSiteId()));
        Set<String> siteCodes = codes(search.getSiteCodes(), Collections.singleton(search.getSiteCode()));
        if (!siteCodes.isEmpty()) {
            Set<Long> resolved = mdCatalog.sitesByCodes(context, siteCodes).values().stream().map(SiteDTO::getId).collect(Collectors.toSet());
            if (resolved.isEmpty()) return Page.empty(pageable);
            if (siteIds.isEmpty()) siteIds.addAll(resolved); else siteIds.retainAll(resolved);
            if (siteIds.isEmpty()) return Page.empty(pageable);
        }
        Set<Long> warehouseIds = ids(search.getWarehouseIds(), Collections.singleton(search.getWarehouseId()));
        Set<String> warehouseCodes = codes(search.getWarehouseCodes(), Collections.singleton(search.getWarehouseCode()));
        List<WarehouseDTO> warehouses = warehouseIds.isEmpty() && warehouseCodes.isEmpty()
                ? mdCatalog.allWarehouses(context) : new ArrayList<>(warehouseIds.isEmpty()
                    ? mdCatalog.warehousesByCodes(context, warehouseCodes).values()
                    : mdCatalog.warehousesByIds(context, warehouseIds).values());
        Set<Long> eligibleWarehouses = warehouses.stream().filter(row -> Integer.valueOf(1).equals(row.getStatus()))
                .filter(row -> siteIds.isEmpty() || siteIds.contains(row.getSiteId()))
                .filter(row -> warehouseCodes.isEmpty() || warehouseCodes.contains(row.getCode()))
                .map(WarehouseDTO::getId).collect(Collectors.toSet());
        if (eligibleWarehouses.isEmpty()) return Page.empty(pageable);
        Set<Long> locationIds = ids(search.getLocationIds(), Collections.singleton(search.getLocationId()));
        Set<String> locationCodes = codes(search.getLocationCodes(), Collections.singleton(search.getLocationCode()));
        if (!locationCodes.isEmpty()) {
            Set<Long> resolved = mdCatalog.physicalLocationsByCodes(context, locationCodes).values().stream().map(WarehouseLocationDTO::getId).collect(Collectors.toSet());
            if (resolved.isEmpty()) return Page.empty(pageable);
            if (locationIds.isEmpty()) locationIds.addAll(resolved); else locationIds.retainAll(resolved);
            if (locationIds.isEmpty()) return Page.empty(pageable);
        }
        // Nạp đủ tập ứng viên trước phân trang tồn; giới hạn rõ để không cắt thiếu dữ liệu âm thầm.
        Map<Long, ItemExportDTO> candidates = new LinkedHashMap<>();
        for (int page = 0; ; page++) {
            ItemSuggestionRequest input = new ItemSuggestionRequest();
            input.setKeyword(search.getKeyword());
            input.setIds(itemIds);
            input.setItemTypes(search.getItemTypes());
            input.setIgnoreItemTypes(search.getIgnoreItemTypes());
            input.setPage(page);
            input.setSize(200);
            SuggestionsRecord result = itemSharedService.suggest(context.getCompanyId(), context.getRequester(), input);
            result.content().forEach(row -> candidates.put(row.getId(), row));
            if (candidates.size() > 20000) throw new BusinessException(ValidationCode.request_invalid);
            if ((long) (page + 1) * 200 >= result.totalElements()) break;
            if (result.content().isEmpty()) throw new BusinessException(ValidationCode.request_invalid);
        }
        if (candidates.isEmpty()) return Page.empty(pageable);
        List<Long> ordered = candidates.values().stream()
                .sorted(Comparator.comparing(ItemExportDTO::getCode).thenComparing(ItemExportDTO::getId).reversed())
                .map(ItemExportDTO::getId).toList();
        SuggestionStock selection = itemWarehouseService.findSuggestionStock(context.getCompanyId(), ordered,
                siteIds, eligibleWarehouses, locationIds, pageable, physical);
        Set<Long> usedSites = selection.buckets().stream().map(ItemWarehouseResponse::getSiteId).collect(Collectors.toSet());
        Map<Long, SiteDTO> sites = mdCatalog.sitesByIds(context, usedSites);
        Map<Long, List<ItemWarehouseResponse>> byItem = selection.buckets().stream()
                .collect(Collectors.groupingBy(ItemWarehouseResponse::getItemId));
        List<ItemWarehouseSuggestionDTO> rows = new ArrayList<>();
        for (Long id : selection.itemIds()) {
            ItemWarehouseSuggestionDTO row = new ItemWarehouseSuggestionDTO();
            BeanUtils.copyProperties(candidates.get(id), row);
            List<ItemWarehouseResponse> buckets = byItem.getOrDefault(id, List.of());
            row.setOnHand(sum(buckets, ItemWarehouseResponse::getOnHand));
            row.setAllocated(sum(buckets, ItemWarehouseResponse::getAllocated));
            row.setAvailable(sum(buckets, ItemWarehouseResponse::getAvailable));
            Map<Long, BigDecimal> warehouseTotals = new HashMap<>();
            Map<Long, BigDecimal> locationTotals = new HashMap<>();
            buckets.forEach(bucket -> {
                warehouseTotals.merge(bucket.getWarehouseId(), bucket.getAvailable(), BigDecimal::add);
                if (bucket.getLocationId() != null) locationTotals.merge(bucket.getLocationId(), bucket.getAvailable(), BigDecimal::add);
            });
            row.setWarehouses(warehouseTotals);
            row.setLocations(locationTotals);
            Long siteId = siteIds.size() == 1 ? siteIds.iterator().next() : -1L;
            row.setSiteId(siteId);
            Map<String, Object> site = new LinkedHashMap<>();
            site.put("id", siteId);
            SiteDTO detail = sites.get(siteId);
            site.put("code", detail == null ? null : detail.getCode());
            site.put("name", detail == null ? null : detail.getName());
            site.put("available", row.getAvailable());
            row.setSite(site);
            row.setStockSource(physical ? "LOCATION" : "WAREHOUSE");
            rows.add(row);
        }
        return new PageImpl<>(rows, pageable, selection.total());
    }

    private static BigDecimal sum(List<ItemWarehouseResponse> buckets, Function<ItemWarehouseResponse, BigDecimal> value) {
        return buckets.stream().map(value).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @SafeVarargs
    private static Set<Long> ids(Collection<Long>... selectors) {
        Set<Long> result = Stream.of(selectors).filter(Objects::nonNull).flatMap(Collection::stream)
                .filter(value -> value != null && value > 0).collect(Collectors.toCollection(HashSet::new));
        if (result.size() > 500) throw new BusinessException(ValidationCode.request_invalid);
        return result;
    }

    @SafeVarargs
    private static Set<String> codes(Collection<String>... selectors) {
        Set<String> result = Stream.of(selectors).filter(Objects::nonNull).flatMap(Collection::stream)
                .filter(value -> value != null && !value.isBlank() && !"#".equals(value))
                .collect(Collectors.toCollection(HashSet::new));
        if (result.size() > 500) throw new BusinessException(ValidationCode.request_invalid);
        return result;
    }
}
