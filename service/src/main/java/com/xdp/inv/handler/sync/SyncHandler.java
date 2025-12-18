package com.xdp.inv.handler.sync;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import io.vertx.core.json.JsonArray;

import java.util.List;
import java.util.Map;

public interface SyncHandler {

    List<ApplicationConstants.TransactionType> getTypes();

    default Map<String, Object> processSync(RequestContext context, InvHeaderDTO headerDTO, JsonArray transactions) {
        return null;
    }

    default Map<String, Object> processSync(RequestContext context, InvHeaderDTO headerDTO, List<InvTransactionDTO> invTransactionDTOs) {
        return null;
    }

}
