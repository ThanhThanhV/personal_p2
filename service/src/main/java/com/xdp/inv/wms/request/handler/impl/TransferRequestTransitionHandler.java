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
public class TransferRequestTransitionHandler implements WmsRequestTransitionHandler {

    @Override
    public boolean supports(InvRequestHeader header) {
        return header != null && ("REQ-TRN".equalsIgnoreCase(header.getType()) || "TRANSFER_REQ".equalsIgnoreCase(header.getRefType()));
    }

    @Override
    public void onApprove(RequestContext context, InvRequestHeader header) {
        log.info("[Transfer Integration] Approving Warehouse Transfer Request: {}", header.getCode());
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot approve Transfer Request in state %s", header.getStatus()));
        }
        
        // TODO: Validate source stock availability before approving transfer
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
    }

    @Override
    public void onReject(RequestContext context, InvRequestHeader header) {
        log.info("[Transfer Integration] Rejecting Warehouse Transfer Request: {}", header.getCode());
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot reject Transfer Request in state %s", header.getStatus()));
        }
        
        header.setStatus(ApplicationConstants.STATUS_REJECTED);
    }

    @Override
    public void onClose(RequestContext context, InvRequestHeader header) {
        log.info("[Transfer Integration] Closing Warehouse Transfer Request: {}", header.getCode());
        
        header.setStatus(ApplicationConstants.STATUS_CANCELLED);
    }
}
