package com.xdp.inv.handler.sync_calculation;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;

import java.util.Collections;
import java.util.Map;

public interface CalculationHandler<H> {

    String getType();

    Map<String, Object> calculate(RequestContext context, Integer prevStatus, H header, boolean isThrow);

    Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow);

    default Map<String, Object> cancel(RequestContext context, Integer prevStatus, H request, boolean isThrow) {
        return Collections.emptyMap();
    }

}
