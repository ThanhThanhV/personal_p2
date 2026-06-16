package com.xdp.inv.dto.filter;

import lombok.Data;

@Data
public class PricingConfigFilter {
    String period;

    public void normalized(){
        if (this.period.isEmpty()){
            this.period = null;
        }
    }
}
