package com.xdp.inv.strategy;

import com.xdp.inv.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CalculationStrategyFactory {

    final Map<String, CalculationStrategy<?>> strategies;

    public CalculationStrategyFactory(List<CalculationStrategy<?>> strategyList) {
        this.strategies = strategyList.stream()
                .collect(Collectors.toMap(CalculationStrategy::getType, s -> s));
    }

    @SuppressWarnings("unchecked")
    public <T> Map<String, Object> calculate(RequestContext context, String type, T request, boolean isThrow) {
        CalculationStrategy<T> strategy = (CalculationStrategy<T>) strategies.get(type);
        if (strategy == null) {
            throw new BusinessException("Unsupported type: " + type);
        }
        return strategy.calculate(context, request, isThrow);
    }

}
