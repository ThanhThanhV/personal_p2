package com.xdp.scm_inv.sdk.dto.erp;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.md.sdk.dto.BaseDTO;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AccountRefDTO extends XDPBaseDTO {

    Long id;

    Long companyId;

    Long transCoaId;

    String refAccountIdText;

    Long refAccountId;

    Integer accountRefType;

    String accountCode;

    String accountName;

}
