package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
// Tai khoan hach toan cho giao dich kho
public class InvAccountingDTO {

    Long id;

    Long invTransactionId;

    String accounting;

    String segmentId;

    // Debit, Credit
    String type;

    // Ban te
    BigDecimal amount;

    String period;

    @Builder.Default
    Integer status = 1;

    String description;

    @JsonIgnore
    public String getHash(Long cid) {
        return cid + "#" + getInvTransactionId() + "#" + getType() + "#" + getAccounting() + "#" + getSegmentId();
    }

}
