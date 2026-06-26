package com.xdp.inv.model;

import com.xdp.inv.dto.response.PricingRunResponse;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.models.PersistableEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

@Entity
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class PricingRun extends PersistableEntity<Long> {

    @Id
    @IdSnowflake
    private Long id;

    private Long pricingConfigId;

    /**
     * 2026-05
     */
    private String period;

    /**
     * RUNNING
     * SUCCESS
     * FAILED
     */
    private String state;

    /**
     * MANUAL
     * BATCH
     */
    private String triggerType;

    /**
     * VALIDATION_ERROR
     * SYSTEM_ERROR
     */
    private String failureType;

    private Instant startedAt;

    private Instant finishedAt;

    private Long durationMs;

    /**
     * Tổng transaction được load để tính giá vốn
     */
    private Long totalTransactions;

    /**
     * Chỉ dùng cho VALIDATION_ERROR
     */
    private Long failedTransactions;

    private String runBy;

    private String errorMessage;

    public PricingRunResponse toDto() {
        return PricingRunResponse.builder()
                .id(getId())
                .pricingConfigId(getPricingConfigId())
                .period(getPeriod())
                .state(getState())
                .triggerType(getTriggerType())
                .failureType(getFailureType())
                .startedAt(getStartedAt())
                .finishedAt(getFinishedAt())
                .durationMs(getDurationMs())
                .totalTransactions(getTotalTransactions())
                .failedTransactions(getFailedTransactions())
                .runBy(getRunBy())
                .errorMessage(getErrorMessage())
                .build();
    }

    public static List<PricingRunResponse> toDtoList(List<PricingRun> runs) {
        if (runs == null || runs.isEmpty()) {
            return Collections.emptyList();
        }

        return runs.stream()
                .map(PricingRun::toDto)
                .toList();
    }
}