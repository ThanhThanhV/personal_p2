package com.xdp.scm_inv.sdk.cache;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Annotation to mark a field or getter method as cacheable index
 * 
 * Usage:
 * <pre>
 * public class ItemDTO extends XDPBaseDTO implements CacheId<Long> {
 *     
 *     @CacheIndex(name = "code")
 *     public String getCode() {
 *         return code;
 *     }
 *     
 *     @CacheIndex(name = "sku")
 *     public String getSku() {
 *         return sku;
 *     }
 * }
 * </pre>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.FIELD})
public @interface CacheIndex {
    
    /**
     * Name of the index (used as Redis key suffix)
     * e.g., "code", "sku", "email", etc.
     */
    String name();
    
    /**
     * Whether this index is unique (default true)
     * If false, one key can map to multiple IDs
     */
    boolean unique() default true;
    
    /**
     * Priority of this index (higher priority loads first)
     * Default is 0
     */
    int priority() default 0;
}
