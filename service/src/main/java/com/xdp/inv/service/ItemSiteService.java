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
            log.error("---> Error fetching ItemSiteDTOs for companyId={}, siteCodes={}, itemCodes={}",
                    context.getCompanyId(), siteCodes, itemCodes, ex);
            return Collections.emptyMap();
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
                    i -> buildKey(isCompany, i.getItemCode(), i.getSiteCode()),
                    Function.identity(),
                    (a, b) -> a
            ));
        }
    }

    private String buildKey(boolean isCompany, ItemSiteDTO dto) {
        return isCompany
                ? StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode(), "COMPANY")
                : StringUtils.buildMultiKey(dto.getUnit(), dto.getItemCode(), dto.getSiteCode());
    }

    public String buildKey(boolean isCompany, String itemCode, String siteCode) {
        return isCompany
                ? StringUtils.buildMultiKey(itemCode, "COMPANY")
                : StringUtils.buildMultiKey(itemCode, siteCode);
    }

    public String buildKey(boolean isCompany, Long itemId, Long siteId) {
        return isCompany
                ? StringUtils.buildMultiKey(itemId, 0L)
                : StringUtils.buildMultiKey(itemId, siteId);
    }

    /**
     * Price data source for "nguon du lieu gia": tra ve gia von item_site theo
     * companyId (tu header) + itemCodes (+ siteCodes neu config_type = SITE).
     */
    @Transactional(readOnly = true)
    public List<ItemSiteDTO> getItemSiteByContext(RequestContext context, Map<String, Object> data) {
        if (data == null || data.isEmpty()) {
            throw new BusinessException("itemCodes must not be null or empty");
        }

        Set<String> itemCodes = toStringSet(data.get("itemCodes"));
        if (itemCodes.isEmpty()) {
            throw new BusinessException("itemCodes must not be null or empty");
        }

        Set<String> siteCodes = toStringSet(data.get("siteCodes"));
        Set<Long> goodsGroupIds = toLongSet(data.get("goodsGroupIds"), Set.of(-1L));
        Set<Long> goodsTypeIds  = toLongSet(data.get("goodsTypeIds"),  Set.of(-1L));

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);
        siteCodes = isCompany ? Set.of("0") : (ObjectUtils.isEmpty(siteCodes) ? Set.of("#") : siteCodes);

        try (Stream<ItemSiteDTO> stream = itemSiteRepo.getItemSiteDTOsBy(context.getCompanyId(), siteCodes, itemCodes, goodsGroupIds, goodsTypeIds)) {
            return stream.filter(Objects::nonNull).collect(Collectors.toList());
        }
    }

    /**
     * Tra ve toan bo item_site cua company (khong filter theo itemCode), ap dung
     * cung logic COMPANY/SITE config như getItemSiteByContext.
     */
    @Transactional(readOnly = true)
    public List<ItemSiteDTO> listAll(RequestContext context) {
        boolean isCompany = configService.isCompany(context);
        Set<String> siteCodes = isCompany ? Set.of("0") : Set.of("#");
        Set<String> wildcard = Set.of("#");
        Set<Long> wildcardLong = Set.of(-1L);

        try (Stream<ItemSiteDTO> stream = itemSiteRepo.getItemSiteDTOsBy(context.getCompanyId(), siteCodes, wildcard, wildcardLong, wildcardLong)) {
            return stream.filter(Objects::nonNull).collect(Collectors.toList());
        }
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

    private Set<Long> toLongSet(Object raw, Set<Long> defaultValues) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return defaultValues;
        }

        return list.stream()
                .filter(Objects::nonNull)
                .map(v -> v instanceof Number number ? number.longValue() : Long.parseLong(v.toString()))
                .collect(Collectors.toSet());
    }

    /** ItemSiteDTO day du, loai trung theo siteCode (giu ban ghi dau tien cho moi siteCode). */
    @Transactional(readOnly = true)
    public List<ItemSiteDTO> listSiteCodes(RequestContext context) {
        return distinctBy(listAll(context), ItemSiteDTO::getSiteCode);
    }

    /** ItemSiteDTO day du, loai trung theo itemCode (giu ban ghi dau tien cho moi itemCode). */
    @Transactional(readOnly = true)
    public List<ItemSiteDTO> listItemCodes(RequestContext context) {
        return distinctBy(listAll(context), ItemSiteDTO::getItemCode);
    }

    private List<ItemSiteDTO> distinctBy(List<ItemSiteDTO> items, Function<ItemSiteDTO, String> keyFn) {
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