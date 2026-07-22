package com.xdp.inv.service;

import com.xdp.inv.repository.ConfigRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsConfigService {

    private final ConfigRepo configRepo;
    private final RedissonClient redissonClient;

    private static final String WMS_CONFIG_TYPE = "wms_config";
    private static final String CACHE_KEY = "wms:config:cache";

    public TenantWmsConfig getWmsConfig(RequestContext context) {
        Long companyId = context.getCompanyId();
        if (companyId == null) {
            return getDefaultConfig(null);
        }

        try {
            RMapCache<Long, TenantWmsConfig> cache = redissonClient.getMapCache(CACHE_KEY);
            TenantWmsConfig cached = cache.get(companyId);
            if (cached != null) {
                return cached;
            }

            TenantWmsConfig resolved = configRepo
                    .findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                            companyId, WMS_CONFIG_TYPE, ApplicationConstants.STATUS_ACTIVE
                    )
                    .map(cfg -> mapToWmsConfig(companyId, cfg.getConfig()))
                    .orElseGet(() -> getDefaultConfig(companyId));

            // Cache config for 5 minutes
            cache.put(companyId, resolved, 5, TimeUnit.MINUTES);
            return resolved;

        } catch (Exception e) {
            log.warn("Redis caching error for WMS config, fallback to DB: {}", e.getMessage());
            return configRepo
                    .findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                            companyId, WMS_CONFIG_TYPE, ApplicationConstants.STATUS_ACTIVE
                    )
                    .map(cfg -> mapToWmsConfig(companyId, cfg.getConfig()))
                    .orElseGet(() -> getDefaultConfig(companyId));
        }
    }

    public TenantWmsConfig saveWmsConfig(RequestContext context, TenantWmsConfig dto) {
        Long companyId = context.getCompanyId();
        if (companyId == null) {
            throw new com.xdp.lib.exceptions.BusinessException("Company ID is required to save WMS config");
        }

        Map<String, Object> configMap = Map.of(
                "enableRequestPlanning", dto.isEnableRequestPlanning(),
                "enableAllocation", dto.isEnableAllocation(),
                "enableWarehouseLogistics", dto.isEnableWarehouseLogistics()
        );

        com.xdp.inv.model.Config existing = configRepo
                .findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                        companyId, WMS_CONFIG_TYPE, ApplicationConstants.STATUS_ACTIVE
                ).orElse(null);

        java.time.Instant now = context.getRequestTime() != null ? context.getRequestTime() : java.time.Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        if (existing != null) {
            existing.setConfig(configMap);
            existing.setUpdateBy(creator);
            existing.setModifiedDate(now);
            configRepo.save(existing);
        } else {
            com.xdp.inv.model.Config newConfig = com.xdp.inv.model.Config.builder()
                    .id(com.xdp.lib.utils.SnowflakeId.getInstance().nextId())
                    .companyId(companyId)
                    .type(WMS_CONFIG_TYPE)
                    .config(configMap)
                    .status(ApplicationConstants.STATUS_ACTIVE)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    .version(0L)
                    .build();
            configRepo.save(newConfig);
        }

        TenantWmsConfig resolved = TenantWmsConfig.builder()
                .companyId(companyId)
                .enableRequestPlanning(dto.isEnableRequestPlanning())
                .enableAllocation(dto.isEnableAllocation())
                .enableWarehouseLogistics(dto.isEnableWarehouseLogistics())
                .build();

        try {
            RMapCache<Long, TenantWmsConfig> cache = redissonClient.getMapCache(CACHE_KEY);
            cache.put(companyId, resolved, 5, TimeUnit.MINUTES);
        } catch (Exception e) {
            log.warn("Failed to update Redisson cache for WMS config: {}", e.getMessage());
        }

        return resolved;
    }

    private TenantWmsConfig mapToWmsConfig(Long companyId, Map<String, Object> configMap) {
        if (configMap == null) {
            return getDefaultConfig(companyId);
        }

        boolean enableRequestPlanning = parseBoolean(configMap.get("enableRequestPlanning"));
        boolean enableAllocation = parseBoolean(configMap.get("enableAllocation"));
        boolean enableWarehouseLogistics = parseBoolean(configMap.get("enableWarehouseLogistics"));

        return TenantWmsConfig.builder()
                .companyId(companyId)
                .enableRequestPlanning(enableRequestPlanning)
                .enableAllocation(enableAllocation)
                .enableWarehouseLogistics(enableWarehouseLogistics)
                .build();
    }

    private boolean parseBoolean(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean) return (Boolean) value;
        return Boolean.parseBoolean(value.toString());
    }

    private TenantWmsConfig getDefaultConfig(Long companyId) {
        // Default: If no config exists, we default to standard core transactions only (Layer 1)
        return TenantWmsConfig.builder()
                .companyId(companyId)
                .enableRequestPlanning(false)
                .enableAllocation(false)
                .enableWarehouseLogistics(false)
                .build();
    }
}
