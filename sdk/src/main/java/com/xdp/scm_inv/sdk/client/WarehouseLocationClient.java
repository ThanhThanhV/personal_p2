/**
package com.xdp.scm_inv.sdk.client;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.api.SharedWarehouseLocationAPI;
import com.xdp.scm_inv.sdk.cache.AnnotationCacheService;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Warehouse location cache client using annotation-based auto-discovery
 * <p>
 * Indexes are automatically discovered from @CacheIndex annotations in WarehouseLocationDTO:
 * - "code" index (priority 10)
 *
 * @deprecated Legacy cache client scheduled for phased removal. Use the corresponding
 * Inventory service for local reads or {@link SharedWarehouseLocationAPI} for remote calls.
 * /
@Slf4j
@Service
@RequiredArgsConstructor
@Deprecated(since = "2026-10", forRemoval = true)
public class WarehouseLocationClient extends AnnotationCacheService<Long, WarehouseLocationDTO> {

    @Autowired
    private SharedWarehouseLocationAPI sharedWarehouseLocationAPI;

    @Override
    public String getPrefix() {
        return "scm:inventory:warehouse_location";
    }

    @Override
    protected Class<WarehouseLocationDTO> getDtoClass() {
        return WarehouseLocationDTO.class;
    }

    @Override
    protected List<WarehouseLocationDTO> fetchByIds(RequestContext context, Set<Long> ids) {
        return sharedWarehouseLocationAPI.getByIds(context, ids);
    }

    @Override
    protected List<WarehouseLocationDTO> fetchByIndex(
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
            case "code" -> sharedWarehouseLocationAPI.getByCodes(context, stringKeys);
            default -> throw new IllegalArgumentException("---> Unknown index: " + indexName);
        };
    }

    public List<WarehouseLocationDTO> getByCode(RequestContext context, Set<String> codes) {
        return getByIndex(context, "code", codes);
    }

    public List<WarehouseLocationDTO> getByCode(RequestContext context, String... codes) {
        return getByIndex(context, "code", codes);
    }

    public Map<String, WarehouseLocationDTO> getMapByCodes(
            RequestContext context,
            Set<String> codes
    ) {
        return getMapByIndex(context, "code", codes);
    }
}
*/
