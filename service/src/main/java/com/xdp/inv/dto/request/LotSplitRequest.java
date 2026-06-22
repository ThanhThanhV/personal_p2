package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Items")
    List<LotSplitItem> items;

    @Schema(description = "Số lượng giao dịch")
    Double quantity;

    @JsonIgnore
    @Schema(description = "Remainder")
    private Double remainder;

    @Builder.Default
    @Schema(description = "Tổng split")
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
