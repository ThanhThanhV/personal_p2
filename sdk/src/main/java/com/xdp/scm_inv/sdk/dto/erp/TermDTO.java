package com.xdp.scm_inv.sdk.dto.erp;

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
public class TermDTO extends XDPBaseDTO {

    Long id;

    Long companyId;

    String termName;

    String termCode;

    // 1 - Ngay hoa don | 2 - Ngay dat hang | 3 - Ngay xuat kho | 4 - Ngay nhan hang
    Integer baseDate;

    Long term;

    Long parentTermId;

    Double paymentRate;

    Long firstDiscountTerm;

    Long firstProlongDate;

    Double firstDiscountRate;

    Long secondDiscountTerm;

    Long secondProlongDate;

    Double secondDiscountRate;

    Long thirdDiscountTerm;

    Long thirdProlongDate;

    Double thirdDiscountRate;

}
