package com.xdp.inv.service;

import com.xdp.inv.dto.response.ItemLocationHistoryViewDTO;
import com.xdp.inv.dto.response.ItemLocationViewDTO;
import com.xdp.inv.dto.search.ItemLocationHistorySearch;
import com.xdp.inv.dto.search.ItemLocationSearch;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemLocationHistory;
import com.xdp.inv.repository.ItemLocationHistoryRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.integration.MdInventoryCatalog.CatalogReferences;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
import com.xdp.lib.exceptions.EntityNotFoundException;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Set;

@Service
@RegisterReflectionForBinding({ItemLocationViewDTO.class, ItemLocationHistoryViewDTO.class})
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ItemLocationService {

    MdInventoryCatalog mdCatalog;
    ItemLocationRepo itemLocationRepo;
    ItemLocationHistoryRepo itemLocationHistoryRepo;

    @Transactional(readOnly = true)
    /** Giai đoạn 2: caller projection danh mục cũ, giữ để đối chiếu.
    public Page<ItemLocationViewDTO> search(
            RequestContext context,
            ItemLocationSearch input,
            Pageable pageable
    ) {
        ItemLocationSearch search = input != null ? input : new ItemLocationSearch();
        return itemLocationRepo.searchView(
                context.getCompanyId(), text(search.getKeyword()),
                ids(search.getIds()), ids(search.getSiteIds()), ids(search.getWarehouseIds()),
                ids(search.getLocationIds()), ids(search.getItemIds()), ids(search.getLotIds()),
                texts(search.getSiteCodes()), texts(search.getWarehouseCodes()), texts(search.getLocationCodes()),
                texts(search.getItemCodes()), texts(search.getLotCodes()), texts(search.getLocationTypes()),
                texts(search.getUnits()), statuses(search.getStatuses()),
                !Boolean.FALSE.equals(search.getIncludeWithoutLot()), Boolean.TRUE.equals(search.getIncludeZero()),
                pageable(pageable)
        ).map(ItemLocationViewDTO::from);
    }
     */
    public Page<ItemLocationViewDTO> search(
            RequestContext context,
            ItemLocationSearch input,
            Pageable pageable
    ) {
        ItemLocationSearch search = input != null ? input : new ItemLocationSearch();
        CatalogReferences references = mdCatalog.references(context,
                itemLocationRepo.findCatalogDimensions(context.getCompanyId(), ids(search.getIds()), ids(search.getSiteIds()),
                        ids(search.getWarehouseIds()), ids(search.getLocationIds()), ids(search.getItemIds()), statuses(search.getStatuses())));
        Map<String, Set<Long>> filters = catalogFilters(references, text(search.getKeyword()),
                texts(search.getSiteCodes()), texts(search.getWarehouseCodes()), texts(search.getLocationCodes()),
                texts(search.getItemCodes()), texts(search.getLocationTypes()), false);
        Page<ItemLocationViewDTO> page = itemLocationRepo.searchView(
                context.getCompanyId(), text(search.getKeyword()),
                filters.get("keywordItemIds"), filters.get("keywordSiteIds"),
                filters.get("keywordWarehouseIds"), filters.get("keywordLocationIds"),
                ids(search.getIds()), intersect(ids(search.getSiteIds()), filters.get("siteIds")), intersect(ids(search.getWarehouseIds()), filters.get("warehouseIds")),
                intersect(ids(search.getLocationIds()), filters.get("locationIds")), intersect(ids(search.getItemIds()), filters.get("itemIds")), ids(search.getLotIds()),
                texts(search.getLotCodes()), texts(search.getLocationTypes()), filters.get("locationTypeIds"),
                texts(search.getUnits()), statuses(search.getStatuses()),
                !Boolean.FALSE.equals(search.getIncludeWithoutLot()), Boolean.TRUE.equals(search.getIncludeZero()),
                pageable(pageable)
        );
        mdCatalog.enrichWithReferences(context, page.getContent(), references);
        return page;
    }

    @Transactional(readOnly = true)
    public ItemLocationViewDTO getById(RequestContext context, Long id) {
        ItemLocationSearch search = ItemLocationSearch.builder()
                .ids(Set.of(id))
                .includeWithoutLot(true)
                .includeZero(true)
                .build();
        return search(context, search, PageRequest.of(0, 1)).stream().findFirst()
                .orElseThrow(() -> new EntityNotFoundException(ItemLocation.class, id));
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: caller projection danh mục cũ, giữ để đối chiếu.
    public Page<ItemLocationHistoryViewDTO> searchHistory(
            RequestContext context,
            ItemLocationHistorySearch input,
            Pageable pageable
    ) {
        ItemLocationHistorySearch search = input != null ? input : new ItemLocationHistorySearch();
        Instant transDateFrom = search.getTransDateFrom();
        Instant transDateTo = search.getTransDateTo();
        Boolean cancelled = search.getCancelled();

        return itemLocationHistoryRepo.searchView(
                context.getCompanyId(), text(search.getKeyword()),
                ids(search.getIds()), ids(search.getItemLocationIds()), ids(search.getSiteIds()),
                ids(search.getWarehouseIds()), ids(search.getLocationIds()), ids(search.getItemIds()),
                ids(search.getLotIds()), ids(search.getInvHeaderIds()), ids(search.getInvTransactionIds()),
                texts(search.getSiteCodes()), texts(search.getWarehouseCodes()), texts(search.getLocationCodes()),
                texts(search.getItemCodes()), texts(search.getLotCodes()), texts(search.getTransTypes()),
                texts(search.getCommands()), texts(search.getActions()),
                transDateFrom != null, transDateFrom != null ? transDateFrom : Instant.EPOCH,
                transDateTo != null, transDateTo != null ? transDateTo : Instant.EPOCH,
                cancelled != null, cancelled != null ? cancelled : Boolean.FALSE,
                statuses(search.getStatuses()), pageable(pageable)
        ).map(ItemLocationHistoryViewDTO::from);
    }
     */
    public Page<ItemLocationHistoryViewDTO> searchHistory(
            RequestContext context,
            ItemLocationHistorySearch input,
            Pageable pageable
    ) {
        ItemLocationHistorySearch search = input != null ? input : new ItemLocationHistorySearch();
        Instant transDateFrom = search.getTransDateFrom();
        Instant transDateTo = search.getTransDateTo();
        Boolean cancelled = search.getCancelled();

        CatalogReferences references = mdCatalog.references(context,
                itemLocationHistoryRepo.findCatalogDimensions(context.getCompanyId(), ids(search.getIds()), ids(search.getSiteIds()),
                        ids(search.getWarehouseIds()), ids(search.getLocationIds()), ids(search.getItemIds()), statuses(search.getStatuses())));
        Map<String, Set<Long>> filters = catalogFilters(references, text(search.getKeyword()),
                texts(search.getSiteCodes()), texts(search.getWarehouseCodes()), texts(search.getLocationCodes()),
                texts(search.getItemCodes()), Set.of("#"), true);
        Page<ItemLocationHistoryViewDTO> page = itemLocationHistoryRepo.searchView(
                context.getCompanyId(), text(search.getKeyword()),
                filters.get("keywordItemIds"), filters.get("keywordSiteIds"),
                filters.get("keywordWarehouseIds"), filters.get("keywordLocationIds"),
                ids(search.getIds()), ids(search.getItemLocationIds()), intersect(ids(search.getSiteIds()), filters.get("siteIds")),
                intersect(ids(search.getWarehouseIds()), filters.get("warehouseIds")), intersect(ids(search.getLocationIds()), filters.get("locationIds")), intersect(ids(search.getItemIds()), filters.get("itemIds")),
                ids(search.getLotIds()), ids(search.getInvHeaderIds()), ids(search.getInvTransactionIds()),
                texts(search.getLotCodes()), texts(search.getTransTypes()),
                texts(search.getCommands()), texts(search.getActions()),
                transDateFrom != null, transDateFrom != null ? transDateFrom : Instant.EPOCH,
                transDateTo != null, transDateTo != null ? transDateTo : Instant.EPOCH,
                cancelled != null, cancelled != null ? cancelled : Boolean.FALSE,
                statuses(search.getStatuses()), pageable(pageable)
        );
        mdCatalog.enrichWithReferences(context, page.getContent(), references);
        return page;
    }

    @Transactional(readOnly = true)
    public ItemLocationHistoryViewDTO getHistoryById(RequestContext context, Long id) {
        ItemLocationHistorySearch search = ItemLocationHistorySearch.builder()
                .ids(Set.of(id))
                .build();

        return searchHistory(context, search, PageRequest.of(0, 1)).stream().findFirst()
                .orElseThrow(() -> new EntityNotFoundException(ItemLocationHistory.class, id));
    }

    @Transactional(readOnly = true)
    public Page<ItemLocationHistoryViewDTO> getHistories(
            RequestContext context,
            Long itemLocationId,
            Pageable pageable
    ) {
        // Kiểm tra tenant trước để không biến một ID của tenant khác thành bộ lọc hợp lệ.
        getById(context, itemLocationId);
        return searchHistory(
                context,
                ItemLocationHistorySearch.builder()
                        .itemLocationIds(Set.of(itemLocationId))
                        .build(),
                pageable
        );
    }

    private Pageable pageable(Pageable pageable) {
        return pageable != null ? pageable : PageRequest.of(0, 20);
    }

    private String text(String value) {
        return value == null ? "" : value.trim();
    }

    private Set<Long> ids(Set<Long> values) {
        return values == null || values.isEmpty() ? Set.of(-1L) : values;
    }

    private Set<Integer> statuses(Set<Integer> values) {
        return values == null || values.isEmpty() ? Set.of(-1) : values;
    }

    private Set<String> texts(Set<String> values) {
        return values == null || values.isEmpty() ? Set.of("#") : values;
    }

    private Map<String, Set<Long>> catalogFilters(CatalogReferences references, String keyword,
            Set<String> siteCodes, Set<String> warehouseCodes, Set<String> locationCodes,
            Set<String> itemCodes, Set<String> locationTypes, boolean history) {
        Map<String, Set<Long>> result = new HashMap<>();
        for (String name : Set.of("item", "site", "warehouse", "location")) {
            result.put(name + "Ids", new HashSet<>());
            result.put("keyword" + Character.toUpperCase(name.charAt(0)) + name.substring(1) + "Ids", new HashSet<>());
        }
        result.put("locationTypeIds", new HashSet<>());
        for (ItemDTO item : references.getItems().values()) {
            if ((item.getCode() != null && itemCodes.contains(item.getCode()))) result.get("itemIds").add(item.getId());
            if (matches(keyword, item.getCode(), item.getSku(), item.getName())) result.get("keywordItemIds").add(item.getId());
        }
        for (SiteDTO site : references.getSites().values()) {
            if ((site.getCode() != null && siteCodes.contains(site.getCode()))) result.get("siteIds").add(site.getId());
            if (matches(keyword, site.getCode(), history ? null : site.getName())) result.get("keywordSiteIds").add(site.getId());
        }
        for (WarehouseDTO warehouse : references.getWarehouses().values()) {
            if ((warehouse.getCode() != null && warehouseCodes.contains(warehouse.getCode()))) result.get("warehouseIds").add(warehouse.getId());
            if (matches(keyword, warehouse.getCode(), history ? null : warehouse.getName())) result.get("keywordWarehouseIds").add(warehouse.getId());
        }
        for (WarehouseLocationDTO location : references.getLocations().values()) {
            if ((location.getCode() != null && locationCodes.contains(location.getCode())) || location.getPathCode() != null && locationCodes.contains(location.getPathCode())) result.get("locationIds").add(location.getId());
            if (location.getType() != null && locationTypes.contains(location.getType())) result.get("locationTypeIds").add(location.getId());
            if (matches(keyword, location.getCode(), location.getPathCode(), history ? null : location.getName())) result.get("keywordLocationIds").add(location.getId());
        }
        if (itemCodes.contains("#")) result.put("itemIds", Set.of(-1L));
        if (siteCodes.contains("#")) result.put("siteIds", Set.of(-1L));
        if (warehouseCodes.contains("#")) result.put("warehouseIds", Set.of(-1L));
        if (locationCodes.contains("#")) result.put("locationIds", Set.of(-1L));
        result.replaceAll((name, values) -> values.isEmpty() ? Set.of(-2L) : values);
        return result;
    }

    private boolean matches(String keyword, String... values) {
        for (String value : values) {
            if (mdCatalog.sqlContains(Objects.toString(value, ""), keyword)) return true;
        }
        return false;
    }

    private Set<Long> intersect(Set<Long> ids, Set<Long> selected) {
        if (ids.contains(-1L)) return selected;
        if (selected.contains(-1L)) return ids;
        Set<Long> result = new HashSet<>(ids);
        result.retainAll(selected);
        return result.isEmpty() ? Set.of(-2L) : result;
    }
}
