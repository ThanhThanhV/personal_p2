package com.xdp.inv.job.service.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.job.core.ApplicationJobContext;
import com.xdp.inv.job.model.JobExecutionLog;
import com.xdp.inv.job.repo.JobExecutionLogRepo;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class JobExecutionLogService {

    JobExecutionLogRepo repo;

    ObjectMapper objectMapper;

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

        return repo.save(log);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void retrying(JobExecutionLog log, Exception e) {
        log.markRetrying(e);
        repo.save(log);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void success(JobExecutionLog log, int totalRecords) {
        log.markSuccess(totalRecords);
        repo.save(log);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failed(JobExecutionLog log, Exception e) {
        log.markFailed(e);
        repo.save(log);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void skipped(JobExecutionLog log, String reason) {
        log.markSkipped(reason);
        repo.save(log);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }

}