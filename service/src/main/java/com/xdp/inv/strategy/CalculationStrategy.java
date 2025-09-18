package com.xdp.inv.strategy;

import com.xdp.inv.dto.RequestContext;

import java.util.Map;

public interface CalculationStrategy<T> {

    String getType();

    Map<String, Object> calculate(RequestContext context, Integer prevStatus, T request, boolean isThrow);

}
