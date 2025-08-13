package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.inv.dto.request.TransactionTypeRequest;
import com.xdp.inv.model.TransactionType;
import com.xdp.inv.repository.TransactionTypeRepo;
import com.xdp.inv.utils.ApplicationConstants;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class TransactionTypeService {
    @Autowired
    private TransactionTypeRepo repo;

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, TransactionTypeRequest request) {
        repo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode()).ifPresent(transactionType -> {
            throw new BusinessException(ApplicationConstants.ValidationCode.transaction_type_code_exists);
        });
    }

    private void valid(TransactionTypeRequest request) {
        if (StringUtils.isEmpty(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.transaction_type_code_required);
        }
        if (StringUtils.isEmpty(request.getName())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.transaction_type_name_required);
        }
        if (StringUtils.isEmpty(request.getModule())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.transaction_type_module_required);
        }
        if (request.getDirection() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.transaction_type_direction_required);
        }
    }

    @Transactional
    public TransactionType create(RequestContext context, TransactionTypeRequest request) {
        valid(request);
        checkExists(context, request);
        return repo.save(TransactionType.of(context, request));
    }

    @Transactional
    public TransactionType update(RequestContext context, Long id, TransactionTypeRequest request) {
        TransactionType transactionType = findById(context, id);
        valid(request);
        transactionType.updateFrom(context, request);
        return repo.save(transactionType);
    }

    @Transactional
    public TransactionType disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public TransactionType changeStatus(RequestContext context, Long id, Integer status) {
        TransactionType transactionType = findById(context, id);
        transactionType.changeStatus(context, status);
        return transactionType;
    }

    @Transactional
    public TransactionType enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public TransactionType findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(TransactionType.class, id));
    }

    @Transactional(readOnly = true)
    public List<TransactionType> findByModule(RequestContext context, String module) {
        return repo.findByCompanyIdAndModule(context.getCompanyId(), module);
    }

    @Transactional(readOnly = true)
    public Page<TransactionType> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<TransactionType> getAllByModule(RequestContext context, String module, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndModule(context.getCompanyId(), module, keyword, status, pageable);
    }
}