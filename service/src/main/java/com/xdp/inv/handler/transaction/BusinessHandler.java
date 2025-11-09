package com.xdp.inv.handler.transaction;

import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.dto.response.BusinessTransactionResponse;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;

import java.util.List;
import java.util.Map;
import java.util.Set;

public interface BusinessHandler<H extends BaseTransactionDTO> {

    BusinessTransactionResponse processBusiness(
            RequestContext context,
            InvHeader header,
            TransactionRequest<H> request,
            RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    );

    default void processDelete(
            RequestContext context,
            InvHeader header,
            Set<Long> deleteIds,
            RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {}

}
