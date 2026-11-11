package com.xdp.inv.service;

import com.xdp.inv.model.ItemSite;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemSiteService {

    final ConfigService configService;
    final ItemSiteRepo itemSiteRepo;
    final MdInventoryCatalog mdInventoryCatalog;

    @Transactional(readOnly = true)
    public Map<String, ItemSiteDTO> getItemSiteDTOByMap(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> itemCodes
    ) {
        return getBaseItemSiteDTOByMap(context, siteCodes, itemCodes);
    }

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    private Map<String, ItemSiteDTO> getBaseItemSiteDTOByMap(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> itemCodes
    ) {
        Set<String> defaultValues = Set.of("#");

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);

        siteCodes = isCompany || ObjectUtils.isEmpty(siteCodes) ? defaultValues : siteCodes;
        itemCodes = ObjectUtils.isEmpty(itemCodes) ? defaultValues : itemCodes;

        // Neu tra ve Stream, phai try-with-resources
        try (Stream<ItemSiteDTO> stream = itemSiteRepo.getItemSiteDTOsBy(
                context.getCompanyId(),
                siteCodes,
                itemCodes,
                Set.of(-1L),
                Set.of(-1L),
                Set.of(-1L),
                Set.of(-1L)
        )) {
            return stream
                    .filter(Objects::nonNull)
                    .collect(Collectors.toMap(
                            dto -> buildKey(isCompany, dto),
                            Function.identity(),
                            (existing, replacement) -> {
                                log.warn("---> getBaseItemSiteDTOByMap() ---> Duplicate key detected for: {}", replacement);
                                return replacement;
                            }
                    ));
        }
    }
     */
    private Map<String, ItemSiteDTO> getBaseItemSiteDTOByMap(
            RequestContext context, Set<String> siteCodes, Set<String> itemCodes) {
        boolean company = configService.isCompany(context);
        List<ItemSiteDTO> rows = findCatalogRows(context,
                company || ObjectUtils.isEmpty(siteCodes) ? WILDCARD_STRING : siteCodes,
                ObjectUtils.isEmpty(itemCodes) ? WILDCARD_STRING : itemCodes,
                Set.of(-1L), Set.of(-1L), Set.of(-1L), Set.of(-1L));
        return rows.stream().collect(Collectors.toMap(dto -> buildKey(company, dto), Function.identity(),
                (existing, replacement) -> replacement));
    }

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    public Map<String, ItemSite> loadItemSiteMap(
            Long cid,
            Set<String> itemCodes,
            Set<String> siteCodes,
            boolean isCompany
    ) {
        siteCodes = isCompany || ObjectUtils.isEmpty(siteCodes) ? Set.of("#") : siteCodes;

        try (Stream<ItemSite> s =
                     itemSiteRepo.getItemSitesBy(cid, siteCodes, itemCodes)) {

            return s.collect(Collectors.toMap(
                    i -> buildKey(isCompany, i.getItemId(), i.getSiteId()),
                    Function.identity(),
                    (a, b) -> a
            ));
        }
    }
     */
    public Map<String, ItemSite> loadItemSiteMap(
            Long cid, Set<String> itemCodes, Set<String> siteCodes, boolean isCompany) {
        RequestContext context = RequestContext.of(cid, "system");
        if (ObjectUtils.isEmpty(itemCodes)) {
            return Map.of();
        }
        Set<Long> itemIds = mdInventoryCatalog.itemsByCodes(context, itemCodes).values().stream()
                .map(ItemDTO::getId).collect(Collectors.toSet());
        boolean filterSites = !isCompany && !ObjectUtils.isEmpty(siteCodes) && !siteCodes.contains("#");
        Set<Long> siteIds = filterSites ? mdInventoryCatalog.sitesByCodes(context, siteCodes).values().stream()
                .map(SiteDTO::getId).collect(Collectors.toSet()) : Set.of(-1L);
        if (itemIds.isEmpty() || filterSites && siteIds.isEmpty()) {
            return Map.of();
        }
        try (Stream<ItemSite> rows = itemSiteRepo.streamByCatalogIds(cid, filterSites, siteIds, true, itemIds)) {
            return rows.collect(Collectors.toMap(stock -> buildKey(isCompany, stock.getItemId(), stock.getSiteId()),
                    Function.identity(), (first, replacement) -> first));
        }
    }

    public Map<String, ItemSite> loadItemSiteMapByIds(
            Long cid,
            Set<Long> itemIds,
            Set<Long> siteIds,
            boolean isCompany
    ) {
        // Phiếu vẫn mang site thực của kho, nhưng tồn giá COMPANY chỉ được đọc từ site_id=0.
        // Không truyền siteIds của phiếu xuống query rồi hiểu nhầm map rỗng là chưa có tồn nguồn.
        Set<Long> findSiteIds = isCompany ? Set.of(0L) : siteIds;
        try (Stream<ItemSite> stream = itemSiteRepo.findByCompanyIdAndItemIdInAndSiteIdIn(
                cid, itemIds, findSiteIds)) {
            return stream.collect(Collectors.toMap(
                    itemSite -> buildKey(isCompany, itemSite.getItemId(), itemSite.getSiteId()),
                    Function.identity(),
                    (oldValue, newValue) -> oldValue
            ));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, ItemSiteDTO> getItemSiteDTOByIdsMap(
            RequestContext context,
            Set<Long> siteIds, Set<Long> itemIds
    ) {
        boolean isCompany = configService.isCompany(context);
        Set<Long> findSiteIds = isCompany ? Set.of(0L) : siteIds;
        try (Stream<ItemSite> stream = itemSiteRepo.findByCompanyIdAndItemIdInAndSiteIdIn(
                context.getCompanyId(), itemIds, findSiteIds)) {
            return stream.map(entity -> MapperUtils.copy(entity, new ItemSiteDTO()))
                    .collect(Collectors.toMap(
                            dto -> buildKey(isCompany, dto),
                            Function.identity(),
                            (oldValue, newValue) -> oldValue
                    ));
        }
    }

    private String buildKey(boolean isCompany, ItemSiteDTO dto) {
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), 0L)
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemId(), dto.getSiteId());
    }

    public String buildKey(boolean isCompany, Long itemId, Long siteId) {
        return isCompany
                ? StringUtils.buildMultiKey(itemId, 0L)
                : StringUtils.buildMultiKey(itemId, siteId);
    }

    private static final Set<String> WILDCARD_STRING = Set.of("#");

    /**
     * Price data source for "nguon du lieu gia": tra ve gia von item_site theo
     * companyId (tu header) + itemIds (+ siteIds neu config_type = SITE).
     */
    @Transactional(readOnly = true)
    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    public List<ItemSiteDTO> getItemSiteByContext(RequestContext context, Map<String, Object> data) {
        Set<Long> itemIds = wildcardIfEmpty(extractLongFilter(data, "itemIds"));
        Set<Long> siteIds = wildcardIfEmpty(extractLongFilter(data, "siteIds"));

        Set<Long> goodsGroupIds = wildcardIfEmpty(extractLongFilter(data, "goodsGroupIds"));
        Set<Long> goodsTypeIds = wildcardIfEmpty(extractLongFilter(data, "goodsTypeIds"));

        boolean isCompany = configService.isCompany(context);
        siteIds = isCompany ? Set.of(-1L) : wildcardIfEmpty(siteIds);

        try (Stream<ItemSiteDTO> stream = itemSiteRepo.getItemSiteDTOsBy(
                context.getCompanyId(),
                WILDCARD_STRING,
                WILDCARD_STRING,
                siteIds,
                itemIds,
                goodsGroupIds,
                goodsTypeIds)) {

            return stream.filter(Objects::nonNull).toList();
        }
    }
     */
    public List<ItemSiteDTO> getItemSiteByContext(RequestContext context, Map<String, Object> data) {
        Set<Long> sites = configService.isCompany(context) ? Set.of(-1L)
                : wildcardIfEmpty(extractLongFilter(data, "siteIds"));
        return findCatalogRows(context, WILDCARD_STRING, WILDCARD_STRING, sites,
                wildcardIfEmpty(extractLongFilter(data, "itemIds")),
                wildcardIfEmpty(extractLongFilter(data, "goodsGroupIds")),
                wildcardIfEmpty(extractLongFilter(data, "goodsTypeIds")));
    }

    /**
     * Tra ve toan bo item_site cua company (khong filter theo item), ap dung
     * cung logic COMPANY/SITE config như getItemSiteByContext.
     */
    @Transactional(readOnly = true)
    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    public List<ItemSiteDTO> listAll(RequestContext context) {
        boolean isCompany = configService.isCompany(context);
        Set<Long> wildcardLong = Set.of(-1L);
        Set<Long> siteIds = isCompany ? Set.of(0L) : wildcardLong;

        try (Stream<ItemSiteDTO> stream = itemSiteRepo.getItemSiteDTOsBy(
                context.getCompanyId(), WILDCARD_STRING, WILDCARD_STRING, siteIds, wildcardLong, wildcardLong, wildcardLong)) {
            return stream.filter(Objects::nonNull).collect(Collectors.toList());
        }
    }
     */
    public List<ItemSiteDTO> listAll(RequestContext context) {
        Set<Long> sites = configService.isCompany(context) ? Set.of(0L) : Set.of(-1L);
        return findCatalogRows(context, WILDCARD_STRING, WILDCARD_STRING, sites,
                Set.of(-1L), Set.of(-1L), Set.of(-1L));
    }

    /**
     * ItemSiteDTO day du, loai trung theo siteCode (giu ban ghi dau tien cho moi siteCode).
     */
    @Transactional(readOnly = true)
    public List<ItemSiteDTO> listSiteCodes(RequestContext context) {
        return distinctBy(listAll(context), ItemSiteDTO::getSiteCode);
    }

    /**
     * ItemSiteDTO day du, loai trung theo itemCode (giu ban ghi dau tien cho moi itemCode).
     */
    @Transactional(readOnly = true)
    public List<ItemSiteDTO> listItemCodes(RequestContext context) {
        return distinctBy(listAll(context), ItemSiteDTO::getItemCode);
    }

    private List<ItemSiteDTO> distinctBy(List<ItemSiteDTO> items, Function<ItemSiteDTO, String> keyFn) {
        // Collectors.toMap khong cho phep key null; site/item co the khong join duoc (site_id = 0)
        Map<String, ItemSiteDTO> distinct = new LinkedHashMap<>();
        for (ItemSiteDTO item : items) {
            distinct.putIfAbsent(Objects.toString(keyFn.apply(item), ""), item);
        }
        return new ArrayList<>(distinct.values());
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
        return ObjectUtils.isEmpty(ids) ? Set.of(-1L) : ids;
    }

    private Set<Long> extractLongFilter(Map<String, Object> data, String key) {
        if (data == null || !data.containsKey(key)) {
            return Collections.emptySet();
        }
        return toLongSet(data.get(key));
    }


    /** Query không phân trang: lọc nhóm/loại sau khi nạp metadata batch, trước khi trả dữ liệu. */
    private List<ItemSiteDTO> findCatalogRows(
            RequestContext context, Set<String> siteCodes, Set<String> itemCodes,
            Set<Long> siteIds, Set<Long> itemIds, Set<Long> goodsGroupIds, Set<Long> goodsTypeIds) {
        Map<Long, SiteDTO> resolvedSites = siteCodes.contains("#") ? null
                : mdInventoryCatalog.sitesByCodes(context, siteCodes).values().stream()
                        .collect(Collectors.toMap(SiteDTO::getId, Function.identity()));
        Map<Long, ItemDTO> resolvedItems = itemCodes.contains("#") ? null
                : mdInventoryCatalog.itemsByCodes(context, itemCodes).values().stream()
                        .collect(Collectors.toMap(ItemDTO::getId, Function.identity()));
        Set<Long> selectedSites = resolvedSites == null ? null : resolvedSites.keySet();
        Set<Long> selectedItems = resolvedItems == null ? null : resolvedItems.keySet();
        selectedSites = intersectIds(selectedSites, siteIds);
        selectedItems = intersectIds(selectedItems, itemIds);
        // Lookup không có kết quả khác với không gửi filter; không bỏ lọc khi map MD rỗng.
        if (selectedSites != null && selectedSites.isEmpty() || selectedItems != null && selectedItems.isEmpty()) {
            return List.of();
        }
        List<ItemSite> stocks;
        try (Stream<ItemSite> stream = itemSiteRepo.streamByCatalogIds(context.getCompanyId(),
                selectedSites != null, selectedSites == null ? Set.of(-1L) : selectedSites,
                selectedItems != null, selectedItems == null ? Set.of(-1L) : selectedItems)) {
            stocks = stream.toList();
        }
        Set<Long> resultItems = stocks.stream().map(ItemSite::getItemId).collect(Collectors.toSet());
        Set<Long> resultSites = stocks.stream().map(ItemSite::getSiteId)
                .filter(id -> id != null && id > 0).collect(Collectors.toSet());
        // Nếu đã resolve theo mã thì tái sử dụng chính snapshot MD đó, không gọi lại cùng tập ID.
        Map<Long, ItemDTO> items = resolvedItems == null
                ? mdInventoryCatalog.itemsByIds(context, resultItems) : resolvedItems;
        Map<Long, SiteDTO> sites = resolvedSites == null
                ? mdInventoryCatalog.sitesByIds(context, resultSites) : resolvedSites;
        List<ItemSiteDTO> result = new ArrayList<>();
        for (ItemSite stock : stocks) {
            ItemDTO item = items.get(stock.getItemId());
            if (!goodsGroupIds.contains(-1L) && (item == null || !goodsGroupIds.contains(item.getGoodsGroupId()))
                    || !goodsTypeIds.contains(-1L) && (item == null || !goodsTypeIds.contains(item.getGoodsTypeId()))) {
                continue;
            }
            ItemSiteDTO dto = MapperUtils.copy(stock, new ItemSiteDTO());
            SiteDTO site = sites.get(stock.getSiteId());
            dto.setSiteCode(site == null ? null : site.getCode());
            dto.setItemCode(item == null ? null : item.getCode());
            dto.setItemName(item == null ? null : item.getName());
            dto.setGoodsGroupId(item == null ? null : item.getGoodsGroupId());
            dto.setGoodsTypeId(item == null ? null : item.getGoodsTypeId());
            result.add(dto);
        }
        return result;
    }

    /** Null biểu diễn không lọc; tập rỗng biểu diễn không có ứng viên phù hợp. */
    private Set<Long> intersectIds(Set<Long> resolved, Set<Long> requested) {
        if (requested.contains(-1L)) {
            return resolved;
        }
        Set<Long> result = new HashSet<>(requested);
        if (resolved != null) {
            result.retainAll(resolved);
        }
        return result;
    }
}
