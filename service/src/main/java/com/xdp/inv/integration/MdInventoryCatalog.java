package com.xdp.inv.integration;

import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.request.StorageRequests;
import com.xdp.md.sdk.dto.request.ItemRequests;
import com.xdp.md.sdk.dto.request.CategoryRequests;
import com.xdp.md.sdk.dto.record.ItemRecords;
import com.xdp.md.sdk.dto.record.CategoryRecords;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Tra danh mục bằng SDK MD theo lô; ID đã được giữ nguyên khi chuyển dữ liệu. */
@Service
@RequiredArgsConstructor
public class MdInventoryCatalog {

    private static final int ITEM_LIMIT = 500;
    private static final int STORAGE_LIMIT = 1000;
    private static final int CATEGORY_LIMIT = 1000;

    private final CategorySharedService categorySharedService;
    private final ItemSharedService itemSharedService;
    private final SiteSharedService siteSharedService;
    private final WarehouseSharedService warehouseSharedService;
    private final WarehouseLocationSharedService warehouseLocationSharedService;

    public List<SiteDTO> allSites(RequestContext context) {
        return siteSharedService.list(context.getCompanyId(), context.getRequester(), StorageRequests.SearchRequest.all());
    }

    /** Báo cáo cũ cần tập danh mục đầy đủ; duyệt từng trang MD, không cache tại Kho. */
    public List<ItemDTO> allItems(RequestContext context) {
        List<ItemDTO> result = new ArrayList<>();
        for (int page = 0; ; page++) {
            ItemRecords.PageRecord rows = itemSharedService.searchV2(context.getCompanyId(), context.getRequester(),
                    new ItemRequests.SearchRequest(null, -1, null, null, null, page, 200));
            result.addAll(rows.content());
            if (result.size() >= rows.total()) return result;
            if (rows.content().isEmpty()) throw new BusinessException(ValidationCode.request_invalid);
        }
    }

    public List<CategoryDetailsDTO> allCategories(RequestContext context) {
        List<CategoryDetailsDTO> result = new ArrayList<>();
        for (int page = 0; ; page++) {
            CategoryRecords.PageRecord rows = categorySharedService.search(context.getCompanyId(), context.getRequester(),
                    new CategoryRequests.SearchRequest(null, null, -1, page, 1000, "md-service"));
            result.addAll(rows.content());
            if (result.size() >= rows.total()) return result;
            if (rows.content().isEmpty()) throw new BusinessException(ValidationCode.request_invalid);
        }
    }

    public Map<Long, ItemDTO> itemsByIds(RequestContext context, Set<Long> ids) {
        return batches(ids, ITEM_LIMIT,
                batch -> itemSharedService.findMapByIds(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<String, ItemDTO> itemsByCodes(RequestContext context, Set<String> codes) {
        return batches(codes, ITEM_LIMIT,
                batch -> itemSharedService.findMapByCodes(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<Long, ItemDTO> itemsWithExchangesByIds(RequestContext context, Set<Long> ids) {
        Map<Long, ItemDTO> items = itemsByIds(context, ids);
        loadExchanges(context, items.values());
        return items;
    }

    public Map<String, ItemDTO> itemsWithExchangesByCodes(RequestContext context, Set<String> codes) {
        Map<String, ItemDTO> items = itemsByCodes(context, codes);
        loadExchanges(context, items.values());
        return items;
    }

    public Map<Long, ItemDTO> transactionItemsByIds(RequestContext context, Set<Long> ids) {
        return itemsWithExchangesByIds(context, ids);
    }

    public Map<String, ItemDTO> transactionItemsByCodes(RequestContext context, Set<String> codes) {
        return itemsWithExchangesByCodes(context, codes);
    }

    public Map<Long, ItemDTO> validationItemsByIds(RequestContext context, Set<Long> ids) {
        return itemsByIds(context, ids);
    }

    public Map<String, ItemDTO> validationItemsByCodes(RequestContext context, Set<String> codes) {
        return itemsByCodes(context, codes);
    }

    public void validateActiveItems(RequestContext context, Set<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        ValidateUtils.requireActiveInventoryItems(ids, validationItemsByIds(context, ids));
    }

    private void loadExchanges(RequestContext context, Collection<ItemDTO> items) {
        Set<Long> ids = items.stream().map(ItemDTO::getId).collect(Collectors.toSet());
        Map<Long, List<ItemExchangeDTO>> exchanges = batches(ids, ITEM_LIMIT,
                batch -> itemSharedService.findExchangeMapByItemIds(context.getCompanyId(), context.getRequester(), batch));
        for (ItemDTO item : items) {
            item.setExchanges(exchanges.getOrDefault(item.getId(), List.of()));
        }
    }

    public Map<Long, SiteDTO> sitesByIds(RequestContext context, Set<Long> ids) {
        return batches(ids, STORAGE_LIMIT,
                batch -> siteSharedService.findMapByIds(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<String, SiteDTO> sitesByCodes(RequestContext context, Set<String> codes) {
        return batches(codes, STORAGE_LIMIT,
                batch -> siteSharedService.findMapByCodes(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<Long, WarehouseDTO> warehousesByIds(RequestContext context, Set<Long> ids) {
        return batches(ids, STORAGE_LIMIT,
                batch -> warehouseSharedService.findMapByIds(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<String, WarehouseDTO> warehousesByCodes(RequestContext context, Set<String> codes) {
        return batches(codes, STORAGE_LIMIT,
                batch -> warehouseSharedService.findMapByCodes(context.getCompanyId(), context.getRequester(), batch));
    }

    /** Dùng cho luồng cần toàn bộ Kho; MD kiểm soát trần kết quả và truyền lỗi khi vượt giới hạn. */
    public List<WarehouseDTO> allWarehouses(RequestContext context) {
        return warehouseSharedService.list(
                context.getCompanyId(), context.getRequester(), StorageRequests.SearchRequest.all());
    }

    public Map<Long, CategoryDetailsDTO> categoriesByTypeAndIds(
            RequestContext context, String type, Set<Long> ids) {
        return categoriesByIds(context, ids).values().stream()
                .filter(category -> type.equals(category.getType()))
                .collect(Collectors.toMap(CategoryDetailsDTO::getId, Function.identity()));
    }

    public Map<Long, WarehouseLocationDTO> locationsByIds(RequestContext context, Set<Long> ids) {
        return batches(ids, STORAGE_LIMIT,
                batch -> warehouseLocationSharedService.findMapByIds(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<String, WarehouseLocationDTO> physicalLocationsByCodes(RequestContext context, Set<String> codes) {
        return batches(codes, STORAGE_LIMIT,
                batch -> warehouseLocationSharedService.findMapByCodes(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<String, WarehouseLocationDTO> locationsByCodes(RequestContext context, Set<String> codes) {
        Map<String, WarehouseLocationDTO> locations = physicalLocationsByCodes(context, codes);
        if (codes == null || codes.isEmpty()) {
            return locations;
        }
        Set<String> rootCodes = new HashSet<>(codes);
        rootCodes.removeAll(locations.keySet());
        warehousesByCodes(context, rootCodes).forEach((code, warehouse) -> locations.put(code,
                WarehouseLocationDTO.builder().id(warehouse.getId()).code(code).name(warehouse.getName())
                        .warehouseId(warehouse.getId()).warehouseCode(code).warehouseName(warehouse.getName())
                        .siteId(warehouse.getSiteId()).siteCode(warehouse.getSiteCode()).siteName(warehouse.getSiteName())
                        .type(warehouse.getType()).pathCode(code).pathName(warehouse.getName()).level(0)
                        .description(warehouse.getDescription()).version(warehouse.getVersion())
                        .createDate(warehouse.getCreateDate()).createBy(warehouse.getCreateBy())
                        .modifiedDate(warehouse.getModifiedDate()).updateBy(warehouse.getUpdateBy())
                        .companyId(warehouse.getCompanyId()).status(warehouse.getStatus()).build()));
        return locations;
    }

    public Long locationIdByCode(RequestContext context, String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        WarehouseLocationDTO location = locationsByCodes(context, Set.of(code)).get(code);
        return location == null ? null : location.getId();
    }

    public Map<Long, CategoryDetailsDTO> categoriesByIds(RequestContext context, Set<Long> ids) {
        return batches(ids, CATEGORY_LIMIT,
                batch -> categorySharedService.findMapByIds(context.getCompanyId(), context.getRequester(), batch));
    }

    public Map<String, CategoryDetailsDTO> categoriesByTypeAndCodes(
            RequestContext context, String type, Set<String> codes) {
        return batches(codes, CATEGORY_LIMIT,
                batch -> categorySharedService.findMapByCodes(context.getCompanyId(), context.getRequester(), type, batch));
    }

    public Map<Long, String> categoryCodesByIds(RequestContext context, Set<Long> ids) {
        return categoriesByIds(context, ids).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().getCode()));
    }

    private static <K, V> Map<K, V> batches(
            Set<K> selectors, int limit, Function<Set<K>, Map<K, V>> lookup) {
        Map<K, V> result = new HashMap<>();
        if (selectors == null || selectors.isEmpty()) {
            return result;
        }
        if (selectors.size() <= limit) {
            result.putAll(lookup.apply(selectors));
            return result;
        }
        List<K> keys = new ArrayList<>(selectors);
        for (int start = 0; start < keys.size(); start += limit) {
            result.putAll(lookup.apply(new HashSet<>(keys.subList(start, Math.min(start + limit, keys.size())))));
        }
        return result;
    }
}
