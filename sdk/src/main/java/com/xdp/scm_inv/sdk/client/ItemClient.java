/**
package com.xdp.scm_inv.sdk.client;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.api.SharedItemAPI;
import com.xdp.scm_inv.sdk.cache.AnnotationCacheService;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Item cache client using annotation-based auto-discovery
 * <p>
 * Indexes are automatically discovered from @CacheIndex annotations in ItemDTO:
 * - "code" index (priority 10)
 * - "sku" index (priority 5)
 *
 * @deprecated Legacy cache client scheduled for phased removal. Use the corresponding
 * Inventory service for local reads or {@link SharedItemAPI} for remote calls.
 * /
@Slf4j
@Service
@RequiredArgsConstructor
@Deprecated(since = "2026-10", forRemoval = true)
public class ItemClient extends AnnotationCacheService<Long, ItemDTO> {

    @Autowired
    private SharedItemAPI sharedItemAPI;

    @Override
    public String getPrefix() {
        return "scm:inventory:item";
    }

    @Override
    protected Class<ItemDTO> getDtoClass() {
        return ItemDTO.class;
    }

    @Override
    protected List<ItemDTO> fetchByIds(RequestContext context, Set<Long> ids) {
        return sharedItemAPI.getByIds(context, ids);
    }

    @Override
    protected List<ItemDTO> fetchByIndex(RequestContext context, String indexName, Set<?> keys) {
        // Cast to appropriate type based on index name
        @SuppressWarnings("unchecked")
        Set<String> stringKeys = (Set<String>) keys;
        return switch (indexName) {
            case "code" -> sharedItemAPI.findByCodes(context, stringKeys);
            default -> throw new IllegalArgumentException("Unknown index: " + indexName);
        };
    }


    /**
     * Get items by code(s)
     * /
    public List<ItemDTO> getByCode(RequestContext context, Set<String> codes) {
        return getByIndex(context, "code", codes);
    }

    public List<ItemDTO> getByCode(RequestContext context, String... codes) {
        return getByIndex(context, "code", codes);
    }


    /**
     * Get as map by codes
     * /
    public Map<String, ItemDTO> getMapByCodes(RequestContext context, Set<String> codes) {
        return getMapByIndex(context, "code", codes);
    }

}
*/
