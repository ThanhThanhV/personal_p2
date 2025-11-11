package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.lib.utils.SnowflakeId;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Tai khoan hach toan cho giao dich kho
public class InvAccountingDTO extends XDPBaseDTO {

    Long id;

    Long invTransactionId;

    String accounting;

    String segmentId;

    Long coaId;

    // Debit, Credit
    String type;

    // Ban te
    BigDecimal amount;

    // So ke toan
    Long sobId;

    String period;

    String hash;

    @Builder.Default
    Integer status = 1;

    String description;

    @JsonIgnore
    public String getHash(Long cid) {
        return cid + "#" + getInvTransactionId() + "#" + getType() + "#" + getAccounting() + "#" + getSegmentId();
    }

    public static InvAccountingDTO create(
            RequestContext context, Long invTransactionId, String type,
            String accounting, Long coaId, BigDecimal amount, String description
    ) {
        String hash = context.getCompanyId() + "#" + invTransactionId + "#" + type + "#" + accounting + "#" + coaId;
        return InvAccountingDTO.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invTransactionId(invTransactionId)
                .accounting(accounting)
                .coaId(coaId)
                .hash(hash)
                .type(type)
                .amount(amount)
                .description(description)
                .companyId(context.getCompanyId())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .status(Constants.ENTITY_ACTIVE)
                .isNew(true)
                .build();
    }

}
