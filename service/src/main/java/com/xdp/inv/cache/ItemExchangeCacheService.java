package com.xdp.inv.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.response.ItemResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemExchange;
import com.xdp.inv.repository.ItemExchangeRepo;
import com.xdp.inv.repository.ItemRepo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RMap;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Redis Cache Service cho Item và ItemExchange
 * Provides caching functionality for Item with its exchanges using key pattern: company:itemId
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ItemExchangeCacheService {

    private final RedissonClient redissonClient;
    private final ItemRepo itemRepo;
    private final ItemExchangeRepo itemExchangeRepo;
    private final ObjectMapper objectMapper;

    // Cache prefixes
    private static final String ITEM_CACHE_PREFIX = "item:";
    private static final String ITEM_EXCHANGE_CACHE_PREFIX = "item_exchange:";
    
    // Cache TTL
    private static final long CACHE_TTL_HOURS = 24; // 24 hours

    /**
     * Generate cache key for Item with exchanges
     * Pattern: company:itemId
     */
    public String generateItemCacheKey(Long companyId, Long itemId) {
        return ITEM_CACHE_PREFIX + companyId + ":" + itemId;
    }

    /**
     * Generate cache key for ItemExchange list
     * Pattern: company:itemId
     */
    public String generateExchangeCacheKey(Long companyId, Long itemId) {
        return ITEM_EXCHANGE_CACHE_PREFIX + companyId + ":" + itemId;
    }

    /**
     * Get Item with exchanges from cache
     */
    public Optional<ItemResponse> getItemWithExchangesFromCache(Long companyId, Long itemId) {
        try {
            String itemCacheKey = generateItemCacheKey(companyId, itemId);
            String exchangeCacheKey = generateExchangeCacheKey(companyId, itemId);
            
            RMap<String, String> itemCache = redissonClient.getMap(ITEM_CACHE_PREFIX);
            RMap<String, String> exchangeCache = redissonClient.getMap(ITEM_EXCHANGE_CACHE_PREFIX);
            
            String itemJson = itemCache.get(itemCacheKey);
            String exchangesJson = exchangeCache.get(exchangeCacheKey);
            
            if (itemJson != null && exchangesJson != null) {
                Item item = objectMapper.readValue(itemJson, Item.class);
                List<ItemExchange> exchanges = objectMapper.readValue(exchangesJson, 
                        objectMapper.getTypeFactory().constructCollectionType(List.class, ItemExchange.class));
                
                ItemResponse response = ItemResponse.of(item, exchanges);
                log.debug("Cache hit for item with exchanges: {}:{}", companyId, itemId);
                return Optional.of(response);
            }
            
            log.debug("Cache miss for item with exchanges: {}:{}", companyId, itemId);
            return Optional.empty();
        } catch (Exception e) {
            log.warn("Failed to get item with exchanges from cache: {}:{}", companyId, itemId, e);
            return Optional.empty();
        }
    }

    /**
     * Put Item with exchanges to cache
     */
    public void putItemWithExchangesToCache(Long companyId, Item item, List<ItemExchange> exchanges) {
        try {
            String itemCacheKey = generateItemCacheKey(companyId, item.getId());
            String exchangeCacheKey = generateExchangeCacheKey(companyId, item.getId());
            
            String itemJson = objectMapper.writeValueAsString(item);
            String exchangesJson = objectMapper.writeValueAsString(exchanges);
            
            RMap<String, String> itemCache = redissonClient.getMap(ITEM_CACHE_PREFIX);
            RMap<String, String> exchangeCache = redissonClient.getMap(ITEM_EXCHANGE_CACHE_PREFIX);
            
            itemCache.put(itemCacheKey, itemJson);
            exchangeCache.put(exchangeCacheKey, exchangesJson);
            
            itemCache.expireAsync(CACHE_TTL_HOURS, TimeUnit.HOURS);
            exchangeCache.expireAsync(CACHE_TTL_HOURS, TimeUnit.HOURS);
            
            log.debug("Cached item with exchanges: {}:{}", companyId, item.getId());
        } catch (Exception e) {
            log.warn("Failed to put item with exchanges to cache: {}:{}", companyId, item.getId(), e);
        }
    }

    /**
     * Get Item with exchanges by ID with fallback to database
     * This is the main method that implements the cache-first strategy
     */
    public Optional<ItemResponse> getItemWithExchanges(Long companyId, Long itemId) {
        // Step 1: Try to get from cache
        Optional<ItemResponse> cached = getItemWithExchangesFromCache(companyId, itemId);
        if (cached.isPresent()) {
            return cached;
        }

        // Step 2: Fetch from database
        try {
            log.debug("Cache miss for item with exchanges, fetching from DB: {}:{}", companyId, itemId);
            
            Optional<Item> itemOpt = itemRepo.findByCompanyIdAndId(companyId, itemId);
            if (itemOpt.isEmpty()) {
                log.debug("Item not found in DB: {}:{}", companyId, itemId);
                return Optional.empty();
            }
            
            Item item = itemOpt.get();
            List<ItemExchange> exchanges = itemExchangeRepo.findActiveByItem(companyId, itemId);
            
            ItemResponse response = ItemResponse.of(item, exchanges);
            
            // Step 3: Cache the newly fetched data
            putItemWithExchangesToCache(companyId, item, exchanges);
            log.debug("Cached item with exchanges from DB: {}:{}", companyId, itemId);
            
            return Optional.of(response);
            
        } catch (Exception e) {
            log.error("Failed to fetch item with exchanges from DB: {}:{}", companyId, itemId, e);
            return Optional.empty();
        }
    }

    /**
     * Get multiple Items with exchanges by IDs
     */
    public List<ItemResponse> getItemsWithExchanges(Long companyId, Set<Long> itemIds) {
        if (itemIds == null || itemIds.isEmpty()) {
            return new ArrayList<>();
        }

        List<ItemResponse> result = new ArrayList<>();
        Set<Long> missingIds = new HashSet<>();

        // Step 1: Try to get from cache
        for (Long itemId : itemIds) {
            Optional<ItemResponse> cached = getItemWithExchangesFromCache(companyId, itemId);
            if (cached.isPresent()) {
                result.add(cached.get());
            } else {
                missingIds.add(itemId);
            }
        }

        // Step 2: Fetch missing from database
        if (!missingIds.isEmpty()) {
            log.debug("Cache miss for {} items, fetching from DB: {}", missingIds.size(), missingIds);
            
            try {
                List<Item> items = itemRepo.findByCompanyIdAndIds(companyId, missingIds)
                        .collect(Collectors.toList());
                
                for (Item item : items) {
                    List<ItemExchange> exchanges = itemExchangeRepo.findActiveByItem(companyId, item.getId());
                    ItemResponse response = ItemResponse.of(item, exchanges);
                    result.add(response);
                    
                    // Cache each item with its exchanges
                    putItemWithExchangesToCache(companyId, item, exchanges);
                }
                
                log.debug("Cached {} items with exchanges from DB for company: {}", items.size(), companyId);
                
            } catch (Exception e) {
                log.error("Failed to fetch items with exchanges from DB for company: {}, IDs: {}", companyId, missingIds, e);
            }
        }

        log.debug("Retrieved {} items with exchanges for company {} (cache hits: {}, DB fetches: {})", 
                result.size(), companyId, itemIds.size() - missingIds.size(), missingIds.size());
        
        return result;
    }

    /**
     * Evict item with exchanges from cache
     */
    public void evictFromCache(Long companyId, Long itemId) {
        try {
            String itemCacheKey = generateItemCacheKey(companyId, itemId);
            String exchangeCacheKey = generateExchangeCacheKey(companyId, itemId);
            
            RMap<String, String> itemCache = redissonClient.getMap(ITEM_CACHE_PREFIX);
            RMap<String, String> exchangeCache = redissonClient.getMap(ITEM_EXCHANGE_CACHE_PREFIX);
            
            itemCache.remove(itemCacheKey);
            exchangeCache.remove(exchangeCacheKey);
            
            log.debug("Evicted item with exchanges from cache: {}:{}", companyId, itemId);
        } catch (Exception e) {
            log.warn("Failed to evict item with exchanges from cache: {}:{}", companyId, itemId, e);
        }
    }

    /**
     * Evict multiple items from cache
     */
    public void evictMultipleFromCache(Long companyId, Set<Long> itemIds) {
        try {
            if (itemIds == null || itemIds.isEmpty()) {
                return;
            }
            
            RMap<String, String> itemCache = redissonClient.getMap(ITEM_CACHE_PREFIX);
            RMap<String, String> exchangeCache = redissonClient.getMap(ITEM_EXCHANGE_CACHE_PREFIX);
            
            for (Long itemId : itemIds) {
                String itemCacheKey = generateItemCacheKey(companyId, itemId);
                String exchangeCacheKey = generateExchangeCacheKey(companyId, itemId);
                
                itemCache.removeAsync(itemCacheKey);
                exchangeCache.removeAsync(exchangeCacheKey);
            }
            
            log.debug("Evicted {} items with exchanges from cache for company: {}", itemIds.size(), companyId);
        } catch (Exception e) {
            log.warn("Failed to evict multiple items with exchanges from cache for company: {}", companyId, e);
        }
    }

    /**
     * Clear all items cache for a company
     */
    public void clearCompanyCache(Long companyId) {
        try {
            RMap<String, String> itemCache = redissonClient.getMap(ITEM_CACHE_PREFIX);
            RMap<String, String> exchangeCache = redissonClient.getMap(ITEM_EXCHANGE_CACHE_PREFIX);
            
            String itemPrefix = ITEM_CACHE_PREFIX + companyId + ":";
            String exchangePrefix = ITEM_EXCHANGE_CACHE_PREFIX + companyId + ":";
            
            // Get all keys matching the patterns
            Set<String> itemKeysToDelete = itemCache.keySet().stream()
                    .filter(key -> key.startsWith(itemPrefix))
                    .collect(Collectors.toSet());
            
            Set<String> exchangeKeysToDelete = exchangeCache.keySet().stream()
                    .filter(key -> key.startsWith(exchangePrefix))
                    .collect(Collectors.toSet());
            
            if (!itemKeysToDelete.isEmpty()) {
                for (String key : itemKeysToDelete) {
                    itemCache.removeAsync(key);
                }
            }
            
            if (!exchangeKeysToDelete.isEmpty()) {
                for (String key : exchangeKeysToDelete) {
                    exchangeCache.removeAsync(key);
                }
            }
            
            log.info("Cleared {} item cache entries and {} exchange cache entries for company: {}", 
                    itemKeysToDelete.size(), exchangeKeysToDelete.size(), companyId);
        } catch (Exception e) {
            log.warn("Failed to clear item cache for company: {}", companyId, e);
        }
    }

    /**
     * Warm up cache by preloading items with exchanges for a company
     */
    public void warmUpCache(Long companyId, Set<Long> itemIds) {
        try {
            log.info("Warming up item cache for company: {} with {} items", companyId, itemIds.size());
            
            List<Item> items = itemRepo.findByCompanyIdAndIds(companyId, itemIds)
                    .collect(Collectors.toList());
            
            for (Item item : items) {
                List<ItemExchange> exchanges = itemExchangeRepo.findActiveByItem(companyId, item.getId());
                putItemWithExchangesToCache(companyId, item, exchanges);
            }
            
            log.info("Warmed up cache with {} items for company: {}", items.size(), companyId);
        } catch (Exception e) {
            log.error("Failed to warm up item cache for company: {}", companyId, e);
        }
    }

    /**
     * Get cache statistics for monitoring
     */
    public Map<String, Object> getCacheStats(Long companyId) {
        try {
            RMap<String, String> itemCache = redissonClient.getMap(ITEM_CACHE_PREFIX);
            RMap<String, String> exchangeCache = redissonClient.getMap(ITEM_EXCHANGE_CACHE_PREFIX);
            
            String itemPrefix = ITEM_CACHE_PREFIX + companyId + ":";
            String exchangePrefix = ITEM_EXCHANGE_CACHE_PREFIX + companyId + ":";
            
            long itemCacheEntries = itemCache.keySet().stream()
                    .filter(key -> key.startsWith(itemPrefix))
                    .count();
            
            long exchangeCacheEntries = exchangeCache.keySet().stream()
                    .filter(key -> key.startsWith(exchangePrefix))
                    .count();
            
            Map<String, Object> stats = new HashMap<>();
            stats.put("companyId", companyId);
            stats.put("itemCacheEntries", itemCacheEntries);
            stats.put("exchangeCacheEntries", exchangeCacheEntries);
            stats.put("itemCachePrefix", itemPrefix);
            stats.put("exchangeCachePrefix", exchangePrefix);
            stats.put("ttlHours", CACHE_TTL_HOURS);
            
            return stats;
        } catch (Exception e) {
            log.warn("Failed to get cache stats for company: {}", companyId, e);
            return Map.of("error", e.getMessage());
        }
    }
}
