package com.xdp.inv.service.strategy;

import com.xdp.inv.dto.RequestContext;

import java.util.Map;

public interface LotCalculationStrategy<T> {

    String getType();

    Map<String, Object> calculate(RequestContext context, T request, boolean isThrow);

}
