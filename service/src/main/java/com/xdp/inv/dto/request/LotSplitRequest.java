package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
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
    BigDecimal quantity;

    @JsonIgnore
    @Schema(description = "Remainder")
    BigDecimal remainder;

    @Builder.Default
    @Schema(description = "Tổng split")
    BigDecimal totalSplit = BigDecimal.ZERO;

    public void calculateQuantities() {
        if (items == null || quantity == null) {
            return;
        }

        BigDecimal sum = BigDecimal.ZERO;

        for (LotSplitItem item : items) {
            BigDecimal qty = item.calculateQuantity(quantity); // Truyền tổng gốc
            item.setQuantity(qty);
            sum = sum.add(qty);
        }

        this.totalSplit = sum;
        this.remainder = quantity.subtract(sum);
    }

}
