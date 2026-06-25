package com.xdp.inv.handler.pipeline.steps;

import com.xdp.inv.dto.GIVoucherContext;
import com.xdp.inv.handler.pipeline.GIPipelineStep;
import com.xdp.inv.handler.sync_calculation.gi.GICalculationHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(3)
@RequiredArgsConstructor
@Slf4j
public class PhysicalStockIssueStep implements GIPipelineStep {

    private final GICalculationHandler giCalculationHandler;

    @Override
    public void execute(RequestContext context, GIVoucherContext voContext, TenantWmsConfig config) {
        log.info("Executing PhysicalStockIssueStep (Layer 1 Core Calculation) for GI code: {}", voContext.getHeader().getCode());
        
        // Delegate to standard GI calculation handler for physical stock reduction and cost calculation
        giCalculationHandler.calculate(
                context,
                voContext.getHeader().getStatus(),
                voContext.getHeader(),
                true
        );
    }
}
