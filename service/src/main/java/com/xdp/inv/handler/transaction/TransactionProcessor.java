package com.xdp.inv.handler.transaction;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.ItemWarehouseAllocationService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.apache.commons.lang3.ObjectUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Component
public class TransactionProcessor {

    @Autowired
    private List<BaseTransactionHandler<? extends BaseTransactionDTO>> handlers;

    @Autowired
    private ItemWarehouseAllocationService itemWarehouseAllocationService;

    @SuppressWarnings("unchecked")
    public <H extends BaseTransactionDTO> Map<Long, List<InfoMessageDTO>> process(
            RequestContext context,
            String type,
            InvHeader invHeader,
            TransactionRequest<H> request
    ) {
        if (ObjectUtils.isEmpty(type) || invHeader == null || request == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_required);
        }
        String upperType = type.toUpperCase(Locale.ROOT);
        if (request.getTransactions() == null) {
            request.setTransactions(Collections.emptyList());
        }
        if (request.getTransactions().stream().anyMatch(java.util.Objects::isNull)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        if (handlers == null || handlers.isEmpty()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        if (ApplicationConstants.TransactionType.GI.getValue().equals(invHeader.getTransaction())
                && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(invHeader.getRequestSourceType())) {
            itemWarehouseAllocationService.normalizeRequestGiStorage(
                    context,
                    invHeader,
                    request.getTransactions()
            );
        }
        BaseTransactionHandler<H> handler = (BaseTransactionHandler<H>) handlers.stream()
                .filter(h -> h.getTypes().stream().anyMatch(upperType::equals))
                .findFirst()
                .or(() -> handlers.stream()
                        .filter(h -> h.getTypes().stream()
                                .filter(t -> t.endsWith("*"))
                                .anyMatch(t -> upperType.startsWith(
                                        t.substring(0, t.length() - 1))))
                        .map(h -> (BaseTransactionHandler<H>) h)
                        .findFirst())
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.unsupported_type,
                        type));

        // 3, Log thong tin bat dau
        log.info("---> Start processing [{}] with {} records", type, request.getTransactions().size());
        long startTime = System.currentTimeMillis();

        // 4, Goi xu ly transaction
        Map<Long, List<InfoMessageDTO>> result = handler.processSave(context, invHeader, request);

        // 5, Log thoi gian xu ly
        log.info("---> Completed [{}] processing in {} ms", type, System.currentTimeMillis() - startTime);

        return result;
    }

}
