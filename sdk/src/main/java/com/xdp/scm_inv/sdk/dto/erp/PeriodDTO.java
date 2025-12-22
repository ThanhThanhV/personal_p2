package com.xdp.scm_inv.sdk.dto.erp;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.md.sdk.dto.BaseDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Date;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PeriodDTO extends BaseDTO {

    Long id;

    String code;

    Long companyId;

    Date date;

    Date startDate;

    Date endDate;

    boolean open;

    Long fiscalYearId;

    Integer periodType;

    Integer periodNumber;

}
