package com.xdp.inv.job.job;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.List;

@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class WarehouseMonthlySummaryJob extends AbstractApplicationJob {

    public static final String JOB_CODE = ApplicationConstants.JobSchedule.WAREHOUSE_MONTHLY_SUMMARY.getValue();

    WarehouseMonthlySummaryService service;
    ObjectMapper objectMapper;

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
        WarehouseMonthlySummaryRequest request = resolveRequest(jobRunRequest);
        Object result = service.execute(
                RequestContext.of(companyId,
                        context.getUid() == null || context.getUid().isBlank() ? "system_job" : context.getUid()),
                request,
                (processed, estimated, step) -> logService.progress(
                        context.getExecutionId(), processed, estimated, step));
        if (result instanceof java.util.Map<?, ?> map && map.get("rebuiltMonths") instanceof Number number) {
            return number.intValue();
        }
        return 1;
    }

    private WarehouseMonthlySummaryRequest resolveRequest(JobRunRequest jobRunRequest) {
        if (jobRunRequest != null && jobRunRequest.getParams() != null && !jobRunRequest.getParams().isEmpty()) {
            return objectMapper.convertValue(jobRunRequest.getParams(), WarehouseMonthlySummaryRequest.class);
        }
        LocalDate previousMonth = LocalDate.now(DateUtils.DEFAULT_ZONE_ID).minusMonths(1);
        return WarehouseMonthlySummaryRequest.builder()
                .year(previousMonth.getYear())
                .month(previousMonth.getMonthValue())
                .action(ApplicationConstants.WarehouseMonthlySummaryAction.REBUILD_MONTH.getValue())
                .build();
    }

}
