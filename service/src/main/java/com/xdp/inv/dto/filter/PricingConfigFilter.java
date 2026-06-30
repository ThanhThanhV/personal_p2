package com.xdp.inv.dto.filter;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class PricingConfigFilter {
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    String period;

    public void normalized(){
        if (this.period != null){
            if (this.period.isEmpty()){
                this.period = null;
            }
        }
    }
}
