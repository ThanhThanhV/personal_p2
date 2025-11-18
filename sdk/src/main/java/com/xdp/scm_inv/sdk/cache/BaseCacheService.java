package com.xdp.scm_inv.sdk.cache;

import com.xdp.cache.service.XdpBucketCache;
import com.xdp.lib.dto.RequestContext;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
public abstract class BaseCacheService<ID , DTO extends CacheId<ID>> implements CacheService<ID,DTO> {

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

    public List<DTO> putCache(RequestContext requestContext, DTO... items) {
        return putCache(requestContext, Arrays.asList(items));
    }

    public List<DTO> getByIds(RequestContext requestContext, Set<ID> ids) {
        if (ids == null || ids.isEmpty()) {
            return new ArrayList<>();
        }
        List<DTO> results = new ArrayList<>();
        Map<ID, DTO> cached = getCache().get(requestContext, ids);
        if (cached != null && !cached.isEmpty()) {
            results.addAll(cached.values());
            ids.removeAll(cached.keySet());
        }
        if (!ids.isEmpty()) {
            List<DTO> items = fetchByIds(requestContext, ids);
            putCache(requestContext, items);
            results.addAll(items);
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
        if(ids.length == 0) {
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


    public void removeCache(RequestContext requestContext, Set<ID> ids) {
        try {
            getCache().remove(requestContext, ids);
        }catch (Exception ex){
            log.error("remove error",ex);
        }
    }

    protected XdpBucketCache<ID, DTO> getCache() {
        if (cache == null) {
            synchronized (this) {
                if (cache == null) {
                    cache = XdpBucketCache.<ID, DTO>builder().redisson(redissonClient).prefix(getPrefix()+":id").build();
                }
            }
        }
        return cache;
    }


}
