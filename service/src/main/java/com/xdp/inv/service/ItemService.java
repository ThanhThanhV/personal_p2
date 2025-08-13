package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.respons.ItemSuggestResponse;
import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemRepo;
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
public class ItemService {
    @Autowired
    private ItemRepo repo;

    @Autowired
    private CategoryService categoryService;

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, ItemRequest request) {
        repo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode()).ifPresent(item -> {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_code_exists);
        });
    }

    private void valid(RequestContext context, ItemRequest request) {
        if (StringUtils.isEmpty(request.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_code_required);
        }
        if (StringUtils.isEmpty(request.getName())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_name_required);
        }
        if (StringUtils.isEmpty(request.getUnit())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_unit_required);
        }
    }

    @Transactional
    public Item create(RequestContext context, ItemRequest request) {
        valid(context, request);
        checkExists(context, request);
        return repo.save(Item.of(context, request));
    }

    @Transactional
    public Item update(RequestContext context, Long id, ItemRequest request) {
        Item item = findById(context, id);
        valid(context, request);
        item.updateFrom(context, request);
        return repo.save(item);
    }

    @Transactional
    public Item disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional
    public Item changeStatus(RequestContext context, Long id, Integer status) {
        Item item = findById(context, id);
        item.changeStatus(context, status);
        return item;
    }

    @Transactional
    public Item enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional(readOnly = true)
    public Item findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, id));
    }

    @Transactional(readOnly = true)
    public List<Item> findByCategoryId(RequestContext context, Long categoryId) {
        return repo.findByCompanyIdAndCategoryId(context.getCompanyId(), categoryId);
    }

    @Transactional(readOnly = true)
    public Page<Item> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }


    @Transactional(readOnly = true)
    public Page<ItemSuggestResponse> getSuggest(RequestContext context, String keyword, Pageable pageable) {
        return repo.getSuggest(context.getCompanyId(), keyword,pageable);
    }

    @Transactional(readOnly = true)
    public Page<Item> getAllByCategoryId(RequestContext context, Long categoryId, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndCategoryId(context.getCompanyId(), categoryId, keyword, status, pageable);
    }
}