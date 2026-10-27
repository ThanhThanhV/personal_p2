package com.xdp.inv.handler.sync_calculation;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CalculationHandlerFactory {

    final Map<String, CalculationHandler<?>> strategies;
    final InvHeaderWriter headerWriter;

    public CalculationHandlerFactory(List<CalculationHandler<?>> strategyList, InvHeaderWriter headerWriter) {
        this.headerWriter = headerWriter;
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
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.unsupported_type,
                    type);
        }
        return action.apply(strategy);
    }

    @Transactional
    public Map<String, Object> calculate(RequestContext context, String type, Integer prevStatus, InvHeaderDTO request, boolean isThrow) {
        Map<String, Object> result = calculateDetails(context, type, prevStatus, request, isThrow);
        if (result != null && !"error".equals(result.get("status"))) {
            headerWriter.post(context, request);
        }
        return result;
    }

    /**
     * Caller sở hữu header sẽ ghi sau ledger/marker; handler chỉ ghi chi tiết và tồn.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Object> calculateDetails(RequestContext context, String type, Integer prevStatus, InvHeaderDTO request, boolean isThrow) {
        return execute(type, strategy -> strategy.calculate(context, prevStatus, request, isThrow));
    }

    @Transactional
    public Map<String, Object> calculateSync(RequestContext context, String type, HeaderRequest request, boolean isThrow) {
        Map<String, Object> result = execute(type, strategy -> strategy.calculateSync(context, request, isThrow));
        if (result != null && !"error".equals(result.get("status"))) {
            headerWriter.saveAll(context, List.of(request.getHeader()));
        }
        return result;
    }

}
