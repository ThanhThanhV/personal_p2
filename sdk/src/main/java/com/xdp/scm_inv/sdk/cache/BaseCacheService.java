package com.xdp.scm_inv.sdk.cache;

import com.xdp.cache.service.XdpBucketCache;
import com.xdp.lib.dto.RequestContext;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
public abstract class BaseCacheService<ID, DTO extends CacheId<ID>> implements CacheService<ID, DTO> {

    @Autowired
    protected RedissonClient redissonClient;

    public abstract String getPrefix();

    private volatile XdpBucketCache<ID, DTO> cache;

    protected abstract List<DTO> fetchByIds(RequestContext requestContext, Set<ID> ids);

    /**
     * Put items into cache - automatically handles both ID and Code caching
     */
    public List<DTO> putCache(RequestContext requestContext, List<DTO> items) {
        if (items == null || items.isEmpty()) {
            return new ArrayList<>();
        }
        items.forEach(item -> {
            if (item != null) {
                // Always cache by ID
                getCache().put(requestContext, item.getId(), item);
            }
        });
        return items;
    }

    public Map<ID, DTO> putMapCache(RequestContext requestContext, List<DTO> items) {
        if (items == null || items.isEmpty()) {
            return new ConcurrentHashMap<>();
        }
        Map<ID, DTO> results = new ConcurrentHashMap<>();
        items.forEach(item -> {
            if (item != null) {
                // Always cache by ID
                getCache().put(requestContext, item.getId(), item);
                results.put(item.getId(), item);
            }
        });
        return results;
    }

    public List<DTO> putCache(RequestContext requestContext, DTO... items) {
        return putCache(requestContext, Arrays.asList(items));
    }

    public List<DTO> getByIds(RequestContext requestContext, Set<ID> founds) {
        if (founds == null || founds.isEmpty()) {
            return new ArrayList<>();
        }
        Set<ID> ids = new HashSet<>(founds);
        List<DTO> results = new ArrayList<>();
        Map<ID, DTO> cached = getCache().get(requestContext, ids);
        if (cached != null && !cached.isEmpty()) {
            results.addAll(cached.values());
            ids.removeAll(cached.keySet());
        }
        if (!ids.isEmpty()) {
            List<DTO> items = fetchByIds(requestContext, ids);
            if (items != null) {
                putCache(requestContext, items);
                results.addAll(items);
            }
        }
        return results;
    }

    public Map<ID, DTO> getCacheByIds(RequestContext requestContext, Set<ID> ids) {
        if (ids == null || ids.isEmpty()) {
            return new ConcurrentHashMap<>();
        }
        return getCache().get(requestContext, ids);
    }

    public List<DTO> getByIds(RequestContext requestContext, List<ID> ids) {
        return getByIds(requestContext, new HashSet<ID>(ids));
    }

    public List<DTO> getByIds(RequestContext requestContext, ID... ids) {
        if (ids.length == 0) {
            return new ArrayList<>();
        }
        return getByIds(requestContext, (List.of(ids)));
    }

    public Optional<DTO> getById(RequestContext requestContext, ID id) {
        if (id == null) {
            return Optional.empty();
        }
        List<DTO> items = getByIds(requestContext, Set.of(id));
        if (items == null || items.isEmpty()) {
            return Optional.empty();
        } else {
            return Optional.of(items.getFirst());
        }
    }

    public Map<ID, DTO> getMapByIds(RequestContext requestContext, Set<ID> founds) {
        if (founds == null || founds.isEmpty()) {
            return new ConcurrentHashMap<>();
        }
        Set<ID> ids = new HashSet<>(founds);
        Map<ID, DTO> results = new ConcurrentHashMap<>();
        Map<ID, DTO> cached = getCache().get(requestContext, ids);
        if (cached != null && !cached.isEmpty()) {
            results.putAll(cached);
            ids.removeAll(cached.keySet());
        }
        if (!ids.isEmpty()) {
            List<DTO> items = fetchByIds(requestContext, ids);
            results.putAll(putMapCache(requestContext, items));
        }
        return results;
    }

    public void removeCache(RequestContext requestContext, Set<ID> ids) {
        try {
            getCache().remove(requestContext, ids);
        } catch (Exception ex) {
            log.error("Failed to remove cache by IDs", ex);
        }
    }

    @Override
    public void clearCompanyCache(RequestContext requestContext) {
        try {
            String pattern = getPrefix() + ":" + requestContext.getCompanyId() + ":*";
            log.info("Clearing all cache for prefix: {} company: {}", getPrefix(), requestContext.getCompanyId());
            // Delete all keys matching the pattern
            redissonClient.getKeys().deleteByPattern(pattern);

            log.info("Successfully cleared all cache for prefix: {}", getPrefix());
        } catch (Exception ex) {
            log.error("Failed to clear cache for prefix: {}", getPrefix(), ex);
        }
    }

    @Override
    public void clearCacheByPattern(RequestContext requestContext, String pattern) {
        try {
            String fullPattern = getPrefix() + ":" + pattern + ":" + requestContext.getCompanyId();
            log.info("Clearing cache by pattern: {}", fullPattern);

            long deletedCount = redissonClient.getKeys().deleteByPattern(fullPattern);

            log.info("Successfully cleared {} keys matching pattern: {}", deletedCount, fullPattern);
        } catch (Exception ex) {
            log.error("Failed to clear cache by pattern: {}", pattern, ex);
        }
    }

    protected XdpBucketCache<ID, DTO> getCache() {
        if (cache == null) {
            synchronized (this) {
                if (cache == null) {
                    cache = XdpBucketCache.<ID, DTO>builder().redisson(redissonClient).prefix(getPrefix() + ":id").build();
                }
            }
        }
        return cache;
    }


}
