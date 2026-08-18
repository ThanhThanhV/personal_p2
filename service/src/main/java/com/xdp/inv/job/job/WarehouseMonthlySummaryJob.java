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
import java.util.Set;

@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class WarehouseMonthlySummaryJob extends AbstractApplicationJob {

    public static final String JOB_CODE = ApplicationConstants.JobSchedule.WAREHOUSE_MONTHLY_SUMMARY.getValue();
    private static final Set<String> ALLOWED_MANUAL_PARAMS = Set.of(
            "action", "year", "month", "fromDate", "toDate");

    WarehouseMonthlySummaryService service;
    ObjectMapper objectMapper;

    @Override
    public String jobCode() {
        return JOB_CODE;
    }

    @Override
    public void validateRequest(JobRunRequest request, boolean manual) {
        // Scheduled executions may omit params and default to the previous complete month.
        if (request == null || request.getParams() == null || request.getParams().isEmpty()) {
            if (manual) {
                throw new IllegalArgumentException(
                        "warehouse-monthly-summary manual execution requires REBUILD_MONTH or REBUILD_RANGE params");
            }
            return;
        }
        resolveRequest(request);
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
            Set<String> unsupportedParams = jobRunRequest.getParams().entrySet().stream()
                    .filter(entry -> entry.getValue() != null)
                    .map(java.util.Map.Entry::getKey)
                    .filter(key -> !ALLOWED_MANUAL_PARAMS.contains(key))
                    .collect(java.util.stream.Collectors.toSet());
            if (!unsupportedParams.isEmpty()) {
                throw new IllegalArgumentException(
                        "warehouse-monthly-summary only accepts action/year/month/fromDate/toDate; unsupported params: "
                                + unsupportedParams);
            }
            java.util.Map<String, Object> monthParams = new java.util.HashMap<>();
            ALLOWED_MANUAL_PARAMS.forEach(key -> {
                if (jobRunRequest.getParams().containsKey(key)) {
                    monthParams.put(key, jobRunRequest.getParams().get(key));
                }
            });
            WarehouseMonthlySummaryRequest request = objectMapper.convertValue(
                    monthParams, WarehouseMonthlySummaryRequest.class);
            if (request.getAction() == null || request.getAction().isBlank()) {
                request.setAction(ApplicationConstants.WarehouseMonthlySummaryAction.REBUILD_MONTH.getValue());
            }
            var action = request.getActionEnum();
            if (action == ApplicationConstants.WarehouseMonthlySummaryAction.REBUILD_MONTH) {
                if (request.getYear() == null || request.getMonth() == null
                        || request.getMonth() < 1 || request.getMonth() > 12) {
                    throw new IllegalArgumentException(
                            "warehouse-monthly-summary REBUILD_MONTH requires a valid year/month");
                }
            } else if (action == ApplicationConstants.WarehouseMonthlySummaryAction.REBUILD_RANGE) {
                if (request.getFromDate() == null || request.getToDate() == null) {
                    throw new IllegalArgumentException(
                            "warehouse-monthly-summary REBUILD_RANGE requires fromDate/toDate");
                }
                if (request.getFromDate().isAfter(request.getToDate())) {
                    throw new IllegalArgumentException("fromDate must not be after toDate");
                }
            } else {
                throw new IllegalArgumentException(
                        "warehouse-monthly-summary job only supports REBUILD_MONTH or REBUILD_RANGE");
            }
            return request;
        }
        LocalDate previousMonth = LocalDate.now(DateUtils.DEFAULT_ZONE_ID).minusMonths(1);
        return WarehouseMonthlySummaryRequest.builder()
                .year(previousMonth.getYear())
                .month(previousMonth.getMonthValue())
                .action(ApplicationConstants.WarehouseMonthlySummaryAction.REBUILD_MONTH.getValue())
                .build();
    }

}
