package com.xdp.inv.cache;


import com.xdp.cache.service.XdpCache;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RKeys;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@Slf4j
public class ConfigCaching {
    public final static String CONFIG_CACHE_KEY = "inventory:item";

    @Autowired
    private RedissonClient redissonClient;

    @PostConstruct
    public void init() {
        log.info("ConfigCaching init clean all cache");
        cleanApplicationCache();
    }


    private XdpCache<String, Map<String, Object>> configCache;

    public void putConfigCache(Long companyId, String type, String application, String refCode, String taskType, Map<String, Object> data) {
        try {
            String key = companyId + ":" + type + ":" + application + ":" + refCode + ":" + taskType;
            getConfigCache().put(key, data);
            log.debug("put config cache key: {} , value: {}", key, data);
        } catch (Exception ex) {
            log.error("put config cache error", ex);
        }
    }

    public Map<String, Object> getConfigCache(Long companyId, String type, String application, String refCode, String taskType) {
        try {
            String key = companyId + ":" + type + ":" + application + ":" + refCode + ":" + taskType;
            Map<String,Object> results=getConfigCache().get(key);
            log.debug("get config cache key: {} , value: {}", key, results);
            return results;
        } catch (Exception ex) {
            log.error("getConfigCache error", ex);
            cleanConfigCache(companyId, type);
            return Map.of();
        }
    }

    public XdpCache<String, Map<String, Object>> getConfigCache() {
        if (configCache == null) {
            configCache = new XdpCache<>(CONFIG_CACHE_KEY);
        }
        return configCache;
    }

    public void cleanConfigCache(Long companyId, String type) {
        try {
            String pattern = CONFIG_CACHE_KEY + ":" + companyId + ":" + type + ":*";
            RKeys keys = redissonClient.getKeys();
            long deletedKeys = keys.deleteByPattern(pattern);
            log.info("deleted keys: {}", deletedKeys);
        } catch (Exception ex) {
            log.error("clean config cache error", ex);
        }
    }

    public void cleanApplicationCache() {
        try {
            String pattern = "inventory:*";
            RKeys keys = redissonClient.getKeys();
            long deletedKeys = keys.deleteByPattern(pattern);
            log.info("Deleted all application cache: {}", deletedKeys);
        } catch (Exception ex) {
            log.error("clean config cache error", ex);
        }
    }
}
