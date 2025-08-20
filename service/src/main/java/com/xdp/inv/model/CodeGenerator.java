package com.xdp.inv.model;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.CodeGeneratorRequest;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.time.LocalDateTime;

/**
 * Fixed CodeGenerator model with clear field semantics
 * Eliminates confusion between code, type, pattern fields
 */
@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "code_generator", indexes = {
    @Index(name = "idx_company_entity_type_key", 
           columnList = "companyId,entity,generatorType,dynamicKey")
})
public class CodeGenerator extends PersistableEntity<Long> {
    
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    @Column(nullable = false, length = 50)
    private String entity;
    
    /**
     * Generator type: "BASE" or "DYNAMIC"
     * - BASE: Template generator with default pattern
     * - DYNAMIC: Per-object sequence generator
     */
    @Column(nullable = false, length = 20)
    private String generatorType;
    
    /**
     * Dynamic key for per-object sequences
     * - NULL for BASE generators
     * - "TYPE1-GROUP2" for DYNAMIC generators
     */
    @Column(length = 255)
    private String dynamicKey;
    
    /**
     * Code generation pattern template
     * Example: "{TYPE}-{GROUP}-{SEQ}", "{YYYY}{MM}{DD}_{SEQ}"
     */
    @Column(nullable = false, length = 500)
    private String pattern;
    
    /**
     * Sequence reset policy: "daily", "monthly", "yearly", "never"
     */
    @Column(length = 20)
    private String resetPolicy;
    
    /**
     * Sequence generation policy: "common", "per_object"
     */
    @Column(length = 20)
    private String sequencePolicy;
    
    /**
     * Minimum sequence length (zero-padding)
     */
    @Builder.Default
    private Integer minSeqLength = 4;
    
    /**
     * Maximum sequence value before reset
     */
    private Long maxSeq;
    
    /**
     * Initial sequence value after reset
     */
    @Builder.Default
    private Long initSeq = 1L;
    
    /**
     * Current sequence value
     */
    @Builder.Default
    private Long currentSeq = 1L;
    
    /**
     * Hash for pattern validation and caching
     */
    private String patternHash;
    
    /**
     * Last reset timestamp
     */
    private LocalDateTime lastResetDate;
    

    // =============== Constants ===============
    
    public static final String GENERATOR_TYPE_BASE = "BASE";
    public static final String GENERATOR_TYPE_DYNAMIC = "DYNAMIC";
    
    private static final String DEFAULT_PATTERN = "{YYYY}{MM}{DD}_{SEQ}";
    private static final int DEFAULT_MIN_SEQ_LENGTH = 4;
    public static final Long DEFAULT_MAX_SEQ = 9999L;
    
    // =============== Factory Methods ===============
    
    /**
     * Create BASE generator (template)
     */
    public static CodeGenerator createBase(RequestContext context, String entity, String pattern) {
        return createBase(context, entity, pattern, ApplicationConstants.SequencePolicy.common.name());
    }
    
    /**
     * Create BASE generator with specific policy
     */
    public static CodeGenerator createBase(RequestContext context, String entity, 
                                              String pattern, String sequencePolicy) {
        return CodeGenerator.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .entity(entity)
                .generatorType(GENERATOR_TYPE_BASE)
                .dynamicKey(null)  // BASE generators have no dynamic key
                .pattern(pattern != null ? pattern.toUpperCase() : DEFAULT_PATTERN)
                .resetPolicy(ApplicationConstants.SequenceReset.none.name())
                .sequencePolicy(sequencePolicy != null ? sequencePolicy : ApplicationConstants.SequencePolicy.common.name())
                .minSeqLength(DEFAULT_MIN_SEQ_LENGTH)
                .maxSeq(DEFAULT_MAX_SEQ)
                .initSeq(1L)
                .currentSeq(1L)
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .lastResetDate(LocalDateTime.now())
                .build();
    }
    
    /**
     * Create DYNAMIC generator from BASE template
     */
    public static CodeGenerator createDynamic(CodeGenerator baseGenerator, String dynamicKey) {
        if (!GENERATOR_TYPE_BASE.equals(baseGenerator.getGeneratorType())) {
            throw new IllegalArgumentException("Can only create dynamic generator from BASE generator");
        }
        
        return CodeGenerator.builder()
                .companyId(baseGenerator.getCompanyId())
                .createBy(baseGenerator.getCreateBy())
                .updateBy(baseGenerator.getUpdateBy())
                .createDate(java.sql.Timestamp.valueOf(LocalDateTime.now()))
                .modifiedDate(java.sql.Timestamp.valueOf(LocalDateTime.now()))
                .entity(baseGenerator.getEntity())
                .generatorType(GENERATOR_TYPE_DYNAMIC)
                .dynamicKey(dynamicKey)  // Specific dynamic key
                .pattern(baseGenerator.getPattern())  // Inherit pattern
                .resetPolicy(baseGenerator.getResetPolicy())
                .sequencePolicy(baseGenerator.getSequencePolicy())
                .minSeqLength(baseGenerator.getMinSeqLength())
                .maxSeq(baseGenerator.getMaxSeq())
                .initSeq(baseGenerator.getInitSeq())
                .currentSeq(baseGenerator.getInitSeq())  // Start from init
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .lastResetDate(LocalDateTime.now())
                .build();
    }
    
    /**
     * Create from request (backward compatibility)
     */
    public static CodeGenerator fromRequest(RequestContext context, CodeGeneratorRequest request) {
        return createBase(
            context,
            request.getEntity(),
            request.getPattern(),
            request.getPolicy()
        );
    }
    
    // =============== Business Methods ===============
    
    /**
     * Check if this is a BASE generator
     */
    public boolean isBaseGenerator() {
        return GENERATOR_TYPE_BASE.equals(this.generatorType);
    }
    
    /**
     * Check if this is a DYNAMIC generator
     */
    public boolean isDynamicGenerator() {
        return GENERATOR_TYPE_DYNAMIC.equals(this.generatorType);
    }
    
    /**
     * Get cache key for this generator
     */
    public String getCacheKey() {
        if (isBaseGenerator()) {
            return String.format("code_generator:%d:%s:BASE", getCompanyId(), entity);
        } else {
            return String.format("code_generator:%d:%s:DYNAMIC:%s", getCompanyId(), entity, dynamicKey);
        }
    }
    
    /**
     * Get sequence key for Redis
     */
    public String getSequenceKey() {
        if (isBaseGenerator()) {
            return String.format("code_seq:%d:%s:BASE", getCompanyId(), entity);
        } else {
            return String.format("code_seq:%d:%s:DYNAMIC:%s", getCompanyId(), entity, dynamicKey);
        }
    }
    
    /**
     * Update from request
     */
    public void updateFromRequest(RequestContext context, CodeGeneratorRequest request) {
        this.setPattern(request.getPattern() != null ? request.getPattern().toUpperCase() : this.pattern);
        this.setResetPolicy(request.getReset());
        this.setSequencePolicy(request.getPolicy());
        this.setMinSeqLength(request.getMinSeqLength());
        this.setMaxSeq(request.getMaxSeq());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }
    
    /**
     * Check if sequence needs reset based on policy
     */
    public boolean needsReset() {
        if (lastResetDate == null) return true;
        
        LocalDateTime now = LocalDateTime.now();
        
        return switch (resetPolicy != null ? resetPolicy : "daily") {
            case "daily" -> !lastResetDate.toLocalDate().equals(now.toLocalDate());
            case "monthly" -> lastResetDate.getMonth() != now.getMonth() || 
                             lastResetDate.getYear() != now.getYear();
            case "yearly" -> lastResetDate.getYear() != now.getYear();
            case "never" -> false;
            default -> false;
        };
    }
    
    /**
     * Reset sequence to initial value
     */
    public void resetSequence() {
        this.currentSeq = this.initSeq != null ? this.initSeq : 1L;
        this.lastResetDate = LocalDateTime.now();
    }
    
    /**
     * Increment sequence
     */
    public long incrementSequence() {
        return ++this.currentSeq;
    }
    
    /**
     * Get display name for logging
     */
    public String getDisplayName() {
        if (isBaseGenerator()) {
            return String.format("%s:BASE", entity);
        } else {
            return String.format("%s:DYNAMIC:%s", entity, dynamicKey);
        }
    }
    
    // =============== Validation ===============
    
    /**
     * Validate generator state
     */
    public void validate() {
        if (entity == null || entity.trim().isEmpty()) {
            throw new IllegalStateException("Entity cannot be null or empty");
        }
        
        if (generatorType == null || 
            (!GENERATOR_TYPE_BASE.equals(generatorType) && !GENERATOR_TYPE_DYNAMIC.equals(generatorType))) {
            throw new IllegalStateException("GeneratorType must be BASE or DYNAMIC");
        }
        
        if (GENERATOR_TYPE_BASE.equals(generatorType) && dynamicKey != null) {
            throw new IllegalStateException("BASE generator cannot have dynamic key");
        }
        
        if (GENERATOR_TYPE_DYNAMIC.equals(generatorType) && 
            (dynamicKey == null || dynamicKey.trim().isEmpty())) {
            throw new IllegalStateException("DYNAMIC generator must have dynamic key");
        }
        
        if (pattern == null || pattern.trim().isEmpty()) {
            throw new IllegalStateException("Pattern cannot be null or empty");
        }
        
        if (minSeqLength != null && minSeqLength < 1) {
            throw new IllegalStateException("MinSeqLength must be >= 1");
        }
        
        if (maxSeq != null && initSeq != null && maxSeq < initSeq) {
            throw new IllegalStateException("MaxSeq cannot be less than initSeq");
        }
    }
    
    @Override
    public String toString() {
        return String.format("CodeGenerator{id=%d, entity='%s', type='%s', key='%s', pattern='%s'}", 
                            id, entity, generatorType, dynamicKey, pattern);
    }
}
