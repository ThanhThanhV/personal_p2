package com.xdp.inv.handler.pipeline;

import com.xdp.inv.dto.GIVoucherContext;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class GIPipelineExecutor {

    private final List<GIPipelineStep> steps;
    private final WmsConfigService wmsConfigService;
    private final RedisLockService redisLockService;

    public void execute(RequestContext context, GIVoucherContext voContext) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        log.info("Executing GI Pipeline for companyId: {}. EnablePlanning: {}, EnableAllocation: {}, EnableLogistics: {}",
                config.getCompanyId(), config.isEnableRequestPlanning(), config.isEnableAllocation(), config.isEnableWarehouseLogistics());

        // Generate lock keys for all items in this voucher to prevent race conditions
        List<String> lockKeys = voContext.getTransactions().stream()
                .map(tx -> RedisLockService.LockKeyBuilder.itemWarehouse(
                        context.getCompanyId(),
                        tx.getItemCode(),
                        tx.getSiteCode(),
                        tx.getWarehouseCode()
                ))
                .distinct()
                .collect(Collectors.toList());

        if (lockKeys.isEmpty()) {
            for (GIPipelineStep step : steps) {
                step.execute(context, voContext, config);
            }
            return;
        }

        // Execute all steps inside the Redis distributed lock boundary
        redisLockService.executeMultiLock(lockKeys, () -> {
            log.info("Acquired WMS locks for keys: {}", lockKeys);
            for (GIPipelineStep step : steps) {
                log.debug("Executing step: {}", step.getClass().getSimpleName());
                step.execute(context, voContext, config);
            }
            return null;
        }, 5, 200);
    }
}
