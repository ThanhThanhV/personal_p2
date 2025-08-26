package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.exceptions.BusinessException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;

/**
 * Request DTO cho việc tách lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class LotSplitRequest {
    private Long id;
    private List<LotSplitItem> items;
    private Double quantity;
    @JsonIgnore
    private Double remainder;

    public void calculateQuantities() {
        this.remainder = this.quantity;
        if (this.items != null && this.quantity != null) {
            Double calculatedTotal = 0.0;
            for (LotSplitItem item : this.items) {
                if (item.getType() != null && item.getType().equals(ApplicationConstants.LotSplitType.PERCENT.name())) {
                    Double calculatedQuantity = Math.floor(this.quantity * item.getPercentage());
                    item.setQuantity(calculatedQuantity);
                }
                calculatedTotal += item.getQuantity();
            }
            remainder = this.quantity - calculatedTotal;
            if (remainder < 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_insufficient_quantity);
            }
        }
    }


}
