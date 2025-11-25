package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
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

    // Debit, Credit
    String type;

    // Ban te
    BigDecimal amount;

    // He thong tai khoan
    Long coaId;

    // So ke toan
    Long sobId;

    String period;

    String hash;

    // Thong tin hang hoa
    Long itemId;
    String itemCode;
    String itemName;

    @Builder.Default
    Integer status = 1;

    String description;

    @JsonIgnore
    public String getHash(Long cid) {
        return cid + "#" + getInvTransactionId() + "#" + getType() + "#" + getAccounting() + "#" + getSegmentId();
    }

    public static InvAccountingDTO create(
            RequestContext context, InvTransactionDTO invTransactionDTO,
            String type, String accounting, String description
    ) {
        Long invTransactionId = invTransactionDTO.getId();
        Long coaId = invTransactionDTO.getCoaId();
        Long sobId = invTransactionDTO.getSobId();
        BigDecimal totalAmount = invTransactionDTO.getTotalAmount();

        String hash = context.getCompanyId() + "#" + invTransactionId + "#" + type + "#" + accounting + "#" + coaId + "#" + sobId;
        return InvAccountingDTO.builder()
                .id(SnowflakeId.getInstance().nextId())
                .invTransactionId(invTransactionId)
                .accounting(accounting)
                .coaId(coaId)
                .sobId(sobId)
                .hash(hash)
                .type(type)
                .amount(totalAmount)
                .itemId(invTransactionDTO.getItemId())
                .itemCode(invTransactionDTO.getItemCode())
                .itemName(invTransactionDTO.getItemName())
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
