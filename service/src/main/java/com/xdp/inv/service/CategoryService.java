package com.xdp.inv.service;

import com.xdp.inv.cache.CategoryCache;
import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.inv.dto.response.BaseCategory;
import com.xdp.inv.dto.search.BasicSearch;
import com.xdp.inv.model.Category;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.utils.MapUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.kafka.service.EventPublish;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
public class CategoryService {
    @Autowired
    private CategoryRepo repo;

    @Autowired
    private CategoryCache cacheService;
    @Autowired
    private CategoryRepo categoryRepo;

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
        Category category = repo.save(Category.of(context, request));
        sendMd(context, category, ApplicationConstants.CMD_CREATE);
        cacheService.putCache(context, BaseCategory.of(category));
        return category;
    }

    @Transactional
    public void updateItemGoodsType(RequestContext requestContext, Category category) {
        if (category == null) return;

        // Chi xu ly cho goods-type + item
        if (!"goods-type".equalsIgnoreCase(category.getType())
                || !"item".equalsIgnoreCase(category.getItemType())) {
            return;
        }

        boolean stock = Optional.ofNullable(category.getProps())
                .map(p -> p.get("stock"))
                .filter(Boolean.class::isInstance)
                .map(Boolean.class::cast)
                .orElse(false);

        // Khong co stock || stock = false → update
        if (!stock) {
            repo.updateItemStock(
                    requestContext.getCompanyId(),
                    category.getId(),
                    true
            );
        }
    }

    @Transactional
    public Category update(RequestContext context, Long id, CategoryRequest request) throws Exception {
        Category category = findById(context, id);
        valid(request);
        category.updateFrom(context, request);
        Category updateCategory = repo.save(category);

        // Cap nhap hang hoa -> Stock
        updateItemGoodsType(context, updateCategory);

        sendMd(context, updateCategory, ApplicationConstants.CMD_UPDATE);
        cacheService.putCache(context, BaseCategory.of(updateCategory));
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
        Category updatedCategory = repo.save(category);
        // Send event notification
        sendMd(context, category, ApplicationConstants.CMD_UPDATE);
        // Update cache với BaseCategory representation
        cacheService.putCache(context, BaseCategory.of(updatedCategory));

        return updatedCategory;
    }

    @Transactional
    public Category enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional
    public Category findById(RequestContext context, Long id) {
        return repo.findByCompanyIdAndId(context.getCompanyId(), id).orElseThrow(() -> new EntityNotFoundException(Category.class, id));
    }

    @Transactional(readOnly = true)
    public Stream<BaseCategory> findByIds(RequestContext context, Set<Long> ids) {
        return repo.findByIds(context.getCompanyId(), ids);
    }

    /**
     * Get BaseCategories by IDs with Redis cache (primary method)
     * Uses cache-first strategy with fallback to database
     */
    @Transactional(readOnly = true)
    public List<BaseCategory> getCategoriesByIds(RequestContext context, Set<Long> ids) {
        return cacheService.getByIds(context, ids);
    }

    /**
     * Get single BaseCategory by ID with Redis cache
     */
    @Transactional(readOnly = true)
    public Optional<BaseCategory> getCategoryById(RequestContext context, Long id) {
        return cacheService.getById(context, id);
    }

    @Transactional(readOnly = true)
    public Page<Category> findByType(RequestContext context, String type, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndType(context.getCompanyId(), type, keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<Category> searchByType(RequestContext context, String type, Map<String, Object> payload, Pageable pageable) {
        JsonObject search = new JsonObject(payload);
        String keyword = search.getString("keyword", "#");
        Integer status = search.getInteger("status", -1);
        if (keyword == null || keyword.isEmpty()) {
            keyword = "#";
        }
        return repo.findByCompanyIdAndType(context.getCompanyId(), type, keyword, status, pageable);
    }

    @Transactional(readOnly = true)
    public List<Category> getByType(RequestContext context, String type, Integer status) {
        return repo.getByType(context.getCompanyId(), type, status);
    }


    @Transactional(readOnly = true)
    public Page<Category> getAll(RequestContext context, BasicSearch search, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), search.getKeyword(), search.getStatus(), pageable);
    }

    @Transactional(readOnly = true)
    public List<Category> getByLevel(RequestContext context, String type, Integer level) {
        return repo.findItemsByLevel(context.getCompanyId(), type, level);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    protected void sendMd(RequestContext context, Category category, String action) {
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
        } catch (Exception ignored) {
            log.error("Error sending MD event for item: {}", category.getId(), ignored);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void syncFromMasterData(RequestContext context, CategoryRequest categoryRequest) {
        if (categoryRequest.getId() == null) {
            categoryRequest.setId(SnowflakeId.getInstance().nextId());
        }
        Optional<Category> category = repo.findByCompanyIdAndId(context.getCompanyId(), categoryRequest.getId());
        if (category.isPresent()) {
            category.get().updateFrom(context, categoryRequest);
        } else {
            category = Optional.of(Category.syncFromMD(context, categoryRequest));
        }
        categoryRepo.save(category.get());
    }


    /**
     * Clear category cache for company
     */
    public void clearCache(RequestContext context) {
        cacheService.clearCompanyCache(context);
    }

    @Transactional
    public Map<String, Object> importList(RequestContext requestContext, boolean forceUpdate, String type, List<CategoryRequest> categoryRequests) throws Exception {
        List<Category> categories = new ArrayList<>();
        Map<String, CategoryRequest> groupByCode = categoryRequests.stream().filter(item -> item.getCode() != null).collect(Collectors.toMap(CategoryRequest::getCode, item -> item));
        Map<String, Category> exitsList = categoryRepo.getCategoryByCodes(requestContext.getCompanyId(), type, groupByCode.keySet()).collect(Collectors.toMap(Category::getCode, ctg -> ctg));
        Map<String, Object> errors = validate(requestContext, forceUpdate, categoryRequests, exitsList);
        if (errors != null && !errors.isEmpty()) {
            return Map.of("errors", errors);
        }
        if (forceUpdate) {
            if (exitsList != null) {
                exitsList.forEach((code, categoryExits) -> {
                    categoryExits.updateFrom(requestContext, groupByCode.get(code));
                    categories.add(categoryExits);
                    groupByCode.remove(categoryExits.getCode());
                });
            }
        }
        categories.addAll(Category.of(requestContext, type, groupByCode.values().stream().toList()));
        categoryRepo.saveAll(categories);
        // Publish events for each created/updated category
        categories.forEach(category -> {
            sendMd(requestContext, category, forceUpdate ? ApplicationConstants.CMD_UPDATE : ApplicationConstants.CMD_CREATE);
        });
        cacheService.clearCompanyCache(requestContext);
        return Map.of();
    }

    public Map<String, Object> validate(RequestContext context, boolean forceUpdate, List<CategoryRequest> requests, Map<String, Category> groupByCode) {
        Map<String, Object> errors = new ConcurrentHashMap<>();
        requests.forEach(request -> {
            Map<String, Object> error = valid(context, forceUpdate, request, groupByCode.keySet());
            if (error != null) {
                errors.put(request.getId().toString(), error);
            }
        });
        return errors;
    }

    public Map<String, Object> valid(RequestContext context, boolean forceUpdate, CategoryRequest request, Set<String> codeExist) {
        Map<String, Object> error = new ConcurrentHashMap<>();
        if (StringUtils.isEmpty(request.getCode())) {
            error.put("code", MessageContext.getMessage(ApplicationConstants.ValidationCode.category_code_required.getMsg()));
        } else {
            if (forceUpdate && codeExist.contains(request.getCode())) {
                error.put("code", MessageContext.getMessage(ApplicationConstants.ValidationCode.category_type_code_exits.getMsg()));
            }
        }
        if (StringUtils.isEmpty(request.getName())) {
            error.put("name", MessageContext.getMessage(ApplicationConstants.ValidationCode.category_name_required.getMsg()));
        }

        if (!error.isEmpty()) {
            return error;
        }
        return null;
    }


}