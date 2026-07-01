package com.xdp.inv.wms.request.handler;

import com.xdp.inv.model.InvRequestHeader;
import com.xdp.lib.dto.RequestContext;

public interface WmsRequestTransitionHandler {
    
    boolean supports(InvRequestHeader header);
    
    void onApprove(RequestContext context, InvRequestHeader header);
    
    void onReject(RequestContext context, InvRequestHeader header);
    
    void onClose(RequestContext context, InvRequestHeader header);
}

