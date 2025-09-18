package com.xdp.inv.strategy;

import com.xdp.inv.dto.RequestContext;

import java.util.Map;

public interface CalculationStrategy<T> {

    String getType();

    Map<String, Object> calculate(RequestContext context, T request, boolean isThrow);

}
