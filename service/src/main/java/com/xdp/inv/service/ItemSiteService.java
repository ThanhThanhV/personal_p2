package com.xdp.inv.service;

import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.utils.StringUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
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

    final ItemSiteRepo itemSiteRepo;
    // private final ItemSiteCustomRepo itemSiteCustomRepo;
    // private final TenantManager tenantManager;

    @Transactional(readOnly = true)
    public Map<String, ItemSiteDTO> getItemSiteDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> itemIds
    ) {
        return getBaseItemSiteDTOByMap(context, siteIds, itemIds);
    }

    @Transactional(readOnly = true)
    public Map<String, ItemSiteDTO> getItemSiteDTOByMap(
            RequestContext context,
            Set<Long> itemIds
    ) {
        return getBaseItemSiteDTOByMap(context, Set.of(-1L), itemIds);
    }

    private Map<String, ItemSiteDTO> getBaseItemSiteDTOByMap(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> itemIds
    ) {
        Set<Long> defaultValues = Set.of(-1L);

        siteIds = ObjectUtils.isEmpty(siteIds) ? defaultValues : siteIds;
        itemIds = ObjectUtils.isEmpty(itemIds) ? defaultValues : itemIds;

        // Neu tra ve Stream, phai try-with-resources
        try (Stream<ItemSiteDTO> stream = itemSiteRepo.getItemSiteDTOsBy(
                context.getCompanyId(),
                siteIds,
                itemIds
        )) {
            return stream
                    .filter(Objects::nonNull)
                    .collect(Collectors.toMap(
                            is -> StringUtils.buildMultiKey(is.getUnit(), is.getItemId(), is.getSiteId()),
                            Function.identity(),
                            (existing, replacement) -> replacement
                    ));
        } catch (Exception ex) {
            log.error("---> Error fetching ItemSiteDTOs for companyId={}, siteIds={}, itemIds={}",
                    context.getCompanyId(), siteIds, itemIds, ex);
            return Collections.emptyMap();
        }
    }

}