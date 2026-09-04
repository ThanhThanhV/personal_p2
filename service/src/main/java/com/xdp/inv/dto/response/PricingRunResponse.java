package com.xdp.inv.dto.response;

import lombok.*;

import java.time.Instant;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PricingRunResponse {

    private Long id;

    private String code;

    //private Long pricingConfigId;

    private String period;

    private String state;

    private String triggerType;

    private String failureType;

    private Instant startedAt;

    private Instant finishedAt;

    private Long durationMs;

    private Long totalTransactions;

    private Long failedTransactions;

    private String runBy;

}
