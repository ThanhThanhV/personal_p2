package com.xdp.inv.job.service.core;

import com.xdp.inv.job.core.JobUtils;
import com.xdp.inv.job.dto.request.JobRunRequest;
import com.xdp.inv.job.dto.response.JobSubmissionResponse;
import com.xdp.inv.job.constant.JobExecutionStatus;
import com.xdp.inv.job.constant.JobTriggerSource;
import com.xdp.inv.job.repo.JobExecutionLogRepo;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.exceptions.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutorService;

@Service
@Slf4j
public class JobSubmissionService {

    private final JobManagerService manager;
    private final JobExecutionLogService logService;
    private final ExecutorService executor;
    private final JobExecutionLogRepo repo;
    private final ObjectMapper objectMapper;

    public JobSubmissionService(
            JobManagerService manager,
            JobExecutionLogService logService,
            @Qualifier("virtualIoPool") ExecutorService executor,
            JobExecutionLogRepo repo,
            ObjectMapper objectMapper
    ) {
        this.manager = manager;
        this.logService = logService;
        this.executor = executor;
        this.repo = repo;
        this.objectMapper = objectMapper;
    }

    public JobSubmissionResponse submit(
            String jobCode,
            JobRunRequest request,
            Long companyId,
            String uid
    ) {
        return submit(jobCode, request, companyId, uid, JobTriggerSource.API, null, true);
    }

    public JobSubmissionResponse submit(
            String jobCode, JobRunRequest request, Long companyId, String uid, String triggerSource
    ) {
        return submit(jobCode, request, companyId, uid, triggerSource, null, true);
    }

    public JobSubmissionResponse submitScheduled(String jobCode) {
        manager.validateScheduledSubmission(jobCode);
        return submit(jobCode, null, 0L, "system_job", JobTriggerSource.SCHEDULER, null, false);
    }

    public JobSubmissionResponse runSynchronously(
            String jobCode, JobRunRequest request, Long companyId, String uid, String triggerSource
    ) {
        manager.validateSubmission(jobCode, companyId);
        manager.validateRequest(jobCode, request, true);
        String executionId = JobUtils.executionId(jobCode);
        logService.queued(executionId, jobCode, companyId, uid, request,
                JobTriggerSource.normalize(triggerSource), null, true);
        execute(executionId, jobCode, request, companyId, uid, true);
        var master = repo.findFirstByExecutionIdAndAttempt(executionId, 0)
                .orElseThrow(() -> new BusinessException("Job execution not found: " + executionId));
        return new JobSubmissionResponse(executionId, jobCode,
                com.xdp.inv.job.constant.JobExecutionStatus.nameOf(master.getStatus()));
    }

    public JobSubmissionResponse retry(String executionId, Long companyId, String uid) {
        var previous = repo.findFirstByExecutionIdAndAttempt(executionId, 0)
                .orElseThrow(() -> new BusinessException("Job execution not found: " + executionId));
        if (companyId != 0 && !companyId.equals(previous.getCompanyId())) {
            throw new BusinessException("Execution không thuộc công ty đang truy cập");
        }
        if (previous.getStatus() == JobExecutionStatus.QUEUED
                || previous.getStatus() == JobExecutionStatus.RUNNING
                || previous.getStatus() == JobExecutionStatus.RETRYING) {
            throw new BusinessException("Execution đang chạy, không thể chạy lại");
        }
        JobRunRequest request = readRequest(previous.getParams());
        boolean manual = !JobTriggerSource.SCHEDULER.equals(previous.getTriggerSource());
        if (!manual) manager.validateScheduledSubmission(previous.getJobCode());
        return submit(previous.getJobCode(), request, previous.getCompanyId(), uid,
                JobTriggerSource.RETRY, previous.getExecutionId(), manual);
    }

    private JobSubmissionResponse submit(
            String jobCode, JobRunRequest request, Long companyId, String uid,
            String triggerSource, String parentExecutionId, boolean manual
    ) {
        if (manual) manager.validateSubmission(jobCode, companyId);
        manager.validateRequest(jobCode, request, manual);
        String executionId = JobUtils.executionId(jobCode);
        logService.queued(executionId, jobCode, companyId, uid, request,
                JobTriggerSource.normalize(triggerSource), parentExecutionId, manual);

        try {
            executor.execute(() -> execute(executionId, jobCode, request, companyId, uid, manual));
        } catch (RuntimeException exception) {
            logService.failedExecution(executionId, exception);
            throw exception;
        }
        return new JobSubmissionResponse(executionId, jobCode, "QUEUED");
    }

    private void execute(
            String executionId,
            String jobCode,
            JobRunRequest request,
            Long companyId,
            String uid,
            boolean manual
    ) {
        try {
            logService.running(executionId);
            boolean lockedAndExecuted = manager.run(jobCode, request, manual, companyId, uid, executionId);
            if (!lockedAndExecuted) {
                logService.skippedExecution(executionId,
                        "Job đang được node/pod khác thực thi; execution này không chạy để tránh duplicate");
                return;
            }
            logService.completeExecution(executionId);
        } catch (Exception exception) {
            log.error("Async job failed executionId={}, jobCode={}", executionId, jobCode, exception);
            logService.failedExecution(executionId, exception);
        }
    }

    private JobRunRequest readRequest(String json) {
        try {
            if (json == null || json.isBlank() || "null".equals(json)) return null;
            return objectMapper.readValue(json, JobRunRequest.class);
        } catch (Exception exception) {
            throw new BusinessException("Không đọc được payload execution cũ để chạy lại", exception);
        }
    }
}
