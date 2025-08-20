package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.inv.dto.respons.BaseCategory;
import com.xdp.inv.model.Category;
import com.xdp.inv.repository.CategoryRepo;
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
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class CategoryService {
    @Autowired
    private CategoryRepo repo;

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, CategoryRequest request) {
        repo.findByCompanyIdAndTypeAndCode(context.getCompanyId(), request.getType(), request.getCode()).ifPresent(category -> {
            throw new BusinessException(ApplicationConstants.ValidationCode.category_type_code_exits);
        });
    }


    private void valid(CategoryRequest request) {
        if (StringUtils.isEmpty(request.getType())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.category_type_required);
        }
        if (StringUtils.isEmpty(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.category_code_required);
        }
    }

    @Transactional
    public Category create(RequestContext context, CategoryRequest request) {
        valid(request);
        checkExists(context, request);
        return repo.save(Category.of(context, request));
    }

    @Transactional
    public Category update(RequestContext context, Long id, CategoryRequest request) throws Exception {
        Category category = findById(context, id);
        valid(request);
        category.updateFrom(context, request);
        return repo.save(category);
    }

    @Transactional
    public Category disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public Category changeStatus(RequestContext context, Long id, Integer status) {
        Category category = findById(context, id);
        category.changeStatus(context, status);
        return category;
    }

    @Transactional
    public Category enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public Category findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id).orElseThrow(() -> new EntityNotFoundException(Category.class, id));
    }

    @Transactional(readOnly = true)
    public Stream<BaseCategory> findByIds(RequestContext context, Set<Long> ids) {
        return repo.findByIds(context.getCompanyId(), ids);
    }


    @Transactional(readOnly = true)
    public Page<Category> findByType(RequestContext context, String type, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndType(context.getCompanyId(), type, keyword, status, pageable);
    }


    @Transactional(readOnly = true)
    public Page<Category> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

} 