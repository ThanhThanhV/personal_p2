package com.xdp.inv.wms.request.handler.workflow;

import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class BaseWmsRequestWorkflowHandler extends AbstractWmsRequestWorkflowHandler {

    @Override
    public boolean supports(WmsRequestHeader header) {
        return header != null;
    }

    @Override
    public void onApprove(RequestContext context, WmsRequestHeader header) {
        validateStatusForApprove(header);
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
        header.setState(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode());
    }

    @Override
    public void onReject(RequestContext context, WmsRequestHeader header) {
        validateStatusForReject(header);
        header.setStatus(ApplicationConstants.STATUS_REJECTED);
        header.setState(ApplicationConstants.WmsRequestState.CANCELLED.getCode());
    }

    @Override
    public void onClose(RequestContext context, WmsRequestHeader header) {
        validateStatusForCancel(header);
        header.setStatus(ApplicationConstants.STATUS_CANCELLED);
        header.setState(ApplicationConstants.WmsRequestState.CANCELLED.getCode());
    }
}
