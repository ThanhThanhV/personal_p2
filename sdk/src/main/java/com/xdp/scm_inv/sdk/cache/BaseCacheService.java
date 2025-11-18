package com.xdp.scm_inv.sdk.cache;

import com.xdp.cache.service.XdpBucketCache;
import com.xdp.lib.dto.RequestContext;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
public abstract class BaseCacheService<ID, DTO> {

    public abstract String getPrefix();

    public abstract RedissonClient getRedissonClient();

    private XdpBucketCache<ID, DTO> cache;
    private XdpBucketCache<String, ID> codeCache;

    protected abstract List<DTO> fetchByIds(RequestContext requestContext, Set<ID> ids);

    public abstract List<DTO> fetchByCode(RequestContext requestContext, Set codes);

    public abstract List<DTO> putCache(RequestContext requestContext, List<DTO> items);

    public abstract List<DTO> putCache(RequestContext requestContext, DTO... items);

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

    public Map<String, DTO> getCacheByCodes(RequestContext requestContext, Set<String> codes) {
        Map<String, DTO> results = new HashMap<>();
        if (codes == null || codes.isEmpty()) {
            return new ConcurrentHashMap<>();
        }
        Map<String, ID> cacheRefer = getCacheCode().get(requestContext, codes);
        if (cacheRefer != null && !cacheRefer.isEmpty()) {
            //get by ids
            Map<ID, DTO> cached = getCacheByIds(requestContext, new HashSet<>(cacheRefer.values()));
            cacheRefer.forEach((code, id) -> {
                if (cached.containsKey(id)) {
                    results.put(code, cached.get(id));
                }
            });
        }
        return results;
    }


    public List<DTO> getByIds(RequestContext requestContext, List<ID> ids) {
        return getByIds(requestContext, new HashSet<ID>(ids));
    }

    public List<DTO> getByIds(RequestContext requestContext, ID... ids) {
        return getByIds(requestContext, (List.of(ids)));
    }

    public Optional<DTO> getById(RequestContext requestContext, ID id) {
        List<DTO> items = getByIds(requestContext, id);
        if (items == null || items.isEmpty()) {
            return Optional.empty();
        } else {
            return Optional.of(items.getFirst());
        }
    }


    public List<DTO> getByCode(RequestContext requestContext, Set<String> codes) {
            if (codes == null || codes.isEmpty()) {
                return new ArrayList<>();
            }
            List<DTO> results = new ArrayList<>();
            Map<String, ID> cacheRefer = getCacheCode().get(requestContext, codes);
            if (cacheRefer != null && !cacheRefer.isEmpty()) {
                //get by ids
                results = getByIds(requestContext, cacheRefer.values().stream().toList());
                // check miss
                codes.removeAll(cacheRefer.keySet());
            }
            if (!codes.isEmpty()) {
                List<DTO> items = fetchByCode(requestContext, codes);
                results.addAll(putCache(requestContext, items));
            }
            return results;
    }

    public void removeCache(RequestContext requestContext, Set<ID> ids) {
        try {
            getCache().remove(requestContext, ids);
        }catch (Exception ex){
            log.error("remove error",ex);
        }
    }

    public List<DTO> getByCode(RequestContext requestContext, List<String> codes) {
        return getByCode(requestContext, new HashSet<>(codes));
    }

    public List<DTO> getByCode(RequestContext requestContext, String... codes) {
        return getByCode(requestContext, Arrays.asList(codes));
    }


    protected XdpBucketCache<ID, DTO> getCache() {
        if (cache == null) {
            cache = XdpBucketCache.<ID, DTO>builder().redisson(getRedissonClient()).prefix(getPrefix()).build();
        }
        return cache;
    }

    protected XdpBucketCache<String, ID> getCacheCode() {
        if (codeCache == null) {
            codeCache = XdpBucketCache.<String, ID>builder().redisson(getRedissonClient()).prefix(getPrefix()).build();
        }
        return codeCache;
    }

}
