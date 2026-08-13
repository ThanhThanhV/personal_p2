package com.xdp.inv.dto.filter;

import lombok.Data;

@Data
public class PricingBalanceFilter {
    String itemCode;

    String level;

    public void normalized(){
        if (this.itemCode != null){
            if (this.itemCode.isEmpty()){
                this.itemCode = null;
            }
        }

        if (this.level != null){
            if (this.level.isEmpty()){
                this.level = null;
            }
        }
    }
}
