package com.xdp.scm_inv.sdk.dto.erp;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TaxDTO extends XDPBaseDTO {

    Long id;

    Long companyId;

    String taxCode;

    String taxName;

    BigDecimal rate;

    Integer taxType;

    // Khong chiu thue
    Boolean notTaxable;

}
