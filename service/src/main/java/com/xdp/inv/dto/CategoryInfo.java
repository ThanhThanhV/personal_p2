package com.xdp.inv.dto;

import lombok.Builder;
import lombok.Data;

/**
 * Category information with fallbacks for code generation
 * Encapsulates all category-related data needed for item code generation
 */
@Data
@Builder
public class CategoryInfo {
    
    // Category codes (used for dynamic key generation)
    private String typeCode;
    private String groupCode;
    private String originCode;
    

    // Category IDs (for reference)
    private Long typeId;
    private Long groupId;
    private Long originId;
    
    // Validation flags
    private boolean hasValidType;
    private boolean hasValidGroup;
    private boolean hasValidOrigin;
    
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
    public java.util.Map<String, Object> createPatternParams() {
        java.util.Map<String, Object> params = new java.util.HashMap<>();
        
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