package com.xdp.inv.dto.config;

import lombok.Data;

import java.util.Set;

@Data
public class PricingConfigData {

    private PricingConfigDTO config;

    private Set<String> pricingMethods;

}