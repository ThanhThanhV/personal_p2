package com.xdp.inv.service;

import com.xdp.inv.dto.InvHeaderRequest;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class InvHeaderService {
    @Autowired
    private InvHeaderRepo repo;

    @Autowired
    private SiteService siteService;

    @Autowired
    private WarehouseService warehouseService;

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, InvHeaderRequest request) {
        if (StringUtils.isNotEmpty(request.getTransCode())) {
            repo.findByCompanyIdAndTransCode(context.getCompanyId(), request.getTransCode()).ifPresent(invHeader -> {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_trans_code_exists);
            });
        }
    }

    private void valid(RequestContext context, InvHeaderRequest request) {
        if (StringUtils.isEmpty(request.getTransCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_trans_code_required);
        }
        if (request.getTransDate() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_trans_date_required);
        }
        // Validate warehouse information if provided
        validateWarehouseInfo(context, request);
    }

    private void validWarehouse(RequestContext context, Long warehouseId, Long siteId) {
        if (siteId == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_site_required);
        }
        if (warehouseId == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_warehouse_required);
        }
        Warehouse warehouse = warehouseService.findById(context, warehouseId);
        // Check if warehouse belongs to the specified site
        if (!warehouse.getSiteId().equals(siteId)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_warehouse_site_mismatch);
        }

    }

    private void validateWarehouseInfo(RequestContext context, InvHeaderRequest request) {
        if (request.getFromWarehouse() != null && request.getToWarehouse() != null) {
            if (request.getFromWarehouse().equals(request.getToWarehouse()) &&
                    request.getFromSite().equals(request.getToSite())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_same_warehouse);
            }
        }
        validWarehouse(context, request.getFromWarehouse(), request.getFromSite());
        validWarehouse(context, request.getToWarehouse(), request.getToSite());
    }

    @Transactional
    public InvHeader create(RequestContext context, InvHeaderRequest request) {
        valid(context, request);
        checkExists(context, request);
        return repo.save(InvHeader.of(context, request));
    }

    @Transactional
    public InvHeader update(RequestContext context, Long id, InvHeaderRequest request) {
        InvHeader invHeader = findById(context, id);
        valid(context, request);
        invHeader.updateFrom(context, request);
        return repo.save(invHeader);
    }

    @Transactional
    public InvHeader disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public InvHeader changeStatus(RequestContext context, Long id, Integer status) {
        InvHeader invHeader = findById(context, id);
        invHeader.changeStatus(context, status);
        return invHeader;
    }

    @Transactional
    public InvHeader enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public InvHeader findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvHeader.class, id));
    }

    @Transactional(readOnly = true)
    public List<InvHeader> findByRefType(RequestContext context, String refType) {
        return repo.findByCompanyIdAndRefType(context.getCompanyId(), refType);
    }

    @Transactional(readOnly = true)
    public List<InvHeader> findByApplication(RequestContext context, String application) {
        return repo.findByCompanyIdAndApplication(context.getCompanyId(), application);
    }

    @Transactional(readOnly = true)
    public Page<InvHeader> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<InvHeader> getAllByRefType(RequestContext context, String refType, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndRefType(context.getCompanyId(), refType, keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<InvHeader> getAllByApplication(RequestContext context, String application, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndApplication(context.getCompanyId(), application, keyword, status, pageable);
    }
}
