package com.xdp.inv.cache;

import com.xdp.inv.model.CodeGenerator;
import lombok.Getter;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RMap;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.TimeUnit;

/**
 * Redis-based cache service for CodeGenerator using Redisson
 * Supports multi-node scaling with atomic operations
 */
@Service
@Getter
public class CodeGeneratorCacheService {
    
    private static final Logger log = LoggerFactory.getLogger(CodeGeneratorCacheService.class);
    
    private static final String GENERATOR_CACHE_PREFIX = "code_generator";
    private static final String SEQUENCE_PREFIX = "code_seq";
    private static final String LAST_RESET_PREFIX = "code_reset";
    
    // Cache TTL (24 hours)
    private static final long CACHE_TTL_HOURS = 24;

    /**
     * -- GETTER --
     *  Get RedissonClient for direct access (for advanced operations)
     */
    @Autowired
    private RedissonClient redissonClient;

    /**
     * Generate cache key for CodeGenerator
     * Format: code_generator:{companyId}:{entity}:{code}
     */
    public String generateCacheKey(Long companyId, String entity, String code) {
        String normalizedCode = (code != null) ? code : "BASE";
        return String.format("%s:%d:%s:%s", GENERATOR_CACHE_PREFIX, companyId, entity, normalizedCode);
    }
    
    /**
     * Generate sequence key for atomic increment
     * Format: code_seq:{companyId}:{entity}:{code}
     */
    public String generateSequenceKey(Long companyId, String entity, String code) {
        String normalizedCode = (code != null) ? code : "BASE";
        return String.format("%s:%d:%s:%s", SEQUENCE_PREFIX, companyId, entity, normalizedCode);
    }
    
    /**
     * Generate last reset date key
     * Format: code_reset:{companyId}:{entity}:{code}
     */
    public String generateLastResetKey(Long companyId, String entity, String code) {
        String normalizedCode = (code != null) ? code : "BASE";
        return String.format("%s:%d:%s:%s", LAST_RESET_PREFIX, companyId, entity, normalizedCode);
    }
    
    /**
     * Get CodeGenerator from cache
     */
    public CodeGenerator getFromCache(String cacheKey) {
        try {
            RMap<String, CodeGenerator> cache = redissonClient.getMap(GENERATOR_CACHE_PREFIX);
            return cache.get(cacheKey);
        } catch (Exception e) {
            log.warn("Failed to get from cache: {}", cacheKey, e);
            return null;
        }
    }
    
    /**
     * Put CodeGenerator to cache
     */
    public void putToCache(String cacheKey, CodeGenerator generator) {
        try {
            RMap<String, CodeGenerator> cache = redissonClient.getMap(GENERATOR_CACHE_PREFIX);
            cache.put(cacheKey, generator);
            cache.expire(CACHE_TTL_HOURS, TimeUnit.HOURS);
            log.debug("Cached CodeGenerator: {}", cacheKey);
        } catch (Exception e) {
            log.warn("Failed to put to cache: {}", cacheKey, e);
        }
    }
    
    /**
     * Get current sequence value (atomic)
     */
    public long getCurrentSequence(Long companyId, String entity, String code) {
        try {
            String sequenceKey = generateSequenceKey(companyId, entity, code);
            RAtomicLong sequence = redissonClient.getAtomicLong(sequenceKey);
            return sequence.get();
        } catch (Exception e) {
            log.warn("Failed to get sequence for {}:{}:{}", companyId, entity, code, e);
            return 1L; // Default value
        }
    }
    
    /**
     * Increment sequence atomically and return new value
     */
    public long incrementSequence(Long companyId, String entity, String code) {
        try {
            String sequenceKey = generateSequenceKey(companyId, entity, code);
            RAtomicLong sequence = redissonClient.getAtomicLong(sequenceKey);
            
            // Initialize if not exists
            if (!sequence.isExists()) {
                sequence.set(1L);
                return 1L;
            }
            
            long newValue = sequence.incrementAndGet();
            log.debug("Incremented sequence for {}:{}:{} to {}", companyId, entity, code, newValue);
            return newValue;
        } catch (Exception e) {
            log.error("Failed to increment sequence for {}:{}:{}", companyId, entity, code, e);
            throw new RuntimeException("Failed to increment sequence", e);
        }
    }
    
    /**
     * Set sequence to specific value (atomic)
     */
    public void setSequence(Long companyId, String entity, String code, long value) {
        try {
            String sequenceKey = generateSequenceKey(companyId, entity, code);
            RAtomicLong sequence = redissonClient.getAtomicLong(sequenceKey);
            sequence.set(value);
            
            log.debug("Set sequence for {}:{}:{} to {}", companyId, entity, code, value);
        } catch (Exception e) {
            log.warn("Failed to set sequence for {}:{}:{} to {}", companyId, entity, code, value, e);
        }
    }
    
    /**
     * Reset sequence to initial value if needed
     */
    public boolean resetSequenceIfNeeded(Long companyId, String entity, String code, 
                                        String resetType, Long maxSeq, Long initSeq) {
        try {
            if (!"daily".equals(resetType)) {
                return false;
            }
            
            String resetKey = generateLastResetKey(companyId, entity, code);
            RMap<String, String> resetCache = redissonClient.getMap(LAST_RESET_PREFIX);
            
            String lastResetStr = resetCache.get(resetKey);
            LocalDateTime now = LocalDateTime.now();
            String todayStr = now.format(DateTimeFormatter.ISO_LOCAL_DATE);
            
            // Check if need to reset (new day)
            if (lastResetStr == null || !lastResetStr.equals(todayStr)) {
                setSequence(companyId, entity, code, initSeq != null ? initSeq : 1L);
                resetCache.put(resetKey, todayStr);
                resetCache.expire(CACHE_TTL_HOURS, TimeUnit.HOURS);
                
                log.info("Reset daily sequence for {}:{}:{} to {}", companyId, entity, code, initSeq);
                return true;
            }
            
            // Check max sequence reset
            if (maxSeq != null) {
                long currentSeq = getCurrentSequence(companyId, entity, code);
                if (currentSeq > maxSeq) {
                    setSequence(companyId, entity, code, initSeq != null ? initSeq : 1L);
                    log.info("Reset max sequence for {}:{}:{} to {}", companyId, entity, code, initSeq);
                    return true;
                }
            }
            
            return false;
        } catch (Exception e) {
            log.warn("Failed to reset sequence for {}:{}:{}", companyId, entity, code, e);
            return false;
        }
    }
    
    /**
     * Clear cache for specific company
     */
    public void clearCacheByCompany(Long companyId) {
        try {
            RMap<String, CodeGenerator> cache = redissonClient.getMap(GENERATOR_CACHE_PREFIX);
            String pattern = String.format("%s:%d:*", GENERATOR_CACHE_PREFIX, companyId);
            
            // Note: In production, consider using SCAN instead of KEYS for large datasets
            cache.keySet().stream()
                .filter(key -> key.startsWith(String.format("%s:%d:", GENERATOR_CACHE_PREFIX, companyId)))
                .forEach(cache::remove);
            
            log.info("Cleared cache for company: {}", companyId);
        } catch (Exception e) {
            log.warn("Failed to clear cache for company: {}", companyId, e);
        }
    }
    
    /**
     * Remove specific cache entry
     */
    public void removeFromCache(String cacheKey) {
        try {
            RMap<String, CodeGenerator> cache = redissonClient.getMap(GENERATOR_CACHE_PREFIX);
            cache.remove(cacheKey);
            
            log.debug("Removed from cache: {}", cacheKey);
        } catch (Exception e) {
            log.warn("Failed to remove from cache: {}", cacheKey, e);
        }
    }
    
    /**
     * Batch increment sequences for multiple generators
     * Returns map of cache keys to new sequence values
     */
    public long batchIncrementSequence(Long companyId, String entity, String code, int count) {
        try {
            String sequenceKey = generateSequenceKey(companyId, entity, code);
            RAtomicLong sequence = redissonClient.getAtomicLong(sequenceKey);
            
            // Initialize if not exists
            if (!sequence.isExists()) {
                sequence.set(1L);
            }
            
            long startValue = sequence.addAndGet(count);
            log.debug("Batch incremented sequence for {}:{}:{} by {} to {}", 
                    companyId, entity, code, count, startValue);
            
            return startValue - count + 1; // Return starting sequence
        } catch (Exception e) {
            log.error("Failed to batch increment sequence for {}:{}:{}", companyId, entity, code, e);
            throw new RuntimeException("Failed to batch increment sequence", e);
        }
    }
}

