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
        this.remainder = this.quantity;
        if (this.items != null && this.quantity != null) {
            totalSplit = items.stream().mapToDouble(LotSplitItem::getQuantity).sum();
            remainder = this.quantity - totalSplit;
        }
    }


}
