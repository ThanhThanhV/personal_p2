package com.xdp.inv.wms.service;

import com.xdp.inv.model.Config;
import com.xdp.inv.repository.ConfigRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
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

    @Transactional(readOnly = true)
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

    @Transactional
    public TenantWmsConfig saveWmsConfig(RequestContext context, TenantWmsConfig dto) {
        Long companyId = context.getCompanyId();
        if (companyId == null) {
            throw new BusinessException("Company ID is required to save WMS config");
        }

        ApplicationConstants.PutAwayCreationMode putAwayCreationMode =
                ApplicationConstants.PutAwayCreationMode.fromCode(dto.getPutAwayCreationMode());
        if (putAwayCreationMode == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_config_validate_invalid_put_away_creation_mode,
                    dto.getPutAwayCreationMode());
        }
        ApplicationConstants.PutAwayCreationMode pickingCreationMode =
                ApplicationConstants.PutAwayCreationMode.fromCode(dto.getPickingCreationMode());
        if (pickingCreationMode == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_config_validate_invalid_put_away_creation_mode,
                    dto.getPickingCreationMode());
        }
        ApplicationConstants.PickingLocationMode pickingLocationMode =
                ApplicationConstants.PickingLocationMode.fromCode(dto.getPickingLocationMode());
        if (pickingLocationMode == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_config_validate_invalid_picking_location_mode,
                    dto.getPickingLocationMode());
        }
        ApplicationConstants.WmsOverIssuePolicy overIssuePolicy =
                ApplicationConstants.WmsOverIssuePolicy.fromCode(dto.getOverIssuePolicy());
        if (overIssuePolicy == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_outbound_validate_invalid_variance,
                    dto.getOverIssuePolicy()
            );
        }
        Map<String, Object> configMap = new LinkedHashMap<>();
        configMap.put("enableRequestPlanning", dto.isEnableRequestPlanning());
        configMap.put("enableAllocation", dto.isEnableAllocation());
        configMap.put("enableWarehouseLogistics", dto.isEnableWarehouseLogistics());
        configMap.put("putAwayCreationMode", putAwayCreationMode.getCode());
        configMap.put("pickingCreationMode", pickingCreationMode.getCode());
        configMap.put("pickingLocationMode", pickingLocationMode.getCode());
        configMap.put("allowPartialIssue", dto.isAllowPartialIssue());
        configMap.put("allowPartialRequestClose", dto.isAllowPartialRequestClose());
        configMap.put("overIssuePolicy", overIssuePolicy.getCode());

        Config existing = configRepo
                .findTopByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                        companyId, WMS_CONFIG_TYPE, ApplicationConstants.STATUS_ACTIVE
                ).orElse(null);

        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        if (existing != null) {
            existing.setConfig(configMap);
            existing.setUpdateBy(creator);
            existing.setModifiedDate(now);
            configRepo.save(existing);
        } else {
            Config newConfig = Config.builder()
                    .companyId(companyId)
                    .type(WMS_CONFIG_TYPE)
                    .config(configMap)
                    .status(ApplicationConstants.STATUS_ACTIVE)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    //.version(0L)
                    .build();
            configRepo.save(newConfig);
        }

        TenantWmsConfig resolved = TenantWmsConfig.builder()
                .companyId(companyId)
                .enableRequestPlanning(dto.isEnableRequestPlanning())
                .enableAllocation(dto.isEnableAllocation())
                .enableWarehouseLogistics(dto.isEnableWarehouseLogistics())
                .putAwayCreationMode(putAwayCreationMode.getCode())
                .pickingCreationMode(pickingCreationMode.getCode())
                .pickingLocationMode(pickingLocationMode.getCode())
                .allowPartialIssue(dto.isAllowPartialIssue())
                .allowPartialRequestClose(dto.isAllowPartialRequestClose())
                .overIssuePolicy(overIssuePolicy.getCode())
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
        ApplicationConstants.PutAwayCreationMode putAwayCreationMode =
                ApplicationConstants.PutAwayCreationMode.fromCode(
                        configMap.get("putAwayCreationMode") != null
                                ? configMap.get("putAwayCreationMode").toString() : null);
        if (putAwayCreationMode == null) {
            log.warn("Invalid putAwayCreationMode in WMS config for company {}, fallback to AUTO_CREATE", companyId);
            putAwayCreationMode = ApplicationConstants.PutAwayCreationMode.AUTO_CREATE;
        }
        ApplicationConstants.PutAwayCreationMode pickingCreationMode =
                ApplicationConstants.PutAwayCreationMode.fromCode(
                        configMap.get("pickingCreationMode") != null
                                ? configMap.get("pickingCreationMode").toString() : null);
        if (pickingCreationMode == null) {
            pickingCreationMode = ApplicationConstants.PutAwayCreationMode.AUTO_CREATE;
        }
        ApplicationConstants.PickingLocationMode pickingLocationMode =
                ApplicationConstants.PickingLocationMode.fromCode(
                        configMap.get("pickingLocationMode") != null
                                ? configMap.get("pickingLocationMode").toString() : null);
        if (pickingLocationMode == null) {
            pickingLocationMode = ApplicationConstants.PickingLocationMode.CONFIRM_ONLY;
        }
        boolean allowPartialIssue = configMap.get("allowPartialIssue") == null
                || parseBoolean(configMap.get("allowPartialIssue"));
        boolean allowPartialRequestClose = configMap.get("allowPartialRequestClose") == null
                || parseBoolean(configMap.get("allowPartialRequestClose"));
        ApplicationConstants.WmsOverIssuePolicy overIssuePolicy =
                ApplicationConstants.WmsOverIssuePolicy.fromCode(
                        configMap.get("overIssuePolicy") != null
                                ? configMap.get("overIssuePolicy").toString()
                                : null
                );
        if (overIssuePolicy == null) {
            overIssuePolicy = ApplicationConstants.WmsOverIssuePolicy.STRICT;
        }

        return TenantWmsConfig.builder()
                .companyId(companyId)
                .enableRequestPlanning(enableRequestPlanning)
                .enableAllocation(enableAllocation)
                .enableWarehouseLogistics(enableWarehouseLogistics)
                .putAwayCreationMode(putAwayCreationMode.getCode())
                .pickingCreationMode(pickingCreationMode.getCode())
                .pickingLocationMode(pickingLocationMode.getCode())
                .allowPartialIssue(allowPartialIssue)
                .allowPartialRequestClose(allowPartialRequestClose)
                .overIssuePolicy(overIssuePolicy.getCode())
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
                .putAwayCreationMode(ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode())
                .pickingCreationMode(ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode())
                .pickingLocationMode(ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode())
                .allowPartialIssue(true)
                .allowPartialRequestClose(true)
                .overIssuePolicy(ApplicationConstants.WmsOverIssuePolicy.STRICT.getCode())
                .build();
    }
}
