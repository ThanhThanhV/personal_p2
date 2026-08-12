package com.xdp.inv.job.service.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.job.core.ApplicationJobContext;
import com.xdp.inv.job.model.JobExecutionLog;
import com.xdp.inv.job.repo.JobExecutionLogRepo;
import com.xdp.lib.exceptions.BusinessException;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class JobExecutionLogService {

    JobExecutionLogRepo repo;

    ObjectMapper objectMapper;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public JobExecutionLog queued(
            String executionId,
            String jobCode,
            Long companyId,
            String runBy,
            Object request,
            String triggerSource,
            String parentExecutionId,
            boolean manual
    ) {
        return repo.save(JobExecutionLog.queued(
                executionId, jobCode, companyId, runBy, toJson(request), triggerSource, parentExecutionId, manual));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void running(String executionId) {
        master(executionId).markRunning();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void progress(String executionId, long processed, long estimated, String currentStep) {
        master(executionId).updateProgress(processed, estimated, currentStep);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void skippedExecution(String executionId, String reason) {
        master(executionId).markSkipped(reason);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failedExecution(String executionId, Exception exception) {
        master(executionId).markFailed(exception.getMessage(), com.xdp.inv.job.core.JobUtils.stackTrace(exception));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failedExecution(String executionId, String message, String detail) {
        master(executionId).markFailed(message, detail);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void completeExecution(String executionId) {
        JobExecutionLog master = master(executionId);
        List<JobExecutionLog> attempts = repo.findAllByExecutionIdOrderByAttemptAscStartTimeAsc(executionId)
                .stream().filter(log -> !Integer.valueOf(0).equals(log.getAttempt())).toList();
        JobExecutionLog failed = attempts.stream()
                .filter(log -> Integer.valueOf(com.xdp.inv.job.constant.JobExecutionStatus.FAILED).equals(log.getStatus()))
                .findFirst().orElse(null);
        if (failed != null) {
            master.markFailed(failed.getErrorMessage(), failed.getStackTrace());
            return;
        }
        if (!attempts.isEmpty() && attempts.stream().allMatch(log ->
                Integer.valueOf(com.xdp.inv.job.constant.JobExecutionStatus.SKIPPED).equals(log.getStatus()))) {
            master.markSkipped("Toàn bộ attempt bị bỏ qua theo điều kiện nghiệp vụ");
            return;
        }
        int total = attempts.stream().map(JobExecutionLog::getTotalRecords)
                .filter(java.util.Objects::nonNull).mapToInt(Integer::intValue).sum();
        master.markSuccess(total);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public JobExecutionLog start(
            ApplicationJobContext context,
            Long companyId,
            int attempt,
            int maxAttempts
    ) {
        JobExecutionLog log = JobExecutionLog.startOf(
                context,
                companyId,
                attempt,
                maxAttempts,
                toJson(context.getParams())
        );
        repo.findFirstByExecutionIdAndAttempt(context.getExecutionId(), 0).ifPresent(master -> {
            log.setTriggerSource(master.getTriggerSource());
            log.setParentExecutionId(master.getParentExecutionId());
        });

        return repo.save(log);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void retrying(Long logId, Exception ex) {
        JobExecutionLog log = repo.findById(logId).orElseThrow(() -> new BusinessException("JobExecutionLog not found: " + logId));
        log.markRetrying(ex);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void success(Long logId, int totalRecords) {
        JobExecutionLog log = repo.findById(logId).orElseThrow(() -> new BusinessException("JobExecutionLog not found: " + logId));
        log.markSuccess(totalRecords);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failed(Long logId, Exception ex) {
        JobExecutionLog log = repo.findById(logId).orElseThrow(() -> new BusinessException("JobExecutionLog not found: " + logId));
        log.markFailed(ex);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void skipped(Long logId, String reason) {
        JobExecutionLog log = repo.findById(logId).orElseThrow(() -> new BusinessException("JobExecutionLog not found: " + logId));
        log.markSkipped(reason);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }

    private JobExecutionLog master(String executionId) {
        return repo.findFirstByExecutionIdAndAttempt(executionId, 0)
                .orElseThrow(() -> new BusinessException("Job execution not found: " + executionId));
    }

}
