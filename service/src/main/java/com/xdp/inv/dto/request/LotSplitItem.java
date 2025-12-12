package com.xdp.inv.dto.request;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotSplitItem {

    String code;

    Double quantity;

    String unit;

    // Percent, Unit
    @Builder.Default
    String type = "UNIT"; // UNIT hoac PERCENT

    Double percentage;

    public Double calculateQuantity(Double totalLotQuantity) {
        if ("PERCENT".equalsIgnoreCase(type)) {
            if (percentage == null) return 0.0;
            return Math.floor(totalLotQuantity * percentage);
        }
        return quantity != null ? quantity : 0.0;
    }

}

