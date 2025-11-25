package com.xdp.inv.strategy;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;

public interface CalculationStrategy<H> {

    String getType();

    Map<String, Object> calculate(RequestContext context, Integer prevStatus, H header, boolean isThrow);

    Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow);

    default Map<String, Object> cancel(RequestContext context, Integer prevStatus, H request, boolean isThrow) {
        return Collections.emptyMap();
    }

}
