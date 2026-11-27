package com.xdp.inv.service;


import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.request.CategoryRequest;
import com.xdp.inv.model.Attribute;
import com.xdp.inv.model.Category;
import com.xdp.inv.repository.AttributeRepo;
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
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.TextSanitizer;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
@Deprecated(forRemoval = true)
public class CategoryService {

    private final MdInventoryCatalog mdCatalog;

    @Autowired
    private CategoryRepo repo;

    @Autowired
    private CategoryRepo categoryRepo;

    @Autowired
    private AttributeRepo attributeRepo;

    private ItemService getItemService() {
        return StaticContextAccessor.getBean(ItemService.class);
    }

    @Transactional(readOnly = true)
    public void checkExists(RequestContext context, CategoryRequest request, boolean isCreate) {
        Long id = isCreate ? null : request.getId();
        boolean exists = repo.isCheckDuplicate(context.getCompanyId(), request.getType(), request.getCode(), id);
        if (exists) {
            throw new BusinessException(ApplicationConstants.ValidationCode.category_type_code_exits);
        }
    }

    private void valid(CategoryRequest request) {
        if (StringUtils.isEmpty(request.getType())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.category_type_required);
        }

        String code = request.getCode();
        if (StringUtils.isEmpty(code)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.category_code_required);
        } else {
            // Validate Code format
            code = CodeValidator.validateAndNormalize(code);
            code = TextSanitizer.clean(code);
            request.setCode(code);
        }

        String name = request.getName();
        if (StringUtils.isEmpty(name)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.category_name_required);
        } else {
            // Validate Code format
            name = TextSanitizer.clean(name);
            request.setName(name);
        }

        // Lay itemType
        ApplicationConstants.ItemType itemType = ApplicationConstants.ItemType.fromValue(request.getItemType());
        if (ObjectUtils.isNotEmpty(itemType)) {
            request.setItemType(itemType.getValue());
        }
    }

    @Transactional
    public Category create(RequestContext context, CategoryRequest request) {
        valid(request);
        CodeValidator.validateCatalogCode(request.getCode(), null);
        checkExists(context, request, true);
        Category category = repo.save(Category.of(context, request));

        // Gui event den MD de dong bo
        sendMd(context, category, ApplicationConstants.CMD_CREATE);

        return category;
    }

    @Transactional
    public Category update(RequestContext context, Long id, CategoryRequest request) throws Exception {
        Category category = findById(context, id);
        request.setId(category.getId());

        CodeValidator.validateCatalogCode(request.getCode(), category.getCode());
        valid(request);
        checkExists(context, request, false);

        category.update(context, request);
        Category updatedCategory = repo.save(category);
        repo.flush();

        // Cap nhap thuoc tinh va attribute cua hang hoa lien quan den category
        updateCategoryWithConditions(context, category, request);

        // Cap nhap hang hoa -> Stock
        getItemService().updateStockByGoodsType(context, updatedCategory);

        // Gui event den MD de dong bo
        sendMd(context, updatedCategory, ApplicationConstants.CMD_UPDATE);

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
    public Stream<CategoryDetailsDTO> findByIds(RequestContext context, Set<Long> ids) {
        return repo.getCategoriesByIDs(context.getCompanyId(), ids);
    }

    @Deprecated(forRemoval = true)
    public List<CategoryDetailsDTO> getByIds(RequestContext context, Set<Long> ids) {
        return loadMdCategoriesByIds(context, ids);
    }

    @Transactional(readOnly = true)
    public List<CategoryDetailsDTO> getListByIds(RequestContext context, Set<Long> ids) {
        return loadMdCategoriesByIds(context, ids);
    }

    public List<CategoryDetailsDTO> loadMdCategoriesByIds(RequestContext context, Set<Long> ids) {
        return new ArrayList<>(mdCatalog.categoriesByIds(context, ids).values());
    }
    public List<Category> getList(RequestContext context, Integer status) {
        return repo.getList(context.getCompanyId(), status);
    }

    @Deprecated(forRemoval = true)
    public Map<Long, CategoryDetailsDTO> getMapByIds(RequestContext context, Set<Long> ids) {
        return mdCatalog.categoriesByIds(context, ids);
    }

    @Transactional(readOnly = true)
    public List<CategoryDetailsDTO> getByCodes(RequestContext context, Set<String> codes) {
        try (Stream<CategoryDetailsDTO> stream = categoryRepo.getCategoriesByCodes(context.getCompanyId(), codes)) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public CategoryDetailsDTO getByCode(RequestContext context, String code) {
        List<CategoryDetailsDTO> records = getByCodes(context, Set.of(code));
        if (ObjectUtils.isEmpty(records)) {
            return null;
        }
        return records.getFirst();
    }

    @Transactional(readOnly = true)
    public Stream<CategoryDetailsDTO> getByTypeAndCodes(RequestContext context, String type, Set<String> codes) {
        return categoryRepo.getCategoriesByTypeAndCodes(context.getCompanyId(), type, codes);
    }

    @Transactional(readOnly = true)
    public List<CategoryDetailsDTO> getByCompositeKeys(RequestContext context, Set<String> compositeKeys) {
        if (ObjectUtils.isEmpty(compositeKeys)) {
            return Collections.emptyList();
        }

        Map<String, Set<String>> codesByType = new HashMap<>();
        for (String key : compositeKeys) {
            String[] parts = key.split(":");
            if (parts.length == 2) {
                codesByType.computeIfAbsent(parts[1], k -> new HashSet<>()).add(parts[0]);
            }
        }

        List<CategoryDetailsDTO> results = new ArrayList<>();
        for (Map.Entry<String, Set<String>> entry : codesByType.entrySet()) {
            String type = entry.getKey();
            Set<String> codes = entry.getValue();
            results.addAll(categoryRepo.getCategoriesByTypeAndCodes(context.getCompanyId(), type, codes).toList());
        }
        return results;
    }

    @Deprecated(forRemoval = true)
    public Map<String, CategoryDetailsDTO> getTypeAndCodesByMap(RequestContext context, String type, Set<String> codes) {
        return loadMdCategoriesByTypeAndCodes(context, type, codes);
    }

    public Map<String, CategoryDetailsDTO> loadMdCategoriesByTypeAndCodes(RequestContext context, String type, Set<String> codes) {
        return mdCatalog.categoriesByTypeAndCodes(context, type, codes);
    }

    @Transactional(readOnly = true)
    public Optional<CategoryDetailsDTO> getById(RequestContext context, Long id) {
        return id == null ? Optional.empty() : Optional.ofNullable(mdCatalog.categoriesByIds(context, Set.of(id)).get(id));
    }

    @Transactional(readOnly = true)
    public Page<Category> findByType(RequestContext context, String type, String keyword, Integer status, Pageable pageable) {
        return repo.findByCompanyIdAndType(context.getCompanyId(), type, keyword, status, pageable);
    }

    /**
     * Tìm kiếm danh mục theo loại (type), phân trang theo mảng mã danh mục (keyWord/codes) hoặc mảng IDs.
     * <p>
     * Contract & Filter Rules:
     * - IDs hợp lệ: id != null && id > 0 (tự động loại bỏ sentinel -1L hoặc <= 0 nếu bị trộn lẫn).
     * - Mã danh mục hợp lệ: không null, không rỗng, không phải "#" (tự động loại bỏ "#").
     * - Nếu cả codes và ids đều rỗng sau khi lọc -> trả về toàn bộ danh mục của type theo status.
     * - Nếu có codes và/hoặc ids hợp lệ -> lọc các danh mục có code thuộc codes HOẶC id thuộc ids.
     */
    @Transactional(readOnly = true)
    public List<Category> searchByCodesOrIdsAndType(RequestContext context, String type, BasicSearch request) {
        Set<String> validCodes = Collections.emptySet();
        if (request != null && ObjectUtils.isNotEmpty(request.getCodes())) {
            validCodes = request.getCodes().stream()
                    .filter(c -> StringUtils.isNotBlank(c) && !"#".equals(c.trim()))
                    .map(String::trim)
                    .collect(Collectors.toSet());
        }

        Set<Long> validIds = Collections.emptySet();
        if (request != null && ObjectUtils.isNotEmpty(request.getIds())) {
            validIds = request.getIds().stream()
                    .filter(id -> id != null && id > 0)
                    .collect(Collectors.toSet());
        }

        Set<String> codes = validCodes.isEmpty() ? Set.of("#") : validCodes;
        Set<Long> ids = validIds.isEmpty() ? Set.of(-1L) : validIds;

        Integer status = (request != null && request.getStatus() != null && request.getStatus() != -1) ? request.getStatus() : 1;

        return repo.searchByCodesOrIdsAndType(context.getCompanyId(), type, codes, ids, status);
    }

    @Transactional(readOnly = true)
    public Page<Category> searchByType(RequestContext context, String type, Map<String, Object> payload, Pageable pageable) {
        JsonObject search = new JsonObject(payload);
        String keyword = search.getString("keyword", "#");
        Integer status = search.getInteger("status", -1);
        if (keyword == null || keyword.isEmpty()) {
            keyword = "#";
        }
        Page<Category> page = repo.findByCompanyIdAndType(context.getCompanyId(), type, keyword, status, pageable);
        if ("goods-group".equalsIgnoreCase(type)) {
            enrichAttributes(context.getCompanyId(), page.getContent());
        }
        return page;
    }

    @Transactional(readOnly = true)
    public List<Category> getByType(RequestContext context, String type, Integer status) {
        return repo.getByType(context.getCompanyId(), type, status);
    }

    @Transactional(readOnly = true)
    public List<Category> getTreeByType(RequestContext context, String type, String keyword, Integer status) {
        if (StringUtils.isBlank(type)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.category_type_required);
        }
        String term = StringUtils.trimToEmpty(keyword);
        return repo.findTreeRowsByType(context.getCompanyId(), type.trim(),
                term.isEmpty() ? "#" : term, status == null ? -1 : status);
    }

    private void enrichAttributes(Long companyId, List<Category> categories) {
        if (ObjectUtils.isEmpty(categories)) {
            return;
        }
        Set<Long> categoryIds = categories.stream()
                .map(Category::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (categoryIds.isEmpty()) {
            return;
        }
        Map<Long, List<Attribute>> attributeMap = attributeRepo.findByCompanyIdAndCategoryIdIn(companyId, categoryIds)
                .stream()
                .collect(Collectors.groupingBy(Attribute::getCategoryId));

        for (Category category : categories) {
            category.setAttributes(attributeMap.getOrDefault(category.getId(), new ArrayList<>()));
        }
    }


    @Transactional(readOnly = true)
    public Page<Category> getAll(RequestContext context, BasicSearch search, Pageable pageable) {
        return repo.findByCompanyId(context.getCompanyId(), search.getKeyword(), search.getStatus(), pageable);
    }

    @Transactional(readOnly = true)
    public List<Category> getByLevel(RequestContext context, String type, Integer level) {
        return repo.findItemsByLevel(context.getCompanyId(), type, level);
    }

    @Transactional
    public void updateCategoryWithConditions(RequestContext context,
                                             Category category,
                                             CategoryRequest request) {
        if (category == null || request == null) return;

        if (!ApplicationConstants.CategoryType.attribute.name().equals(request.getType())) return;

        Map<String, Object> requestProps = request.getProps();
        if (requestProps == null || requestProps.isEmpty()) return;

        Object newDataTypeObj = requestProps.get("dataType");
        if (!(newDataTypeObj instanceof String newDataType) || newDataType.isBlank()) return;

        List<Category> categories = repo.getByType(
                context.getCompanyId(),
                ApplicationConstants.CategoryType.attribute.name(),
                ApplicationConstants.STATUS_ACTIVE
        );

        if (categories == null || categories.isEmpty()) return;

        List<Category> updatedCategories = new ArrayList<>();

        for (Category conditionCategory : categories) {
            Map<String, Object> props = conditionCategory.getProps();
            if (props == null || props.isEmpty()) continue;

            Object rawConditions = props.get("conditions");
            if (!(rawConditions instanceof List<?> rawList) || rawList.isEmpty()) continue;

            boolean updated = false;

            for (Object item : rawList) {
                if (!(item instanceof Map<?, ?> rawMap)) continue;

                @SuppressWarnings("unchecked")
                Map<String, Object> condition = (Map<String, Object>) rawMap;
                Object oldDataType = condition.get("dataType");

                if (!Objects.equals(newDataType, oldDataType)) {
                    condition.put("dataType", newDataType);
                    updated = true;
                }
            }

            if (updated) {
                conditionCategory.setProps(props);
                updatedCategories.add(conditionCategory);
            }
        }

        // Save
        if (!updatedCategories.isEmpty()) {
            repo.saveAll(updatedCategories);
        }
    }

    protected void sendMd(RequestContext context, Category category, String action) {
        if (ItemService.isReceivingMasterData()) return;
        EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
        Map<String, Object> payload = new HashMap<>();
        Map<String, Object> itemInfo = MapUtils.toMap(category);
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("accountId", category.getAccountId());
        info.put("revenueAccount", category.getRevenueAccount());
        info.put("cogsAccount", category.getCogsAccount());
        info.put("prefix", category.getPrefix());
        itemInfo.put("catalogInfo", info);
        try (Stream<Attribute> definitions = attributeRepo.findByCompanyIdAndCategoryId(context.getCompanyId(), category.getId())) {
            itemInfo.put("attributeDefinitions", definitions.map(MapUtils::toMap).toList());
        }
        payload.put("scm-category", itemInfo);
        payload.put("action", action);
        payload.put("entity", "scm-category");
        payload.put("uid", category.getCreateBy() != null ? category.getCreateBy() : "system");
        eventRequest.setPayload(payload);
        eventRequest.setCompanyId(context.getCompanyId());
        eventRequest.setEvent("sync-entity");

        afterCommit(() -> publishMdEvent(context, category.getId(), eventRequest));
    }

    private void publishMdEvent(
            RequestContext context,
            Long categoryId,
            EventRequest<Map<String, Object>> eventRequest
    ) {
        try {
            StaticContextAccessor.getBean(EventPublish.class).publish("md-service", context.getCompanyId(), eventRequest);
            log.info("--------> eventRequest: {}", eventRequest);
        } catch (Exception e) {
            log.error("Error sending MD event for category: {}", categoryId, e);
        }
    }

    @Transactional
    public void syncFromMasterData(
            RequestContext context,
            CategoryRequest categoryRequest,
            Set<String> providedFields
    ) {
        if (StringUtils.isNotBlank(categoryRequest.getCode())) {
            String code = CodeValidator.validateAndNormalize(categoryRequest.getCode());
            categoryRequest.setCode(TextSanitizer.clean(code));
        }
        acquireCategorySyncLocks(context, categoryRequest);

        Optional<Category> category = Optional.empty();
        if (StringUtils.isNotBlank(categoryRequest.getType())
                && StringUtils.isNotBlank(categoryRequest.getCode())) {
            category = repo.findByCompanyIdAndTypeAndCode(
                    context.getCompanyId(),
                    categoryRequest.getType(),
                    categoryRequest.getCode()
            );
        }
        if (category.isEmpty() && categoryRequest.getId() != null) {
            category = repo.findByCompanyIdAndId(context.getCompanyId(), categoryRequest.getId());
        }

        boolean changed;
        if (category.isPresent()) {
            changed = category.get().updateSyncMD(context, categoryRequest, providedFields);
        } else {
            // Khong co entity cu de merge: payload tao moi phai co du du lieu bat buoc.
            valid(categoryRequest);
            if (categoryRequest.getId() == null) {
                categoryRequest.setId(SnowflakeId.getInstance().nextId());
            }
            category = Optional.of(Category.syncFromMD(context, categoryRequest));
            changed = true;
        }
        if (!changed) {
            return;
        }
        Category savedCategory = categoryRepo.save(category.get());
        // Category phải commit xong trước khi cập nhật các Item tham chiếu.
        // Moi Item update se chay trong transaction rieng qua ItemService proxy.
        afterCommit(() -> syncCategoryReferences(context, savedCategory));
    }

    @Transactional
    public void syncFromMasterData(RequestContext context, CategoryRequest request, Set<String> fields,
                                   List<Map<String, Object>> definitions, boolean reply) {
        if (request.getId() != null) {
            repo.findByCompanyIdAndTypeAndCode(context.getCompanyId(), request.getType(), request.getCode()).ifPresent(row -> {
                if (!row.getId().equals(request.getId())) throw new IllegalArgumentException("Category sync ID mismatch");
            });
            repo.findByCompanyIdAndId(context.getCompanyId(), request.getId()).ifPresent(row -> {
                if (!Objects.equals(row.getType(), request.getType()) || !Objects.equals(row.getCode(), request.getCode())) {
                    throw new IllegalArgumentException("Category sync ID already belongs to another record");
                }
            });
        }
        syncFromMasterData(context, request, fields);
        if (definitions != null) {
            Category category = repo.findByCompanyIdAndTypeAndCode(context.getCompanyId(), request.getType(), request.getCode())
                    .orElseThrow(() -> new IllegalArgumentException("Missing synced Category"));
            List<Attribute> before;
            try (Stream<Attribute> rows = attributeRepo.findByCompanyIdAndCategoryId(context.getCompanyId(), category.getId())) {
                before = rows.toList();
            }
            List<Attribute> desired = definitions.stream().map(value -> {
                Attribute row = JsonObject.mapFrom(value).mapTo(Attribute.class);
                row.setCompanyId(context.getCompanyId());
                row.setCategoryId(category.getId());
                return row;
            }).toList();
            Set<Long> ids = desired.stream().map(Attribute::getId).collect(Collectors.toSet());
            if (ids.contains(null) || ids.size() != desired.size()
                    || ids.stream().anyMatch(id -> id <= 0)
                    || desired.stream().map(Attribute::getCode).distinct().count() != desired.size()) {
                throw new IllegalArgumentException("Invalid Category attribute snapshot");
            }
            if (!ids.isEmpty() && attributeRepo.findByCompanyIdAndIdIn(context.getCompanyId(), ids).stream()
                    .anyMatch(row -> !category.getId().equals(row.getCategoryId()))) {
                throw new IllegalArgumentException("Category attribute ID belongs to another category");
            }
            List<Attribute> removed = before.stream().filter(row -> !ids.contains(row.getId())).toList();
            Map<Long, Attribute> existing = before.stream().collect(Collectors.toMap(Attribute::getId, row -> row));
            desired = desired.stream().map(source -> {
                Attribute row = existing.get(source.getId());
                if (row == null) {
                    source.setVersion(null);
                    return source;
                }
                // Revision MD và Kho độc lập; cập nhật entity managed để không persist lại ID đã có.
                row.setCode(source.getCode());
                row.setName(source.getName());
                row.setDataType(source.getDataType());
                row.setValues(source.getValues());
                row.setStatus(source.getStatus());
                row.setModifiedDate(context.getRequestTime());
                row.setUpdateBy(context.getRequester());
                return row;
            }).toList();
            attributeRepo.deleteAll(removed);
            attributeRepo.saveAll(desired);
        }
        if (reply) repo.findByCompanyIdAndTypeAndCode(context.getCompanyId(), request.getType(), request.getCode())
                .ifPresent(category -> sendMd(context, category, "update"));
    }

    private void syncCategoryReferences(
            RequestContext context,
            Category category
    ) {
        try {
            getItemService().updateCategoryReferencesAfterCommit(context, category);
        } catch (Exception e) {
            log.error("Error updating references after category sync commit: {}", category.getId(), e);
        }
    }

    private void acquireCategorySyncLocks(RequestContext context, CategoryRequest request) {
        List<String> lockKeys = new ArrayList<>();
        if (request.getId() != null) {
            lockKeys.add("category-sync:" + context.getCompanyId() + ":id:" + request.getId());
        }
        if (StringUtils.isNotBlank(request.getType()) && StringUtils.isNotBlank(request.getCode())) {
            lockKeys.add("category-sync:" + context.getCompanyId()
                    + ":natural:" + request.getType() + ":" + request.getCode());
        }
        if (lockKeys.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.category_code_required);
        }

        lockKeys.stream().sorted().forEach(categoryRepo::acquireSyncLock);
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    @Transactional
    public Map<String, Object> importList(RequestContext context, boolean forceUpdate, String type, List<CategoryRequest> categoryRequests) throws Exception {
        List<Category> categories = new ArrayList<>();
        Map<String, CategoryRequest> groupByCode = categoryRequests.stream().filter(item -> item.getCode() != null).collect(Collectors.toMap(CategoryRequest::getCode, item -> item));
        Map<String, Category> exitsList = categoryRepo.getCategoryByCodes(context.getCompanyId(), type, groupByCode.keySet()).collect(Collectors.toMap(Category::getCode, ctg -> ctg));
        Map<String, Object> errors = validate(context, forceUpdate, categoryRequests, exitsList);
        if (errors != null && !errors.isEmpty()) {
            return Map.of("errors", errors);
        }
        if (forceUpdate) {
            if (exitsList != null) {
                exitsList.forEach((code, categoryExits) -> {
                    categoryExits.update(context, groupByCode.get(code));
                    categories.add(categoryExits);
                    groupByCode.remove(categoryExits.getCode());
                });
            }
        }
        categories.addAll(Category.of(context, type, groupByCode.values().stream().toList()));
        categoryRepo.saveAll(categories);
        // Publish events for each created/updated category
        categories.forEach(category -> {
            sendMd(context, category, forceUpdate ? ApplicationConstants.CMD_UPDATE : ApplicationConstants.CMD_CREATE);
        });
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
            if (!forceUpdate && codeExist.contains(request.getCode())) {
                error.put("code", MessageContext.getMessage(ApplicationConstants.ValidationCode.category_type_code_exits.getMsg()));
            }
        }
        if (!CodeValidator.isValidCatalogCode(request.getCode(),
                forceUpdate && codeExist.contains(request.getCode()) ? request.getCode() : null)) {
            error.put("code",
                    MessageContext.getMessage(ApplicationConstants.ValidationCode.invalid_catalog_code.getMsg()));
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
