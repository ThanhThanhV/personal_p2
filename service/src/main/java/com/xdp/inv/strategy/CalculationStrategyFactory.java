package com.xdp.inv.strategy;

import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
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
    private <T> Map<String, Object> execute(
            String type,
            Function<CalculationStrategy<T>, Map<String, Object>> action
    ) {
        if (Objects.equals(type, ApplicationConstants.TransactionType.ADJ_IN.getValue())
                || Objects.equals(type, ApplicationConstants.TransactionType.ADJ_OUT.getValue())) {
            type = type.split("-")[0];
        }
        CalculationStrategy<T> strategy = (CalculationStrategy<T>) strategies.get(type);
        if (ObjectUtils.isEmpty(strategy)) {
            throw new BusinessException("---> Unsupported type: " + type);
        }
        return action.apply(strategy);
    }

    public <T> Map<String, Object> calculate(RequestContext context, String type, Integer prevStatus, T request, boolean isThrow) {
        return execute(type, strategy -> strategy.calculate(context, prevStatus, request, isThrow));
    }

    public <T> Map<String, Object> cancel(RequestContext context, String type, Integer prevStatus, T request, boolean isThrow) {
        return execute(type, strategy -> strategy.cancel(context, prevStatus, request, isThrow));
    }

}
