package com.xdp.inv.service;

import com.xdp.inv.dto.CategoryInfo;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.batch.ItemImportDataRequest;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.dto.respons.BaseCategory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Service for handling category information processing
 * Centralized logic for category loading and CategoryInfo creation
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CategoryInfoService {
    
    private final CategoryService categoryService;
    
    // Default category codes
    private static final String DEFAULT_TYPE_CODE = "ITEM";
    private static final String DEFAULT_GROUP_CODE = "GEN";
    private static final String DEFAULT_ORIGIN_CODE = "STD";
    
    /**
     * Create CategoryInfo from ItemRequest
     */
    public CategoryInfo createCategoryInfo(RequestContext context, ItemRequest request) {
        // Collect category IDs (filter out nulls)
        Set<Long> categoryIds = Stream.of(
                request.getGoodsTypeId(),
                request.getGoodsGroupId(),
                request.getGoodsOriginId()
        ).filter(Objects::nonNull).collect(Collectors.toSet());
        
        // Load categories if needed
        Map<Long, BaseCategory> categoryMap = loadCategoriesWithCache(context, categoryIds);
        
        // Build CategoryInfo with fallbacks
        return CategoryInfo.builder()
                .typeId(request.getGoodsTypeId())
                .typeCode(getCategoryCode(categoryMap, request.getGoodsTypeId(), DEFAULT_TYPE_CODE))
                .hasValidType(request.getGoodsTypeId() != null && categoryMap.containsKey(request.getGoodsTypeId()))
                
                .groupId(request.getGoodsGroupId())
                .groupCode(getCategoryCode(categoryMap, request.getGoodsGroupId(), DEFAULT_GROUP_CODE))
                .hasValidGroup(request.getGoodsGroupId() != null && categoryMap.containsKey(request.getGoodsGroupId()))
                
                .originId(request.getGoodsOriginId())
                .originCode(getCategoryCode(categoryMap, request.getGoodsOriginId(), DEFAULT_ORIGIN_CODE))
                .hasValidOrigin(request.getGoodsOriginId() != null && categoryMap.containsKey(request.getGoodsOriginId()))
                
                .build();
    }
    
    /**
     * Create CategoryInfo from ItemImportDataRequest
     */
    public CategoryInfo createCategoryInfo(ItemImportDataRequest item, Map<Long, BaseCategory> categoryMap) {
        return CategoryInfo.builder()
                .typeId(item.getGoodsTypeId())
                .typeCode(getCategoryCode(categoryMap, item.getGoodsTypeId(), DEFAULT_TYPE_CODE))
                .hasValidType(item.getGoodsTypeId() != null && categoryMap.containsKey(item.getGoodsTypeId()))
                
                .groupId(item.getGoodsGroupId())
                .groupCode(getCategoryCode(categoryMap, item.getGoodsGroupId(), DEFAULT_GROUP_CODE))
                .hasValidGroup(item.getGoodsGroupId() != null && categoryMap.containsKey(item.getGoodsGroupId()))
                
                .originId(item.getGoodsOriginId())
                .originCode(getCategoryCode(categoryMap, item.getGoodsOriginId(), DEFAULT_ORIGIN_CODE))
                .hasValidOrigin(item.getGoodsOriginId() != null && categoryMap.containsKey(item.getGoodsOriginId()))
                
                .build();
    }
    
    /**
     * Load categories for batch processing
     */
    public Map<Long, BaseCategory> loadCategoriesForBatch(RequestContext context, List<ItemImportDataRequest> items) {
        // Extract all unique category IDs from all items
        Set<Long> allCategoryIds = items.stream()
                .flatMap(item -> Stream.of(
                        item.getGoodsTypeId(),
                        item.getGoodsGroupId(),
                        item.getGoodsOriginId()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        
        return loadCategoriesWithCache(context, allCategoryIds);
    }
    
    /**
     * Create CategoryInfo list for batch items
     */
    public List<CategoryInfo> createCategoryInfoList(List<ItemImportDataRequest> items, 
                                                    Map<Long, BaseCategory> categoryMap) {
        return items.stream()
                .map(item -> createCategoryInfo(item, categoryMap))
                .collect(Collectors.toList());
    }
    
    /**
     * Group items by CategoryInfo dynamic key
     */
    public Map<String, List<ItemWithCategoryInfo>> groupItemsByCategoryInfo(
            List<ItemImportDataRequest> items, Map<Long, BaseCategory> categoryMap) {
        
        Map<String, List<ItemWithCategoryInfo>> groups = new HashMap<>();
        
        for (int i = 0; i < items.size(); i++) {
            ItemImportDataRequest item = items.get(i);
            CategoryInfo categoryInfo = createCategoryInfo(item, categoryMap);
            String dynamicKey = categoryInfo.createDynamicKey();
            String groupKey = dynamicKey != null ? dynamicKey : "BASE";
            
            groups.computeIfAbsent(groupKey, k -> new ArrayList<>())
                    .add(new ItemWithCategoryInfo(item, i, categoryInfo));
        }
        
        log.debug("Grouped {} items into {} category groups", items.size(), groups.size());
        return groups;
    }
    
    // =============== Private Helper Methods ===============
    
    /**
     * Load categories with caching
     */
    private Map<Long, BaseCategory> loadCategoriesWithCache(RequestContext context, Set<Long> categoryIds) {
        if (categoryIds.isEmpty()) {
            return new HashMap<>();
        }
        
        try {
            List<BaseCategory> categories = categoryService.getCategoriesByIds(context, categoryIds);
            Map<Long, BaseCategory> categoryMap = categories.stream()
                    .collect(Collectors.toMap(BaseCategory::getId, cat -> cat));
            
            log.debug("Loaded {} categories from {} requested IDs", categories.size(), categoryIds.size());
            return categoryMap;
        } catch (Exception e) {
            log.error("Failed to load categories: {}", categoryIds, e);
            return new HashMap<>();
        }
    }
    
    /**
     * Get category code with fallback
     */
    private String getCategoryCode(Map<Long, BaseCategory> categoryMap, Long categoryId, String defaultCode) {
        if (categoryId == null) {
            return defaultCode;
        }
        
        BaseCategory category = categoryMap.get(categoryId);
        if (category == null) {
            log.warn("Category not found: {}, using default: {}", categoryId, defaultCode);
            return defaultCode;
        }
        
        String code = category.getCode();
        if (code == null || code.trim().isEmpty()) {
            log.warn("Category {} has empty code, using default: {}", categoryId, defaultCode);
            return defaultCode;
        }
        
        return code.toUpperCase().trim();
    }
    
    /**
     * Get category name with fallback
     */
    private String getCategoryName(Map<Long, BaseCategory> categoryMap, Long categoryId, String defaultName) {
        if (categoryId == null) {
            return defaultName;
        }
        
        BaseCategory category = categoryMap.get(categoryId);
        if (category == null || category.getName() == null || category.getName().trim().isEmpty()) {
            return defaultName;
        }
        
        return category.getName().trim();
    }
    
    // =============== Helper Classes ===============
    
    /**
     * Item with CategoryInfo for batch processing
     */
    @lombok.Data
    @lombok.AllArgsConstructor
    public static class ItemWithCategoryInfo {
        private ItemImportDataRequest item;
        private int index;
        private CategoryInfo categoryInfo;
    }
}
