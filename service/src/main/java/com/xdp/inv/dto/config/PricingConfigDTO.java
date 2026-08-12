package com.xdp.inv.dto.config;

import io.swagger.v3.oas.annotations.media.Schema;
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
    @Schema(description = "Mã định danh (ID)")
    private Long id;
    private String configType; //COMPANY/SITE/WAREHOUSE
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    private String period;
    private Integer status;
    @Schema(description = "Effective from")
    private Instant effectiveFrom;
    @Schema(description = "Effective to")
    private Instant effectiveTo;
}
