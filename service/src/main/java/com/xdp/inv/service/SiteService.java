package com.xdp.inv.service;

import com.xdp.inv.dto.BaseResponse;
import com.xdp.inv.mobile.dto.response.SiteMobileResponse;
import com.xdp.inv.model.Involve;
import com.xdp.inv.model.Site;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.utils.MapUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
public class SiteService {

    @Autowired
    private SiteRepo repo;

    @Autowired
    private InvolveService involveService;

    @Autowired
    private SiteClient siteClient;

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, SiteDTO dto) {
        repo.findByCompanyIdAndCode(context.getCompanyId(), dto.getCode()).ifPresent(site -> {
            throw new BusinessException(ApplicationConstants.ValidationCode.site_validate_exists_code);
        });
    }

    private void validate(SiteDTO dto) {
        Optional.ofNullable(dto.getCode())
                .filter(StringUtils::isNotBlank)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.site_validate_required_code));

        Optional.of(dto.getCode())
                .filter(code -> code.length() <= 20)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.site_validate_max_length_code));

        Optional.ofNullable(dto.getName())
                .filter(StringUtils::isNotBlank)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.site_validate_required_name));

        Optional.of(dto.getName())
                .filter(name -> name.length() <= 255)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.site_validate_max_length_name));
    }

    @Transactional
    public Site create(RequestContext context, SiteDTO dto) {
        validate(dto);
        checkExists(context, dto);

        Site site = Site.of(context, dto);

        // Xu ly cau hinh kho
        normalizeWarehouseConfig(site);

        Site saveSite = repo.save(site);
        // Luu du lieu Thanh vien tham gia
        involveService.saveAll(Involve.of(context, Site.class.getSimpleName(), site.getId(), dto));
        // Send event notification
        sendSiteEvent(context, saveSite, ApplicationConstants.CMD_CREATE);

        // Update cache
        siteClient.putCache(context, List.of(saveSite.toDTO()));

        return saveSite;
    }

    @Transactional
    public Site update(RequestContext context, Long id, SiteDTO request) {
        Site site = findById(context, id);
        validate(request);
        site.update(context, request);

        // Xu ly cau hinh kho
        normalizeWarehouseConfig(site);

        Site updatedSite = repo.save(site);
        // Luu du lieu Thanh vien tham gia
        involveService.updateInvolves(context, Site.class.getSimpleName(), request);
        // Send event notification
        sendSiteEvent(context, updatedSite, ApplicationConstants.CMD_UPDATE);

        // Update cache
        siteClient.putCache(context, List.of(updatedSite.toDTO()));

        return updatedSite;
    }

    @Transactional
    public Site disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public Site changeStatus(RequestContext context, Long id, Integer status) {
        Site site = findById(context, id);
        site.changeStatus(context, status);
        Site updatedSite = repo.save(site);
        sendSiteEvent(context, updatedSite, ApplicationConstants.CMD_UPDATE);

        // Update cache
        siteClient.putCache(context, List.of(updatedSite.toDTO()));

        return site;
    }

    @Transactional
    public Site enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public Site findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Site.class, id));
    }

    @Transactional(readOnly = true)
    public Site findByCode(RequestContext context, String code) {
        return repo.findByCompanyIdAndCode(context.getCompanyId(), code)
                .orElseThrow(() -> new EntityNotFoundException(Site.class.getSimpleName(), code));
    }

    @Transactional(readOnly = true)
    public Stream<Site> findSiteByCodes(RequestContext context, Set<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return Stream.empty();
        }
        return repo.findByCompanyIdAndCodeIn(context.getCompanyId(), codes);
    }

    @Transactional(readOnly = true)
    public List<SiteDTO> getListByIds(RequestContext context, Set<Long> ids) {
        return new ArrayList<>(getMapByIds(context, ids).values());
    }

    public Map<Long, SiteDTO> getMapByIds(RequestContext context, Set<Long> ids) {
        Map<Long, SiteDTO> results = new ConcurrentHashMap<>();
        if (ObjectUtils.isEmpty(ids)) {
            return results;
        }
        Set<Long> finds = new HashSet<>(ids);
        Map<Long, SiteDTO> cached = siteClient.getCacheByIds(context, finds);

        if (ObjectUtils.isNotEmpty(cached)) {
            // Gan vao cache
            results.putAll(cached);
            finds.removeAll(cached.keySet());
        }

        if (ObjectUtils.isEmpty(finds)) {
            return results;
        }

        Map<Long, SiteDTO> missDTOs = repo.getByIds(context.getCompanyId(), new HashSet<>(finds))
                .collect(Collectors.toMap(SiteDTO::getId, dto -> dto));

        if (ObjectUtils.isNotEmpty(missDTOs)) {
            siteClient.putCache(context, missDTOs.values().stream().toList());
        }

        results.putAll(missDTOs);
        return results;
    }

    @Transactional(readOnly = true)
    public List<SiteDTO> getByCodes(RequestContext context, Set<String> codes) {
        List<SiteDTO> results = new ArrayList<>();
        Set<String> finds = new HashSet<>(codes);
        Map<String, SiteDTO> cached = siteClient.getMapByCodes(context, finds);

        if (ObjectUtils.isNotEmpty(cached)) {
            results.addAll(cached.values());
            finds.removeAll(cached.keySet());
        }

        if (ObjectUtils.isEmpty(finds)) {
            return results;
        }

        List<SiteDTO> missDTOs;
        try (Stream<SiteDTO> stream = repo.getByCodes(context.getCompanyId(), new HashSet<>(finds))) {
            missDTOs = stream.toList();
        }
        siteClient.putCache(context, missDTOs);
        results.addAll(missDTOs);
        return results;
    }

    @Transactional(readOnly = true)
    public List<SiteDTO> findByCodes(RequestContext context, Set<String> codes) {
        if (ObjectUtils.isEmpty(codes)) {
            return Collections.emptyList();
        }
        try (Stream<SiteDTO> stream = repo.getByCodes(context.getCompanyId(), new HashSet<>(codes))) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public Map<String, SiteDTO> findMapByCodes(RequestContext context, Set<String> codes) {
        if (ObjectUtils.isEmpty(codes)) {
            return Collections.emptyMap();
        }
        try (Stream<SiteDTO> stream = repo.getByCodes(context.getCompanyId(), new HashSet<>(codes))) {
            return stream.collect(Collectors.toMap(SiteDTO::getCode, Function.identity(), (existing, replacement) -> existing));
        }
    }

    @Transactional(readOnly = true)
    public List<SiteDTO> findByIds(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            return Collections.emptyList();
        }
        try (Stream<SiteDTO> stream = repo.getByIds(context.getCompanyId(), new HashSet<>(ids))) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public Map<Long, SiteDTO> findMapByIds(RequestContext context, Set<Long> ids) {
        if (ObjectUtils.isEmpty(ids)) {
            return Collections.emptyMap();
        }
        try (Stream<SiteDTO> stream = repo.getByIds(context.getCompanyId(), new HashSet<>(ids))) {
            return stream.collect(Collectors.toMap(SiteDTO::getId, Function.identity(), (existing, replacement) -> existing));
        }
    }

    @Transactional(readOnly = true)
    public Page<BaseResponse> search(RequestContext context, BasicSearch search, Pageable pageable) {
        return repo.search(context.getCompanyId(), context.getRequester(), search.getKeyword(), search.getStatus(), search.isPermission(), pageable);
    }

    @Transactional(readOnly = true)
    public Page<Site> siteSearch(RequestContext context, BasicSearch search, Pageable pageable) {
        return repo.search(context.getCompanyId(), search.getKeyword(), search.getStatus(), pageable);
    }

    /*@Transactional(readOnly = true)
    public Page<SiteMobileResponse> siteMobileSearch(RequestContext context, BasicSearch search, Pageable pageable) {
        return repo.search(context.getCompanyId(), search.getKeyword(), search.getStatus(), pageable)
                .map(site -> new SiteMobileResponse(
                        site.getId(),
                        site.getCode(),
                        site.getName(),
                        site.getAddress()
                ));
    }*/

    /*@Transactional(readOnly = true)
    public Map<Long, SiteDTO> getMapByIds(RequestContext context, Set<Long> ids) {
        try (Stream<SiteDTO> stream = repo.getByIds(context.getCompanyId(), ids)) {
            return stream.collect(Collectors.toMap(SiteDTO::getId, Function.identity()));
        }
    }*/

    @Deprecated
    @Transactional(readOnly = true)
    public String getConfigWarehouse(RequestContext context, Long siteId) {
        Site site = findById(context, siteId);
        Map<String, Object> config = site.getConfig();
        return Optional.ofNullable(config.get("warehouseConfig"))
                .map(m -> (Map<?, ?>) m)
                .map(m -> m.get("maxType"))
                .map(Object::toString)
                .orElse(ApplicationConstants.WarehouseType.WAREHOUSE.getValue());
    }

    @Transactional(readOnly = true)
    public String getConfigWarehouse(RequestContext context, String siteCode) {
        Site site = findByCode(context, siteCode);
        Map<String, Object> config = site.getConfig();
        return Optional.ofNullable(config.get("warehouseConfig"))
                .map(m -> (Map<?, ?>) m)
                .map(m -> m.get("maxType"))
                .map(Object::toString)
                .orElse(ApplicationConstants.WarehouseType.WAREHOUSE.getValue());
    }

    @Deprecated
    @Transactional(readOnly = true)
    public Boolean hasManageQuantity(RequestContext context, Long siteId) {
        Site site = findById(context, siteId);
        return hasManageType(site.getConfig(), ApplicationConstants.ManageType.QUANTITY.key());
    }

    @Transactional(readOnly = true)
    public Boolean hasManageQuantity(RequestContext context, String siteCode) {
        Site site = findByCode(context, siteCode);
        return hasManageType(site.getConfig(), ApplicationConstants.ManageType.QUANTITY.key());
    }

    @Deprecated
    @Transactional(readOnly = true)
    public Boolean hasManagePrice(RequestContext context, Long siteId) {
        Site site = findById(context, siteId);
        return hasManageType(site.getConfig(), ApplicationConstants.ManageType.PRICE.key());
    }

    @Transactional(readOnly = true)
    public Boolean hasManagePrice(RequestContext context, String siteCode) {
        Site site = findByCode(context, siteCode);
        return hasManageType(site.getConfig(), ApplicationConstants.ManageType.PRICE.key());
    }

    public static boolean hasManageType(Map<String, Object> config, String type) {
        if (ObjectUtils.isEmpty(config) || ObjectUtils.isEmpty(type)) return false;

        Object manageObj = config.get("manage");
        if (!(manageObj instanceof List<?> list)) {
            return false;
        }

        return list.stream()
                .filter(Objects::nonNull)
                .map(Object::toString)
                .anyMatch(type::equals);
    }

    @Transactional(readOnly = true)
    public List<SiteDTO> getAllSitesWithRole(RequestContext context) {
        List<Site> sites = repo.findByCompanyId(context.getCompanyId());
        if (sites.isEmpty()) return Collections.emptyList();

        Set<Long> siteIds = sites.stream().map(Site::getId).collect(Collectors.toSet());
        Map<Long, String> roleMap = buildRoleMap(siteIds,context);

        return sites.stream().map(site -> {
            SiteDTO dto = site.toDTO();
            dto.setRole(roleMap.getOrDefault(site.getId(), "none"));
            return dto;
        }).toList();
    }

    @Transactional(readOnly = true)
    public Map<Long, String> checkSiteRole(RequestContext context, Set<Long> siteIds) {
        if (ObjectUtils.isEmpty(siteIds)) return Collections.emptyMap();

        Map<Long, String> roleMap = buildRoleMap(siteIds, context);

        List<Long> unauthorized = siteIds.stream()
                .filter(id -> !roleMap.containsKey(id))
                .toList();

        if (!unauthorized.isEmpty()) {
            Map<Long, String> codeMap = repo.findAllByCompanyIdAndIdIn(context.getCompanyId(), new HashSet<>(unauthorized))
                    .stream()
                    .collect(Collectors.toMap(Site::getId, site -> ObjectUtils.defaultIfNull(site.getCode(), site.getId().toString())));

            StringBuilder msg = new StringBuilder("Tài khoản của bạn chưa được gắn vào quyền trong tổng kho/nhà máy sau: ");
            for (int i = 0; i < unauthorized.size(); i++) {
                if (i > 0) msg.append(", ");
                msg.append(codeMap.getOrDefault(unauthorized.get(i), unauthorized.get(i).toString()));
            }
            throw new BusinessException(msg.toString());
        }

        return roleMap;
    }

    private Map<Long, String> buildRoleMap(Set<Long> siteIds, RequestContext context) {
        List<Involve> involves = involveService.findSiteRolesByUid(siteIds, context);
        Map<Long, String> roleMap = new HashMap<>();
        for (Involve inv : involves) {
            // admin wins over member if duplicate
            roleMap.merge(inv.getEntityId(), inv.getRole(), (existing, incoming) ->
                    "admin".equals(existing) ? existing : incoming);
        }
        return roleMap;
    }

    @Transactional
    public void syncFromMasterData(RequestContext context, SiteDTO siteDTO) {
        // Lookup theo code (natural key SAP) — id snowflake md-service ≠ scm-inv nên không dùng id để match
        Site site = repo.findByCompanyIdAndCode(context.getCompanyId(), siteDTO.getCode())
                .map(existing -> {
                    existing.updateSyncMD(context, siteDTO);
                    return existing;
                })
                .orElseGet(() -> Site.syncFromMD(context, siteDTO));
        repo.save(site);

        // Put vao cache
        siteClient.putCache(context, List.of(site.toDTO()));
    }

    public static Map<String, Object> normalizeWarehouseConfig(Site site) {
        Map<String, Object> defaultWarehouseConfig = new HashMap<>();
        defaultWarehouseConfig.put("maxType", ApplicationConstants.WarehouseType.WAREHOUSE.getValue());

        return normalizeConfigField(
                site,
                "warehouseConfig",
                defaultWarehouseConfig
        );
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> normalizeConfigField(
            Site site,
            String field,
            Map<String, Object> defaultValue
    ) {
        if (site.getConfig() == null) {
            site.setConfig(new HashMap<>());
        }

        Map<String, Object> config = site.getConfig();

        Map<String, Object> fieldConfig = (Map<String, Object>) config.get(field);

        if (fieldConfig == null) {
            fieldConfig = new HashMap<>(defaultValue);
            config.put(field, fieldConfig);
            return fieldConfig;
        }

        defaultValue.forEach(fieldConfig::putIfAbsent);

        return fieldConfig;
    }

    private void sendSiteEvent(RequestContext context, Site site, String action) {
        try {
            EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
            Map<String, Object> payload = new HashMap<>();

            // Convert site to map
            Map<String, Object> siteInfo = MapUtils.toMap(site);
            payload.put("site", siteInfo);
            payload.put("action", action);
            payload.put("entity", "site");
            payload.put("uid", site.getCreateBy() != null ? site.getCreateBy() : "system");

            eventRequest.setPayload(payload);
            eventRequest.setCompanyId(context.getCompanyId());
            eventRequest.setEvent("sync-entity");

            // Publish event
            StaticContextAccessor.getBean(EventPublish.class)
                    .publish("md-service", context.getCompanyId(), eventRequest);

            log.debug("Published site event: {} for item: {}", action, site.getId());

        } catch (Exception e) {
            log.error("Failed to send site event for item: {}", site.getId(), e);
            // Don't throw exception - event publishing should not break main flow
        }
    }

}
