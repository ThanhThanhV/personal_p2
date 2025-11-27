package com.xdp.scm_inv.sdk.cache;

import com.xdp.cache.service.XdpBucketCache;
import com.xdp.lib.dto.RequestContext;
import jakarta.annotation.PostConstruct;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public abstract class ReferCacheService<ID, DTO extends CacheId<ID>> extends BaseCacheService<ID, DTO> {
    private final Map<String, ReferIndexCache<ID, DTO, ?>> indexes = new ConcurrentHashMap<>();
    /**
     * Register multiple indexes
     */
    protected abstract void registerIndexes();

    /**
     * Register a secondary index
     */
    protected <KEY> void registerIndex(ReferIndex<ID, DTO, KEY> index) {
        indexes.put(index.getIndexName(), new ReferIndexCache<>(index, this));
    }

    @PostConstruct
    protected void initCache() {
        registerIndexes();  // Let subclass register indexes
    }

    @Override
    public List<DTO> putCache(RequestContext requestContext, List<DTO> items) {
        if (items == null || items.isEmpty()) {
            return new ArrayList<>();
        }
        items.forEach(item -> {
            if (item != null) {
                // Cache by ID
                getCache().put(requestContext, item.getId(), item);
                // Cache by all registered indexes
                indexes.values().forEach(indexCache ->
                        indexCache.putItem(requestContext, item));
                 }
        });
        return items;
    }

    public <KEY> List<DTO> getByIndex(RequestContext context, String indexName, List<KEY> keys) {
        return getByIndex(context,indexName,new HashSet<>(keys));
    }

    /**
     * Get by any registered index
     */
    public <KEY> List<DTO> getByIndex(RequestContext context, String indexName, Set<KEY> keys) {
        ReferIndexCache<ID, DTO, KEY> indexCache = (ReferIndexCache<ID, DTO, KEY>) indexes.get(indexName);
        if (indexCache == null) {
            throw new IllegalArgumentException("Index not registered: " + indexName);
        }
        return indexCache.getByKeys(context, keys);
    }

    public <KEY> List<DTO> getByIndex(RequestContext requestContext,String indexName, KEY... keys) {
        return getByIndex(requestContext,indexName, Set.of(keys));
    }


    public <KEY> Map<KEY, DTO> getMapIndex(RequestContext context, String indexName, Set<KEY> keys) {
        ReferIndexCache<ID, DTO, KEY> indexCache = (ReferIndexCache<ID, DTO, KEY>) indexes.get(indexName);
        if (indexCache == null) {
            throw new IllegalArgumentException("Index not registered: " + indexName);
        }
        return indexCache.getMapByKeys(context, keys);
    }

    /**
     * Inner class to handle each index
     */
    private static class ReferIndexCache<ID, DTO extends CacheId<ID>, KEY> {
        private final ReferIndex<ID, DTO, KEY> index;
        private final ReferCacheService<ID, DTO> parent;
        private volatile XdpBucketCache<KEY, ID> cache;

        ReferIndexCache(ReferIndex<ID, DTO, KEY> index, ReferCacheService<ID, DTO> parent) {
            this.index = index;
            this.parent = parent;
        }

        void putItem(RequestContext context, DTO item) {
            KEY key = index.extractKey(item);
            if (key != null) {
                getCache().put(context, key, item.getId());
            }
        }

        public Map<KEY, DTO> getMapByKeys(RequestContext requestContext, Set<KEY> founds) {
            Map<KEY, DTO> results = new HashMap<>();
            if (founds == null || founds.isEmpty()) {
                return new ConcurrentHashMap<>();
            }
            Set<KEY> keys=new HashSet<>(founds);
            Map<KEY, ID> cacheRefer = getCache().get(requestContext, keys);
            if (cacheRefer != null && !cacheRefer.isEmpty()) {
                //get by ids
                Map<ID, DTO> cached = parent.getCacheByIds(requestContext, new HashSet<>(cacheRefer.values()));
                cacheRefer.forEach((code, id) -> {
                    if (cached.containsKey(id)) {
                        results.put(code, cached.get(id));
                    }
                });
            }
            return results;
        }

        public List<DTO> getByKeys(RequestContext requestContext, List<KEY> keys) {
            return getByKeys(requestContext, new HashSet<>(keys));
        }

        public List<DTO> getByIndexKeys(RequestContext requestContext, KEY... keys) {
            return getByKeys(requestContext, Arrays.asList(keys));
        }

        List<DTO> getByKeys(RequestContext context, Set<KEY> founds) {
            if (founds == null || founds.isEmpty()) {
                return new ArrayList<>();
            }
            Set<KEY> keys=new HashSet<>(founds);
            List<DTO> results = new ArrayList<>();
            Map<KEY, ID> mapping = getCache().get(context, keys);

            Set<KEY> missingKeys = new HashSet<>(keys);

            if (mapping != null && !mapping.isEmpty()) {
                results.addAll(parent.getByIds(context, new HashSet<>(mapping.values())));
                missingKeys.removeAll(mapping.keySet());
            }

            if (!missingKeys.isEmpty()) {
                List<DTO> fetched = index.fetch(context, missingKeys);
                parent.putCache(context, fetched);
                results.addAll(fetched);
            }

            return results;
        }

        private XdpBucketCache<KEY, ID> getCache() {
            if (cache == null) {
                synchronized (this) {
                    if (cache == null) {
                        cache = XdpBucketCache.<KEY, ID>builder()
                                .redisson(parent.redissonClient)
                                .prefix(parent.getPrefix() + ":" + index.getIndexName())
                                .build();
                    }
                }
            }
            return cache;
        }
    }
}