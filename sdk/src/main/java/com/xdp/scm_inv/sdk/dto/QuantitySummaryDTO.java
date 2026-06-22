package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "Tham chiếu đầu phiếu mã")
    String refHeaderCode;
    @Schema(description = "Mã tham chiếu")
    String refCode;

    @Schema(description = "Số lượng giao dịch")
    Double quantity;
    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Base số lượng")
    Double baseQuantity;
    @Schema(description = "Base unit")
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
