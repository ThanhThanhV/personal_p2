package com.xdp.inv.batch.core;


import com.xdp.inv.dto.RequestContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobExecutionListener;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.batch.core.ExitStatus;
import org.springframework.stereotype.Component;

/**
 * Manages RequestContext propagation across Spring Batch job and step executions.
 * Implements Observer pattern for context management.
 */
@Component
@Slf4j
public class BatchExecutionContextManager implements JobExecutionListener, StepExecutionListener {

    private static final String REQUEST_CONTEXT_KEY = "requestContext";

    @Override
    public void beforeJob(JobExecution jobExecution) {
        JobParameters jobParameters = jobExecution.getJobParameters();
        Long companyId = jobParameters.getLong("companyId");
        String requester = jobParameters.getString("requester");
        if (companyId != null && requester != null) {
            RequestContext context = RequestContext.of(companyId, requester);
            jobExecution.getExecutionContext().put(REQUEST_CONTEXT_KEY, context);
            log.debug("RequestContext stored in JobExecutionContext for job: {}", jobExecution.getJobId());
        } else {
            log.warn("CompanyId or Requester missing in JobParameters for job: {}", jobExecution.getJobId());
        }
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        jobExecution.getExecutionContext().remove(REQUEST_CONTEXT_KEY);
        log.debug("RequestContext removed from JobExecutionContext for job: {}", jobExecution.getJobId());
    }

    @Override
    public void beforeStep(StepExecution stepExecution) {
        JobExecution jobExecution = stepExecution.getJobExecution();
        RequestContext context = (RequestContext) jobExecution.getExecutionContext().get(REQUEST_CONTEXT_KEY);
        if (context != null) {
            stepExecution.getExecutionContext().put(REQUEST_CONTEXT_KEY, context);
            log.debug("RequestContext propagated to StepExecutionContext for step: {}", stepExecution.getStepName());
        } else {
            log.warn("RequestContext not found in JobExecutionContext for step: {}", stepExecution.getStepName());
        }
    }

    @Override
    public ExitStatus afterStep(StepExecution stepExecution) {
        stepExecution.getExecutionContext().remove(REQUEST_CONTEXT_KEY);
        return stepExecution.getExitStatus();
    }

    public RequestContext getRequestContextFromJobExecution(JobExecution jobExecution) {
        return (RequestContext) jobExecution.getExecutionContext().get(REQUEST_CONTEXT_KEY);
    }

    public RequestContext getRequestContextFromStepExecution(StepExecution stepExecution) {
        return (RequestContext) stepExecution.getExecutionContext().get(REQUEST_CONTEXT_KEY);
    }
}