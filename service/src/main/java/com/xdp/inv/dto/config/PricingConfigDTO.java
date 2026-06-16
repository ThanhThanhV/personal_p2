package com.xdp.inv.dto.config;

import com.xdp.md.sdk.dto.BaseDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.time.Instant;


@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class PricingConfigDTO extends BaseDTO {
    private Long id;
    private String configType; //COMPANY/SITE
    private String period;
    private Instant effectiveFrom;
    private Instant effectiveTo;
}
