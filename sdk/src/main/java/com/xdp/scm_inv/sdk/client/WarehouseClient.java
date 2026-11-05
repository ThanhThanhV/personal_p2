/**
package com.xdp.scm_inv.sdk.client;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.api.SharedWarehouseAPI;
import com.xdp.scm_inv.sdk.cache.AnnotationCacheService;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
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
 * Inventory service for local reads or {@link SharedWarehouseAPI} for remote calls.
 * /
@Slf4j
@Service
@RequiredArgsConstructor
@Deprecated(since = "2026-10", forRemoval = true)
public class WarehouseClient extends AnnotationCacheService<Long, WarehouseDTO> {

    @Autowired
    private SharedWarehouseAPI sharedWarehouseAPI;

    @Override
    public String getPrefix() {
        return "scm:inventory:warehouse:v2";
    }

    @Override
    protected Class<WarehouseDTO> getDtoClass() {
        return WarehouseDTO.class;
    }

    @Override
    protected List<WarehouseDTO> fetchByIds(RequestContext context, Set<Long> ids) {
        return sharedWarehouseAPI.getByIds(context, ids);
    }

    @Override
    protected List<WarehouseDTO> fetchByIndex(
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
            case "code" -> sharedWarehouseAPI.findByCodes(context, stringKeys);
            default -> throw new IllegalArgumentException("---> Unknown index: " + indexName);
        };
    }

    public List<WarehouseDTO> getByCode(RequestContext context, Set<String> codes) {
        return getByIndex(context, "code", codes);
    }

    public List<WarehouseDTO> getByCode(RequestContext context, String... codes) {
        return getByIndex(context, "code", codes);
    }

    public Map<String, WarehouseDTO> getMapByCodes(
            RequestContext context,
            Set<String> codes
    ) {
        return getMapByIndex(context, "code", codes);
    }

}
*/
