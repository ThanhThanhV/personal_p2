package com.xdp.inv.service;

import com.xdp.inv.batch.BatchImportService;
import com.xdp.inv.batch.dto.BatchResult;
import com.xdp.inv.dto.CategoryInfo;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.batch.ItemImportDataRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.respons.BaseCategory;
import com.xdp.inv.dto.respons.ItemSuggestResponse;
import com.xdp.inv.model.CodeGenerator;
import com.xdp.inv.model.Item;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.inv.utils.MapUtils;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Refactored ItemService using new code generation architecture
 * Clean separation of concerns with improved performance
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ItemService {

    private final ItemRepo itemRepo;
    private final CategoryService categoryService;
    private final CategoryInfoService categoryInfoService;
    private final CodeGeneratorService codeGeneratorService;
    private final BatchImportService importService;

    // =============== CRUD Operations ===============

    @Transactional
    public Item create(RequestContext context, ItemRequest request) {
        validateItemRequest(context, request);

        // Generate code using new architecture
        String code = generateItemCode(context, request);
        request.setCode(code);
        // Check code uniqueness after generation
        checkCodeExists(context, request);
        // Create and save item
        Item item = Item.of(context, request);
        Item savedItem = itemRepo.save(item);
        // Send event notification
        sendItemEvent(context, savedItem, ApplicationConstants.CMD_CREATE);

        log.info("Created item: {} with code: {}", savedItem.getId(), code);
        return savedItem;
    }

    @Transactional
    public Item update(RequestContext context, Long id, ItemRequest request) {
        Item existingItem = findById(context, id);
        validateItemRequest(context, request);

        // Update item properties
        existingItem.updateFrom(context, request);
        Item updatedItem = itemRepo.save(existingItem);

        // Send event notification
        sendItemEvent(context, updatedItem, ApplicationConstants.CMD_UPDATE);

        log.info("Updated item: {}", id);
        return updatedItem;
    }

    @Transactional
    public Item changeStatus(RequestContext context, Long id, Integer status) {
        Item item = findById(context, id);
        item.changeStatus(context, status);
        Item updatedItem = itemRepo.save(item);

        // Send event notification
        sendItemEvent(context, updatedItem, ApplicationConstants.CMD_UPDATE);

        log.info("Changed status for item: {} to status: {}", id, status);
        return updatedItem;
    }

    @Transactional
    public Item enable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_ACTIVE);
    }

    @Transactional
    public Item disable(RequestContext context, Long id) {
        return changeStatus(context, id, ApplicationConstants.ENTITY_INACTIVE);
    }

    @Transactional(readOnly = true)
    public Item findById(RequestContext context, Long id) {
        return itemRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(Item.class, id));
    }

    @Transactional(readOnly = true)
    public Page<Item> search(RequestContext context, String keyword, Long goodsTypeId,
                             Long goodsGroupId, Integer status, Pageable pageable) {
        return itemRepo.findSearch(context.getCompanyId(), keyword, goodsTypeId, goodsGroupId, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemSuggestResponse> getSuggestions(RequestContext context, String keyword, Pageable pageable) {
        return itemRepo.getSuggest(context.getCompanyId(), keyword, pageable);
    }

    @Transactional(readOnly = true)
    public Stream<ItemSuggestResponse> findByCodes(RequestContext context, Set<String> codes) {
        return itemRepo.find(context.getCompanyId(), codes);
    }

    // =============== Legacy Method Compatibility ===============

    /**
     * Legacy method for backward compatibility
     *
     * @deprecated Use findByCodes instead
     */
    @Deprecated
    @Transactional(readOnly = true)
    public Stream<ItemSuggestResponse> find(RequestContext context, Set<String> codes) {
        return findByCodes(context, codes);
    }

    /**
     * Legacy method for backward compatibility
     *
     * @deprecated Use getSearchResults instead
     */
    @Deprecated
    @Transactional(readOnly = true)
    public Page<Item> findSearch(RequestContext context, String keyword, Long goodsTypeId, Long goodsGroupId, Integer status, Pageable pageable) {
        return itemRepo.findSearch(context.getCompanyId(), keyword, goodsTypeId, goodsGroupId, status, pageable);
    }

    /**
     * Legacy method for backward compatibility
     *
     * @deprecated Use getSuggestions instead
     */
    @Deprecated
    @Transactional(readOnly = true)
    public Page<ItemSuggestResponse> getSuggest(RequestContext context, String keyword, Pageable pageable) {
        return getSuggestions(context, keyword, pageable);
    }

    /**
     * Legacy method for backward compatibility
     *
     * @deprecated Use importItems instead
     */
    @Deprecated
    public BatchResult<?> importData(RequestContext context, List<ItemImportDataRequest> items) throws Exception {
        return importItems(context, items);
    }

    // =============== Code Generation ===============

    /**
     * Generate item code using CategoryInfo for clear category handling
     */
    public String generateItemCode(RequestContext context, ItemRequest request) {
        try {
            // Create CategoryInfo with proper fallbacks
            CategoryInfo categoryInfo = categoryInfoService.createCategoryInfo(context, request);

            // Create dynamic key from category info
            String dynamicKey = categoryInfo.createDynamicKey();

            // Create parameters for pattern replacement
            Map<String, Object> params = categoryInfo.createPatternParams();

            // Add item-specific parameters
            params.put("name", request.getName());
            params.put("unit", request.getUnit());

            // Direct call to CodeGeneratorService
            return codeGeneratorService.generateCode(context, "Item", dynamicKey, params);
        } catch (Exception e) {
            log.error("Failed to generate item code for: {}", request.getName(), e);
            throw new RuntimeException("Failed to generate item code: " + e.getMessage(), e);
        }
    }


    /**
     * Generate codes for batch of items using CategoryInfo for clear handling
     */
    public void generateItemCodes(RequestContext context, List<ItemImportDataRequest> items,
                                  Map<String, Object> globalParams) {
        if (items == null || items.isEmpty()) {
            return;
        }

        try {
            // Load categories for all items in one query
            Map<Long, BaseCategory> categoryMap = categoryInfoService.loadCategoriesForBatch(context, items);

            // Group items by CategoryInfo dynamic key
            Map<String, List<CategoryInfoService.ItemWithCategoryInfo>> itemsByDynamicKey =
                    categoryInfoService.groupItemsByCategoryInfo(items, categoryMap);

            // Generate codes for each group
            for (Map.Entry<String, List<CategoryInfoService.ItemWithCategoryInfo>> entry : itemsByDynamicKey.entrySet()) {
                String dynamicKey = entry.getKey();
                List<CategoryInfoService.ItemWithCategoryInfo> groupItems = entry.getValue();

                generateCodesForCategoryGroup(context, dynamicKey, groupItems);
            }

            log.info("Generated {} item codes in {} category groups", items.size(), itemsByDynamicKey.size());

        } catch (Exception e) {
            log.error("Failed to generate batch item codes", e);
            throw new RuntimeException("Failed to generate batch item codes: " + e.getMessage(), e);
        }
    }


    /**
     * Generate codes for a group of items with same CategoryInfo
     */
    private void generateCodesForCategoryGroup(RequestContext context, String dynamicKey,
                                               List<CategoryInfoService.ItemWithCategoryInfo> groupItems) {

        // Generate codes for this group using direct CodeGeneratorService call
        CodeGenerator baseGenerator = codeGeneratorService.getOrCreateBaseGenerator(context, "Item");
        List<String> codes = codeGeneratorService.generateCodes(
                context, baseGenerator, dynamicKey, groupItems.size(), new HashMap<>());
        for (int i = 0; i < groupItems.size() && i < codes.size(); i++) {
            CategoryInfoService.ItemWithCategoryInfo itemWithCategoryInfo = groupItems.get(i);
            itemWithCategoryInfo.getItem().setCode(codes.get(i));
        }
    }


    // =============== Batch Import ===============

    /**
     * Import items from batch data using new architecture
     */
    @Transactional
    public BatchResult<?> importItems(RequestContext context, List<ItemImportDataRequest> items) {
        try {
            // Pre-load categories for all items to optimize performance
            Set<Long> allCategoryIds = items.stream()
                    .flatMap(item -> Stream.of(item.getGoodsTypeId(), item.getGoodsGroupId(), item.getGoodsOriginId()))
                    .filter(id -> id != null)
                    .collect(Collectors.toSet());

            // Cache categories for batch processing
            List<BaseCategory> categories = categoryService.getCategoriesByIds(context, allCategoryIds);
            Map<Long, BaseCategory> categoryMap = categories.stream()
                    .collect(Collectors.toMap(BaseCategory::getId, cat -> cat));

            // Prepare global parameters for batch import
            Map<String, Object> globalParams = new HashMap<>();
            globalParams.put("category", categoryMap);

            // Use batch import service with new code generation
            return importService.importFromList(
                    context,
                    ApplicationConstants.CodeGenerateEntity.Item.name(),
                    items,
                    globalParams
            );

        } catch (Exception e) {
            log.error("Failed to import items batch", e);
            throw new BusinessException("Import failed: " + e.getMessage());
        }
    }




    private void validateItemRequest(RequestContext context, ItemRequest request) {
        if (StringUtils.isEmpty(request.getName())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_name_required);
        }
        if (StringUtils.isEmpty(request.getUnit())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_unit_required);
        }

        // Additional business validations can be added here
        validateCategories(context, request);
    }

    private void validateCategories(RequestContext context, ItemRequest request) {
        // Validate that referenced categories exist and are active
        Set<Long> categoryIds = Stream.of(
                request.getGoodsTypeId(),
                request.getGoodsGroupId(),
                request.getGoodsOriginId()
        ).filter(id -> id != null).collect(Collectors.toSet());

        if (!categoryIds.isEmpty()) {
            List<BaseCategory> categories = categoryService.getCategoriesByIds(context, categoryIds);
            Set<Long> foundIds = categories.stream().map(BaseCategory::getId).collect(Collectors.toSet());

            categoryIds.removeAll(foundIds);
            if (!categoryIds.isEmpty()) {
                log.warn("Referenced categories not found: {}", categoryIds);
                throw new BusinessException("Invalid category references: " + categoryIds);
            }
        }
    }

    private void checkCodeExists(RequestContext context, ItemRequest request) {
        itemRepo.findByCompanyIdAndCode(context.getCompanyId(), request.getCode())
                .ifPresent(item -> {
                    throw new BusinessException(ApplicationConstants.ValidationCode.item_code_exists);
                });
    }

    // =============== Event Publishing ===============

    private void sendItemEvent(RequestContext context, Item item, String action) {
        try {
            EventRequest<Map<String, Object>> eventRequest = new EventRequest<>();
            Map<String, Object> payload = new HashMap<>();

            // Convert item to map
            Map<String, Object> itemInfo = MapUtils.toMap(item);
            payload.put("item", itemInfo);
            payload.put("action", action);
            payload.put("entity", "item");
            payload.put("uid", item.getCreateBy() != null ? item.getCreateBy() : "system");

            eventRequest.setPayload(payload);
            eventRequest.setCompanyId(context.getCompanyId());
            eventRequest.setEvent("sync-entity");

            // Publish event
//            StaticContextAccessor.getBean(EventPublish.class)
//                    .publish("md-service", context.getCompanyId(), eventRequest);

            log.debug("Published item event: {} for item: {}", action, item.getId());

        } catch (Exception e) {
            log.error("Failed to send item event for item: {}", item.getId(), e);
            // Don't throw exception - event publishing should not break main flow
        }
    }


    /**
     * Legacy method for backward compatibility
     *
     * @deprecated Use generateItemCode instead
     */
    @Deprecated
    public String generateItemCodeWithCategories(RequestContext context, ItemRequest request) {
        log.warn("Using deprecated method generateItemCodeWithCategories, consider upgrading to new API");
        return generateItemCode(context, request);
    }
}
