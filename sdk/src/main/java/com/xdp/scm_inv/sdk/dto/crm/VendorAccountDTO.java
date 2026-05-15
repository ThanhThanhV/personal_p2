package com.xdp.scm_inv.sdk.dto.crm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
public class VendorAccountDTO extends XDPBaseDTO {

    Long id;

    Long companyId;

    Long vendorId;

    String bankCode;

    String bankBranchName;

    String bankNo;

    String ibanNumber;

    String accountHolder;

}
