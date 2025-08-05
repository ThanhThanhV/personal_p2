package com.xdp.inv.service;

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
        // Check if site exists
        siteService.findById(context, request.getSiteId());
    }

    @Transactional
    public Warehouse create(RequestContext context, WarehouseRequest request) {
        valid(context, request);
        checkExists(context, request);
        return repo.save(Warehouse.of(context, request));
    }

    @Transactional
    public Warehouse update(RequestContext context, Long id, WarehouseRequest request) {
        Warehouse warehouse = findById(context, id);
        valid(context, request);
        warehouse.updateFrom(context, request);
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
}