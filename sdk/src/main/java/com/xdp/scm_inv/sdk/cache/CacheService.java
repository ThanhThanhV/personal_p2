package com.xdp.scm_inv.sdk.cache;

import com.xdp.lib.dto.RequestContext;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Core cache service interface with full CRUD operations
 */
public interface CacheService<ID, DTO> {
    
    /**
     * Get cache prefix (Redis key prefix)
     */
    String getPrefix();

    // ============= READ OPERATIONS =============
    
    /**
     * Get single item by ID
     */
    Optional<DTO> getById(RequestContext context, ID id);

    /**
     * Get multiple items by IDs
     */
    List<DTO> getByIds(RequestContext context, Set<ID> ids);

    // ============= WRITE OPERATIONS =============
    
    /**
     * Put items into cache
     */
    List<DTO> putCache(RequestContext context, List<DTO> items);

    // ============= DELETE OPERATIONS =============
    
    /**
     * Remove items by IDs
     */
    void removeCache(RequestContext context, Set<ID> ids);
    
    /**
     * Remove single item by ID
     */
    default void removeCacheById(RequestContext context, ID id) {
        if (id != null) {
            removeCache(context, Set.of(id));
        }
    }
    
    /**
     * Clear all cache for this company
     * WARNING: This will delete ALL cached data!
     */
    void clearCompanyCache(RequestContext context);
    
    /**
     * Clear cache by pattern
     * Example: clearCacheByPattern(ctx, "code:*") to clear all code indexes
     */
    void clearCacheByPattern(RequestContext context, String pattern);
}
