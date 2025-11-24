package com.xdp.scm_inv.sdk.cache;

import lombok.Data;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Function;

/**
 * Metadata for a discovered cache index
 * Supports both field and method based extraction
 */
@Data
public class IndexMetadata<ID, DTO, KEY> {
    
    /**
     * Index name (from annotation)
     */
    private String indexName;
    
    /**
     * Field to extract key from DTO (if annotation is on field)
     */
    private Field extractorField;
    
    /**
     * Method to extract key from DTO (if annotation is on method)
     */
    private Method extractorMethod;
    
    /**
     * Function to extract key value (programmatic)
     */
    private Function<DTO, KEY> keyExtractor;
    
    /**
     * Whether this is a unique index
     */
    private boolean unique;
    
    /**
     * Priority
     */
    private int priority;
    
    /**
     * Constructor for field-based index
     */
    public IndexMetadata(String indexName, Field extractorField, Function<DTO, KEY> keyExtractor, 
                         boolean unique, int priority) {
        this.indexName = indexName;
        this.extractorField = extractorField;
        this.extractorMethod = null;
        this.keyExtractor = keyExtractor;
        this.unique = unique;
        this.priority = priority;
    }
    
    /**
     * Constructor for method-based index
     */
    public IndexMetadata(String indexName, Method extractorMethod, Function<DTO, KEY> keyExtractor, 
                         boolean unique, int priority) {
        this.indexName = indexName;
        this.extractorField = null;
        this.extractorMethod = extractorMethod;
        this.keyExtractor = keyExtractor;
        this.unique = unique;
        this.priority = priority;
    }
    
    /**
     * Extract key from DTO using reflection
     * Supports field, method, or function extraction
     */
    @SuppressWarnings("unchecked")
    public KEY extractKey(DTO dto) {
        if (dto == null) {
            return null;
        }
        
        try {
            // Priority 1: Use custom function if provided
            if (keyExtractor != null) {
                return keyExtractor.apply(dto);
            }
            
            // Priority 2: Use field if available
            if (extractorField != null) {
                return (KEY) extractorField.get(dto);
            }
            
            // Priority 3: Use method if available
            if (extractorMethod != null) {
                return (KEY) extractorMethod.invoke(dto);
            }
            
            throw new IllegalStateException("No extraction method defined for index: " + indexName);
            
        } catch (Exception e) {
            throw new RuntimeException("Failed to extract index key: " + indexName + 
                    " from DTO: " + dto.getClass().getSimpleName(), e);
        }
    }
}

