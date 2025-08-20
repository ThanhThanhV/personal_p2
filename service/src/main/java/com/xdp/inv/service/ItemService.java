package com.xdp.inv.service;

import com.xdp.inv.batch.BatchImportService;
import com.xdp.inv.batch.dto.BatchResult;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.batch.ItemImportDataRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.respons.BaseCategory;
import com.xdp.inv.dto.respons.ItemSuggestResponse;

import com.xdp.inv.model.Item;
import com.xdp.inv.model.CodeGenerator;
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
import java.util.ArrayList;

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
     * @deprecated Use findByCodes instead
     */
    @Deprecated
    @Transactional(readOnly = true)
    public Stream<ItemSuggestResponse> find(RequestContext context, Set<String> codes) {
        return findByCodes(context, codes);
    }

    /**
     * Legacy method for backward compatibility
     * @deprecated Use getSearchResults instead
     */
    @Deprecated
    @Transactional(readOnly = true)
    public Page<Item> findSearch(RequestContext context, String keyword, Long goodsTypeId, Long goodsGroupId, Integer status, Pageable pageable) {
        return itemRepo.findSearch(context.getCompanyId(), keyword, goodsTypeId, goodsGroupId, status, pageable);
    }

    /**
     * Legacy method for backward compatibility
     * @deprecated Use getSuggestions instead
     */
    @Deprecated
    @Transactional(readOnly = true)
    public Page<ItemSuggestResponse> getSuggest(RequestContext context, String keyword, Pageable pageable) {
        return getSuggestions(context, keyword, pageable);
    }

    /**
     * Legacy method for backward compatibility
     * @deprecated Use importItems instead
     */
    @Deprecated
    public BatchResult<?> importData(RequestContext context, List<ItemImportDataRequest> items) throws Exception {
        return importItems(context, items);
    }

    // =============== Code Generation ===============

        /**
     * Generate item code using simplified architecture
     * Direct call to CodeGeneratorService without wrapper layers
     */
    public String generateItemCode(RequestContext context, ItemRequest request) {
        try {
            // Prepare parameters for code generation
            Map<String, Object> params = createItemCodeParams(context, request);
            
            // Extract dynamic key for per-category sequencing
            String dynamicKey = extractDynamicKey(params);
            
            // Direct call to CodeGeneratorService
            String code = codeGeneratorService.generateCode(context, "Item", dynamicKey, params);
            
            log.debug("Generated item code: {} with dynamic key: {} for item: {}", 
                     code, dynamicKey, request.getName());
            
            return code;
        } catch (Exception e) {
            log.error("Failed to generate item code for: {}", request.getName(), e);
            throw new RuntimeException("Failed to generate item code: " + e.getMessage(), e);
        }
    }


    /**
     * Create parameters for item code generation
     */
    private Map<String, Object> createItemCodeParams(RequestContext context, ItemRequest request) {
        Map<String, Object> params = new HashMap<>();
        // Collect category IDs (filter out nulls)
        Set<Long> categoryIds = Stream.of(
                request.getGoodsTypeId(),
                request.getGoodsGroupId(),
                request.getGoodsOriginId()
        ).filter(id -> id != null).collect(Collectors.toSet());

        // Load categories if needed
        Map<Long, BaseCategory> categoryMap = new HashMap<>();
        if (!categoryIds.isEmpty()) {
            List<BaseCategory> categories = categoryService.getCategoriesByIds(context, categoryIds);
            categoryMap = categories.stream().collect(Collectors.toMap(BaseCategory::getId, cat -> cat));
        }

        // Add category codes for pattern replacement
        if (request.getGoodsTypeId() != null && categoryMap.containsKey(request.getGoodsTypeId())) {
            BaseCategory type = categoryMap.get(request.getGoodsTypeId());
            if (type.getCode() != null) {
                params.put("TYPE", type.getCode().toUpperCase());
                params.put("type", type.getCode().toUpperCase()); // Alternative key
            }
        }

        if (request.getGoodsGroupId() != null && categoryMap.containsKey(request.getGoodsGroupId())) {
            BaseCategory group = categoryMap.get(request.getGoodsGroupId());
            if (group.getCode() != null) {
                params.put("GROUP", group.getCode().toUpperCase());
                params.put("group", group.getCode().toUpperCase()); // Alternative key
            }
        }

        // Add item properties
        params.put("name", request.getName());
        params.put("unit", request.getUnit());

        return params;
    }
    
    // =============== Code Generation Utilities ===============
    
    /**
     * Extract dynamic key from parameters for per-category sequencing
     * Uses category codes for stability and performance
     */
    private String extractDynamicKey(Map<String, Object> params) {
        if (params == null || params.isEmpty()) {
            return null; // Use BASE generator
        }
        
        StringBuilder key = new StringBuilder();
        
        // Use category codes for dynamic key (stable and short)
        String typeCode = getStringParam(params, "TYPE", "type");
        String groupCode = getStringParam(params, "GROUP", "group");
        
        if (typeCode != null && !"ITEM".equals(typeCode)) {
            key.append(typeCode);
        }
        
        if (groupCode != null && !"GEN".equals(groupCode)) {
            if (key.length() > 0) key.append("-");
            key.append(groupCode);
        }
        
        return key.length() > 0 ? key.toString() : null;
    }
    
    /**
     * Get string parameter with fallback keys
     */
    private String getStringParam(Map<String, Object> params, String primaryKey, String fallbackKey) {
        Object value = params.get(primaryKey);
        if (value == null) {
            value = params.get(fallbackKey);
        }
        return value != null ? value.toString() : null;
    }
    
    /**
     * Generate codes for batch of items with optimization
     * Direct implementation without wrapper layers
     */
    public void generateItemCodes(RequestContext context, List<ItemImportDataRequest> items, 
                                 Map<String, Object> globalParams) {
        if (items == null || items.isEmpty()) {
            return;
        }
        
        try {
            // Extract category map from global params
            @SuppressWarnings("unchecked")
            Map<Long, BaseCategory> categoryMap = (Map<Long, BaseCategory>) globalParams.get("category");
            
            // Group items by dynamic key for efficient batch processing
            Map<String, List<ItemWithIndex>> itemsByDynamicKey = groupItemsByDynamicKey(items, categoryMap);
            
            // Generate codes for each group
            for (Map.Entry<String, List<ItemWithIndex>> entry : itemsByDynamicKey.entrySet()) {
                String dynamicKey = entry.getKey();
                List<ItemWithIndex> groupItems = entry.getValue();
                
                generateCodesForGroup(context, dynamicKey, groupItems);
            }
            
            log.info("Generated {} item codes in {} groups", items.size(), itemsByDynamicKey.size());
            
        } catch (Exception e) {
            log.error("Failed to generate batch item codes", e);
            throw new RuntimeException("Failed to generate batch item codes: " + e.getMessage(), e);
        }
    }
    
    /**
     * Group items by dynamic key for batch processing
     */
    private Map<String, List<ItemWithIndex>> groupItemsByDynamicKey(
            List<ItemImportDataRequest> items, Map<Long, BaseCategory> categoryMap) {
        
        Map<String, List<ItemWithIndex>> groups = new HashMap<>();
        
        for (int i = 0; i < items.size(); i++) {
            ItemImportDataRequest item = items.get(i);
            Map<String, Object> itemParams = createBatchItemParams(item, categoryMap);
            String dynamicKey = extractDynamicKey(itemParams);
            String groupKey = dynamicKey != null ? dynamicKey : "BASE";
            
            groups.computeIfAbsent(groupKey, k -> new ArrayList<>())
                    .add(new ItemWithIndex(item, i, itemParams));
        }
        
        return groups;
    }
    
    /**
     * Generate codes for a group of items with same dynamic key
     */
    private void generateCodesForGroup(RequestContext context, String dynamicKey, 
                                     List<ItemWithIndex> groupItems) {
        
        // Generate codes for this group using direct CodeGeneratorService call
        // First get or create base generator for Item entity
        CodeGenerator baseGenerator = codeGeneratorService.getOrCreateBaseGenerator(context, "Item");
        List<String> codes = codeGeneratorService.generateCodes(
                context, baseGenerator, dynamicKey, groupItems.size(), new HashMap<>());
        
        // Assign codes to items
        for (int i = 0; i < groupItems.size() && i < codes.size(); i++) {
            ItemWithIndex itemWithIndex = groupItems.get(i);
            itemWithIndex.item.setCode(codes.get(i));
        }
        
        log.debug("Generated {} codes for dynamic key: {}", codes.size(), dynamicKey);
    }
    
    /**
     * Create parameters for a specific batch item
     */
    private Map<String, Object> createBatchItemParams(ItemImportDataRequest item, 
                                                     Map<Long, BaseCategory> categoryMap) {
        Map<String, Object> params = new HashMap<>();
        
        // Add category codes for pattern replacement
        if (item.getGoodsTypeId() != null && categoryMap != null) {
            BaseCategory type = categoryMap.get(item.getGoodsTypeId());
            if (type != null && type.getCode() != null) {
                params.put("TYPE", type.getCode().toUpperCase());
                params.put("type", type.getCode().toUpperCase()); // Alternative key
            }
        }
        
        if (item.getGoodsGroupId() != null && categoryMap != null) {
            BaseCategory group = categoryMap.get(item.getGoodsGroupId());
            if (group != null && group.getCode() != null) {
                params.put("GROUP", group.getCode().toUpperCase());
                params.put("group", group.getCode().toUpperCase()); // Alternative key
            }
        }
        
        // Add item properties
        params.put("name", item.getName());
        params.put("description", item.getDescription());
        
        return params;
    }
    
    /**
     * Item with index for batch processing
     */
    private static class ItemWithIndex {
        final ItemImportDataRequest item;
        final int index;
        final Map<String, Object> params;
        
        ItemWithIndex(ItemImportDataRequest item, int index, Map<String, Object> params) {
            this.item = item;
            this.index = index;
            this.params = params;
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
