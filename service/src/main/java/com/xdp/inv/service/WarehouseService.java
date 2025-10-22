package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.WarehouseRequest;
import com.xdp.inv.dto.response.WarehouseSiteResponse;
import com.xdp.inv.dto.search.BasicSearch;
import com.xdp.inv.dto.search.WareHouseSearch;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.repository.custom.WarehouseCustomRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.MapUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
public class WarehouseService {

    @Autowired
    private WarehouseRepo repo;

    @Autowired
    private WarehouseCustomRepo customRepo;

    @Autowired
    private SiteService siteService;

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, WarehouseRequest request) {
        repo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode()).ifPresent(warehouse -> {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_code_exists);
        });
    }

    private void valid(RequestContext context, WarehouseRequest request) {
        if (StringUtils.isEmpty(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_code_required);
        }
        if (StringUtils.isEmpty(request.getName())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_name_required);
        }
        if (request.getSiteId() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_site_required);
        }
        if (StringUtils.isEmpty(request.getType())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_type_required);
        }


        // Validate dimensions if provided
        if (request.getLength() != null || request.getWidth() != null || request.getHeight() != null) {
            if (request.getDimensionUnit() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_dimension_unit_required);
            }
        }
        // Validate capacity if provided
        if (request.getMaxWeight() != null && request.getWeightUnit() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_weight_unit_required);
        }

        // Check if site exists
        siteService.findById(context, request.getSiteId());
    }

    private void validateParentChild(Warehouse parent, WarehouseRequest child) {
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
    public Warehouse create(RequestContext context, WarehouseRequest request) {
        valid(context, request);
        // Validate parent if specified
        if (request.getParentId() != null && !request.getParentId().equals(0L)) {
            Warehouse parent = findById(context, request.getParentId());
            validateParentChild(parent, request);
        }
        checkExists(context, request);
        Warehouse warehouse = repo.save(Warehouse.of(context, request));
        updateHierarchyFields(context, warehouse);
        // Send event notification
        warehouse = repo.save(warehouse);
        sendWareHouseEvent(context, warehouse, ApplicationConstants.CMD_CREATE);
        return warehouse;
    }

    @Transactional
    public Warehouse update(RequestContext context, Long id, WarehouseRequest request) {
        Warehouse warehouse = findById(context, id);

        // Store old parent ID to check if it changed
        Long oldParentId = warehouse.getParentId();

        valid(context, request);
        warehouse.updateFrom(context, request);

        // If parent changed, update hierarchy
        if (!java.util.Objects.equals(oldParentId, warehouse.getParentId())) {
            updateHierarchyFields(context, warehouse);
        }
        warehouse = repo.save(warehouse);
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
    public List<Warehouse> findBySiteId(RequestContext context, Long siteId, Integer status) {
        return repo.findByCompanyIdAndSiteIdAndStatus(context.getCompanyId(), siteId, status).toList();
    }

    @Transactional(readOnly = true)
    public Page<Warehouse> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<Warehouse> getAllBySiteId(RequestContext context, Long siteId, BasicSearch search, Pageable pageable) {
        return repo.findByCompanyIdAndSiteId(context.getCompanyId(), siteId, search.getKeyword(), search.getStatus(), pageable);
    }

    @Transactional(readOnly = true)
    public List<WarehouseDTO> getListBy(RequestContext context, WareHouseSearch search) {
        return customRepo.getListBy(context, search);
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


}