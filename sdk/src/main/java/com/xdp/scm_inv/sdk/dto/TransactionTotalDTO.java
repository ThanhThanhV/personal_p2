package com.xdp.scm_inv.sdk.dto;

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
    BigDecimal totalAmount = BigDecimal.ZERO;

    @Builder.Default
    BigDecimal baseAmount = BigDecimal.ZERO;

    @Builder.Default
    BigDecimal taxAmount = BigDecimal.ZERO;

}
