package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Getter
@Setter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TransactionTotalDTO {

    @Builder.Default
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Base số tiền/giá trị")
    BigDecimal baseAmount = BigDecimal.ZERO;

    @Builder.Default
    @Schema(description = "Thuế số tiền/giá trị")
    BigDecimal taxAmount = BigDecimal.ZERO;

}
