package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.*;

import java.time.Instant;

@EqualsAndHashCode(callSuper = true)
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PricingRunResponse extends XDPBaseDTO {

    private Long id;

    private Long pricingConfigId;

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

    private String errorMessage;
}
