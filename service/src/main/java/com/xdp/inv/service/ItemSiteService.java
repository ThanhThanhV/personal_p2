package com.xdp.inv.service;

import com.xdp.inv.model.ItemSite;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.HashMap;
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
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class ItemSiteService {

    final ConfigService configService;
    final ItemSiteRepo itemSiteRepo;

    @Transactional(readOnly = true)
    public Map<String, ItemSiteDTO> getItemSiteDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> itemIds
    ) {
        return getBaseItemSiteDTOByMap(context, siteIds, itemIds);
    }

    private Map<String, ItemSiteDTO> getBaseItemSiteDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> itemIds
    ) {
        Set<Long> defaultValues = Set.of(-1L);

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);

        siteIds = isCompany || ObjectUtils.isEmpty(siteIds) ? defaultValues : siteIds;
        itemIds = ObjectUtils.isEmpty(itemIds) ? defaultValues : itemIds;

        // Neu tra ve Stream, phai try-with-resources
        try (Stream<ItemSiteDTO> stream = itemSiteRepo.getItemSiteDTOsBy(
                context.getCompanyId(),
                siteIds,
                itemIds,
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
        } catch (Exception ex) {
            log.error("---> Error fetching ItemSiteDTOs for companyId={}, siteIds={}, itemIds={}",
                    context.getCompanyId(), siteIds, itemIds, ex);
            return Collections.emptyMap();
        }
    }

    public Map<String, ItemSite> loadItemSiteMap(
            Long cid,
            Set<Long> itemIds,
            Set<Long> siteIds,
            boolean isCompany
    ) {
        siteIds = isCompany || ObjectUtils.isEmpty(siteIds) ? Set.of(-1L) : siteIds;

        try (Stream<ItemSite> s =
                     itemSiteRepo.getItemSitesBy(cid, siteIds, itemIds)) {

            return s.collect(Collectors.toMap(
                    i -> buildKey(isCompany, i.getItemId(), i.getSiteId()),
                    Function.identity(),
                    (a, b) -> a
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

    /** Cac filter dang list duoc ho tro trong "data" cua context request. */
    private static final Set<String> SUPPORTED_LIST_FILTERS = Set.of("itemIds", "siteIds", "goodsGroupIds", "goodsTypeIds");

    /**
     * Price data source for "nguon du lieu gia": tra ve gia von item_site theo
     * companyId (tu header) + itemIds (+ siteIds neu config_type = SITE).
     */
    @Transactional(readOnly = true)
    public List<ItemSiteDTO> getItemSiteByContext(RequestContext context, Map<String, Object> data) {
        if (data == null || data.isEmpty()) {
            throw new BusinessException("itemIds must not be null or empty");
        }

        Map<String, Set<Long>> filters = extractListFilters(data);

        Set<Long> itemIds = filters.getOrDefault("itemIds", Collections.emptySet());
        if (itemIds.isEmpty()) {
            throw new BusinessException("itemIds must not be null or empty");
        }

        Set<Long> siteIds      = filters.getOrDefault("siteIds",      Collections.emptySet());
        Set<Long> goodsGroupIds = filters.getOrDefault("goodsGroupIds", Set.of(-1L));
        Set<Long> goodsTypeIds  = filters.getOrDefault("goodsTypeIds",  Set.of(-1L));

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);
        siteIds = isCompany ? Set.of(0L) : (ObjectUtils.isEmpty(siteIds) ? Set.of(-1L) : siteIds);

        try (Stream<ItemSiteDTO> stream = itemSiteRepo.getItemSiteDTOsBy(context.getCompanyId(), siteIds, itemIds, goodsGroupIds, goodsTypeIds)) {
            return stream.filter(Objects::nonNull).collect(Collectors.toList());
        }
    }

    /**
     * Tra ve toan bo item_site cua company (khong filter theo itemId), ap dung
     * cung logic COMPANY/SITE config nhu getItemSiteByContext.
     */
    @Transactional(readOnly = true)
    public List<ItemSiteDTO> listAll(RequestContext context) {
        boolean isCompany = configService.isCompany(context);
        Set<Long> siteIds = isCompany ? Set.of(0L) : Set.of(-1L);
        Set<Long> wildcard = Set.of(-1L);

        try (Stream<ItemSiteDTO> stream = itemSiteRepo.getItemSiteDTOsBy(context.getCompanyId(), siteIds, wildcard, wildcard, wildcard)) {
            return stream.filter(Objects::nonNull).collect(Collectors.toList());
        }
    }

    /** ItemSiteDTO day du, loai trung theo siteId (giu ban ghi dau tien cho moi siteId). */
    @Transactional(readOnly = true)
    public List<ItemSiteDTO> listSiteIds(RequestContext context) {
        return distinctBy(listAll(context), ItemSiteDTO::getSiteId);
    }

    /** ItemSiteDTO day du, loai trung theo itemId (giu ban ghi dau tien cho moi itemId). */
    @Transactional(readOnly = true)
    public List<ItemSiteDTO> listItemIds(RequestContext context) {
        return distinctBy(listAll(context), ItemSiteDTO::getItemId);
    }

    private List<ItemSiteDTO> distinctBy(List<ItemSiteDTO> items, Function<ItemSiteDTO, Long> keyFn) {
        return items.stream()
                .collect(Collectors.toMap(keyFn, Function.identity(), (existing, replacement) -> existing, LinkedHashMap::new))
                .values()
                .stream()
                .collect(Collectors.toList());
    }

    /** Trich cac filter dang list (itemIds, siteIds, ...) tu "data" cua context request. */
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

}