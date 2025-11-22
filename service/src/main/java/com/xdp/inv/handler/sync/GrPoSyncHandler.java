package com.xdp.inv.handler.sync;

import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.utils.ApplicationConstants.TransactionType;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Component
public class GrPoSyncHandler extends BaseGrSyncHandler {

    public GrPoSyncHandler(SupportService supportService) {
        super(supportService);
    }

    @Override
    public TransactionType getType() {
        return TransactionType.GR_PO;
    }

    @Override
    public Object processSync(RequestContext context, InvHeaderDTO headerDTO, JsonArray jsonArray) {
        copyHeader(context, headerDTO);
        BigDecimal totalAmount = BigDecimal.ZERO;
        List<InvTransactionDTO> transactionDTOs = new ArrayList<>();

        for (Object obj : jsonArray) {
            JsonObject data = JsonObject.mapFrom(obj);
            InvTransactionDTO tran = data.mapTo(InvTransactionDTO.class);

            copyTransaction(context, headerDTO, tran);
            totalAmount = totalAmount.add(tran.getTotalAmount());
            transactionDTOs.add(tran);
        }

        headerDTO.setTotalAmount(totalAmount.doubleValue());

        HeaderRequest request = HeaderRequest.builder()
                .header(headerDTO)
                .transactions(transactionDTOs)
                .build();

        return getCalculationStrategyFactory().calculateSync(context, TransactionType.GR.getValue(), request, false);
    }

}
