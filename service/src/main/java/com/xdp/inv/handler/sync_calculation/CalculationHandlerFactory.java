package com.xdp.inv.handler.sync_calculation;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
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
public class CalculationHandlerFactory {

    final Map<String, CalculationHandler<?>> strategies;

    public CalculationHandlerFactory(List<CalculationHandler<?>> strategyList) {
        this.strategies = strategyList.stream()
                .collect(Collectors.toMap(CalculationHandler::getType, s -> s));
    }

    @SuppressWarnings("unchecked")
    private <T> Map<String, Object> execute(
            String type,
            Function<CalculationHandler<T>, Map<String, Object>> action
    ) {
        if (Objects.equals(type, ApplicationConstants.TransactionType.ADJ_IN.getValue())
                || Objects.equals(type, ApplicationConstants.TransactionType.ADJ_OUT.getValue())) {
            type = type.split("-")[0];
        }
        CalculationHandler<T> strategy = (CalculationHandler<T>) strategies.get(type);
        if (ObjectUtils.isEmpty(strategy)) {
            throw new BusinessException("---> Unsupported type: " + type);
        }
        return action.apply(strategy);
    }

    public <H> Map<String, Object> calculate(RequestContext context, String type, Integer prevStatus, H request, boolean isThrow) {
        return execute(type, strategy -> strategy.calculate(context, prevStatus, request, isThrow));
    }

    public Map<String, Object> calculateSync(RequestContext context, String type, HeaderRequest request, boolean isThrow) {
        return execute(type, strategy -> strategy.calculateSync(context, request, isThrow));
    }

    public Map<String, Object> cancel(RequestContext context, String type, Integer prevStatus, InvHeaderDTO header, boolean isThrow) {
        return execute(type, strategy -> strategy.cancel(context, prevStatus, header, isThrow));
    }

}
