package com.xdp.inv.wms.service;

import com.xdp.inv.model.Config;
import com.xdp.inv.model.WmsTransactionRefConfig;
import com.xdp.inv.repository.ConfigRepo;
import com.xdp.inv.repository.WmsTransactionRefConfigRepo;
import com.xdp.scm_inv.sdk.dto.WmsTransactionRefConfigDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.dto.response.WmsConfigCheckResponse;
import com.xdp.scm_inv.sdk.dto.response.WmsConfigLayerResponse;
import com.xdp.scm_inv.sdk.dto.response.WmsTypeOptionResponse;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsConfigService {

    private final ConfigRepo configRepo;
    private final WmsTransactionRefConfigRepo transactionRefRepo;
    private final RedissonClient redissonClient;

    private static final String WMS_CONFIG_TYPE = "wms_config";
    private static final String CACHE_KEY = "wms:config:cache";
    public static final String SNAPSHOT_KEY = "wmsConfigSnapshot";
    public static final String SNAPSHOT_VERSION_KEY = "wmsConfigVersion";

    @Transactional(readOnly = true)
    public WmsConfigCheckResponse checkWmsConfig(RequestContext context) {
        // Resolve from DB so a cache entry cannot hide a profile change or time boundary.
        TenantWmsConfig config = getWmsConfig(context, currentTime(context));
        return WmsConfigCheckResponse.builder()
                .requestPlanning(WmsConfigLayerResponse.builder()
                        .name("Quản lý yêu cầu kho")
                        .enabled(config.isEnableRequestPlanning())
                        .types(List.of(
                                new WmsTypeOptionResponse(ApplicationConstants.WmsRequestType.REQ_GR.getCode(),
                                        "Yêu cầu nhập kho"),
                                new WmsTypeOptionResponse(ApplicationConstants.WmsRequestType.REQ_GI.getCode(),
                                        "Yêu cầu xuất kho"),
                                new WmsTypeOptionResponse(ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode(),
                                        "Yêu cầu điều chuyển")
                        ))
                        .build())
                .allocation(WmsConfigLayerResponse.builder()
                        .name("Giữ và phân bổ tồn kho")
                        .enabled(config.isEnableAllocation())
                        .types(List.of(
                                new WmsTypeOptionResponse(ApplicationConstants.WmsRequestType.REQ_GI.getCode(),
                                        "Giữ hàng cho yêu cầu xuất kho"),
                                new WmsTypeOptionResponse(ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode(),
                                        "Giữ hàng cho yêu cầu điều chuyển")
                        ))
                        .build())
                .warehouseLogistics(WmsConfigLayerResponse.builder()
                        .name("Vận hành kho theo vị trí")
                        .enabled(config.isEnableWarehouseLogistics())
                        .types(Stream.of(
                                ApplicationConstants.WmsTaskType.PUT_AWAY,
                                ApplicationConstants.WmsTaskType.PICKING,
                                ApplicationConstants.WmsTaskType.TRANSFER
                        ).map(type -> new WmsTypeOptionResponse(type.getCode(), type.getDescription())).toList())
                        .build())
                .build();
    }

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

            TenantWmsConfig resolved = resolveEffectiveConfig(companyId, currentTime(context));

            // Never keep a profile past an effective-period boundary.
            cache.put(
                    companyId,
                    resolved,
                    cacheTtlSeconds(companyId, currentTime(context)),
                    TimeUnit.SECONDS
            );
            return resolved;

        } catch (Exception e) {
            log.warn("Redis caching error for WMS config, fallback to DB: {}", e.getMessage());
            return resolveEffectiveConfig(companyId, currentTime(context));
        }
    }

    /** Resolve the published profile effective at a business/document time. */
    @Transactional(readOnly = true)
    public TenantWmsConfig getWmsConfig(RequestContext context, Instant effectiveAt) {
        Long companyId = context.getCompanyId();
        if (companyId == null) {
            return getDefaultConfig(null);
        }
        return resolveEffectiveConfig(
                companyId,
                effectiveAt != null ? effectiveAt : currentTime(context)
        );
    }

    /**
     * Prefer the immutable snapshot stored on a document/request. Legacy records
     * without a snapshot are resolved by their business date.
     */
    public TenantWmsConfig getWmsConfig(
            RequestContext context,
            Map<String, Object> documentData,
            Instant effectiveAt
    ) {
        Map<String, Object> snapshot = getSnapshot(documentData);
        if (snapshot != null) {
            return mapToWmsConfig(context.getCompanyId(), snapshot);
        }
        return getWmsConfig(context, effectiveAt);
    }

    /** Return a defensive document-data map containing the resolved WMS snapshot. */
    public Map<String, Object> snapshot(
            RequestContext context,
            Map<String, Object> documentData,
            Instant effectiveAt
    ) {
        Map<String, Object> result = documentData != null
                ? new LinkedHashMap<>(documentData)
                : new LinkedHashMap<>();
        if (getSnapshot(result) != null) {
            return result;
        }

        TenantWmsConfig resolved = getWmsConfig(context, effectiveAt);
        Map<String, Object> snapshot = toConfigMap(resolved);
        result.put(SNAPSHOT_KEY, snapshot);
        result.put(SNAPSHOT_VERSION_KEY, resolved.getVersion());
        return result;
    }

    @Transactional(readOnly = true)
    public List<TenantWmsConfig> getWmsConfigProfiles(RequestContext context) {
        Long companyId = context.getCompanyId();
        if (companyId == null) {
            return List.of();
        }
        return loadActiveConfigs(companyId).stream()
                .map(config -> mapToWmsConfig(companyId, config.getConfig(), config.getId()))
                .sorted(Comparator.comparing(
                        TenantWmsConfig::getEffectiveFrom,
                        Comparator.nullsFirst(Comparator.naturalOrder())
                ))
                .toList();
    }

    @Transactional
    public TenantWmsConfig saveWmsConfig(RequestContext context, TenantWmsConfig dto) {
        Long companyId = context.getCompanyId();
        if (companyId == null || dto == null) {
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
        ApplicationConstants.PutAwayCreationMode transferCreationMode =
                ApplicationConstants.PutAwayCreationMode.fromCode(
                        dto.getTransferCreationMode()
                );
        if (transferCreationMode == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_config_validate_invalid_put_away_creation_mode,
                    dto.getTransferCreationMode()
            );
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
        String requestedVersion = normalizeVersion(dto.getVersion());
        boolean versionedProfile = requestedVersion != null || dto.getEffectiveFrom() != null
                || dto.getEffectiveTo() != null;
        if (versionedProfile && (requestedVersion == null || dto.getEffectiveFrom() == null)) {
            throw new BusinessException("WMS config version and effectiveFrom are required together");
        }
        if (dto.getEffectiveFrom() != null && dto.getEffectiveTo() != null
                && !dto.getEffectiveFrom().isBefore(dto.getEffectiveTo())) {
            throw new BusinessException("WMS config effectiveFrom must be before effectiveTo");
        }

        TenantWmsConfig resolved = TenantWmsConfig.builder()
                .companyId(companyId)
                .version(requestedVersion)
                .effectiveFrom(dto.getEffectiveFrom())
                .effectiveTo(dto.getEffectiveTo())
                .enableRequestPlanning(dto.isEnableRequestPlanning())
                .enableAllocation(dto.isEnableAllocation())
                .enableWarehouseLogistics(dto.isEnableWarehouseLogistics())
                .putAwayCreationMode(putAwayCreationMode.getCode())
                .pickingCreationMode(pickingCreationMode.getCode())
                .transferCreationMode(transferCreationMode.getCode())
                .pickingLocationMode(pickingLocationMode.getCode())
                .allowPartialIssue(dto.isAllowPartialIssue())
                .allowPartialRequestClose(dto.isAllowPartialRequestClose())
                .overIssuePolicy(overIssuePolicy.getCode())
                .build();
        Map<String, Object> configMap = toConfigMap(resolved);

        List<Config> activeConfigs = loadActiveConfigs(companyId);
        Config existing = versionedProfile
                ? activeConfigs.stream()
                .filter(config -> requestedVersion.equals(readVersion(config.getConfig())))
                .findFirst()
                .orElse(null)
                : activeConfigs.stream()
                .filter(config -> readVersion(config.getConfig()) == null)
                .findFirst()
                .orElse(null);

        if (versionedProfile) {
            validateNoEffectivePeriodOverlap(
                    activeConfigs,
                    existing != null ? existing.getId() : null,
                    dto.getEffectiveFrom(),
                    dto.getEffectiveTo()
            );
        }

        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        if (existing != null) {
            existing.setConfig(configMap);
            existing.setUpdateBy(creator);
            existing.setModifiedDate(now);
            Config saved = configRepo.save(existing);
            resolved.setId(saved.getId());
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
            Config saved = configRepo.save(newConfig);
            resolved.setId(saved.getId());
        }

        invalidateCache(companyId);

        return resolved;
    }

    /**
     * Disable every active WMS profile of the tenant. If the tenant has never
     * been configured, persist one unversioned disabled profile so the setup
     * state is explicit. Calling this method repeatedly keeps the same result.
     */
    @Transactional
    public TenantWmsConfig disableWms(RequestContext context) {
        Long companyId = context.getCompanyId();
        if (companyId == null) {
            throw new BusinessException("Company ID is required to disable WMS config");
        }

        Instant now = currentTime(context);
        String updater = context.getRequester() != null
                ? context.getRequester()
                : "system";
        List<Config> activeConfigs = loadActiveConfigs(companyId);

        if (activeConfigs.isEmpty()) {
            TenantWmsConfig disabled = getDefaultConfig(companyId);
            Config newConfig = Config.builder()
                    .companyId(companyId)
                    .type(WMS_CONFIG_TYPE)
                    .config(toConfigMap(disabled))
                    .status(ApplicationConstants.STATUS_ACTIVE)
                    .createBy(updater)
                    .updateBy(updater)
                    .createDate(now)
                    .modifiedDate(now)
                    .build();
            configRepo.save(newConfig);
        } else {
            for (Config config : activeConfigs) {
                Map<String, Object> disabledData = config.getConfig() != null
                        ? new LinkedHashMap<>(config.getConfig())
                        : new LinkedHashMap<>();
                disabledData.put("enableRequestPlanning", false);
                disabledData.put("enableAllocation", false);
                disabledData.put("enableWarehouseLogistics", false);
                config.setConfig(disabledData);
                config.setUpdateBy(updater);
                config.setModifiedDate(now);
            }
            configRepo.saveAll(activeConfigs);
        }

        invalidateCache(companyId);
        return getDefaultConfig(companyId);
    }

    private void invalidateCache(Long companyId) {
        try {
            RMapCache<Long, TenantWmsConfig> cache = redissonClient.getMapCache(CACHE_KEY);
            cache.remove(companyId);
        } catch (Exception e) {
            log.warn("Failed to invalidate Redisson WMS config cache: {}", e.getMessage());
        }
    }

    private TenantWmsConfig mapToWmsConfig(Long companyId, Map<String, Object> configMap) {
        return mapToWmsConfig(companyId, configMap, null);
    }

    private TenantWmsConfig mapToWmsConfig(Long companyId, Map<String, Object> configMap, Long id) {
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
        ApplicationConstants.PutAwayCreationMode transferCreationMode =
                ApplicationConstants.PutAwayCreationMode.fromCode(
                        configMap.get("transferCreationMode") != null
                                ? configMap.get("transferCreationMode").toString()
                                : null
                );
        if (transferCreationMode == null) {
            transferCreationMode =
                    ApplicationConstants.PutAwayCreationMode.AUTO_CREATE;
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
                .id(id)
                .version(readVersion(configMap))
                .effectiveFrom(readInstant(configMap.get("effectiveFrom")))
                .effectiveTo(readInstant(configMap.get("effectiveTo")))
                .enableRequestPlanning(enableRequestPlanning)
                .enableAllocation(enableAllocation)
                .enableWarehouseLogistics(enableWarehouseLogistics)
                .putAwayCreationMode(putAwayCreationMode.getCode())
                .pickingCreationMode(pickingCreationMode.getCode())
                .transferCreationMode(transferCreationMode.getCode())
                .pickingLocationMode(pickingLocationMode.getCode())
                .allowPartialIssue(allowPartialIssue)
                .allowPartialRequestClose(allowPartialRequestClose)
                .overIssuePolicy(overIssuePolicy.getCode())
                .build();
    }

    private TenantWmsConfig resolveEffectiveConfig(Long companyId, Instant effectiveAt) {
        List<Config> activeConfigs = loadActiveConfigs(companyId);
        Optional<Config> effective = activeConfigs.stream()
                .filter(config -> readVersion(config.getConfig()) != null)
                .filter(config -> isEffectiveAt(config.getConfig(), effectiveAt))
                .max(Comparator
                        .comparing((Config config) -> readInstant(
                                config.getConfig().get("effectiveFrom")))
                        .thenComparing(config -> Optional.ofNullable(config.getCreateDate())
                                .orElse(Instant.MIN)));

        if (effective.isPresent()) {
            return mapToWmsConfig(companyId, effective.get().getConfig(), effective.get().getId());
        }

        return activeConfigs.stream()
                .filter(config -> readVersion(config.getConfig()) == null)
                .findFirst()
                .map(config -> mapToWmsConfig(companyId, config.getConfig(), config.getId()))
                .orElseGet(() -> getDefaultConfig(companyId));
    }

    private List<Config> loadActiveConfigs(Long companyId) {
        List<Config> configs = configRepo
                .findAllByCompanyIdAndTypeAndStatusOrderByCreateDateDesc(
                        companyId,
                        WMS_CONFIG_TYPE,
                        ApplicationConstants.STATUS_ACTIVE
                );
        return configs != null ? configs : List.of();
    }

    private void validateNoEffectivePeriodOverlap(
            List<Config> activeConfigs,
            Long currentConfigId,
            Instant requestedFrom,
            Instant requestedTo
    ) {
        boolean overlaps = activeConfigs.stream()
                .filter(config -> !Objects.equals(config.getId(), currentConfigId))
                .filter(config -> readVersion(config.getConfig()) != null)
                .anyMatch(config -> periodsOverlap(
                        requestedFrom,
                        requestedTo,
                        readInstant(config.getConfig().get("effectiveFrom")),
                        readInstant(config.getConfig().get("effectiveTo"))
                ));
        if (overlaps) {
            throw new BusinessException("WMS config effective period overlaps an existing version");
        }
    }

    private boolean periodsOverlap(
            Instant leftFrom,
            Instant leftTo,
            Instant rightFrom,
            Instant rightTo
    ) {
        Instant safeLeftTo = leftTo != null ? leftTo : Instant.MAX;
        Instant safeRightTo = rightTo != null ? rightTo : Instant.MAX;
        return leftFrom.isBefore(safeRightTo) && rightFrom.isBefore(safeLeftTo);
    }

    private boolean isEffectiveAt(Map<String, Object> configMap, Instant effectiveAt) {
        Instant from = readInstant(configMap.get("effectiveFrom"));
        Instant to = readInstant(configMap.get("effectiveTo"));
        return from != null
                && !effectiveAt.isBefore(from)
                && (to == null || effectiveAt.isBefore(to));
    }

    private Map<String, Object> toConfigMap(TenantWmsConfig dto) {
        Map<String, Object> configMap = new LinkedHashMap<>();
        if (normalizeVersion(dto.getVersion()) != null) {
            configMap.put("version", normalizeVersion(dto.getVersion()));
        }
        if (dto.getEffectiveFrom() != null) {
            configMap.put("effectiveFrom", dto.getEffectiveFrom().toString());
        }
        if (dto.getEffectiveTo() != null) {
            configMap.put("effectiveTo", dto.getEffectiveTo().toString());
        }
        configMap.put("enableRequestPlanning", dto.isEnableRequestPlanning());
        configMap.put("enableAllocation", dto.isEnableAllocation());
        configMap.put("enableWarehouseLogistics", dto.isEnableWarehouseLogistics());
        configMap.put("putAwayCreationMode", dto.getPutAwayCreationMode());
        configMap.put("pickingCreationMode", dto.getPickingCreationMode());
        configMap.put("transferCreationMode", dto.getTransferCreationMode());
        configMap.put("pickingLocationMode", dto.getPickingLocationMode());
        configMap.put("allowPartialIssue", dto.isAllowPartialIssue());
        configMap.put("allowPartialRequestClose", dto.isAllowPartialRequestClose());
        configMap.put("overIssuePolicy", dto.getOverIssuePolicy());
        return configMap;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> getSnapshot(Map<String, Object> documentData) {
        if (documentData == null) {
            return null;
        }
        Object raw = documentData.get(SNAPSHOT_KEY);
        return raw instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }

    private String readVersion(Map<String, Object> configMap) {
        return configMap != null ? normalizeVersion(Objects.toString(configMap.get("version"), null)) : null;
    }

    private String normalizeVersion(String version) {
        if (version == null || version.isBlank()) {
            return null;
        }
        return version.trim();
    }

    private Instant readInstant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        try {
            return Instant.parse(value.toString());
        } catch (Exception exception) {
            throw new BusinessException("Invalid WMS config effective timestamp: " + value);
        }
    }

    private Instant currentTime(RequestContext context) {
        return context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
    }

    private long cacheTtlSeconds(Long companyId, Instant now) {
        long ttl = TimeUnit.MINUTES.toSeconds(5);
        for (Config config : loadActiveConfigs(companyId)) {
            if (readVersion(config.getConfig()) == null) {
                continue;
            }
            for (String key : List.of("effectiveFrom", "effectiveTo")) {
                Instant boundary = readInstant(config.getConfig().get(key));
                if (boundary != null && boundary.isAfter(now)) {
                    ttl = Math.min(ttl, Math.max(1L, Duration.between(now, boundary).getSeconds()));
                }
            }
        }
        return Math.max(1L, ttl);
    }

    private boolean parseBoolean(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean) return (Boolean) value;
        return Boolean.parseBoolean(value.toString());
    }

    @Transactional(readOnly = true)
    public List<WmsTransactionRefConfigDTO> getTransactionRefConfigs(
            RequestContext context, Long wmsConfigId, String categoryType) {
        Long companyId = context.getCompanyId();
        if (companyId == null) {
            return List.of();
        }

        Long effectiveConfigId = wmsConfigId;
        if (effectiveConfigId == null || effectiveConfigId <= 0) {
            TenantWmsConfig active = getWmsConfig(context);
            effectiveConfigId = active != null ? active.getId() : null;
        }
        if (effectiveConfigId == null) {
            return List.of();
        }

        String cat = (categoryType != null && !categoryType.isBlank()) ? categoryType.toUpperCase().trim() : "EXPORT";
        List<WmsTransactionRefConfig> entities = transactionRefRepo
                .findAllByCompanyIdAndWmsConfigIdAndCategoryTypeAndStatus(
                        companyId, effectiveConfigId, cat, ApplicationConstants.STATUS_ACTIVE);

        return entities.stream().map(this::toTransactionRefConfigDTO).toList();
    }

    @Transactional
    public List<WmsTransactionRefConfigDTO> saveTransactionRefConfigs(
            RequestContext context, Long wmsConfigId, String categoryType, List<WmsTransactionRefConfigDTO> dtos) {
        Long companyId = context.getCompanyId();
        if (companyId == null) {
            throw new BusinessException("Company ID is required to save transaction ref configs");
        }

        Long effectiveConfigId = wmsConfigId;
        if (effectiveConfigId == null || effectiveConfigId <= 0) {
            TenantWmsConfig active = getWmsConfig(context);
            if (active != null && active.getId() != null) {
                effectiveConfigId = active.getId();
            } else {
                throw new BusinessException("WMS profile ID is required to save transaction ref configs");
            }
        }

        String cat = (categoryType != null && !categoryType.isBlank()) ? categoryType.toUpperCase().trim() : "EXPORT";

        // Lấy danh sách cấu hình hiện có để cập nhật (UPSERT), tránh lỗi vi phạm Unique Constraint
        List<WmsTransactionRefConfig> existingEntities = transactionRefRepo.findAllByCompanyIdAndWmsConfigIdAndCategoryType(
                companyId, effectiveConfigId, cat
        );
        Map<String, WmsTransactionRefConfig> existingMap = new HashMap<>();
        for (WmsTransactionRefConfig existing : existingEntities) {
            if (existing.getTransCode() != null) {
                existingMap.put(existing.getTransCode().trim(), existing);
            }
        }

        if (dtos == null || dtos.isEmpty()) {
            if (!existingEntities.isEmpty()) {
                transactionRefRepo.deleteAll(existingEntities);
                transactionRefRepo.flush();
            }
            return List.of();
        }

        TenantWmsConfig wmsProfile = getWmsConfig(context);
        boolean isLayer3Enabled = wmsProfile != null && wmsProfile.isEnableWarehouseLogistics();

        Set<String> seenTransCodes = new HashSet<>();
        List<WmsTransactionRefConfig> entitiesToSave = new ArrayList<>();
        Instant now = currentTime(context);
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        for (WmsTransactionRefConfigDTO dto : dtos) {
            if (dto.getTransCode() == null || dto.getTransCode().isBlank()) {
                throw new BusinessException("Mã loại giao dịch không được để trống");
            }
            String code = dto.getTransCode().trim();
            if (!seenTransCodes.add(code)) {
                throw new BusinessException("Loại giao dịch " + code + " bị trùng lặp trong danh sách cấu hình");
            }

            List<String> sources = dto.getRefSources() != null ? dto.getRefSources() : List.of();
            boolean hasGroup1 = sources.contains("DO") || sources.contains("REQ_GI");
            boolean hasGroup2 = sources.contains("PICKING");
            boolean hasGroup3 = sources.contains("MRP");

            int activeGroups = (hasGroup1 ? 1 : 0) + (hasGroup2 ? 1 : 0) + (hasGroup3 ? 1 : 0);
            if (activeGroups > 1) {
                throw new BusinessException("Loại giao dịch " + code + " không thể chọn đồng thời các nhóm nguồn khác nhau (DO/Yêu cầu xuất kho, Lấy hàng, MRP)");
            }

            if (hasGroup2 && !isLayer3Enabled) {
                throw new BusinessException("Không thể chọn nguồn Lấy hàng cho loại giao dịch " + code + " khi Tầng 3 (Tác nghiệp theo vị trí) đang tắt");
            }

            if (hasGroup1 && isLayer3Enabled) {
                throw new BusinessException("Không thể chọn nguồn Lệnh xuất hàng (DO) / Yêu cầu xuất kho cho loại giao dịch " + code + " khi Tầng 3 (Tác nghiệp theo vị trí) đang bật");
            }

            WmsTransactionRefConfig entity = existingMap.remove(code);
            if (entity != null) {
                // Tái sử dụng ID đã có để UPDATE, tránh lỗi duplicate key trên bảng DB
                entity.setTransName(dto.getTransName());
                entity.setRefSources(WmsTransactionRefConfigDTO.joinSources(sources));
                entity.setStatus(ApplicationConstants.STATUS_ACTIVE);
                entity.setUpdateBy(creator);
                entity.setModifiedDate(now);
            } else {
                entity = WmsTransactionRefConfig.builder()
                        .companyId(companyId)
                        .wmsConfigId(effectiveConfigId)
                        .categoryType(cat)
                        .transCode(code)
                        .transName(dto.getTransName())
                        .refSources(WmsTransactionRefConfigDTO.joinSources(sources))
                        .status(ApplicationConstants.STATUS_ACTIVE)
                        .createBy(creator)
                        .createDate(now)
                        .updateBy(creator)
                        .modifiedDate(now)
                        .build();
            }
            entitiesToSave.add(entity);
        }

        // Xóa những dòng cấu hình đã bị gỡ bỏ khỏi bảng
        if (!existingMap.isEmpty()) {
            transactionRefRepo.deleteAll(existingMap.values());
            transactionRefRepo.flush();
        }

        List<WmsTransactionRefConfig> saved = transactionRefRepo.saveAll(entitiesToSave);
        transactionRefRepo.flush();

        return saved.stream().map(this::toTransactionRefConfigDTO).toList();
    }


    @Transactional(readOnly = true)
    public boolean isRefSourceEnabled(Long companyId, String transCode, String categoryType, String refSource) {
        if (companyId == null || transCode == null || transCode.isBlank() || refSource == null) {
            return false;
        }
        String cat = (categoryType != null && !categoryType.isBlank()) ? categoryType.toUpperCase().trim() : "EXPORT";
        TenantWmsConfig active = getWmsConfig(RequestContext.builder().companyId(companyId).build());
        Long configId = active != null ? active.getId() : null;
        if (configId != null && configId > 0) {
            Optional<WmsTransactionRefConfig> configOpt = transactionRefRepo.findByCompanyIdAndWmsConfigIdAndCategoryTypeAndTransCodeAndStatus(
                    companyId, configId, cat, transCode.trim(), ApplicationConstants.STATUS_ACTIVE
            );
            if (configOpt.isPresent()) {
                return WmsTransactionRefConfigDTO.parseSources(configOpt.get().getRefSources()).contains(refSource);
            }
        }
        return transactionRefRepo.findFirstByCompanyIdAndCategoryTypeAndTransCodeAndStatusOrderByIdDesc(
                companyId, cat, transCode.trim(), ApplicationConstants.STATUS_ACTIVE
        ).map(cfg -> WmsTransactionRefConfigDTO.parseSources(cfg.getRefSources()).contains(refSource))
        .orElse(false);
    }

    private WmsTransactionRefConfigDTO toTransactionRefConfigDTO(WmsTransactionRefConfig e) {
        return WmsTransactionRefConfigDTO.builder()
                .id(e.getId())
                .wmsConfigId(e.getWmsConfigId())
                .categoryType(e.getCategoryType())
                .transCode(e.getTransCode())
                .transName(e.getTransName())
                .refSources(WmsTransactionRefConfigDTO.parseSources(e.getRefSources()))
                .build();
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
                .transferCreationMode(ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode())
                .pickingLocationMode(ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode())
                .allowPartialIssue(true)
                .allowPartialRequestClose(true)
                .overIssuePolicy(ApplicationConstants.WmsOverIssuePolicy.STRICT.getCode())
                .build();
    }
}
