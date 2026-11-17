package com.xdp.scm_inv.sdk.cache;

import com.xdp.cache.service.XdpBucketCache;
import com.xdp.lib.dto.RequestContext;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Auto-discovery cache service based on @CacheIndex annotations
 * <p>
 * Usage:
 * <pre>
 * @Service
 * public class ExampleItemCache extends AnnotationCacheService<Long, ItemDTO> {
 *
 *     @Override
 *     protected Class<ItemDTO> getDtoClass() {
 *         return ItemDTO.class;
 *     }
 *
 *     @Override
 *     public String getPrefix() {
 *         return "scm:inventory:item";
 *     }
 *
 *     @Override
 *     protected List<ItemDTO> fetchByIds(RequestContext ctx, Set<Long> ids) {
 *         return api.getByIds(ctx.getCompanyId(), ctx.getRequester(), ids);
 *     }
 *
 *     @Override
 *     protected List<ItemDTO> fetchByIndex(RequestContext ctx, String indexName, Set<?> keys) {
 *         return switch(indexName) {
 *             case "code" -> api.getByCodes(ctx.getCompanyId(), ctx.getRequester(), (Set<String>)keys);
 *             case "sku" -> api.getBySku(ctx.getCompanyId(), ctx.getRequester(), (Set<String>)keys);
 *             default -> throw new IllegalArgumentException("Unknown index: " + indexName);
 *         };
 *     }
 * }
 * </pre>
 */
@Slf4j
public abstract class AnnotationCacheService<ID, DTO extends CacheId<ID>> extends BaseCacheService<ID, DTO> {

    private final Map<String, IndexCache<ID, DTO, ?>> discoveredIndexes = new ConcurrentHashMap<>();
    private volatile boolean initialized = false;

    /**
     * Get the DTO class for reflection
     */
    protected abstract Class<DTO> getDtoClass();

    /**
     * Fetch items by index key
     * Subclass must implement this to handle different index types
     */
    protected abstract List<DTO> fetchByIndex(RequestContext context, String indexName, Set<?> keys);

    /**
     * Auto-discover indexes from DTO class annotations
     * Supports both field and method annotations
     */
    @PostConstruct
    protected void discoverIndexes() {
        if (initialized) {
            return;
        }
        Class<DTO> dtoClass = getDtoClass();
        log.info("Discovering cache indexes for: {}", dtoClass.getSimpleName());

        // Scan all fields for @CacheIndex annotation
        for (java.lang.reflect.Field field : dtoClass.getDeclaredFields()) {
            if (field.isAnnotationPresent(CacheIndex.class)) {
                CacheIndex annotation = field.getAnnotation(CacheIndex.class);
                registerAnnotatedIndexFromField(annotation, field);
            }
        }

        // Scan all methods for @CacheIndex annotation
        for (Method method : dtoClass.getMethods()) {
            if (method.isAnnotationPresent(CacheIndex.class)) {
                CacheIndex annotation = method.getAnnotation(CacheIndex.class);
                registerAnnotatedIndexFromMethod(annotation, method);
            }
        }

        initialized = true;
        log.info("Discovered {} cache indexes for {}: {}",
                discoveredIndexes.size(),
                dtoClass.getSimpleName(),
                discoveredIndexes.keySet());
    }

    /**
     * Register an index discovered from field annotation
     */
    private void registerAnnotatedIndexFromField(CacheIndex annotation, java.lang.reflect.Field field) {
        String indexName = annotation.name();

        if (discoveredIndexes.containsKey(indexName)) {
            log.warn("Index already registered: {}, skipping", indexName);
            return;
        }

        // Ensure field is accessible
        field.setAccessible(true);

        // Create index metadata with field-based extractor
        IndexMetadata<ID, DTO, Object> metadata = new IndexMetadata<>(
                indexName,
                field,
                null, // Will use reflection
                annotation.unique(),
                annotation.priority()
        );

        // Create index cache
        IndexCache<ID, DTO, Object> indexCache = new IndexCache<>(metadata, this);
        discoveredIndexes.put(indexName, indexCache);

        log.debug("Registered index: {} from field: {}", indexName, field.getName());
    }

    /**
     * Register an index discovered from method annotation
     */
    private void registerAnnotatedIndexFromMethod(CacheIndex annotation, Method method) {
        String indexName = annotation.name();

        if (discoveredIndexes.containsKey(indexName)) {
            log.warn("Index already registered: {}, skipping", indexName);
            return;
        }

        // Ensure method is accessible
        method.setAccessible(true);

        // Create index metadata
        IndexMetadata<ID, DTO, Object> metadata = new IndexMetadata<>(
                indexName,
                method,
                null, // Will use reflection
                annotation.unique(),
                annotation.priority()
        );

        // Create index cache
        IndexCache<ID, DTO, Object> indexCache = new IndexCache<>(metadata, this);
        discoveredIndexes.put(indexName, indexCache);

        log.debug("Registered index: {} from method: {}", indexName, method.getName());
    }

    @Override
    public List<DTO> putCache(RequestContext requestContext, List<DTO> items) {
        if (items == null || items.isEmpty()) {
            return new ArrayList<>();
        }

        // Ensure indexes are discovered
        if (!initialized) {
            discoverIndexes();
        }

        items.forEach(item -> {
            if (item != null) {
                // Cache by ID (base behavior)
                getCache().put(requestContext, item.getId(), item);

                // Cache by all discovered indexes
                discoveredIndexes.values().forEach(indexCache ->
                        indexCache.putItem(requestContext, item));
            }
        });

        return items;
    }

    /**
     * Get items by any registered index
     */
    public <KEY> List<DTO> getByIndex(RequestContext context, String indexName, Set<KEY> keys) {
        if (!initialized) {
            discoverIndexes();
        }

        @SuppressWarnings("unchecked")
        IndexCache<ID, DTO, KEY> indexCache = (IndexCache<ID, DTO, KEY>) discoveredIndexes.get(indexName);

        if (indexCache == null) {
            return Collections.emptyList();
//            throw new IllegalArgumentException("Index not found: " + indexName + ". Available indexes: " + discoveredIndexes.keySet());
        }

        return indexCache.getByKeys(context, keys);
    }

    /**
     * Convenience method: get by index with varargs
     */
    @SafeVarargs
    public final <KEY> List<DTO> getByIndex(RequestContext context, String indexName, KEY... keys) {
        return getByIndex(context, indexName, Set.of(keys));
    }

    /**
     * Get as map by index
     */
    public <KEY> Map<KEY, DTO> getMapByIndex(RequestContext context, String indexName, Set<KEY> keys) {
        if (!initialized) {
            discoverIndexes();
        }
        @SuppressWarnings("unchecked")
        IndexCache<ID, DTO, KEY> indexCache = (IndexCache<ID, DTO, KEY>) discoveredIndexes.get(indexName);

        if (indexCache == null) {
            throw new IllegalArgumentException("Index not found: " + indexName);
        }
        return indexCache.getMapByKeys(context, keys);
    }

    public Map<ID, DTO> getMapByID(RequestContext context, Set<ID> keys) {
        return super.getMapByIds(context, keys);
    }

    /**
     * Get all registered index names
     */
    public Set<String> getRegisteredIndexes() {
        if (!initialized) {
            discoverIndexes();
        }
        return new HashSet<>(discoveredIndexes.keySet());
    }

    // ============= DELETE OPERATIONS =============

    /**
     * Remove cache by index keys
     * This will remove both the index mapping and the actual data
     *
     * @param context   Request context
     * @param indexName Index name (e.g., "code", "sku")
     * @param keys      Keys to remove
     */
    public <KEY> void removeCacheByIndex(RequestContext context, String indexName, Set<KEY> keys) {
        if (!initialized) {
            discoverIndexes();
        }

        if (keys == null || keys.isEmpty()) {
            return;
        }

        @SuppressWarnings("unchecked")
        IndexCache<ID, DTO, KEY> indexCache = (IndexCache<ID, DTO, KEY>) discoveredIndexes.get(indexName);

        if (indexCache == null) {
            log.warn("Index not found for removal: {}. Available indexes: {}", indexName, discoveredIndexes.keySet());
            return;
        }

        indexCache.removeByKeys(context, keys);
    }

    /**
     * Convenience: Remove cache by index with varargs
     */
    @SafeVarargs
    public final <KEY> void removeCacheByIndex(RequestContext context, String indexName, KEY... keys) {
        removeCacheByIndex(context, indexName, Set.of(keys));
    }

    /**
     * Override to also clear all index caches
     * IMPORTANT: Must fetch items BEFORE removing from ID cache to get index keys
     */
    @Override
    public void removeCache(RequestContext context, Set<ID> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }

        if (!initialized) {
            discoverIndexes();
        }

        // Step 1: Fetch items FIRST to get their index keys (code, sku, etc.)
        Map<ID, DTO> items = getCacheByIds(context, ids);

        // Step 2: Remove from all index caches (using the fetched items)
        if (!items.isEmpty()) {
            discoveredIndexes.values().forEach(indexCache ->
                    indexCache.removeItems(context, items.values()));

            log.debug("Removed {} items from {} indexes", items.size(), discoveredIndexes.size());
        }

        // Step 3: Remove from ID cache (parent implementation)
        super.removeCache(context, ids);

        log.debug("Cascade removal completed for {} IDs", ids.size());
    }

    /**
     * Clear specific index cache
     */
    public void clearIndexCache(RequestContext context, String indexName) {
        if (!initialized) {
            discoverIndexes();
        }

        IndexCache<?, ?, ?> indexCache = discoveredIndexes.get(indexName);

        if (indexCache == null) {
            log.warn("Index not found: {}. Available indexes: {}", indexName, discoveredIndexes.keySet());
            return;
        }

        indexCache.clearCache(context);
    }

    /**
     * Override to clear all indexes
     */
    @Override
    public void clearCompanyCache(RequestContext context) {
        // Clear base cache (ID cache)
        super.clearCompanyCache(context);

        // Clear all index caches
        if (!initialized) {
            discoverIndexes();
        }

        discoveredIndexes.values().forEach(indexCache -> indexCache.clearCache(context));

        log.info("Cleared all cache (ID + {} indexes) for prefix: {}", discoveredIndexes.size(), getPrefix());
    }

    /**
     * Inner class to handle each discovered index
     */
    private static class IndexCache<ID, DTO extends CacheId<ID>, KEY> {

        private final IndexMetadata<ID, DTO, KEY> metadata;
        private final AnnotationCacheService<ID, DTO> parent;
        private volatile XdpBucketCache<KEY, ID> cache;

        IndexCache(IndexMetadata<ID, DTO, KEY> metadata, AnnotationCacheService<ID, DTO> parent) {
            this.metadata = metadata;
            this.parent = parent;
        }

        void putItem(RequestContext context, DTO item) {
            try {
                if (item != null && item.getId() != null) {
                    KEY key = metadata.extractKey(item);
                    if (key != null) {
                        getCache().put(context, key, item.getId());
                    }
                }
            } catch (Exception e) {
                log.error("Failed to cache index: {}", metadata.getIndexName(), e);
            }
        }

        List<DTO> getByKeys(RequestContext context, Set<KEY> keys) {
            if (keys == null || keys.isEmpty()) {
                return new ArrayList<>();
            }

            List<DTO> results = new ArrayList<>();

            List<Set<KEY>> keyBatches = partitionSet(keys, 200);
            Map<KEY, ID> mapping = new HashMap<>();
            for (Set<KEY> batch : keyBatches) {
                Map<KEY, ID> batchMapping = getCache().get(context, batch);
                if (batchMapping != null && !batchMapping.isEmpty()) {
                    mapping.putAll(batchMapping);
                }
            }

            Set<KEY> missingKeys = new HashSet<>(keys);

            if (!mapping.isEmpty()) {
                List<Set<ID>> idBatches = partitionSet(new HashSet<>(mapping.values()), 200);
                for (Set<ID> batch : idBatches) {
                    List<DTO> foundDtos = parent.getByIds(context, batch);
                    if (ObjectUtils.isNotEmpty(foundDtos)) {
                        results.addAll(foundDtos);
                        for (DTO dto : foundDtos) {
                            KEY key = metadata.extractKey(dto);
                            if (key != null) {
                                missingKeys.remove(key);
                            }
                        }
                    }
                }
            }

            if (!missingKeys.isEmpty()) {
                List<Set<KEY>> missingBatches = partitionSet(missingKeys, 200);
                for (Set<KEY> batch : missingBatches) {
                    @SuppressWarnings("unchecked")
                    List<DTO> fetched = parent.fetchByIndex(context, metadata.getIndexName(), batch);
                    if (ObjectUtils.isNotEmpty(fetched)) {
                        parent.putCache(context, fetched);
                        results.addAll(fetched);
                    }
                }
            }

            return results;
        }

        Map<KEY, DTO> getMapByKeys(RequestContext context, Set<KEY> keys) {
            Map<KEY, DTO> results = new HashMap<>();
            if (keys == null || keys.isEmpty()) {
                return results;
            }

            List<Set<KEY>> keyBatches = partitionSet(keys, 200);
            Map<KEY, ID> mapping = new HashMap<>();
            for (Set<KEY> batch : keyBatches) {
                Map<KEY, ID> batchMapping = getCache().get(context, batch);
                if (batchMapping != null && !batchMapping.isEmpty()) {
                    mapping.putAll(batchMapping);
                }
            }

            Set<KEY> missingKeys = new HashSet<>(keys);

            // Cache hit
            if (!mapping.isEmpty()) {
                List<Set<ID>> idBatches = partitionSet(new HashSet<>(mapping.values()), 200);
                Map<ID, DTO> cached = new HashMap<>();
                for (Set<ID> batch : idBatches) {
                    Map<ID, DTO> batchCached = parent.getCacheByIds(context, batch);
                    if (batchCached != null && !batchCached.isEmpty()) {
                        cached.putAll(batchCached);
                    }
                }

                mapping.forEach((key, id) -> {
                    DTO dto = cached.get(id);
                    if (dto != null) {
                        results.put(key, dto);
                        missingKeys.remove(key);
                    }
                });
            }

            // Cache miss → fetch DB in batches of 200
            if (!missingKeys.isEmpty()) {
                List<Set<KEY>> missingBatches = partitionSet(missingKeys, 200);
                for (Set<KEY> batch : missingBatches) {
                    @SuppressWarnings("unchecked")
                    List<DTO> fetched = parent.fetchByIndex(
                            context,
                            metadata.getIndexName(),
                            (Set<Object>) batch
                    );

                    if (ObjectUtils.isNotEmpty(fetched)) {
                        // put cache
                        parent.putCache(context, fetched);

                        // map key -> dto
                        for (DTO dto : fetched) {
                            KEY key = metadata.extractKey(dto);
                            if (key != null) {
                                results.put(key, dto);
                            }
                        }
                    }
                }
            }

            return results;
        }

        private static <T> List<Set<T>> partitionSet(Set<T> set, int batchSize) {
            if (set == null || set.isEmpty()) {
                return Collections.emptyList();
            }
            List<Set<T>> batches = new ArrayList<>();
            Set<T> currentBatch = new HashSet<>(batchSize);
            for (T element : set) {
                currentBatch.add(element);
                if (currentBatch.size() >= batchSize) {
                    batches.add(currentBatch);
                    currentBatch = new HashSet<>(batchSize);
                }
            }
            if (!currentBatch.isEmpty()) {
                batches.add(currentBatch);
            }
            return batches;
        }

        // ============= DELETE OPERATIONS =============

        /**
         * Remove by index keys
         * This removes both the index mapping and fetches IDs to remove from main cache
         */
        void removeByKeys(RequestContext context, Set<KEY> keys) {
            if (keys == null || keys.isEmpty()) {
                return;
            }

            try {
                // Get ID mappings first
                Map<KEY, ID> mappings = getCache().get(context, keys);

                if (mappings != null && !mappings.isEmpty()) {
                    // Remove from main cache by IDs
                    Set<ID> idsToRemove = new HashSet<>(mappings.values());
                    parent.getCache().remove(context, idsToRemove);

                    log.debug("Removed {} items via index: {}", idsToRemove.size(), metadata.getIndexName());
                }

                // Remove index mappings
                getCache().remove(context, keys);

                log.debug("Removed {} keys from index: {}", keys.size(), metadata.getIndexName());

            } catch (Exception e) {
                log.error("Failed to remove by index keys: {}", metadata.getIndexName(), e);
            }
        }

        /**
         * Remove items from index cache
         * Called when items are removed by ID
         */
        void removeItems(RequestContext context, Collection<DTO> items) {
            if (items == null || items.isEmpty()) {
                return;
            }

            try {
                Set<KEY> keysToRemove = new HashSet<>();

                for (DTO item : items) {
                    KEY key = metadata.extractKey(item);
                    if (key != null) {
                        keysToRemove.add(key);
                    }
                }

                if (!keysToRemove.isEmpty()) {
                    getCache().remove(context, keysToRemove);
                    log.debug("Removed {} keys from index: {}", keysToRemove.size(), metadata.getIndexName());
                }

            } catch (Exception e) {
                log.error("Failed to remove items from index: {}", metadata.getIndexName(), e);
            }
        }

        /**
         * Clear all cache for this index
         */
        void clearCache(RequestContext context) {
            try {
                String pattern = parent.getPrefix() + ":" + metadata.getIndexName() + ":*:" + context.getCompanyId();
                log.info("Clearing index cache: {}", pattern);
                long deletedCount = parent.redissonClient.getKeys().deleteByPattern(pattern);
                log.info("Successfully cleared {} keys for index: {}", deletedCount, metadata.getIndexName());
            } catch (Exception e) {
                log.error("Failed to clear index cache: {}", metadata.getIndexName(), e);
            }
        }

        private XdpBucketCache<KEY, ID> getCache() {
            if (cache == null) {
                synchronized (this) {
                    if (cache == null) {
                        cache = XdpBucketCache.<KEY, ID>builder()
                                .redisson(parent.redissonClient)
                                .prefix(parent.getPrefix() + ":" + metadata.getIndexName())
                                .build();
                    }
                }
            }
            return cache;
        }
    }
}

