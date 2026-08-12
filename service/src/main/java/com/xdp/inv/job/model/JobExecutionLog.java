package com.xdp.inv.job.model;

import com.xdp.inv.job.constant.JobExecutionStatus;
import com.xdp.inv.job.constant.JobTriggerSource;
import com.xdp.inv.job.core.ApplicationJobContext;
import com.xdp.inv.job.core.JobUtils;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Duration;
import java.time.Instant;
import java.math.BigDecimal;
import java.math.RoundingMode;

@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(
        name = "job_execution_log",
        indexes = {
                @Index(name = "job_execution_log_idx_job", columnList = "companyId, jobCode"),
                @Index(name = "job_execution_log_idx_execution", columnList = "companyId, executionId"),
                @Index(name = "job_execution_log_idx_execution_attempt", columnList = "executionId, attempt"),
                @Index(name = "job_execution_log_idx_parent", columnList = "parentExecutionId"),
                @Index(name = "job_execution_log_idx_status", columnList = "companyId, status"),
                @Index(name = "job_execution_log_idx_start_time", columnList = "companyId, startTime"),
                @Index(name = "job_execution_log_idx_master", columnList = "companyId, attempt, startTime")
        }
)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class JobExecutionLog extends PersistableEntity<Long> {

    @Id
    Long id;

    String executionId;

    String jobCode;

    String triggerSource;

    String parentExecutionId;

    Long companyId;

    Integer status;

    Integer attempt;

    Integer maxAttempts;

    Integer totalRecords;

    Integer successRecords;

    Integer failedRecords;

    Long estimatedRecords;

    Long processedRecords;

    BigDecimal progressPercent;

    String currentStep;

    Instant heartbeatTime;

    Boolean manual;

    String runBy;

    Instant startTime;

    Instant endTime;

    Long durationMs;

    @Column(columnDefinition = "TEXT")
    String params;

    @Column(columnDefinition = "TEXT")
    String errorMessage;

    @Column(columnDefinition = "TEXT")
    String stackTrace;

    public static JobExecutionLog startOf(
            ApplicationJobContext context,
            Long companyId,
            int attempt,
            int maxAttempts,
            String paramsJson
    ) {
        return JobExecutionLog.builder()
                .id(SnowflakeId.getInstance().nextId())
                .executionId(context.getExecutionId())
                .jobCode(context.getJobCode())
                .triggerSource(context.isManual() ? JobTriggerSource.API : JobTriggerSource.SCHEDULER)
                .companyId(companyId)
                .status(JobExecutionStatus.RUNNING)
                .attempt(attempt)
                .maxAttempts(maxAttempts)
                .manual(context.isManual())
                .runBy(context.getUid())
                .startTime(Instant.now())
                .params(paramsJson)
                .totalRecords(0)
                .successRecords(0)
                .failedRecords(0)
                .build();
    }

    /** Dòng master của một lần submit; attempt=0, các attempt thật dùng cùng executionId. */
    public static JobExecutionLog queued(
            String executionId,
            String jobCode,
            Long companyId,
            String runBy,
            String paramsJson,
            String triggerSource,
            String parentExecutionId,
            boolean manual
    ) {
        Instant now = Instant.now();
        return JobExecutionLog.builder()
                .id(SnowflakeId.getInstance().nextId())
                .executionId(executionId)
                .jobCode(jobCode)
                .triggerSource(JobTriggerSource.normalize(triggerSource))
                .parentExecutionId(parentExecutionId)
                .companyId(companyId)
                .status(JobExecutionStatus.QUEUED)
                .attempt(0)
                .maxAttempts(0)
                .manual(manual)
                .runBy(runBy)
                .startTime(now)
                .params(paramsJson)
                .totalRecords(0)
                .successRecords(0)
                .failedRecords(0)
                .estimatedRecords(0L)
                .processedRecords(0L)
                .progressPercent(BigDecimal.ZERO)
                .currentStep("Đang chờ worker")
                .heartbeatTime(now)
                .build();
    }

    public void markRunning() {
        this.status = JobExecutionStatus.RUNNING;
        this.startTime = Instant.now();
        this.endTime = null;
        this.durationMs = null;
        this.currentStep = "Đang thực thi";
        this.heartbeatTime = Instant.now();
    }

    public void updateProgress(long processed, long estimated, String step) {
        this.processedRecords = Math.max(processed, 0L);
        this.estimatedRecords = Math.max(estimated, 0L);
        this.progressPercent = estimated <= 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(Math.min(processed, estimated))
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(estimated), 2, RoundingMode.HALF_UP);
        this.currentStep = step;
        this.heartbeatTime = Instant.now();
    }

    public void markFailed(String message, String detail) {
        Instant now = Instant.now();
        this.status = JobExecutionStatus.FAILED;
        this.endTime = now;
        this.durationMs = Duration.between(this.startTime, now).toMillis();
        this.errorMessage = message;
        this.stackTrace = detail;
        this.failedRecords = 1;
        this.currentStep = "Thất bại";
        this.heartbeatTime = now;
    }

    public void markRetrying(Exception e) {
        this.status = JobExecutionStatus.RETRYING;
        this.errorMessage = e.getMessage();
        this.stackTrace = JobUtils.stackTrace(e);
    }

    public void markSuccess(int totalRecords) {

        Instant now = Instant.now();

        this.status = JobExecutionStatus.SUCCESS;
        this.endTime = now;

        this.durationMs = Duration
                .between(this.startTime, now)
                .toMillis();

        this.totalRecords = totalRecords;
        this.successRecords = totalRecords;
        this.failedRecords = 0;
        this.processedRecords = this.estimatedRecords != null && this.estimatedRecords > 0
                ? this.estimatedRecords : (long) totalRecords;
        this.estimatedRecords = this.processedRecords;
        this.progressPercent = BigDecimal.valueOf(100);
        this.currentStep = "Hoàn thành";
        this.heartbeatTime = now;
    }

    public void markFailed(Exception e) {
        Instant now = Instant.now();

        this.status = JobExecutionStatus.FAILED;
        this.endTime = now;
        this.durationMs = Duration
                .between(this.startTime, now)
                .toMillis();
        this.errorMessage = e.getMessage();
        this.stackTrace = JobUtils.stackTrace(e);
        this.failedRecords = 1;
        this.currentStep = "Thất bại";
        this.heartbeatTime = now;
    }

    public void markSkipped(String reason) {
        Instant now = Instant.now();

        this.status = JobExecutionStatus.SKIPPED;
        this.endTime = now;
        this.durationMs = Duration
                .between(this.startTime, now)
                .toMillis();
        this.errorMessage = reason;
        this.totalRecords = 0;
        this.successRecords = 0;
        this.failedRecords = 0;
        this.currentStep = "Bỏ qua";
        this.heartbeatTime = now;
    }

}
