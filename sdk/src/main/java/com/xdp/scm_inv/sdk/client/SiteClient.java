/**
package com.xdp.scm_inv.sdk.client;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.api.SharedSiteAPI;
import com.xdp.scm_inv.sdk.cache.AnnotationCacheService;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Warehouse cache client using annotation-based auto-discovery
 * <p>
 * Indexes are automatically discovered from @CacheIndex annotations in WarehouseDTO:
 * - "code" index (priority 10)
 *
 * @deprecated Legacy cache client scheduled for phased removal. Use the corresponding
 * Inventory service for local reads or {@link SharedSiteAPI} for remote calls.
 * /
@Slf4j
@Service
@RequiredArgsConstructor
@Deprecated(since = "2026-10", forRemoval = true)
public class SiteClient extends AnnotationCacheService<Long, SiteDTO> {

    @Autowired
    private SharedSiteAPI sharedSiteAPI;

    @Override
    public String getPrefix() {
        return "scm:inventory:site";
    }

    @Override
    protected Class<SiteDTO> getDtoClass() {
        return SiteDTO.class;
    }

    @Override
    protected List<SiteDTO> fetchByIds(RequestContext context, Set<Long> ids) {
        return sharedSiteAPI.getByIds(context, ids);
    }

    @Override
    protected List<SiteDTO> fetchByIndex(
            RequestContext context,
            String indexName,
            Set<?> keys
    ) {
        if (keys == null || keys.isEmpty()) {
            return Collections.emptyList();
        }

        @SuppressWarnings("unchecked")
        Set<String> stringKeys = (Set<String>) keys;

        return switch (indexName) {
            case "code" -> sharedSiteAPI.findByCodes(context, stringKeys);
            default -> throw new IllegalArgumentException("---> Unknown index: " + indexName);
        };
    }

    public List<SiteDTO> getByCode(RequestContext context, Set<String> codes) {
        return getByIndex(context, "code", codes);
    }

    public List<SiteDTO> getByCode(RequestContext context, String... codes) {
        return getByIndex(context, "code", codes);
    }

    public Map<String, SiteDTO> getMapByCodes(
            RequestContext context,
            Set<String> codes
    ) {
        return getMapByIndex(context, "code", codes);
    }

}
*/
