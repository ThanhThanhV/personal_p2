package com.xdp.inv.service;

import com.xdp.inv.handler.sync.gr.GrSyncHandler;
import com.xdp.inv.handler.sync.gr.GrSyncHandlerFactory;
import com.xdp.inv.utils.ApplicationConstants.TransactionType;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import io.vertx.core.json.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class GrTransactionService {

    final GrSyncHandlerFactory handlerFactory;

    public Object processSync(EventRequest<Map<String, Object>> record) {
        RequestContext context = RequestContext.of(record.getCompanyId(), "system");
        JsonObject payload = new JsonObject(record.getPayload());

        InvHeaderDTO headerDTO = payload.getJsonObject("header").mapTo(InvHeaderDTO.class);
        TransactionType type = TransactionType.fromValue(headerDTO.getTransType());

        GrSyncHandler syncHandler = handlerFactory.getHandler(type);
        return syncHandler.processSync(context, headerDTO, payload.getJsonArray("transactions"));
    }

}
