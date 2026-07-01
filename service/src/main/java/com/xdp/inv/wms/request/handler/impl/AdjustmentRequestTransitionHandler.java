package com.xdp.inv.wms.request.handler.impl;

import com.xdp.inv.model.InvRequestHeader;
import com.xdp.inv.wms.request.handler.WmsRequestTransitionHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class AdjustmentRequestTransitionHandler implements WmsRequestTransitionHandler {

    @Override
    public boolean supports(InvRequestHeader header) {
        return header != null && "REQ-ADJ".equalsIgnoreCase(header.getType());
    }

    @Override
    public void onApprove(RequestContext context, InvRequestHeader header) {
        log.info("[Adjustment Integration] Approving Audit Adjustment Request: {}", header.getCode());
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot approve Adjustment Request in state %s", header.getStatus()));
        }
        
        // TODO: Auto-trigger physical Layer 1 ADJ document creation on approval if needed
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
    }

    @Override
    public void onReject(RequestContext context, InvRequestHeader header) {
        log.info("[Adjustment Integration] Rejecting Audit Adjustment Request: {}", header.getCode());
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot reject Adjustment Request in state %s", header.getStatus()));
        }
        
        header.setStatus(ApplicationConstants.STATUS_REJECTED);
    }

    @Override
    public void onClose(RequestContext context, InvRequestHeader header) {
        log.info("[Adjustment Integration] Closing Audit Adjustment Request: {}", header.getCode());
        
        header.setStatus(ApplicationConstants.STATUS_CANCELLED);
    }
}
