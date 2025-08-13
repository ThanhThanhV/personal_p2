package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.inv.dto.request.SiteRequest;
import com.xdp.inv.model.Site;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.utils.ApplicationConstants;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SiteService {
    @Autowired
    private SiteRepo repo;

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, SiteRequest request) {
        repo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode()).ifPresent(site -> {
            throw new BusinessException(ApplicationConstants.ValidationCode.site_code_exists);
        });
    }

    private void valid(SiteRequest request) {
        if (StringUtils.isEmpty(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.site_code_required);
        }
        if (StringUtils.isEmpty(request.getName())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.site_name_required);
        }
    }

    @Transactional
    public Site create(RequestContext context, SiteRequest request) {
        valid(request);
        checkExists(context, request);
        return repo.save(Site.of(context, request));
    }

    @Transactional
    public Site update(RequestContext context, Long id, SiteRequest request) {
        Site site = findById(context, id);
        valid(request);
        site.updateFrom(context, request);
        return repo.save(site);
    }

    @Transactional
    public Site disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public Site changeStatus(RequestContext context, Long id, Integer status) {
        Site site = findById(context, id);
        site.changeStatus(context, status);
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
    public Page<Site> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }
}