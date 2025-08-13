package com.xdp.inv.service;

import com.xdp.inv.dto.request.InvHeaderRequest;
import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.model.InvHeader;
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

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, InvHeaderRequest request) {
        if (StringUtils.isNotEmpty(request.getCode())) {
            List<InvHeader> existingHeaders = repo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode());
            if (!existingHeaders.isEmpty()) {
                throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_exists);
            }
        }
    }

    private void valid(RequestContext context, InvHeaderRequest request) {
        if (StringUtils.isEmpty(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_code_required);
        }
        if (request.getTransDate() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inv_header_trans_date_required);
        }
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
    public Page<InvHeader> search(RequestContext context, InvHeaderSearch searchRequest, Pageable pageable) {
        // Validate search parameters
        if (searchRequest == null) {
            searchRequest = InvHeaderSearch.builder().build();
        }
        return repo.search(context.getCompanyId(), searchRequest.getKeyword(),
                searchRequest.getTranType(), searchRequest.getTranDate(), searchRequest.getInvoiceDate(), searchRequest.getStatus(), pageable);
    }


}
