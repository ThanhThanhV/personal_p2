package com.xdp.inv.model;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.request.CodeGeneratorRequest;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.time.LocalDateTime;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
})
public class CodeGenerator extends PersistableEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;
    private Long companyId;
    private String code;
    private String entity;
    private String type;
    private String pattern;
    private String reset;
    private String policy;
    private Integer minSeqLength;
    private Long maxSeq;
    private Long initSeq;
    @Builder.Default
    private Long seq = 0L;
    private String hash;
    private LocalDateTime lastResetDate;
    private Integer status;

    private static final String DEFAULT_PATTERN = "{YYYY}{MM}{DD}_{SEQ}";
    private static final int DEFAULT_MIN_SEQ_LENGTH = 4;
    public static final Long DEFAULT_MAX_SEQ = 9999L;


    public static CodeGenerator create(RequestContext context,String code, String entity, String type, String pattern, Long maxSeq) {
        return create(context,code, entity, type, pattern, ApplicationConstants.SequencePolicy.common.name(), maxSeq);
    }


    public static CodeGenerator create(RequestContext context,String code, String entity, String type, String pattern,String policy, Long maxSeq) {
        return CodeGenerator.builder()
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .code(code)
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .companyId(context.getCompanyId())
                .entity(entity)
                .policy(policy!=null?policy:ApplicationConstants.SequencePolicy.common.name())
                .type(type)
                .initSeq(1L)
                .pattern(pattern != null ? pattern : DEFAULT_PATTERN)
                .minSeqLength(DEFAULT_MIN_SEQ_LENGTH).maxSeq(maxSeq)
                .seq(1L)
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .lastResetDate(LocalDateTime.now())
                .build();
    }


    public static CodeGenerator create(RequestContext context, CodeGeneratorRequest request) {
        return CodeGenerator.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .entity(request.getEntity())
                .type(request.getType())
                .initSeq(request.getInitSeq())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .pattern(request.getPattern() != null ? request.getPattern().toUpperCase() : DEFAULT_PATTERN)
                .minSeqLength(DEFAULT_MIN_SEQ_LENGTH)
                .maxSeq(request.getMaxSeq())
                .seq(1L)
                .lastResetDate(LocalDateTime.now())
                .build();
    }

    public void update(RequestContext context, CodeGeneratorRequest request) {
        this.setEntity(request.getEntity());
        this.setType(request.getType());
        this.setPattern(request.getPattern());
        this.setReset(request.getReset());
        this.setPolicy(request.getPolicy());
        this.setMinSeqLength(request.getMinSeqLength());
        this.setMaxSeq(request.getMaxSeq());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

}
