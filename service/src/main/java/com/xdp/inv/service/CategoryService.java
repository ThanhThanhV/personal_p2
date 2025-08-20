package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.inv.model.Category;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.MapUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import lombok.extern.log4j.Log4j2;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@Service
@Log4j2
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
        Category category = Category.of(context, request);
        category = repo.save(category);
        sendMd(context, category, ApplicationConstants.CMD_CREATE);
        return category;
    }

    @Transactional
    public Category update(RequestContext context, Long id, CategoryRequest request) throws Exception {
        Category category = findById(context, id);
        valid(request);
        category.updateFrom(context, request);
        repo.save(category);
        sendMd(context, category, ApplicationConstants.CMD_UPDATE);
        return category;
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
    public Stream<Category> findByIds(RequestContext context, List<Long> ids) {
        return repo.findByCompanyIdAndIdIn(context.getCompanyId(), ids);
    }


    @Transactional(readOnly = true)
    public Page<Category> findByType(RequestContext context, String type, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndType(context.getCompanyId(), type, keyword, status, pageable);
    }


    @Transactional(readOnly = true)
    public Page<Category> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), keyword, status, pageable);
    }

    private void sendMd(RequestContext context, Category category, String action) {
        try {
            EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
            Map<String, Object> payload = new HashMap<>();
            Map<String, Object> itemInfo = MapUtils.toMap(category);
            payload.put("scm-category", itemInfo);
            payload.put("action", action);
            payload.put("entity", "scm-category");
            payload.put("uid", category.getCreateBy() != null ? category.getCreateBy() : "system");
            eventRequest.setPayload(payload);
            eventRequest.setCompanyId(context.getCompanyId());
            eventRequest.setEvent("sync-entity");
            StaticContextAccessor.getBean(EventPublish.class).publish("md-service", context.getCompanyId(), eventRequest);
            log.info("--------> eventRequest: {}", eventRequest);
            log.info("Item created event sent to Kafka successfully for item: {}", category.getCode());
        } catch (Exception ignored) {

        }
    }

} 