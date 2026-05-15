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
public class VendorDTO extends XDPBaseDTO {

    Long id;

    Long companyId;

    String code;

    String nameViPri;

    String nameEnPri;

    String nameViAlt;

    String nameEnAlt;

    String taxCode;

    String dunsCode;

    String address1;

    String address2;

    String postalCode;

    String businessLineCode;

    String ratingCode;

}
