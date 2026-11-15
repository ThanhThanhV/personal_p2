package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import java.util.Set;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import com.xdp.inv.dto.config.PricingValidationError;
import com.xdp.inv.dto.filter.PricingBalanceFilter;
import com.xdp.inv.dto.response.PricingBalanceResponse;
import com.xdp.inv.dto.response.PricingRunErrorResponse;
import com.xdp.inv.dto.response.PricingRunResponse;
import com.xdp.inv.model.PricingRun;
import com.xdp.inv.model.PricingRunError;
import com.xdp.inv.repository.PricingPeriodBalanceRepo;
import com.xdp.inv.repository.PricingRunErrorRepo;
import com.xdp.inv.repository.PricingRunRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RegisterReflectionForBinding({PricingBalanceResponse.class, PricingRunErrorResponse.class})
@RequiredArgsConstructor
public class PricingRunService {
    private final PricingRunRepo pricingRunRepo;
    private final PricingRunErrorRepo pricingRunErrorRepo;
    private final PricingPeriodBalanceRepo balanceRepo;
    private final MdInventoryCatalog mdCatalog;

    private static final String RUN_CODE_PREFIX = "RUN";
    private static final DateTimeFormatter PERIOD_FORMATTER = DateTimeFormatter.ofPattern("yyyyMM");

    public Page<PricingRunErrorResponse> findErrorById(RequestContext context, Long pricingRunId, Pageable pageable) {
        PricingRun run = pricingRunRepo.findByIdAndCompanyId(pricingRunId, context.getCompanyId())
                .orElseThrow(() -> new BusinessException("Pricing run not found"));
        Page<PricingRunErrorResponse> page = pricingRunErrorRepo.findByPricingRunIdAndCompanyId(run.getId(), context.getCompanyId(), pageable);
        mdCatalog.enrichCatalogRows(context, page.getContent());
        return page;
    }

    public Page<PricingBalanceResponse> findBalanceById(RequestContext context, Long pricingRunId,
                                                        PricingBalanceFilter search, String itemCode, String level, Pageable pageable) {
        search.normalized(itemCode, level);
        Set<Long> itemIds = search.getItemCode() == null || search.getItemCode().isEmpty()
                ? Set.of(-1L) : mdCatalog.itemIdsForSqlLike(context, null, search.getItemCode());
        if (itemIds.isEmpty()) return Page.empty(pageable);
        Page<PricingBalanceResponse> page = balanceRepo.findByPricingRunIdAndCompanyId(
                pricingRunId, context.getCompanyId(), search.getLevel(), itemIds, pageable);
        mdCatalog.enrichCatalogRows(context, page.getContent());
        page.forEach(row -> {
            if (Long.valueOf(0).equals(row.getSiteId())) row.setSiteCode("0");
            if (Long.valueOf(0).equals(row.getWarehouseId())) row.setWarehouseCode("0");
        });
        return page;
    }

    public List<PricingBalanceResponse> findBalance(RequestContext context, PricingBalanceFilter search) {

        Set<Long> itemIds = search.getItemIds();

        if (itemIds.isEmpty()) return List.of();

        Long latestPricingRunId = balanceRepo
                .findLatestPricingRunId(context.getCompanyId())
                .orElse(null);

        if (latestPricingRunId == null) {
            return List.of();
        }

        if (search.getLevel() == null) {
            search.setLevel("COMPANY");
        }

        return balanceRepo.findListByPricingRunIdAndCompanyId(
                latestPricingRunId,
                context.getCompanyId(),
                search.getLevel(),
                itemIds
        );
    }

    public Page<PricingRunResponse> findByCompanyId(RequestContext context, Pageable pageable) {
        return pricingRunRepo.findByCompanyId(context.getCompanyId(), pageable);
    }

    public PricingRunResponse findByCompanyIdAndPeriod(RequestContext context, YearMonth period) {
        Optional<PricingRun> existingRun = pricingRunRepo
                .findTopByPeriodAndCompanyId(period.toString(), context.getCompanyId());
        return existingRun.map(PricingRun::toDto).orElse(new PricingRunResponse());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PricingRun getRun(
            RequestContext context,
            YearMonth period,
            String triggerType
    ) {
        // Check existing run by config + period
        Optional<PricingRun> existingRun = pricingRunRepo
                .findTopByPeriodAndCompanyId(period.toString(), context.getCompanyId());

        if (existingRun.isPresent()) {
            PricingRun pricingRun = existingRun.get();
            pricingRun.setState("RUNNING");
            pricingRun.setUpdateBy(context.getRequester());
            pricingRun.setStartedAt(Instant.now());
            pricingRun.setFinishedAt(null);
            return pricingRun;
        }

        PricingRun run = new PricingRun();
        run.setCode(generateCode(period));
        //run.setPricingConfigId(pricingConfigId);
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
        run.setFailureType("");
        run.setFinishedAt(now);
        run.setDurationMs(Duration.between(run.getStartedAt(), now).toMillis());
        run.setTotalTransactions(totalTransactions);
        run.setFailedTransactions(0L);
        pricingRunRepo.save(run);

        deleteOldErrors(run);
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
        deleteOldErrors(run);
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
        pricingRunRepo.save(run);
        deleteOldErrors(run);
        PricingRunError error = PricingRunError.builder()
                .pricingRunId(run.getId())
                .companyId(run.getCompanyId())
                .errorMessage(ex.getMessage())
                .build();
        pricingRunErrorRepo.save(error);
    }

    private void deleteOldErrors(PricingRun run){
        pricingRunErrorRepo.deleteByPricingRunIdAndCompanyId(run.getId(), run.getCompanyId());
    }

    private String generateCode(YearMonth period) {
        return RUN_CODE_PREFIX + "-" + period.format(PERIOD_FORMATTER);
    }
}
