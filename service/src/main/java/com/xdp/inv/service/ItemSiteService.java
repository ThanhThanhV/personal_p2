package com.xdp.inv.service;

import com.xdp.inv.model.ItemSite;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ItemSiteService {

    final ConfigService configService;
    final ItemSiteRepo itemSiteRepo;

    @Transactional(readOnly = true)
    public Map<String, ItemSiteDTO> getItemSiteDTOByMap(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> itemCodes
    ) {
        return getBaseItemSiteDTOByMap(context, siteCodes, itemCodes);
    }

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

    /**
     * Tra ve toan bo item_site cua company (khong filter theo item), ap dung
     * cung logic COMPANY/SITE config như getItemSiteByContext.
     */
    @Transactional(readOnly = true)
    public List<ItemSiteDTO> listAll(RequestContext context) {
        boolean isCompany = configService.isCompany(context);
        Set<Long> wildcardLong = Set.of(-1L);
        Set<Long> siteIds = isCompany ? Set.of(0L) : wildcardLong;

        try (Stream<ItemSiteDTO> stream = itemSiteRepo.getItemSiteDTOsBy(
                context.getCompanyId(), WILDCARD_STRING, WILDCARD_STRING, siteIds, wildcardLong, wildcardLong, wildcardLong)) {
            return stream.filter(Objects::nonNull).collect(Collectors.toList());
        }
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

}
