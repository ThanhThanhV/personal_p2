package com.xdp.inv.model;

import com.xdp.inv.dto.request.CodeGeneratorRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.sql.Timestamp;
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
    @Index(name = "idx_company_entity_type_key", columnList = "companyId,entity,type,code"),
    @Index(name = "idx_company_entity_type", columnList = "companyId,entity,type"),
    @Index(name = "idx_company_entity", columnList = "companyId,entity"),
    @Index(name = "idx_company_status", columnList = "companyId,status"),
    @Index(name = "idx_company_type", columnList = "companyId,type"),
})
public class CodeGenerator extends PersistableEntity<Long> {
    
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    @Column(nullable = false, length = 50)
    private String entity;
    @Column(nullable = false, length = 20)
    private String type;
    @Column(length = 255)
    private String code;
    @Column(nullable = false, length = 500)
    private String pattern;

    /**
     * Sequence reset policy: "daily", "monthly", "yearly", "never"
     */
    @Column(length = 20)
    private String reset;

    @Column(length = 20)
    private String policy;

    @Builder.Default
    private Integer minSeqLength = 4;

    private Long maxSeq;

    @Builder.Default
    private Long initSeq = 1L;

    @Builder.Default
    private Long seq = 1L;

    private String patternHash;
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
                                           String pattern, String policy) {
        return CodeGenerator.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .entity(entity)
                .type(GENERATOR_TYPE_BASE)
                .code(null)  // BASE generators have no dynamic key
                .pattern(pattern != null ? pattern.toUpperCase() : DEFAULT_PATTERN)
                .reset(ApplicationConstants.SequenceReset.none.name())
                .policy(policy != null ? policy : ApplicationConstants.SequencePolicy.common.name())
                .minSeqLength(DEFAULT_MIN_SEQ_LENGTH)
                .maxSeq(DEFAULT_MAX_SEQ)
                .initSeq(1L)
                .seq(1L)
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .lastResetDate(LocalDateTime.now())
                .build();
    }
    
    /**
     * Create DYNAMIC generator from BASE template
     */
    public static CodeGenerator createDynamic(CodeGenerator baseGenerator, String code) {
        if (!GENERATOR_TYPE_BASE.equals(baseGenerator.getType())) {
            throw new IllegalArgumentException("Can only create dynamic generator from BASE generator");
        }
        
        return CodeGenerator.builder()
                .companyId(baseGenerator.getCompanyId())
                .createBy(baseGenerator.getCreateBy())
                .updateBy(baseGenerator.getUpdateBy())
                .createDate(Timestamp.valueOf(LocalDateTime.now()))
                .modifiedDate(java.sql.Timestamp.valueOf(LocalDateTime.now()))
                .entity(baseGenerator.getEntity())
                .type(GENERATOR_TYPE_DYNAMIC)
                .code(code)  // Specific dynamic key
                .pattern(baseGenerator.getPattern())  // Inherit pattern
                .reset(baseGenerator.getReset())
                .policy(baseGenerator.getPolicy())
                .minSeqLength(baseGenerator.getMinSeqLength())
                .maxSeq(baseGenerator.getMaxSeq())
                .initSeq(baseGenerator.getInitSeq())
                .seq(baseGenerator.getInitSeq())  // Start from init
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .lastResetDate(LocalDateTime.now())
                .build();
    }
    

    // =============== Business Methods ===============
    
    /**
     * Check if this is a BASE generator
     */
    public boolean isBaseGenerator() {
        return GENERATOR_TYPE_BASE.equals(this.type);
    }
    
    /**
     * Check if this is a DYNAMIC generator
     */
    public boolean isDynamicGenerator() {
        return GENERATOR_TYPE_DYNAMIC.equals(this.type);
    }
    
    /**
     * Get cache key for this generator
     */
    public String getCacheKey() {
        if (isBaseGenerator()) {
            return String.format("code_generator:%d:%s:BASE", getCompanyId(), entity);
        } else {
            return String.format("code_generator:%d:%s:DYNAMIC:%s", getCompanyId(), entity, code);
        }
    }
    
    /**
     * Get sequence key for Redis
     */
    public String getSequenceKey() {
        if (isBaseGenerator()) {
            return String.format("code_seq:%d:%s:BASE", getCompanyId(), entity);
        } else {
            return String.format("code_seq:%d:%s:DYNAMIC:%s", getCompanyId(), entity, code);
        }
    }
    
    /**
     * Update from request
     */
    public void updateFromRequest(RequestContext context, CodeGeneratorRequest request) {
        this.setPattern(request.getPattern() != null ? request.getPattern().toUpperCase() : this.pattern);
        this.setReset(request.getReset());
        this.setPolicy(request.getPolicy());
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
        
        return switch (reset != null ? reset : "daily") {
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
        this.seq = this.initSeq != null ? this.initSeq : 1L;
        this.lastResetDate = LocalDateTime.now();
    }
    
    /**
     * Increment sequence
     */
    public long incrementSequence() {
        return ++this.seq;
    }
    
    /**
     * Get display name for logging
     */
    public String getDisplayName() {
        if (isBaseGenerator()) {
            return String.format("%s:BASE", entity);
        } else {
            return String.format("%s:DYNAMIC:%s", entity, code);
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
        
        if (type == null || 
            (!GENERATOR_TYPE_BASE.equals(type) && !GENERATOR_TYPE_DYNAMIC.equals(type))) {
            throw new IllegalStateException("Type must be BASE or DYNAMIC");
        }
        
        if (GENERATOR_TYPE_BASE.equals(type) && code != null) {
            throw new IllegalStateException("BASE generator cannot have dynamic key");
        }
        
        if (GENERATOR_TYPE_DYNAMIC.equals(type) && 
            (code == null || code.trim().isEmpty())) {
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
                            id, entity, type, code, pattern);
    }
}
