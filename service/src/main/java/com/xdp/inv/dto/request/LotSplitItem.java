package com.xdp.inv.dto.request;

import lombok.*;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotSplitItem {

    private String code;
    private Double quantity;
    private String unit;
    // Percent, Unit
    @Builder.Default
    private String type = "UNIT"; // UNIT hoặc PERCENT
    private Double percentage;

    /*public Double getQuantity() {
        if (getType() != null && getType().equals(ApplicationConstants.LotSplitType.PERCENT.name())) {
            Double calculatedQuantity = Math.floor(this.quantity * getPercentage());
            setQuantity(calculatedQuantity);
        }
        return quantity;
    }*/

    public Double calculateQuantity(Double totalLotQuantity) {
        if ("PERCENT".equalsIgnoreCase(type)) {
            if (percentage == null) return 0.0;
            return Math.floor(totalLotQuantity * percentage);
        }
        return quantity != null ? quantity : 0.0;
    }

}

