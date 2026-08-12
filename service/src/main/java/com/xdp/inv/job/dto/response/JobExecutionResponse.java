package com.xdp.inv.job.dto.response;

import com.xdp.inv.job.constant.JobExecutionStatus;
import com.xdp.inv.job.model.JobExecutionLog;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.math.BigDecimal;

@Schema(description = "Trạng thái và kết quả một execution/attempt của job")
public record JobExecutionResponse(
        Long id,
        String executionId,
        String jobCode,
        String triggerSource,
        String parentExecutionId,
        Long companyId,
        Integer status,
        String statusName,
        Integer attempt,
        Integer maxAttempts,
        Integer totalRecords,
        Integer successRecords,
        Integer failedRecords,
        Long estimatedRecords,
        Long processedRecords,
        BigDecimal progressPercent,
        String currentStep,
        Instant heartbeatTime,
        Boolean manual,
        String runBy,
        Instant startTime,
        Instant endTime,
        Long durationMs,
        String params,
        String errorMessage,
        String stackTrace
) {
    public static JobExecutionResponse from(JobExecutionLog log) {
        return new JobExecutionResponse(
                log.getId(), log.getExecutionId(), log.getJobCode(), log.getTriggerSource(),
                log.getParentExecutionId(), log.getCompanyId(),
                log.getStatus(), JobExecutionStatus.nameOf(log.getStatus()), log.getAttempt(),
                log.getMaxAttempts(), log.getTotalRecords(), log.getSuccessRecords(),
                log.getFailedRecords(), log.getEstimatedRecords(), log.getProcessedRecords(),
                log.getProgressPercent(), log.getCurrentStep(), log.getHeartbeatTime(),
                log.getManual(), log.getRunBy(), log.getStartTime(),
                log.getEndTime(), log.getDurationMs(), log.getParams(), log.getErrorMessage(), log.getStackTrace());
    }
}
