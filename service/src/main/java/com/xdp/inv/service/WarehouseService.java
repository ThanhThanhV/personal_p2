package com.xdp.inv.service;

import com.xdp.inv.dto.response.LocationResolved;
import com.xdp.inv.dto.response.WarehouseFlatNode;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.dto.response.WarehouseSiteResponse;
import com.xdp.inv.dto.search.WarehouseSearch;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.repository.custom.WarehouseCustomRepo;
import com.xdp.inv.utils.MapUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseService {

    final WarehouseRepo repo;

    final WarehouseCustomRepo customRepo;

    final SiteService siteService;

    final WarehouseClient warehouseClient;

    final WarehouseLocationService warehouseLocationService;

    final WarehouseLocationRepo warehouseLocationRepo;

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, WarehouseDTO dto) {
        repo.findByCompanyIdAndCode(context.getCompanyId(), dto.getCode()).ifPresent(warehouse -> {
            throw new BusinessException(ApplicationConstants.ValidationCode.code_exists);
        });
    }

    private void valid(RequestContext context, WarehouseDTO dto) {
        if (StringUtils.isEmpty(dto.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_code_required);
        }
        if (StringUtils.isEmpty(dto.getName())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_name_required);
        }
        if (ObjectUtils.isEmpty(dto.getSiteId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_site_required);
        }

        // Validate dimensions if provided
        if (dto.getLength() != null || dto.getWidth() != null || dto.getHeight() != null) {
            if (dto.getDimensionUnit() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_dimension_unit_required);
            }
        }
        // Validate capacity if provided
        if (dto.getMaxWeight() != null && dto.getWeightUnit() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_weight_unit_required);
        }

        // Validate Site config
        validateConfigSite(context, dto.getSiteId(), "warehouse");
    }

    private void validateConfigSite(RequestContext context, Long siteId, String checkType) {
        Site site = siteService.findById(context, siteId);
        Map<String, Object> warehouseConfig = SiteService.normalizeWarehouseConfig(site);
        ApplicationConstants.WarehouseType maxType = ApplicationConstants.WarehouseType.fromValue(
                warehouseConfig.get("maxType").toString()
        );

        ApplicationConstants.WarehouseType newType = ApplicationConstants.WarehouseType.fromValue(checkType);
        if (!maxType.allowType(newType)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_exceeding_level
            );
        }
    }

    @Transactional
    public Warehouse create(RequestContext context, WarehouseDTO dto) {
        valid(context, dto);
        checkExists(context, dto);
        Warehouse warehouse = repo.save(Warehouse.of(context, dto));

        // Sync Cache
        WarehouseDTO warehouseDTO = MapperUtils.copy(warehouse, new WarehouseDTO());
        warehouseClient.putCache(context, List.of(warehouseDTO));

        // Send event notification
        sendWareHouseEvent(context, warehouse, ApplicationConstants.CMD_CREATE);

        return warehouse;
    }

    @Transactional
    public Warehouse update(RequestContext context, Long id, WarehouseDTO dto) {
        Warehouse warehouse = findById(context, id);
        valid(context, dto);
        warehouse.update(context, dto);
        warehouse = repo.save(warehouse);

        // Sync Cache
        WarehouseDTO warehouseDTO = MapperUtils.copy(warehouse, new WarehouseDTO());
        warehouseClient.putCache(context, List.of(warehouseDTO));

        // Send event notification
        sendWareHouseEvent(context, warehouse, ApplicationConstants.CMD_UPDATE);
        return warehouse;
    }

    @Transactional
    public Warehouse disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public Warehouse changeStatus(RequestContext context, Long id, Integer status) {
        Warehouse warehouse = findById(context, id);
        warehouse.changeStatus(context, status);
        Warehouse warehouseUpdated = repo.save(warehouse);
        sendWareHouseEvent(context, warehouseUpdated, ApplicationConstants.CMD_CREATE);

        // Sync Cache
        WarehouseDTO warehouseDTO = MapperUtils.copy(warehouseUpdated, new WarehouseDTO());
        warehouseClient.putCache(context, List.of(warehouseDTO));

        return warehouse;
    }

    @Transactional
    public Warehouse enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public Warehouse findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Warehouse.class, id));
    }

    @Transactional(readOnly = true)
    public Stream<Warehouse> findByIds(RequestContext context, Set<Long> ids) {
        return repo.findByCompanyIdAndIdIn(context.getCompanyId(), ids);
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getListByIds(RequestContext context, Set<Long> ids) {
        return new ArrayList<>(getMapByIds(context, ids).values());
    }

    public Map<Long, WarehouseDTO> getMapByIds(RequestContext context, Set<Long> ids) {
        Map<Long, WarehouseDTO> results = new ConcurrentHashMap<>();
        if (ObjectUtils.isEmpty(ids)) {
            return results;
        }
        Set<Long> finds = new HashSet<>(ids);
        Map<Long, WarehouseDTO> cached = warehouseClient.getCacheByIds(context, finds);

        if (ObjectUtils.isNotEmpty(cached)) {
            results.putAll(cached);
            finds.removeAll(cached.keySet());
        }

        if (ObjectUtils.isEmpty(finds)) {
            return results;
        }

        Map<Long, WarehouseDTO> missDTOs = repo.getByIds(context.getCompanyId(), new HashSet<>(finds))
                .collect(Collectors.toMap(WarehouseDTO::getId, dto -> dto));

        if (ObjectUtils.isNotEmpty(missDTOs)) {
            warehouseClient.putCache(context, missDTOs.values().stream().toList());
        }

        results.putAll(missDTOs);
        return results;
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getByCodes(RequestContext context, Set<String> codes) {
        List<WarehouseDTO> results = new ArrayList<>();
        Set<String> finds = new HashSet<>(codes);
        Map<String, WarehouseDTO> cached = warehouseClient.getMapByCodes(context, finds);

        if (ObjectUtils.isNotEmpty(cached)) {
            results.addAll(cached.values());
            finds.removeAll(cached.keySet());
        }

        if (ObjectUtils.isEmpty(finds)) {
            return results;
        }

        List<WarehouseDTO> missDTOs = repo.getByCodes(context.getCompanyId(), new HashSet<>(finds)).toList();
        warehouseClient.putCache(context, missDTOs);
        results.addAll(missDTOs);
        return results;
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> findByCodes(RequestContext context, Set<String> codes) {
        return repo.getByCodes(context.getCompanyId(), new HashSet<>(codes)).toList();
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getBySiteIds(RequestContext context, Set<Long> siteIds) {
        try (Stream<WarehouseDTO> stream = repo.getBySiteIds(context.getCompanyId(), siteIds)) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public List<Warehouse> findBySiteId(RequestContext context, Long siteId, Integer status) {
        return repo.findByCompanyIdAndSiteIdAndStatus(context.getCompanyId(), siteId, status).toList();
    }

    @Transactional(readOnly = true)
    public Page<Warehouse> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getAll(RequestContext context, WarehouseSearch search) {
        return repo.getAll(context.getCompanyId(), search.getTypes(), search.getStatus()).toList();
    }

    @Transactional(readOnly = true)
    public Page<Warehouse> searchBySiteId(RequestContext context, Long siteId, BasicSearch search, Pageable pageable) {
        return repo.searchBySiteId(context.getCompanyId(), siteId, search.getKeyword(), search.getStatus(), pageable);
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getListBy(RequestContext context, WarehouseSearch search) {
        return customRepo.getListBy(context, search);
    }

    @Transactional(readOnly = true)
    public Map<Long, WarehouseDTO> getMapDTOByIds(RequestContext context, Set<Long> ids) {
        return repo.getByIds(context.getCompanyId(), ids)
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(WarehouseDTO::getId, Function.identity(), (a, b) -> a));
    }

    /*@Transactional(readOnly = true)
    public List<WarehouseSiteResponse> getWarehouseSite(RequestContext context) {
        return repo.getAllWarehouseSite(context.getCompanyId(), Set.of("warehouse"), ApplicationConstants.ENTITY_ACTIVE);
    }*/

    @Transactional(readOnly = true)
    public List<WarehouseResponse> getAllWarehouse(RequestContext context) {
        try (Stream<WarehouseResponse> response = repo.getAllWarehouse(context.getCompanyId(), Set.of("#"))) {
            return response.toList();
        }
    }

    private void sendWareHouseEvent(RequestContext context, Warehouse warehouse, String action) {
        try {
            EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
            Map<String, Object> payload = new HashMap<>();

            Map<String, Object> siteInfo = MapUtils.toMap(warehouse);
            payload.put("warehouse", siteInfo);
            payload.put("action", action);
            payload.put("entity", "warehouse");
            payload.put("uid", warehouse.getCreateBy() != null ? warehouse.getCreateBy() : "system");

            eventRequest.setPayload(payload);
            eventRequest.setCompanyId(context.getCompanyId());
            eventRequest.setEvent("sync-entity");

            StaticContextAccessor.getBean(EventPublish.class)
                    .publish("md-service", context.getCompanyId(), eventRequest);

            log.debug("Published warehouse event: {} for warehouse: {}", action, warehouse.getId());
        } catch (Exception e) {
            log.error("Failed to send warehouse event for warehouse: {}", warehouse.getId(), e);
        }
    }

    @Transactional(readOnly = true)
    public Map<Long, WarehouseSiteResponse> getWareHouseActive(RequestContext context, Set<Long> ids) {
        return repo.getAllWarehouseByIds(context.getCompanyId(), ids, ApplicationConstants.ENTITY_ACTIVE).collect(Collectors.toMap(WarehouseSiteResponse::getId, item -> item));
    }

    @Transactional(readOnly = true)
    public Stream<WarehouseResponse> findWarehouseByIds(RequestContext context, Set<Long> findIds) {
        return warehouseLocationService.findWarehouseByIds(context, findIds);
    }

    @Transactional(readOnly = true)
    public Stream<WarehouseResponse> findPathNameByIds(
            RequestContext context,
            Set<Long> findIds
    ) {
        return warehouseLocationService.findPathNameByIds(context, findIds);
    }

    public Map<Long, LocationResolved> buildLocationMap(Long companyId) {
        return warehouseLocationService.buildLocationMap(companyId);
    }

    @Transactional(readOnly = true)
    public List<Warehouse> findBySiteIdIn(RequestContext context, List<Long> siteId, Integer status) {
        return repo.findByCompanyIdAndSiteIdInAndStatus(context.getCompanyId(), siteId, status).toList();
    }

    @Transactional(readOnly = true)
    public List<WarehouseFlatNode> getWarehouseTree(RequestContext context, WarehouseSearch search) {
        Long companyId = context.getCompanyId();

        String keyword = StringUtils.trimToNull(search.getKeyword());
        boolean hasSearch = keyword != null;

        Set<Long> allowedSiteIds = resolveAllowedActiveSiteIds(context, search);
        if (allowedSiteIds != null && allowedSiteIds.isEmpty()) {
            return Collections.emptyList();
        }

        List<Warehouse> warehouses = allowedSiteIds == null
                ? repo.findByCompanyIdAndStatus(companyId, 1)
                : repo.findByCompanyIdAndSiteIdInAndStatus(companyId, new ArrayList<>(allowedSiteIds), 1).toList();

        if (warehouses.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> siteIds = warehouses.stream()
                .map(Warehouse::getSiteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, SiteDTO> sitesMap = siteService.getMapByIds(context, siteIds);

        // Nếu không filter site cụ thể thì vẫn loại warehouse thuộc site inactive
        if (allowedSiteIds == null) {
            warehouses = warehouses.stream()
                    .filter(w -> {
                        SiteDTO site = sitesMap.get(w.getSiteId());
                        return site != null && Objects.equals(site.getStatus(), 1);
                    })
                    .toList();
        }

        if (warehouses.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, Warehouse> warehouseMap = warehouses.stream()
                .collect(Collectors.toMap(Warehouse::getId, Function.identity()));

        Set<Long> warehouseIds = warehouseMap.keySet();

        Map<Long, WarehouseLocation> locationsMap;
        Set<Long> keptWarehouseIds = new HashSet<>();

        if (hasSearch) {
            String kw = keyword.toLowerCase();

            for (Warehouse w : warehouses) {
                String code = StringUtils.defaultString(w.getCode()).toLowerCase();
                String name = StringUtils.defaultString(w.getName()).toLowerCase();

                if (code.contains(kw) || name.contains(kw)) {
                    keptWarehouseIds.add(w.getId());
                }
            }

            locationsMap = loadMatchedLocationsWithParents(companyId, warehouseIds, keyword);

            for (WarehouseLocation wl : locationsMap.values()) {
                if (wl.getWarehouseId() != null && warehouseMap.containsKey(wl.getWarehouseId())) {
                    keptWarehouseIds.add(wl.getWarehouseId());
                }
            }
        } else {
            locationsMap = warehouseLocationRepo
                    .findByCompanyIdAndWarehouseIdIn(companyId, warehouseIds)
                    .stream()
                    .filter(loc -> Objects.equals(loc.getStatus(), 1))
                    .collect(Collectors.toMap(WarehouseLocation::getId, Function.identity()));
        }

        List<WarehouseFlatNode> result = new ArrayList<>();

        for (Warehouse w : warehouses) {
            if (hasSearch && !keptWarehouseIds.contains(w.getId())) {
                continue;
            }

            SiteDTO site = sitesMap.get(w.getSiteId());

            result.add(WarehouseFlatNode.builder()
                    .id(w.getId())
                    .code(w.getCode())
                    .name(w.getName())
                    .type("warehouse")
                    .parentId(0L)
                    .siteId(w.getSiteId())
                    .siteCode(site != null ? site.getCode() : "")
                    .siteName(site != null ? site.getName() : "")
                    .maxLocationType(w.getMaxLocationType())
                    .status(w.getStatus())
                    .build());
        }

        for (WarehouseLocation wl : locationsMap.values()) {
            Warehouse wh = warehouseMap.get(wl.getWarehouseId());
            if (wh == null) {
                continue;
            }

            SiteDTO site = sitesMap.get(wh.getSiteId());

            Long parentId = wl.getParentId();
            if (parentId == null || parentId.equals(0L)) {
                parentId = wl.getWarehouseId();
            }

            result.add(WarehouseFlatNode.builder()
                    .id(wl.getId())
                    .code(wl.getCode())
                    .name(wl.getName())
                    .type(wl.getType())
                    .parentId(parentId)
                    .siteId(wh.getSiteId())
                    .siteCode(site != null ? site.getCode() : "")
                    .siteName(site != null ? site.getName() : "")
                    .status(wl.getStatus())
                    .build());
        }

        return result;
    }

    private Set<Long> resolveAllowedActiveSiteIds(RequestContext context, WarehouseSearch search) {
        boolean hasSiteIds = search.getSiteIds() != null && !search.getSiteIds().isEmpty();
        boolean hasSiteCodes = search.getSiteCodes() != null && !search.getSiteCodes().isEmpty();

        if (!hasSiteIds && !hasSiteCodes) {
            return null;
        }

        Set<Long> result = new HashSet<>();

        if (hasSiteIds) {
            siteService.getMapByIds(context, search.resolveSiteIds())
                    .values()
                    .stream()
                    .filter(s -> Objects.equals(s.getStatus(), 1))
                    .map(SiteDTO::getId)
                    .forEach(result::add);
        }

        if (hasSiteCodes) {
            siteService.getByCodes(context, search.getSiteCodes())
                    .stream()
                    .filter(s -> Objects.equals(s.getStatus(), 1))
                    .map(SiteDTO::getId)
                    .forEach(result::add);
        }

        return result;
    }

    private Map<Long, WarehouseLocation> loadMatchedLocationsWithParents(
            Long companyId,
            Set<Long> warehouseIds,
            String keyword
    ) {
        if (warehouseIds == null || warehouseIds.isEmpty()) {
            return new HashMap<>();
        }

        Map<Long, WarehouseLocation> result = new HashMap<>();

        List<WarehouseLocation> matchedLocations =
                warehouseLocationRepo.findMatchedLocations(companyId, warehouseIds, true, keyword);

        matchedLocations.stream()
                .filter(loc -> Objects.equals(loc.getStatus(), 1))
                .forEach(loc -> result.put(loc.getId(), loc));

        Set<Long> parentIds = matchedLocations.stream()
                .map(WarehouseLocation::getParentId)
                .filter(id -> id != null && !id.equals(0L))
                .collect(Collectors.toSet());

        int depth = 0;
        while (!parentIds.isEmpty() && depth++ < 20) {
            parentIds.removeIf(result::containsKey);
            if (parentIds.isEmpty()) {
                break;
            }

            List<WarehouseLocation> parents =
                    warehouseLocationRepo.findAllByCompanyIdAndIdIn(companyId, parentIds);

            parents.stream()
                    .filter(loc -> Objects.equals(loc.getStatus(), 1))
                    .forEach(loc -> result.put(loc.getId(), loc));

            parentIds = parents.stream()
                    .map(WarehouseLocation::getParentId)
                    .filter(id -> id != null && !id.equals(0L))
                    .collect(Collectors.toSet());
        }

        return result;
    }

}