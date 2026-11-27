package com.xdp.inv.service;

import com.xdp.inv.dto.CategoryInfo;
import com.xdp.inv.dto.ItemWithCategoryInfo;
import com.xdp.inv.dto.request.ItemRequest;
import com.xdp.inv.model.Item;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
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
@Deprecated(forRemoval = true)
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
        Map<Long, CategoryDetailsDTO> categoryMap = loadCategoriesWithCache(context, categoryIds);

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

    public CategoryInfo buildCategoryInfo(Item item, Map<Long, CategoryDetailsDTO> categoryMap) {
        // Build CategoryInfo with fallbacks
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
     * Create CategoryInfo from ItemImportDataRequest
     */
    public CategoryInfo createCategoryInfo(ItemRequest item, Map<Long, CategoryDetailsDTO> categoryMap) {
        return CategoryInfo.builder()
                .typeId(item.getGoodsTypeId())
                .typeCode(getCategoryCode(categoryMap, item.getGoodsTypeId(), DEFAULT_TYPE_CODE))
                .hasValidType(item.getGoodsTypeId() != null && categoryMap.containsKey(item.getGoodsTypeId()))
                .groupId(item.getGoodsGroupId())
                .groupCode(getCategoryCode(categoryMap, item.getGoodsGroupId(), DEFAULT_GROUP_CODE))
                .hasValidGroup(item.getGoodsGroupId() != null && categoryMap.containsKey(item.getGoodsGroupId()))
                .build();
    }


    /**
     * Group items by CategoryInfo dynamic key
     */
    public Map<String, List<ItemWithCategoryInfo<?>>> groupItemsByCategoryInfo(
            List<ItemRequest> items, Map<Long, CategoryDetailsDTO> categoryMap) {
        Map<String, List<ItemWithCategoryInfo<?>>> groups = new HashMap<>();
        items.forEach(item -> {
            CategoryInfo categoryInfo = createCategoryInfo(item, categoryMap);
            String dynamicKey = categoryInfo.createDynamicKey();
            String groupKey = dynamicKey != null ? dynamicKey : "BASE";
            groups.computeIfAbsent(groupKey, k -> new ArrayList<>()).add(new ItemWithCategoryInfo(item, item.getCode(), categoryInfo));
        });
        log.debug("Grouped {} items into {} category groups", items.size(), groups.size());
        return groups;
    }

    // =============== Private Helper Methods ===============

    /**
     * Load categories with caching
     */
    private Map<Long, CategoryDetailsDTO> loadCategoriesWithCache(RequestContext context, Set<Long> categoryIds) {
        if (categoryIds.isEmpty()) {
            return new HashMap<>();
        }

        try {
            List<CategoryDetailsDTO> categories = categoryService.loadMdCategoriesByIds(context, categoryIds);
            Map<Long, CategoryDetailsDTO> categoryMap = categories.stream()
                    .collect(Collectors.toMap(CategoryDetailsDTO::getId, cat -> cat));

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
    private String getCategoryCode(Map<Long, CategoryDetailsDTO> categoryMap, Long categoryId, String defaultCode) {
        if (categoryId == null) {
            return defaultCode;
        }

        CategoryDetailsDTO category = categoryMap.get(categoryId);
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


    // =============== Helper Classes ===============


}
