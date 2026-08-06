package com.xdp.inv.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.Entity;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.List;


@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(indexes = {
        @Index(name = "inv_accounting_idx_inv_transaction_id", columnList = "companyId, invTransactionId"),
        @Index(name = "inv_accounting_idx_lot_transaction_id", columnList = "companyId, lotTransactionId"),
        @Index(name = "inv_accounting_idx_type", columnList = "companyId, type"),
        @Index(name = "inv_accounting_idx_ref_type", columnList = "companyId, refType"),
        @Index(name = "inv_accounting_idx_accounting", columnList = "companyId, accounting"),
        @Index(name = "inv_accounting_idx_segment_id", columnList = "companyId, segmentId")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvAccounting extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    Long companyId;

    Long invTransactionId;

    Long lotTransactionId;

    String accounting;

    String segmentId;

    // Debit, credit
    String type;

    // Gia von...
    String refType;

    // He thong tai khoan
    Long coaId;

    // So ke toan
    Long sobId;

    // Ban te
    @Column(precision = 38, scale = 6)
    BigDecimal amount;

    String description;

    @JsonIgnore
    String hash;

    Long secondaryCostElementId;

    public static List<InvAccounting> of(RequestContext context, List<InvAccountingDTO> DTOs) {
        return DTOs.stream().map(item -> InvAccounting.of(context, item)).toList();
    }

    public static InvAccounting of(RequestContext context, InvAccountingDTO dto) {
        return InvAccounting.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invTransactionId(dto.getInvTransactionId())
                .lotTransactionId(dto.getLotTransactionId())
                .accounting(dto.getAccounting())
                .hash(createHash(context, dto))
                .segmentId(dto.getSegmentId())
                .type(dto.getType())
                .refType(dto.getRefType())
                .coaId(dto.getCoaId())
                .sobId(dto.getSobId())
                .amount(dto.getAmount())
                .description(dto.getDescription())
                .secondaryCostElementId(dto.getSecondaryCostElementId())
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }

    public static InvAccounting ofDocumentCancel(RequestContext context, AccountResponse accountResponse) {
        return InvAccounting.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invTransactionId(accountResponse.getInvTransactionId())
                .lotTransactionId(accountResponse.getLotTransactionId())
                .accounting(accountResponse.getAccounting())
                .hash(createHash(context, accountResponse))
                .segmentId(accountResponse.getSegmentId())
                .type(accountResponse.getType())
                .refType(accountResponse.getRefType())
                .coaId(accountResponse.getCoaId())
                .sobId(accountResponse.getSobId())
                .amount(accountResponse.getAmount().negate())
                // Info Audit
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .build();
    }

    public void update(RequestContext context, InvAccountingDTO dto) {
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
        setSobId(dto.getSobId());
        setCoaId(dto.getCoaId());

        if (dto.getInvTransactionId() != null) {
            this.invTransactionId = dto.getInvTransactionId();
        }
        if (dto.getLotTransactionId() != null) {
            this.lotTransactionId = dto.getLotTransactionId();
        }
        if (dto.getAccounting() != null) {
            this.accounting = dto.getAccounting();
        }
        if (dto.getSegmentId() != null) {
            this.segmentId = dto.getSegmentId();
        }
        if (dto.getType() != null) {
            this.type = dto.getType();
        }
        if (dto.getRefType() != null) {
            this.refType = dto.getRefType();
        }
        if (dto.getAmount() != null) {
            this.amount = dto.getAmount();
        }
    }

    private static String buildHash(
            Long companyId,
            Long refTransactionId,
            String type,
            String accounting,
            String segmentId
    ) {
        return String.join("#",
                String.valueOf(companyId),
                String.valueOf(refTransactionId),
                String.valueOf(type),
                String.valueOf(accounting),
                segmentId
        );
    }

    public static String createHash(RequestContext context, InvAccountingDTO dto) {
        Long refId = dto.getLotTransactionId() != null ? dto.getLotTransactionId() : dto.getInvTransactionId();
        return buildHash(context.getCompanyId(),
                refId,
                dto.getType(),
                dto.getAccounting(),
                dto.getSegmentId());
    }

    public static String createHash(RequestContext context, AccountResponse response) {
        Long refId = response.getLotTransactionId() != null ? response.getLotTransactionId() : response.getInvTransactionId();
        return buildHash(context.getCompanyId(),
                refId,
                response.getType(),
                response.getAccounting(),
                response.getSegmentId());
    }

}
