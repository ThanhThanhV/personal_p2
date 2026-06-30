package com.xdp.inv.dto.filter;

import lombok.Data;

@Data
public class PricingRunFilter {

    String period;

    public void normalized(){
        if (this.period != null){
            if (this.period.isEmpty()){
                this.period = null;
            }
        }
    }

}
