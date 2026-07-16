package com.xdp.inv.job.job;

import com.xdp.inv.dto.record.WarehouseMonthlySummaryRecord;
import com.xdp.inv.dto.request.WarehouseMonthlySummaryRequest;
import com.xdp.inv.job.core.AbstractApplicationJob;
import com.xdp.inv.job.core.ApplicationJobContext;
import com.xdp.inv.job.dto.request.JobRunRequest;
import com.xdp.inv.service.summary.WarehouseMonthlySummaryService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class WarehouseMonthlySummaryJob extends AbstractApplicationJob {

    public static final String JOB_CODE = ApplicationConstants.JobSchedule.WAREHOUSE_MONTHLY_SUMMARY.getValue();

    WarehouseMonthlySummaryService service;

    @Override
    public String jobCode() {
        return JOB_CODE;
    }

    @Override
    protected List<Long> resolveCompanyIds(ApplicationJobContext context) {
        return super.resolveCompanyIds(context);
    }

    @Override
    protected int doExecute(
            ApplicationJobContext context,
            Long companyId,
            JobRunRequest jobRunRequest
    ) {
        LocalDate today = LocalDate.now(DateUtils.DEFAULT_ZONE_ID);
        LocalDate endOfMonth = today.with(TemporalAdjusters.lastDayOfMonth());

        WarehouseMonthlySummaryRequest request = WarehouseMonthlySummaryRequest.builder()
                .fromDate(today)
                .toDate(endOfMonth)
                .action(ApplicationConstants.WarehouseMonthlySummaryAction.CALCULATE_BALANCE.getValue())
                .build();

        List<WarehouseMonthlySummaryRecord> result = service.executeCalculate(
                RequestContext.of(companyId, "system_job"),
                request
        );
        return result.size();
    }

}