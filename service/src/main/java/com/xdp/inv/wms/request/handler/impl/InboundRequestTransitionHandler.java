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
public class InboundRequestTransitionHandler implements WmsRequestTransitionHandler {

    @Override
    public boolean supports(InvRequestHeader header) {
        return header != null && "REQ-GR".equalsIgnoreCase(header.getType()) && !"PRODUCTION".equalsIgnoreCase(header.getRefType());
    }

    @Override
    public void onApprove(RequestContext context, InvRequestHeader header) {
        log.info("Approving Inbound Request REQ-GR: {}", header.getCode());
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot approve Inbound Request in state %s", header.getStatus()));
        }
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
    }
    @Override
    public void onReject(RequestContext context, InvRequestHeader header) {
        log.info("Rejecting Inbound Request REQ-GR: {}", header.getCode());
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot reject Inbound Request in state %s", header.getStatus()));
        }
        header.setStatus(ApplicationConstants.STATUS_REJECTED);
    }

    @Override
    public void onClose(RequestContext context, InvRequestHeader header) {
        log.info("Closing Inbound Request REQ-GR: {}", header.getCode());
        header.setStatus(ApplicationConstants.STATUS_CANCELLED); // Use STATUS_CANCELLED to represent CLOSED
    }
}
