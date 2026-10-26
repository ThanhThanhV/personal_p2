package com.xdp.inv.handler.cancel_document;

import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;

import java.util.List;

public interface DocumentHandler {

    String getType();

    void checkValidate(RequestContext context, InvHeader header);

    void create(RequestContext context, List<InvHeaderDTO> headers, String action);

    default List<InvHeaderDTO> createAndApprove(RequestContext context, List<InvHeaderDTO> headers) {
        throw new UnsupportedOperationException("Create-and-approve requires cancellation V2");
    }

    void approved(RequestContext context, List<InvHeaderDTO> headers);

}
