package com.xdp.inv.job.model;

import com.xdp.inv.job.constant.JobExecutionStatus;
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
                @Index(name = "job_execution_log_idx_status", columnList = "companyId, status"),
                @Index(name = "job_execution_log_idx_start_time", columnList = "companyId, startTime")
        }
)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class JobExecutionLog extends PersistableEntity<Long> {

    @Id
    Long id;

    String executionId;

    String jobCode;

    Long companyId;

    Integer status;

    Integer attempt;

    Integer maxAttempts;

    Integer totalRecords;

    Integer successRecords;

    Integer failedRecords;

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
    }

}