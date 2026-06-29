package com.xdp.inv.dto.config;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class PricingValidationError {

    private Long transactionId;

    private String description;

    private String itemCode;

    private String errorMessage;
}
