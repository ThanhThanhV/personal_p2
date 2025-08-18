package com.xdp.inv.model;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.models.BaseEntity;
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
public class CodeGenerator extends BaseEntity<Long> {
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
    private Integer maxSeq;
    @Builder.Default
    private Long seq = 0L;
    private String hash;
    private LocalDateTime lastResetDate;
    private Integer status;

    private static final String DEFAULT_PATTERN = "LOT_{MM}{DD}_{SEQ}";
    private static final int DEFAULT_MIN_SEQ_LENGTH = 4;
    public static final int DEFAULT_MAX_SEQ = 9999;

    public static CodeGenerator create(RequestContext context, String entity, String type, String pattern, Integer maxSeq) {
        return CodeGenerator.builder()
                .companyId(context.getCompanyId())
                .entity(entity)
                .type(type)
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .pattern(pattern != null ? pattern : DEFAULT_PATTERN)
                .minSeqLength(DEFAULT_MIN_SEQ_LENGTH).maxSeq(maxSeq)
                .seq(1L)
                .lastResetDate(LocalDateTime.now())
                .build();
    }

}
