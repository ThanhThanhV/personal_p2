package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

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
    Double quantity;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    // Percent, Unit
    @Builder.Default
    String type = "UNIT"; // UNIT hoac PERCENT

    @Schema(description = "Percentage")
    Double percentage;

    public Double calculateQuantity(Double totalLotQuantity) {
        if ("PERCENT".equalsIgnoreCase(type)) {
            if (percentage == null) return 0.0;
            return Math.floor(totalLotQuantity * percentage);
        }
        return quantity != null ? quantity : 0.0;
    }

}

