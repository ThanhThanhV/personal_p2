package com.xdp.inv.handler.sync.gr;

import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import io.vertx.core.json.JsonArray;

public interface GrSyncHandler {

    ApplicationConstants.TransactionType getType();

    Object processSync(RequestContext context, InvHeaderDTO headerDTO, JsonArray transactions);

}
