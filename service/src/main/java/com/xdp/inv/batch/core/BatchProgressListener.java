package com.xdp.inv.batch.core;


import com.xdp.inv.batch.dto.BatchProgress;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.*;
import org.springframework.batch.core.annotation.AfterJob;
import org.springframework.batch.core.annotation.AfterStep;
import org.springframework.batch.core.annotation.BeforeJob;
import org.springframework.batch.core.annotation.BeforeStep;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Component
@Slf4j
public class BatchProgressListener implements JobExecutionListener, StepExecutionListener {

    private final ConcurrentHashMap<String, BatchProgress> progressMap = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicLong> stepProgressMap = new ConcurrentHashMap<>();

    @Override
    @BeforeJob
    public void beforeJob(JobExecution jobExecution) {
        String batchId = jobExecution.getJobParameters().getString("batchId");
        Long companyId = jobExecution.getJobParameters().getLong("companyId");
        String requester = jobExecution.getJobParameters().getString("requester");
        if (batchId != null) {
            BatchProgress progress = new BatchProgress(batchId);
            progress.setStartTime(LocalDateTime.now());
            progress.setStatus("STARTED");
            progress.setCompanyId(companyId);
            progress.setRequester(requester);
            progressMap.put(batchId, progress);

            log.info("Batch job started: {} for company: {} by user: {}", batchId, companyId, requester);
        }
    }

    @Override
    @AfterJob
    public void afterJob(JobExecution jobExecution) {
        String batchId = jobExecution.getJobParameters().getString("batchId");
        if (batchId != null) {
            BatchProgress progress = progressMap.get(batchId);
            if (progress != null) {
                progress.setEndTime(LocalDateTime.now());
                progress.setStatus(jobExecution.getExitStatus().getExitCode());
                progress.setTotalProcessed((int) jobExecution.getStepExecutions().stream()
                        .mapToLong(StepExecution::getWriteCount)
                        .sum());

                log.info("Batch job completed: {} with status: {}", batchId, progress.getStatus());
            }
        }
    }

    @Override
    @BeforeStep
    public void beforeStep(StepExecution stepExecution) {
        String batchId = stepExecution.getJobParameters().getString("batchId");
        String stepName = stepExecution.getStepName();
        String stepKey = batchId + "_" + stepName;

        stepProgressMap.put(stepKey, new AtomicLong(0));
        log.debug("Step started: {} for batch: {}", stepName, batchId);
    }

    @Override
    @AfterStep
    public ExitStatus afterStep(StepExecution stepExecution) {
        String batchId = stepExecution.getJobParameters().getString("batchId");
        String stepName = stepExecution.getStepName();
        String stepKey = batchId + "_" + stepName;

        AtomicLong stepProgress = stepProgressMap.get(stepKey);
        if (stepProgress != null) {
            stepProgress.set(stepExecution.getWriteCount());
            log.debug("Step completed: {} for batch: {} with {} items processed",
                    stepName, batchId, stepExecution.getWriteCount());
        }

        return stepExecution.getExitStatus();
    }

    /**
     * Lấy progress của batch cụ thể
     */
    public BatchProgress getProgress(String batchId) {
        return progressMap.get(batchId);
    }

    /**
     * Lấy tất cả progress
     */
    public ConcurrentHashMap<String, BatchProgress> getAllProgress() {
        return progressMap;
    }

    /**
     * Xóa progress của batch đã hoàn thành
     */
    public void cleanupProgress(String batchId) {
        progressMap.remove(batchId);
        stepProgressMap.entrySet().removeIf(entry -> entry.getKey().startsWith(batchId + "_"));
    }

}
