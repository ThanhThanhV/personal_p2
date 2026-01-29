package com.xdp.scm_inv.sdk.dto;

import com.xdp.scm_inv.sdk.dto.response.QuantitySummaryResponse;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class QuantitySummaryDTO {

    String refHeaderCode;
    String refCode;

    Double quantity;
    String unit;

    Double baseQuantity;
    String baseUnit;

    public static QuantitySummaryDTO toDTO(QuantitySummaryResponse r) {
        return QuantitySummaryDTO.builder()
                .refHeaderCode(r.getRefHeaderCode())
                .refCode(r.getRefCode())
                .quantity(safe(r.getQuantity()))
                .unit(r.getUnit())
                .baseQuantity(safe(r.getBaseQuantity()))
                .baseUnit(r.getBaseUnit())
                .build();
    }

    private static Double safe(Double value) {
        return value == null ? 0D : value;
    }

}
