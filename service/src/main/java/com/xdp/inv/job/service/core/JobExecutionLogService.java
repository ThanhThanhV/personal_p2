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

}