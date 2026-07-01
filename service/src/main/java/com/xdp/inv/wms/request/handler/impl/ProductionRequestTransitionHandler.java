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
public class ProductionRequestTransitionHandler implements WmsRequestTransitionHandler {

    @Override
    public boolean supports(InvRequestHeader header) {
        return header != null && "PRODUCTION".equalsIgnoreCase(header.getRefType());
    }

    @Override
    public void onApprove(RequestContext context, InvRequestHeader header) {
        log.info("[MESx Integration] Approving Production Planning Request: {}", header.getCode());
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot approve Production Request in state %s", header.getStatus()));
        }
        
        // TODO: Add custom logic for MESx integration, e.g. BOM verification or custom production allocation rules
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
    }

    @Override
    public void onReject(RequestContext context, InvRequestHeader header) {
        log.info("[MESx Integration] Rejecting Production Planning Request: {}", header.getCode());
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot reject Production Request in state %s", header.getStatus()));
        }
        
        header.setStatus(ApplicationConstants.STATUS_REJECTED);
    }

    @Override
    public void onClose(RequestContext context, InvRequestHeader header) {
        log.info("[MESx Integration] Closing Production Planning Request: {}", header.getCode());
        
        // TODO: Release production quotas or update MESx status via Kafka event
        header.setStatus(ApplicationConstants.STATUS_CANCELLED);
    }
}
