package com.xdp.inv.handler.pipeline;

import com.xdp.inv.dto.GIVoucherContext;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;

public interface GIPipelineStep {
    void execute(RequestContext context, GIVoucherContext voContext, TenantWmsConfig config);
}
