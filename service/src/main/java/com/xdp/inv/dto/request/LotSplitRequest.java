package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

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
    @Builder.Default
    private Double totalSplit = 0.0;

    public void calculateQuantities() {
        if (items == null || quantity == null) {
            return;
        }

        double sum = 0.0;
        for (LotSplitItem item : items) {
            Double q = item.calculateQuantity(quantity); // Truyen tong goc
            item.setQuantity(q);
            sum += q;
        }

        this.totalSplit = sum;
        this.remainder = quantity - sum;
    }


}
