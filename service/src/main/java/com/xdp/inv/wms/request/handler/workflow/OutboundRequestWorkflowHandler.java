package com.xdp.inv.wms.request.handler.workflow;

import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.service.allocation.WmsRequestAllocationService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(90)
@RequiredArgsConstructor
public class OutboundRequestWorkflowHandler extends AbstractWmsRequestWorkflowHandler {

    private final WmsRequestAllocationService allocationService;
    private final WmsConfigService wmsConfigService;

    @Override
    public boolean supports(WmsRequestHeader header) {
        return header != null
                && ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(header.getType());
    }

    @Override
    public void onStartRequest(RequestContext context, WmsRequestHeader header) {
        if (!wmsConfigService.getWmsConfig(context).isEnableAllocation()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_config_validate_not_equals_enable_allocation
            );
        }
        allocationService.reserve(context, header);
    }

    @Override
    public void onApprove(RequestContext context, WmsRequestHeader header) {
        validateStatusForApprove(header);
        allocationService.validateRequestLots(context, header);
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
        header.setState(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode());
    }

    @Override
    public void onReject(RequestContext context, WmsRequestHeader header) {
        validateStatusForReject(header);
        allocationService.release(context, header);
        header.setStatus(ApplicationConstants.STATUS_REJECTED);
        header.setState(ApplicationConstants.WmsRequestState.CANCELLED.getCode());
    }

    @Override
    public void onClose(RequestContext context, WmsRequestHeader header) {
        validateStatusForCancel(header);
        allocationService.release(context, header);
        header.setStatus(ApplicationConstants.STATUS_CANCELLED);
        header.setState(ApplicationConstants.WmsRequestState.CANCELLED.getCode());
    }

}
