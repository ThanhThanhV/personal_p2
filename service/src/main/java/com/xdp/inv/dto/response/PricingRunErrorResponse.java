package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class PricingRunErrorResponse {

    private Long id;

    private Long pricingRunId;

    private Long transactionId;

    private String description;

    private String itemCode;

    private String errorMessage;

    private String transactionCode;

    private String transactionType;

    private Instant transactionDate;

}
