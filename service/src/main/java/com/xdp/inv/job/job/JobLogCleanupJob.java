package com.xdp.inv.job.job;

import com.xdp.inv.job.core.AbstractApplicationJob;
import com.xdp.inv.job.core.ApplicationJobContext;
import com.xdp.inv.job.dto.request.JobRunRequest;
import com.xdp.inv.job.service.core.JobLogCleanupService;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class JobLogCleanupJob extends AbstractApplicationJob {

    public static final String JOB_CODE = ApplicationConstants.JobSchedule.JOB_LOG_CLEANUP.getValue();

    JobLogCleanupService service;

    @Override
    public String jobCode() {
        return JOB_CODE;
    }

    @Override
    protected List<Long> resolveCompanyIds(ApplicationJobContext context) {
        return List.of(0L);
    }

    @Override
    protected int doExecute(ApplicationJobContext context, Long companyId, JobRunRequest request) {
        return service.cleanupByJobPolicy();
    }

}