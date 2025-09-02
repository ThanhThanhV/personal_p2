package com.xdp.inv.dto.request;

import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotSplitItem {

    private String code;
    private Double quantity;
    private String unit;
    //percent, unit
    @Builder.Default
    private String type="UNIT"; // UNIT hoặc PERCENT
    private Double percentage;

    public Double getQuantity(){
        if (getType() != null && getType().equals(ApplicationConstants.LotSplitType.PERCENT.name())) {
            Double calculatedQuantity = Math.floor(this.quantity * getPercentage());
            setQuantity(calculatedQuantity);
        }
        return quantity;
    }
}

