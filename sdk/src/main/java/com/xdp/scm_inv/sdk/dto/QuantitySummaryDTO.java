package com.xdp.scm_inv.sdk.dto;

import com.xdp.scm_inv.sdk.dto.response.QuantitySummaryResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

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
    BigDecimal quantity;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Base số lượng")
    BigDecimal baseQuantity;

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

    private static BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

}
