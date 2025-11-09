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

    BigDecimal totalAmount = BigDecimal.ZERO;

    BigDecimal baseAmount = BigDecimal.ZERO;

    BigDecimal taxAmount = BigDecimal.ZERO;

}
