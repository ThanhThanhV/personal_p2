package com.xdp.inv.job.job;

import com.xdp.inv.dto.response.RevaluationResult;
import com.xdp.inv.job.core.AbstractApplicationJob;
import com.xdp.inv.job.core.ApplicationJobContext;
import com.xdp.inv.job.dto.request.JobRunRequest;
import com.xdp.inv.job.service.business.PeriodicPricingService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.Map;


@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class PeriodicPricingJob extends AbstractApplicationJob {

    public static final String JOB_CODE = ApplicationConstants.JobSchedule.PERIODIC_PRICING.getValue();
    private static final Logger log = LoggerFactory.getLogger(PeriodicPricingJob.class);

    PeriodicPricingService service;

    @Override
    public String jobCode() {
        return JOB_CODE;
    }

    @Override
    protected int doExecute(
            ApplicationJobContext context,
            Long companyId,
            JobRunRequest request
    ) {
        log.error("Starting PeriodicPricingJob");
        Map<String, Object> params = request.getParams();
        int year = Integer.parseInt(params.get("year").toString());
        int month = Integer.parseInt(params.get("month").toString());
        Object requesterObj = params.get("requester");
        String requester = requesterObj == null ? "system" : requesterObj.toString();
        YearMonth period = YearMonth.of(year, month);
        RevaluationResult result = service.reValuation(RequestContext.of(companyId, requester), period);
        service.syncGL(result, RequestContext.of(companyId, requester));
        return result.getHeaderIdsNeedSync().size();
    }
}
