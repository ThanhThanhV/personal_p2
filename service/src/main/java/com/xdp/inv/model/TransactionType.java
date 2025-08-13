package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.inv.dto.request.TransactionTypeRequest;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "transaction_type_code_idx", columnList = "companyId, code")
})
@JsonIgnoreProperties(ignoreUnknown = true)
public class TransactionType extends PersistableEntity<Long> {
    @Id
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    private Long id;

    private String code;
    private String name;
    private String description;
    private String module;  // IN, OUT, TRANSFER, etc.
    private Integer direction; // 1: IN, -1: OUT, 0: TRANSFER
    private Boolean isSystem; // true: system transaction type, false: user-defined

    public static TransactionType of(RequestContext context, TransactionTypeRequest dto) {
        return TransactionType.builder()
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .code(dto.getCode())
                .name(dto.getName())
                .description(dto.getDescription())
                .module(dto.getModule())
                .direction(dto.getDirection())
                .isSystem(dto.getIsSystem())
                .build();
    }

    public void updateFrom(RequestContext context, TransactionTypeRequest request) {
        this.setName(request.getName());
        this.setDescription(request.getDescription());
        this.setModule(request.getModule());
        this.setDirection(request.getDirection());
        this.setIsSystem(request.getIsSystem());
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(request.getStatus() == null ? Constants.ENTITY_INACTIVE : request.getStatus());
    }

    public void changeStatus(RequestContext context, Integer status) {
        this.setStatus(status);
        this.setModifiedDate(context.getRequestTime());
        this.setUpdateBy(context.getRequester());
    }
}