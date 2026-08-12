package com.xdp.inv.job.service.core;

import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.job.core.ApplicationJob;
import com.xdp.inv.job.core.JobUtils;
import com.xdp.inv.job.dto.request.JobRunRequest;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class JobManagerService {

    List<ApplicationJob> jobs;

    ScmProperties properties;

    JobLockService lockService;

    public boolean run(String jobCode, JobRunRequest request, boolean manual, Long cid, String uid) {
        return run(jobCode, request, manual, cid, uid, null);
    }

    public boolean run(
            String jobCode,
            JobRunRequest request,
            boolean manual,
            Long cid,
            String uid,
            String executionId
    ) {
        ApplicationJob job = findJob(jobCode);

        job.validateRequest(request, manual);

        ScmProperties.JobConfig config = properties.getJob(jobCode);

        validateConfig(jobCode, config);

        if (manual) {
            validateManualCompany(config, cid);
        }

        String lockKey = buildLockKey(jobCode);

        return lockService.runWithLock(
                lockKey,
                safeLong(config.getLock().getWaitTimeSeconds(), 0L),
                safeInteger(config.getLock().getRetryAttempts(), 1),
                safeLong(config.getLock().getRetryDelayMs(), 2000L),
                () -> job.execute(request, manual, cid, uid, executionId)
        );
    }

    public void validateSubmission(String jobCode, Long cid) {
        ApplicationJob job = findJob(jobCode);
        ScmProperties.JobConfig config = properties.getJob(job.jobCode());
        validateConfig(jobCode, config);
        if (!job.isGlobalJob()) {
            validateManualCompany(config, cid);
        }
    }

    public void validateRequest(String jobCode, JobRunRequest request, boolean manual) {
        findJob(jobCode).validateRequest(request, manual);
    }

    public void validateScheduledSubmission(String jobCode) {
        ApplicationJob job = findJob(jobCode);
        validateConfig(jobCode, properties.getJob(job.jobCode()));
    }

    public List<ApplicationJob> availableJobs() {
        return List.copyOf(jobs);
    }

    public ScmProperties.JobConfig jobConfig(String jobCode) {
        return properties.getJob(jobCode);
    }

    private ApplicationJob findJob(String jobCode) {
        return jobs.stream()
                .filter(job -> job.jobCode().equalsIgnoreCase(jobCode))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Job bean not found: " + jobCode));
    }

    private void validateConfig(String jobCode, ScmProperties.JobConfig config) {
        if (ObjectUtils.isEmpty(config)) {
            throw new IllegalArgumentException("Job config not found: " + jobCode);
        }
        if (!config.enabledValue()) {
            throw new IllegalStateException("Job disabled: " + jobCode);
        }
        if (config.getLock() == null) {
            throw new IllegalStateException("Job lock config not found: " + jobCode);
        }
    }

    private void validateManualCompany(ScmProperties.JobConfig config, Long cid) {
        if (cid == null || cid <= 0) {
            throw new IllegalArgumentException("Invalid cid");
        }
        if (!config.isUseCompany(cid)) {
            throw new IllegalArgumentException("Company is not allowed for this job");
        }
    }

    private String buildLockKey(String jobCode) {
        // Scheduled, manual và mọi pod phải tranh cùng một khóa. Tách key theo cách gọi
        // sẽ cho phép hai execution của cùng job chạy chồng và gây duplicate dữ liệu.
        return JobUtils.lockKey(jobCode);
    }

    private Long safeLong(Long value, Long defaultValue) {
        return value == null ? defaultValue : value;
    }

    private Integer safeInteger(Integer value, Integer defaultValue) {
        return value == null ? defaultValue : value;
    }

}
