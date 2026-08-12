package com.xdp.inv.job.core;

import com.xdp.inv.config.ScmProperties;
import com.xdp.inv.job.dto.request.JobRunRequest;
import com.xdp.inv.job.model.JobExecutionLog;
import com.xdp.inv.job.service.core.JobExecutionLogService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
public abstract class AbstractApplicationJob implements ApplicationJob {

    @Autowired
    protected ScmProperties properties;

    @Autowired
    protected JobExecutionLogService logService;

    @Override
    public final void execute(JobRunRequest request, boolean manual, Long manualCompanyId, String uid) {
        execute(request, manual, manualCompanyId, uid, null);
    }

    @Override
    public final void execute(
            JobRunRequest request,
            boolean manual,
            Long manualCompanyId,
            String uid,
            String requestedExecutionId
    ) {
        ScmProperties.JobConfig config = properties.getJob(jobCode());

        if (config == null || !config.getEnabled()) {
            log.info("---> [ApplicationJob] Disabled or config not found, jobCode={}", jobCode());
            return;
        }

        Map<String, Object> params = new HashMap<>();
        if (config.getParams() != null) {
            params.putAll(config.getParams());
        }

        if (manual && uid != null && !uid.isBlank()) {
            params.put("updateBy", uid);
        }

        ApplicationJobContext context = ApplicationJobContext.builder()
                .executionId(requestedExecutionId == null || requestedExecutionId.isBlank()
                        ? JobUtils.executionId(jobCode()) : requestedExecutionId)
                .jobCode(jobCode())
                .timezone(config.getTimezone())
                .params(params)
                .manual(manual)
                .uid(uid)
                .config(config)
                .build();

        if (isGlobalJob()) {
            runGlobal(context);
            return;
        }

        List<Long> companyIds = manual
                ? List.of(manualCompanyId)
                : resolveCompanyIds(context);

        if (ObjectUtils.isEmpty(companyIds)) {
            log.info("---> [ApplicationJob] No company to run, jobCode={}", jobCode());
            return;
        }

        int maxAttempts = resolveMaxAttempts(config);
        long delayMs = resolveDelayMs(config);

        for (Long companyId : companyIds) {
            if (companyId == null || companyId <= 0) {
                continue;
            }

            if (!config.isUseCompany(companyId)) {
                log.info("---> [ApplicationJob] Ignored companyId={}, jobCode={}", companyId, jobCode());
                continue;
            }

            runCompany(request, context, companyId, maxAttempts, delayMs);
        }
    }

    private List<Long> safeManualCompany(Long manualCompanyId) {
        if (manualCompanyId == null || manualCompanyId <= 0) {
            return List.of();
        }
        return List.of(manualCompanyId);
    }

    private void runCompany(
            JobRunRequest request,
            ApplicationJobContext context,
            Long companyId,
            int maxAttempts,
            long delayMs
    ) {
        Exception lastException = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            Long logId = null;

            if (enableLogging()) {
                logId = logService.start(
                        context,
                        companyId,
                        attempt,
                        maxAttempts
                ).getId();
            }

            try {
                if (shouldSkip(context, companyId)) {
                    if (enableLogging() && logId != null) {
                        logService.skipped(logId, "Skipped by condition");
                    }

                    return;
                }

                int totalRecords = doExecute(context, companyId, request);

                if (enableLogging() && logId != null) {
                    logService.success(logId, totalRecords);
                }

                return;
            } catch (Exception e) {
                lastException = e;

                boolean retryable = attempt < maxAttempts && shouldRetry(e);

                if (retryable) {
                    if (enableLogging() && logId != null) {
                        logService.retrying(logId, e);
                    }

                    sleep(delayMs);
                    continue;
                }

                if (enableLogging() && logId != null) {
                    logService.failed(logId, e);
                }

                break;
            }
        }

        if (lastException != null) {
            log.error(
                    "[ApplicationJob] Failed jobCode={}, companyId={}",
                    jobCode(),
                    companyId,
                    lastException
            );
        }
    }

    private void runGlobal(ApplicationJobContext context) {
        int maxAttempts = resolveMaxAttempts(context.getConfig());
        long delayMs = resolveDelayMs(context.getConfig());

        Exception lastException = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            Long logId  = null;

            if (enableLogging()) {
                logId = logService.start(
                        context,
                        0L,
                        attempt,
                        maxAttempts
                ).getId();
            }

            try {
                int totalRecords = doExecute(context, 0L, null);

                if (enableLogging() && logId != null) {
                    logService.success(logId, totalRecords);
                }

                return;
            } catch (Exception e) {
                lastException = e;

                boolean retryable = attempt < maxAttempts && shouldRetry(e);
                if (retryable) {
                    if (enableLogging() && logId != null) {
                        logService.retrying(logId, e);
                    }

                    sleep(delayMs);

                    continue;
                }

                if (enableLogging() && logId != null) {
                    logService.failed(logId, e);
                }

                break;
            }
        }

        if (lastException != null) {
            log.error("[ApplicationJob] Global job failed, jobCode={}",
                    jobCode(),
                    lastException);
        }
    }

    protected List<Long> resolveCompanyIds(ApplicationJobContext context) {
        ScmProperties.JobConfig config = properties.getJob(jobCode());
        return config.getUseCompanies();
    }

    protected boolean shouldSkip(ApplicationJobContext context, Long companyId) {
        return false;
    }

    protected boolean shouldRetry(Exception e) {
        Throwable root = JobUtils.rootCause(e);

        String className = root.getClass().getName().toLowerCase();
        String message = root.getMessage() == null ? "" : root.getMessage().toLowerCase();

        return className.contains("timeout")
                || className.contains("deadlock")
                || className.contains("lockacquisition")
                || className.contains("cannotacquirelock")
                || className.contains("connection")
                || message.contains("timeout")
                || message.contains("deadlock")
                || message.contains("could not acquire")
                || message.contains("connection reset")
                || message.contains("connection refused");
    }

    private int resolveMaxAttempts(ScmProperties.JobConfig config) {
        if (config.getRetry() == null || !config.getRetry().getEnabled()) {
            return 1;
        }

        return Math.max(config.getRetry().getMaxAttempts(), 1);
    }

    private long resolveDelayMs(ScmProperties.JobConfig config) {
        if (config.getRetry() == null || !config.getRetry().getEnabled()) {
            return 0;
        }

        return Math.max(config.getRetry().getDelayMs(), 0);
    }

    private void sleep(long delayMs) {
        if (delayMs <= 0) return;

        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    protected abstract int doExecute(ApplicationJobContext context, Long companyId, JobRunRequest request) throws Exception;

}
