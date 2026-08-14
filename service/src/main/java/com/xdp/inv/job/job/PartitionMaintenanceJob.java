package com.xdp.inv.job.job;

import com.xdp.inv.job.core.AbstractApplicationJob;
import com.xdp.inv.job.core.ApplicationJobContext;
import com.xdp.inv.job.dto.request.JobRunRequest;
import com.xdp.inv.job.service.business.PartitionMaintenanceService;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

@Component
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PartitionMaintenanceJob extends AbstractApplicationJob {

    public static final String JOB_CODE = ApplicationConstants.JobSchedule.PARTITION_CREATE.getValue();

    @Autowired
    PartitionMaintenanceService service;

    @Override
    public String jobCode() {
        return JOB_CODE;
    }

    @Override
    public boolean isGlobalJob() {
        return true;
    }

    @Override
    protected int doExecute(
            ApplicationJobContext context,
            Long companyId,
            JobRunRequest request
    ) {
        // Job này chỉ được phép tác động bảng warehouse_monthly_summary.
        service.createWarehouseMonthlySummaryPartition(LocalDate.now());
        return 0;
    }

}
