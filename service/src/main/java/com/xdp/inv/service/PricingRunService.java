package com.xdp.inv.service;

import com.xdp.inv.dto.config.PricingValidationError;
import com.xdp.inv.model.PricingRun;
import com.xdp.inv.model.PricingRunError;
import com.xdp.inv.repository.PricingRunErrorRepo;
import com.xdp.inv.repository.PricingRunRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PricingRunService {
    private final PricingRunRepo pricingRunRepo;
    private final PricingRunErrorRepo pricingRunErrorRepo;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PricingRun createRun(
            RequestContext context,
            Long pricingConfigId,
            YearMonth period,
            String triggerType
    ) {
        PricingRun run = new PricingRun();
        run.setPricingConfigId(pricingConfigId);
        run.setPeriod(period.toString());
        run.setState("RUNNING");
        run.setTriggerType(triggerType);
        run.setStartedAt(Instant.now());
        run.setCreateBy(context.getRequester());
        run.setUpdateBy(context.getRequester());
        run.setRunBy(context.getRequester());
        run.setCompanyId(context.getCompanyId());
        return pricingRunRepo.save(run);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markSuccess(
            Long runId,
            long totalTransactions
    ) {
        PricingRun run = pricingRunRepo.findById(runId)
                .orElseThrow(() -> new BusinessException("PricingRun not found"));
        Instant now = Instant.now();
        run.setState("SUCCESS");
        run.setFinishedAt(now);
        run.setDurationMs(Duration.between(run.getStartedAt(), now).toMillis());
        run.setTotalTransactions(totalTransactions);
        pricingRunRepo.save(run);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markValidationFailed(
            Long runId,
            long totalTransactions,
            List<PricingValidationError> errors
    ) {
        PricingRun run = pricingRunRepo.findById(runId)
                .orElseThrow(() -> new BusinessException("PricingRun not found"));
        Instant now = Instant.now();
        run.setState("FAILED");
        run.setFailureType("VALIDATION_ERROR");
        run.setFinishedAt(now);
        run.setDurationMs(Duration.between(run.getStartedAt(), now).toMillis());
        run.setTotalTransactions(totalTransactions);
        run.setFailedTransactions((long) errors.size());
        pricingRunRepo.save(run);
        List<PricingRunError> runErrors = PricingRunError.fromErrors(run, errors);
        pricingRunErrorRepo.saveAll(runErrors);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markSystemFailed(
            Long runId,
            long totalTransactions,
            Exception ex
    ) {
        PricingRun run = pricingRunRepo.findById(runId)
                .orElseThrow(() -> new BusinessException("PricingRun not found"));
        Instant now = Instant.now();
        run.setState("FAILED");
        run.setFailureType("SYSTEM_ERROR");
        run.setFinishedAt(now);
        run.setDurationMs(Duration.between(run.getStartedAt(), now).toMillis());
        run.setTotalTransactions(totalTransactions);
        run.setErrorMessage("SYSTEM ERROR, please contact system administrator");
        pricingRunRepo.save(run);
    }
}
