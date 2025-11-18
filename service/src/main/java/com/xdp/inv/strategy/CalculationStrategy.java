package com.xdp.inv.strategy;

import com.xdp.lib.dto.RequestContext;

import java.util.Map;

public interface CalculationStrategy<H> {

    String getType();

    Map<String, Object> calculate(RequestContext context, Integer prevStatus, H request, boolean isThrow);

    Map<String, Object> cancel(RequestContext context, Integer prevStatus, H request, boolean isThrow);

}
