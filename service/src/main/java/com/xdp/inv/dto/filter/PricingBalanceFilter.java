package com.xdp.inv.dto.filter;

import lombok.Data;


import java.util.Set;

@Data
public class PricingBalanceFilter {

    private String itemCode;

    Set<Long> itemIds;

    private String level;

    public void normalized(String itemCode, String level) {
        this.itemCode = normalize(this.itemCode, itemCode);
        this.level = normalize(this.level, level);
    }

    private String normalize(String currentValue, String fallbackValue) {
        if (currentValue != null && !currentValue.isBlank()) {
            return currentValue;
        }

        if (fallbackValue != null && !fallbackValue.isBlank()) {
            return fallbackValue;
        }

        return null;
    }
}
