package com.xdp.inv.handler.pipeline.steps;

import com.xdp.inv.dto.GRVoucherContext;
import com.xdp.inv.handler.pipeline.GRPipelineStep;
import com.xdp.inv.handler.sync_calculation.gr.GRCalculationHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(2)
@RequiredArgsConstructor
@Slf4j
public class GrPhysicalStockReceiptStep implements GRPipelineStep {

    private final GRCalculationHandler grCalculationHandler;

    @Override
    public void execute(RequestContext context, GRVoucherContext voContext, TenantWmsConfig config) {
        log.info("Executing GrPhysicalStockReceiptStep (Layer 1 Core Calculation) for GR code: {}", voContext.getHeader().getCode());

        // Delegate to standard GR calculation handler for physical stock addition and cost calculation
        grCalculationHandler.calculate(
                context,
                voContext.getHeader().getStatus(),
                voContext.getHeader(),
                true
        );
    }
}
