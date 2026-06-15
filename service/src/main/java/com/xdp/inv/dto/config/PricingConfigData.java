package com.xdp.inv.dto.config;

import com.xdp.inv.model.PricingConfig;
import lombok.Data;

import java.util.Set;

@Data
public class PricingConfigData {

    private PricingConfig config;
    private Set<String> pricingMethods;
}