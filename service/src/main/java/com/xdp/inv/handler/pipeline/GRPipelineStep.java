package com.xdp.inv.handler.pipeline;

import com.xdp.inv.dto.GRVoucherContext;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;

public interface GRPipelineStep {
    void execute(RequestContext context, GRVoucherContext voContext, TenantWmsConfig config);
}
