package com.xdp.inv.dto.config;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.Set;

@Data
public class PricingConfigData {

    @Schema(description = "Cấu hình")
    private PricingConfigDTO config;

    @Schema(description = "Pricing methods")
    private Set<String> pricingMethods;

    String avgMethod;

}