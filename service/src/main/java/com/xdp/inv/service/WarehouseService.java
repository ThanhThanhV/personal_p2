package com.xdp.inv.service;

import com.xdp.inv.dto.response.LocationResolved;
import com.xdp.inv.dto.response.PathResponse;
import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.dto.response.WarehouseSiteResponse;
import com.xdp.inv.dto.search.WarehouseSearch;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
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
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.WarehouseType;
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

    // final WarehouseCacheService warehouseCacheService;

    final SiteService siteService;

    final WarehouseClient warehouseClient;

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
        if (StringUtils.isEmpty(dto.getType())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_type_required);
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

        // Validate Site
        validateConfigSite(context, dto.getSiteId(), dto.getType());
    }

    private void validateConfigSite(RequestContext context, Long siteId, String checkType) {
        Site site = siteService.findById(context, siteId);

        WarehouseType newType = WarehouseType.fromValue(checkType);

        Map<String, Object> warehouseConfig = SiteService.normalizeWarehouseConfig(site);

        WarehouseType maxType = WarehouseType.fromValue(
                warehouseConfig.get("maxType").toString()
        );

        if (!maxType.allowType(newType)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_exceeding_level
            );
        }
    }

    /*private void validateParentChild(Warehouse parent, WarehouseDTO child) {
        // Validate warehouse type hierarchy
        switch (parent.getType().toLowerCase()) {
            case "warehouse":
                if (!child.getType().equalsIgnoreCase("zone")) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_invalid_child_type);
                }
                break;
            case "zone":
                if (!child.getType().equalsIgnoreCase("rack")) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_invalid_child_type);
                }
                break;
            case "rack":
                if (!child.getType().equalsIgnoreCase("shelf")) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_invalid_child_type);
                }
                break;
            case "shelf":
                if (!child.getType().equalsIgnoreCase("bin")) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_invalid_child_type);
                }
                break;
            case "bin":
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_bin_no_children);
            default:
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_invalid_type);
        }
    }*/

    private void validateParentChild(Warehouse parent, WarehouseDTO child) {
        WarehouseType parentType = WarehouseType.fromValue(parent.getType());
        WarehouseType childType = WarehouseType.fromValue(child.getType());

        if (!parentType.canHaveChild()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_validate_invalid_type_no_children,
                    parentType.getValue()
            );
        }

        if (!parentType.isValidChild(childType.getValue())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_invalid_child_type,
                    parentType.getValue(),       // {0}
                    parentType.getChildValue()   // {1}
            );
        }
    }

    @Transactional
    protected void updateHierarchyFields(RequestContext context, Warehouse warehouse) {
        if (warehouse.getParentId() == null || (warehouse.getParentId().equals(0L))) {
            warehouse.setLevel(1);
            warehouse.setIsLeaf(true);
        } else {
            Warehouse parent = findById(context, warehouse.getParentId());
            warehouse.setLevel(parent.getLevel() + 1);
            warehouse.setIsLeaf(true);
            // Update parent's isLeaf status
            parent.setIsLeaf(false);
            repo.save(parent);
        }
    }

    @Transactional
    public Warehouse create(RequestContext context, WarehouseDTO dto) {
        valid(context, dto);
        // Validate parent if specified
        if (dto.getParentId() != null && !dto.getParentId().equals(0L)) {
            Warehouse parent = findById(context, dto.getParentId());
            validateParentChild(parent, dto);
        }
        checkExists(context, dto);
        // Xu ly path
        processPath(context, dto);
        Warehouse warehouse = repo.save(Warehouse.of(context, dto));
        updateHierarchyFields(context, warehouse);

        warehouse = repo.save(warehouse);

        // Gan vao cache
        WarehouseDTO warehouseDTO = MapperUtils.copy(warehouse, new WarehouseDTO());
        warehouseClient.putCache(context, List.of(warehouseDTO));

        // Send event notification
        sendWareHouseEvent(context, warehouse, ApplicationConstants.CMD_CREATE);

        return warehouse;
    }

    @Transactional
    public Warehouse update(RequestContext context, Long id, WarehouseDTO dto) {
        Warehouse warehouse = findById(context, id);

        // Store old parent ID to check if it changed
        Long oldParentId = warehouse.getParentId();

        valid(context, dto);

        if (ObjectUtils.isEmpty(dto.getPathCode())) {
            // Xu ly path
            processPath(context, dto);
        }

        warehouse.update(context, dto);

        // If parent changed, update hierarchy
        if (!java.util.Objects.equals(oldParentId, warehouse.getParentId())) {
            updateHierarchyFields(context, warehouse);
        }

        warehouse = repo.save(warehouse);

        // Gan vao cache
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
            // Gan vao cache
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
    public Page<Warehouse> getAllBySiteId(RequestContext context, Long siteId, BasicSearch search, Pageable pageable) {
        return repo.findByCompanyIdAndSiteId(context.getCompanyId(), siteId, search.getKeyword(), search.getStatus(), pageable);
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

    @Transactional(readOnly = true)
    public List<Warehouse> findChildren(RequestContext context, Long parentId) {
        return repo.findByCompanyIdAndParentId(context.getCompanyId(), parentId);
    }

    @Transactional(readOnly = true)
    public List<Warehouse> findRootWarehouses(RequestContext context) {
        return repo.findByCompanyIdAndParentIdIsNull(context.getCompanyId());
    }

    @Transactional(readOnly = true)
    public List<Warehouse> findByType(RequestContext context, String type) {
        return repo.findByCompanyIdAndType(context.getCompanyId(), type);
    }

    @Transactional(readOnly = true)
    public List<Warehouse> findLeafWarehouses(RequestContext context) {
        return repo.findByCompanyIdAndIsLeafTrue(context.getCompanyId());
    }

    @Transactional(readOnly = true)
    public List<WarehouseSiteResponse> getWarehouseSite(RequestContext context) {
        return repo.getAllWarehouseSite(context.getCompanyId(), Set.of("warehouse"), ApplicationConstants.ENTITY_ACTIVE);
    }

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

            // Convert warehouse to map
            Map<String, Object> siteInfo = MapUtils.toMap(warehouse);
            payload.put("warehouse", siteInfo);
            payload.put("action", action);
            payload.put("entity", "warehouse");
            payload.put("uid", warehouse.getCreateBy() != null ? warehouse.getCreateBy() : "system");

            eventRequest.setPayload(payload);
            eventRequest.setCompanyId(context.getCompanyId());
            eventRequest.setEvent("sync-entity");

            // Publish event
            StaticContextAccessor.getBean(EventPublish.class)
                    .publish("md-service", context.getCompanyId(), eventRequest);

            log.debug("Published warehouse event: {} for warehouse: {}", action, warehouse.getId());
        } catch (Exception e) {
            log.error("Failed to send warehouse event for warehouse: {}", warehouse.getId(), e);
            // Don't throw exception - event publishing should not break main flow
        }
    }

    @Transactional(readOnly = true)
    public Map<Long, WarehouseSiteResponse> getWareHouseActive(RequestContext context, Set<Long> ids) {
        return repo.getAllWarehouseByIds(context.getCompanyId(), ids, ApplicationConstants.ENTITY_ACTIVE).collect(Collectors.toMap(WarehouseSiteResponse::getId, item -> item));
    }

    @Transactional(readOnly = true)
    public Stream<WarehouseResponse> findWarehouseByIds(RequestContext context, Set<Long> findIds) {
        if (ObjectUtils.isEmpty(findIds)) {
            return Stream.empty();
        }
        return repo.findWarehouseByIds(context.getCompanyId(), findIds);
    }

    @Transactional(readOnly = true)
    public Stream<WarehouseResponse> findPathNameByIds(
            RequestContext context,
            Set<Long> findIds
    ) {
        if (ObjectUtils.isEmpty(findIds)) {
            return Stream.empty();
        }

        try (Stream<WarehouseResponse> stream = repo.findPathNameByIds(context.getCompanyId(), findIds)) {
            return stream.toList().stream();
        } catch (Exception e) {
            log.error("---> Error findPathNameByIds, companyId={}, ids={}, error={}", context.getCompanyId(), findIds, e.getMessage());
            return Stream.empty();
        }
    }

    private void processPath(RequestContext context, WarehouseDTO dto) {
        Long parentId = dto.getParentId();
        if (ObjectUtils.isEmpty(parentId) || parentId == 0L) {
            return;
        }

        Map<Long, PathResponse> dataByMap = repo.findRecursiveByIds(context.getCompanyId(), Set.of(parentId))
                .stream()
                .collect(Collectors.toMap(PathResponse::getId, Function.identity()));

        PathResponse data = dataByMap.get(parentId);
        if (ObjectUtils.isNotEmpty(data)) {
            dto.setPathCode(data.getPathCode());
            dto.setPathName(data.getPathName());
        }
    }

    public Map<Long, LocationResolved> buildLocationMap(Long companyId) {
        List<Warehouse> all = repo.findByCompanyId(companyId);
        Map<Long, Warehouse> warehouseMap = all.stream()
                .collect(Collectors.toMap(Warehouse::getId, Function.identity()));

        Map<Long, LocationResolved> result = new HashMap<>();
        for (Warehouse w : all) {
            // Xây dựng cho tất cả các warehouse, không chỉ cell
            LocationResolved resolved = new LocationResolved();
            resolved.setLocationId(w.getId());

            Warehouse current = w;
            while (current != null) {
                switch (current.getType()) {
                    case "warehouse":
                        resolved.setWarehouse(current.getName());
                        break;
                    case "zone":
                        resolved.setZone(current.getName());
                        break;
                    case "rack":
                        resolved.setRack(current.getName());
                        break;
                    case "cell":
                        resolved.setCell(current.getName());
                        break;
                    // Nếu có type khác, có thể bỏ qua
                }
                current = warehouseMap.get(current.getParentId());
            }
            result.put(w.getId(), resolved);
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<Warehouse> findBySiteIdIn(RequestContext context, List<Long> siteId, Integer status) {
        return repo.findByCompanyIdAndSiteIdInAndStatus(context.getCompanyId(), siteId, status).toList();
    }
}