package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.inv.dto.WarehouseRequest;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.utils.ApplicationConstants;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class WarehouseService {
    @Autowired
    private WarehouseRepo repo;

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
        
        // Validate parent if specified
        if (request.getParentId() != null) {
            Warehouse parent = findById(context, request.getParentId());
            validateParentChild(parent, request);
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
        if (request.getMaxVolume() != null && request.getVolumeUnit() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_volume_unit_required);
        }
        
        // Check if site exists
        siteService.findById(context, request.getSiteId());
    }
    
    private void validateParentChild(Warehouse parent, WarehouseRequest child) {
        // Validate warehouse type hierarchy
        switch (parent.getType().toLowerCase()) {
            case "warehouse":
                if (!child.getType().toLowerCase().equals("rack")) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_invalid_child_type);
                }
                break;
            case "rack":
                if (!child.getType().toLowerCase().equals("shelf")) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_invalid_child_type);
                }
                break;
            case "shelf":
                if (!child.getType().toLowerCase().equals("bin")) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_invalid_child_type);
                }
                break;
            case "bin":
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_bin_no_children);
            default:
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_invalid_type);
        }
    }
    
    private void updateHierarchyFields(Warehouse warehouse) {
        if (warehouse.getParentId() == null) {
            warehouse.setLevel(1);
            warehouse.setPath(warehouse.getId().toString());
            warehouse.setIsLeaf(true);
        } else {
            Warehouse parent = findById(new RequestContext(), warehouse.getParentId());
            warehouse.setLevel(parent.getLevel() + 1);
            warehouse.setPath(parent.getPath() + "/" + warehouse.getId());
            warehouse.setIsLeaf(true);
            
            // Update parent's isLeaf status
            parent.setIsLeaf(false);
            repo.save(parent);
        }
    }

    @Transactional
    public Warehouse create(RequestContext context, WarehouseRequest request) {
        valid(context, request);
        checkExists(context, request);
        Warehouse warehouse = repo.save(Warehouse.of(context, request));
        updateHierarchyFields(warehouse);
        return repo.save(warehouse);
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
            updateHierarchyFields(warehouse);
        }
        
        return repo.save(warehouse);
    }

    @Transactional
    public Warehouse disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public Warehouse changeStatus(RequestContext context, Long id, Integer status) {
        Warehouse warehouse = findById(context, id);
        warehouse.changeStatus(context, status);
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
    public List<Warehouse> findBySiteId(RequestContext context, Long siteId) {
        return repo.findByCompanyIdAndSiteId(context.getCompanyId(), siteId);
    }

    @Transactional(readOnly = true)
    public Page<Warehouse> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<Warehouse> getAllBySiteId(RequestContext context, Long siteId, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndSiteId(context.getCompanyId(), siteId, keyword, status, pageable);
    }
    
    @Transactional(readOnly = true)
    public List<Warehouse> findChildren(RequestContext context, Long parentId) {
        return repo.findByCompanyIdAndParentId(context.getCompanyId(), parentId);
    }
    
    @Transactional(readOnly = true)
    public List<Warehouse> findByPath(RequestContext context, String path) {
        return repo.findByCompanyIdAndPathStartingWith(context.getCompanyId(), path);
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
    
    @Transactional
    public void deleteWithChildren(RequestContext context, Long id) {
        Warehouse warehouse = findById(context, id);
        List<Warehouse> children = findByPath(context, warehouse.getPath());
        repo.deleteAll(children);
        
        // Update parent's isLeaf status if needed
        if (warehouse.getParentId() != null) {
            Warehouse parent = findById(context, warehouse.getParentId());
            List<Warehouse> remainingSiblings = findChildren(context, parent.getId());
            if (remainingSiblings.isEmpty()) {
                parent.setIsLeaf(true);
                repo.save(parent);
            }
        }
    }
}