package com.xdp.inv.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.respons.BaseCategory;
import com.xdp.inv.repository.CategoryRepo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RMap;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Redis Cache Service cho BaseCategory
 * Provides caching functionality for BaseCategory objects with fallback to database
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CategoryCacheService {

    private final RedissonClient redissonClient;
    private final CategoryRepo categoryRepo;
    private final ObjectMapper objectMapper;

    // Cache prefixes
    private static final String CATEGORY_CACHE_PREFIX = "category:";
    
    // Cache TTL
    private static final long CACHE_TTL_HOURS = 24; // 24 hours

    /**
     * Generate cache key for BaseCategory
     */
    public String generateCacheKey(Long companyId, Long categoryId) {
        return CATEGORY_CACHE_PREFIX + companyId + ":" + categoryId;
    }

    /**
     * Generate cache key for bulk categories
     */
    public String generateBulkCacheKey(Long companyId) {
        return CATEGORY_CACHE_PREFIX + "bulk:" + companyId;
    }

    /**
     * Get BaseCategory from cache by ID
     */
    public Optional<BaseCategory> getFromCache(Long companyId, Long categoryId) {
        try {
            String cacheKey = generateCacheKey(companyId, categoryId);
            RMap<String, String> cache = redissonClient.getMap(CATEGORY_CACHE_PREFIX);
            String cachedValue = cache.get(cacheKey);
            
            if (cachedValue != null) {
                BaseCategory category = objectMapper.readValue(cachedValue, BaseCategory.class);
                log.debug("Cache hit for category: {}:{}", companyId, categoryId);
                return Optional.of(category);
            }
            
            log.debug("Cache miss for category: {}:{}", companyId, categoryId);
            return Optional.empty();
        } catch (Exception e) {
            log.warn("Failed to get category from cache: {}:{}", companyId, categoryId, e);
            return Optional.empty();
        }
    }

    /**
     * Put BaseCategory to cache
     */
    public void putToCache(Long companyId, BaseCategory category) {
        try {
            String cacheKey = generateCacheKey(companyId, category.getId());
            String jsonValue = objectMapper.writeValueAsString(category);
            
            RMap<String, String> cache = redissonClient.getMap(CATEGORY_CACHE_PREFIX);
            cache.put(cacheKey, jsonValue);
            cache.expireAsync(CACHE_TTL_HOURS, TimeUnit.HOURS);
            
            log.debug("Cached category: {}:{}", companyId, category.getId());
        } catch (Exception e) {
            log.warn("Failed to put category to cache: {}:{}", companyId, category.getId(), e);
        }
    }

    /**
     * Put multiple BaseCategories to cache
     */
    public void putMultipleToCache(Long companyId, List<BaseCategory> categories) {
        try {
            RMap<String, String> cache = redissonClient.getMap(CATEGORY_CACHE_PREFIX);
            Map<String, String> cacheData = new HashMap<>();
            
            for (BaseCategory category : categories) {
                String cacheKey = generateCacheKey(companyId, category.getId());
                String jsonValue = objectMapper.writeValueAsString(category);
                cacheData.put(cacheKey, jsonValue);
            }
            
            if (!cacheData.isEmpty()) {
                cache.putAll(cacheData);
                cache.expireAsync(CACHE_TTL_HOURS, TimeUnit.HOURS);
                log.debug("Cached {} categories for company: {}", categories.size(), companyId);
            }
        } catch (Exception e) {
            log.warn("Failed to put multiple categories to cache for company: {}", companyId, e);
        }
    }

    /**
     * Get BaseCategories by IDs with fallback to database
     * This is the main method that implements the cache-first strategy
     */
    public List<BaseCategory> getCategoriesByIds(Long companyId, Set<Long> categoryIds) {
        if (categoryIds == null || categoryIds.isEmpty()) {
            return new ArrayList<>();
        }

        List<BaseCategory> result = new ArrayList<>();
        Set<Long> missingIds = new HashSet<>();

        // Step 1: Try to get from cache
        for (Long categoryId : categoryIds) {
            Optional<BaseCategory> cached = getFromCache(companyId, categoryId);
            if (cached.isPresent()) {
                result.add(cached.get());
            } else {
                missingIds.add(categoryId);
            }
        }

        // Step 2: Fetch missing from database
        if (!missingIds.isEmpty()) {
            log.debug("Cache miss for {} categories, fetching from DB: {}", missingIds.size(), missingIds);
            
            try {
                List<BaseCategory> fromDb = categoryRepo.findByIds(companyId, missingIds)
                        .collect(Collectors.toList());
                
                result.addAll(fromDb);
                
                // Step 3: Cache the newly fetched categories
                if (!fromDb.isEmpty()) {
                    putMultipleToCache(companyId, fromDb);
                    log.debug("Cached {} categories from DB for company: {}", fromDb.size(), companyId);
                }
                
                // Log any IDs that were not found in DB
                Set<Long> foundIds = fromDb.stream()
                        .map(BaseCategory::getId)
                        .collect(Collectors.toSet());
                Set<Long> notFoundIds = new HashSet<>(missingIds);
                notFoundIds.removeAll(foundIds);
                
                if (!notFoundIds.isEmpty()) {
                    log.warn("Categories not found in DB for company {}: {}", companyId, notFoundIds);
                }
                
            } catch (Exception e) {
                log.error("Failed to fetch categories from DB for company: {}, IDs: {}", companyId, missingIds, e);
            }
        }

        log.debug("Retrieved {} categories for company {} (cache hits: {}, DB fetches: {})", 
                result.size(), companyId, categoryIds.size() - missingIds.size(), missingIds.size());
        
        return result;
    }

    /**
     * Get single BaseCategory by ID with fallback to database
     */
    public Optional<BaseCategory> getCategoryById(Long companyId, Long categoryId) {
        List<BaseCategory> categories = getCategoriesByIds(companyId, Set.of(categoryId));
        return categories.stream().findFirst();
    }

    /**
     * Remove category from cache
     */
    public void evictFromCache(Long companyId, Long categoryId) {
        try {
            String cacheKey = generateCacheKey(companyId, categoryId);
            RMap<String, String> cache = redissonClient.getMap(CATEGORY_CACHE_PREFIX);
            cache.remove(cacheKey);
            log.debug("Evicted category from cache: {}:{}", companyId, categoryId);
        } catch (Exception e) {
            log.warn("Failed to evict category from cache: {}:{}", companyId, categoryId, e);
        }
    }

    /**
     * Remove multiple categories from cache
     */
    public void evictMultipleFromCache(Long companyId, Set<Long> categoryIds) {
        try {
            if (categoryIds == null || categoryIds.isEmpty()) {
                return;
            }
            
            RMap<String, String> cache = redissonClient.getMap(CATEGORY_CACHE_PREFIX);
            Set<String> cacheKeys = categoryIds.stream()
                    .map(id -> generateCacheKey(companyId, id))
                    .collect(Collectors.toSet());
            
            for (String key : cacheKeys) {
                cache.removeAsync(key);
            }
            log.debug("Evicted {} categories from cache for company: {}", categoryIds.size(), companyId);
        } catch (Exception e) {
            log.warn("Failed to evict multiple categories from cache for company: {}", companyId, e);
        }
    }

    /**
     * Clear all categories cache for a company
     */
    public void clearCompanyCache(Long companyId) {
        try {
            RMap<String, String> cache = redissonClient.getMap(CATEGORY_CACHE_PREFIX);
            String pattern = CATEGORY_CACHE_PREFIX + companyId + ":*";
            
            // Get all keys matching the pattern
            Set<String> keysToDelete = cache.keySet().stream()
                    .filter(key -> key.startsWith(CATEGORY_CACHE_PREFIX + companyId + ":"))
                    .collect(Collectors.toSet());
            
            if (!keysToDelete.isEmpty()) {
                for (String key : keysToDelete) {
                    cache.removeAsync(key);
                }
                log.info("Cleared {} category cache entries for company: {}", keysToDelete.size(), companyId);
            }
        } catch (Exception e) {
            log.warn("Failed to clear category cache for company: {}", companyId, e);
        }
    }

    /**
     * Warm up cache by preloading categories for a company
     * Useful for companies with frequently accessed categories
     */
    public void warmUpCache(Long companyId, Set<Long> categoryIds) {
        try {
            log.info("Warming up category cache for company: {} with {} categories", companyId, categoryIds.size());
            
            List<BaseCategory> categories = categoryRepo.findByIds(companyId, categoryIds)
                    .collect(Collectors.toList());
            
            if (!categories.isEmpty()) {
                putMultipleToCache(companyId, categories);
                log.info("Warmed up cache with {} categories for company: {}", categories.size(), companyId);
            }
        } catch (Exception e) {
            log.error("Failed to warm up category cache for company: {}", companyId, e);
        }
    }

    /**
     * Get cache statistics for monitoring
     */
    public Map<String, Object> getCacheStats(Long companyId) {
        try {
            RMap<String, String> cache = redissonClient.getMap(CATEGORY_CACHE_PREFIX);
            String prefix = CATEGORY_CACHE_PREFIX + companyId + ":";
            
            long cacheEntries = cache.keySet().stream()
                    .filter(key -> key.startsWith(prefix))
                    .count();
            
            Map<String, Object> stats = new HashMap<>();
            stats.put("companyId", companyId);
            stats.put("cachedEntries", cacheEntries);
            stats.put("cachePrefix", prefix);
            stats.put("ttlHours", CACHE_TTL_HOURS);
            
            return stats;
        } catch (Exception e) {
            log.warn("Failed to get cache stats for company: {}", companyId, e);
            return Map.of("error", e.getMessage());
        }
    }
}
