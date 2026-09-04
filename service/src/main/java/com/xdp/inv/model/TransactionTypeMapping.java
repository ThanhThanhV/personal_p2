package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.TransactionTypeMappingDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;


@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "transaction_type_mapping_unique", columnList = "companyId, refCode"),
        @Index(name = "transaction_type_mapping_idx_ref_type", columnList = "companyId, refType, refCode"),
        @Index(name = "transaction_type_mapping_idx_status", columnList = "companyId, status"),
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TransactionTypeMapping extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    // Ma cua cac giao dich
    String refCode;

    String refType;

    // Type GR, GI, ADJ, TRANSFER,...
    String type;

    public static TransactionTypeMapping of(RequestContext context, TransactionTypeMappingDTO dto) {
        return TransactionTypeMapping.builder()
                .id(SnowflakeId.getInstance().nextId())
                .refCode(dto.getRefCode())
                .refType(dto.getRefType())
                .type(dto.getType())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
    }

    public static TransactionTypeMapping create(RequestContext context, String refCode, String refType, String type) {
        return TransactionTypeMapping.builder()
                .id(SnowflakeId.getInstance().nextId())
                .refCode(refCode)
                .refType(refType)
                .type(type)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
    }

    public void update(RequestContext context, String refCode, String refType, String type) {
        this.refCode = refCode;
        this.refType = refType;
        this.type = type;

        // Audit
        this.setUpdateBy(context.getRequester());
        this.setModifiedDate(context.getRequestTime());
    }

}
