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
        @Index(name = "inv_accounting_idx_type", columnList = "companyId, type"),
        @Index(name = "inv_accounting_idx_accounting", columnList = "companyId, accounting"),
        @Index(name = "inv_accounting_idx_segment_id", columnList = "companyId, segmentId")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvAccounting extends PersistableEntity<Long> {

    @Id
    Long id;

    Long companyId;

    Long invTransactionId;

    String accounting;

    String segmentId;

    // Debit, credit
    String type;

    // He thong tai khoan
    Long coaId;

    // So ke toan
    Long sobId;

    // Ban te
    BigDecimal amount;

    String description;

    @JsonIgnore
    String hash;

    public static List<InvAccounting> of(RequestContext context, List<InvAccountingDTO> DTOs) {
        return DTOs.stream().map(item -> InvAccounting.of(context, item)).toList();
    }

    public static InvAccounting of(RequestContext context, InvAccountingDTO dto) {
        return InvAccounting.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invTransactionId(dto.getInvTransactionId())
                .accounting(dto.getAccounting())
                .hash(createHash(context, dto))
                .segmentId(dto.getSegmentId())
                .type(dto.getType())
                .coaId(dto.getCoaId())
                .sobId(dto.getSobId())
                .amount(dto.getAmount())
                .description(dto.getDescription())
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
                .accounting(accountResponse.getAccounting())
                .hash(createHash(context, accountResponse))
                .segmentId(accountResponse.getSegmentId())
                .type(accountResponse.getType())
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

    /*public static InvAccounting of(
            RequestContext context, Long invTransactionId, Long coaId, String type,
            String accounting, BigDecimal amount, String description
    ) {
        return InvAccounting.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invTransactionId(invTransactionId)
                .accounting(accounting)
                .hash(createHash(context.getCompanyId(), invTransactionId, type, accounting, null))
                .type(type)
                .coaId(coaId)
                .amount(amount)
                .description(description)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }*/

    public void update(RequestContext context, InvAccountingDTO dto) {
        setUpdateBy(context.getRequester());
        setModifiedDate(context.getRequestTime());
        setSobId(dto.getSobId());
        setCoaId(dto.getCoaId());

        if (dto.getInvTransactionId() != null) {
            this.invTransactionId = dto.getInvTransactionId();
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
        if (dto.getAmount() != null) {
            this.amount = dto.getAmount();
        }
    }

    private static String buildHash(
            Long companyId,
            Long invTransactionId,
            String type,
            String accounting,
            String segmentId
    ) {
        return String.join("#",
                String.valueOf(companyId),
                String.valueOf(invTransactionId),
                String.valueOf(type),
                String.valueOf(accounting),
                segmentId
        );
    }

    public static String createHash(RequestContext context, InvAccountingDTO dto) {
        return buildHash(context.getCompanyId(),
                dto.getInvTransactionId(),
                dto.getType(),
                dto.getAccounting(),
                dto.getSegmentId());
    }

    public static String createHash(RequestContext context, AccountResponse response) {
        return buildHash(context.getCompanyId(),
                response.getInvTransactionId(),
                response.getType(),
                response.getAccounting(),
                response.getSegmentId());
    }

}
