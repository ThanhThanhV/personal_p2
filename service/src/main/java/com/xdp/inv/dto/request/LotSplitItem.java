package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotSplitItem {

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    // Percent, Unit
    @Builder.Default
    String type = "UNIT"; // UNIT hoac PERCENT

    @Schema(description = "Percentage")
    BigDecimal percentage;

    public BigDecimal calculateQuantity(BigDecimal totalLotQuantity) {
        if ("PERCENT".equalsIgnoreCase(type)) {
            if (percentage == null || totalLotQuantity == null) {
                return BigDecimal.ZERO;
            }

            return totalLotQuantity.multiply(percentage);
        }

        return quantity != null ? quantity : BigDecimal.ZERO;
    }

}

