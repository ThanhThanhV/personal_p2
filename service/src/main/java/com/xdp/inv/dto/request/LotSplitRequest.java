package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * Request DTO cho việc tách lot
 */
@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotSplitRequest {

    Long id;

    List<LotSplitItem> items;

    Double quantity;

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
