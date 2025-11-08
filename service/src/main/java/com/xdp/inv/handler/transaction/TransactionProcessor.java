package com.xdp.inv.handler.transaction;

import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class TransactionProcessor {

    private final Map<String, BaseTransactionHandler<? extends BaseTransactionDTO>> handlerMap;

    @SuppressWarnings("unchecked")
    public <T extends BaseTransactionDTO> Map<Long, List<InfoMessageDTO>> process(
            RequestContext context,
            String type,
            InvHeader invHeader,
            TransactionRequest<T> request
    ) {
        BaseTransactionHandler<T> handler = (BaseTransactionHandler<T>) handlerMap.get(type.toUpperCase(Locale.ROOT));

        if (handler == null) {
            throw new BusinessException("---> No handler found for type: " + type);
        }

        log.info("---> Start processing [{}] with {} records", type, request.getTransactions().size());
        Map<Long, List<InfoMessageDTO>> result = handler.processSave(context, invHeader, request);
        log.info("---> Completed [{}] processing", type);
        return result;
    }

}
