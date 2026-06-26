package com.xdp.inv.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.Map;

/**
 * Category information with fallbacks for code generation
 * Encapsulates all category-related data needed for item code generation
 */
@Data
@Builder
public class CategoryInfo {

    // Category codes (used for dynamic key generation)
    @Schema(description = "Loại mã")
    private String typeCode;
    @Schema(description = "Nhóm mã")
    private String groupCode;
    @Schema(description = "Origin mã")
    private String originCode;


    // Category IDs (for reference)
    @Schema(description = "ID loại")
    private Long typeId;
    @Schema(description = "ID nhóm")
    private Long groupId;
    @Schema(description = "ID origin")
    private Long originId;

    // Validation flags
    @Schema(description = "Has valid loại")
    private boolean hasValidType;
    @Schema(description = "Has valid nhóm")
    private boolean hasValidGroup;
    @Schema(description = "Has valid origin")
    private boolean hasValidOrigin;

    @Schema(description = "Mã")
    private static final String DEFAULT_TYPE_CODE = "ITEM";
    @Schema(description = "Mã")
    private static final String DEFAULT_GROUP_CODE = "GEN";
    @Schema(description = "Mã")
    private static final String DEFAULT_ORIGIN_CODE = "STD";

    /**
     * Create CategoryInfo with default fallbacks
     */
    public static CategoryInfo createWithDefaults() {
        return CategoryInfo.builder()
                .typeCode("ITEM")
                .groupCode("GEN")
                .originCode("STD")
                .hasValidType(false)
                .hasValidGroup(false)
                .hasValidOrigin(false)
                .build();
    }

    /**
     * Create CategoryInfo from ItemImportDataRequest
     */
    /*public static CategoryInfo createCategoryInfo(ItemRequest item, Map<Long, BaseCategory> categoryMap) {
        return CategoryInfo.builder()
                .typeId(item.getGoodsTypeId())
                .typeCode(getCategoryCode(categoryMap, item.getGoodsTypeId(), DEFAULT_TYPE_CODE))
                .hasValidType(item.getGoodsTypeId() != null && categoryMap.containsKey(item.getGoodsTypeId()))
                .groupId(item.getGoodsGroupId())
                .groupCode(getCategoryCode(categoryMap, item.getGoodsGroupId(), DEFAULT_GROUP_CODE))
                .hasValidGroup(item.getGoodsGroupId() != null && categoryMap.containsKey(item.getGoodsGroupId()))
                .build();
    }*/

    /**
     * Get category code with fallback
     */
    /*private static String getCategoryCode(Map<Long, BaseCategory> categoryMap, Long categoryId, String defaultCode) {
        if (categoryId == null) {
            return defaultCode;
        }
        BaseCategory category = categoryMap.get(categoryId);
        if (category == null) {
            return defaultCode;
        }
        String code = category.getCode();
        if (code == null || code.trim().isEmpty()) {
            return defaultCode;
        }
        return code.toUpperCase().trim();
    }*/

    /**
     * Check if any category information is available
     */
    public boolean hasAnyCategory() {
        return hasValidType || hasValidGroup || hasValidOrigin;
    }

    /**
     * Check if all required categories are available
     */
    public boolean hasAllCategories() {
        return hasValidType && hasValidGroup && hasValidOrigin;
    }


    /**
     * Create dynamic key from category codes
     */
    public String createDynamicKey() {
        StringBuilder key = new StringBuilder();

        if (hasValidType && !"ITEM".equals(typeCode)) {
            key.append(typeCode);
        }

        if (hasValidGroup && !"GEN".equals(groupCode)) {
            if (key.length() > 0) key.append("-");
            key.append(groupCode);
        }

        if (hasValidOrigin && !"STD".equals(originCode)) {
            if (key.length() > 0) key.append("-");
            key.append(originCode);
        }

        return key.length() > 0 ? key.toString() : null;
    }

    /**
     * Create parameters map for code pattern replacement
     */
    public Map<String, Object> createPatternParams() {
        Map<String, Object> params = new java.util.HashMap<>();

        // Add category codes for pattern replacement
        params.put("TYPE", typeCode);
        params.put("GROUP", groupCode);
        params.put("ORIGIN", originCode);

        // Add alternative keys for flexibility
        params.put("type", typeCode);
        params.put("group", groupCode);
        params.put("origin", originCode);

        return params;
    }
}