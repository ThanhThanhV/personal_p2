package com.xdp.inv.wms.operation.handler.workflow;

import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(90)
public class PickingTaskWorkflowHandler extends AbstractWmsTaskWorkflowHandler {

    @Override
    public boolean supports(WmsTask task) {
        return task != null
                && ApplicationConstants.WmsTaskType.PICKING.getCode()
                .equals(task.getTaskType());
    }

    @Override
    public void onStartTask(RequestContext context, WmsTask task) {
        task.setState(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
    }

    @Override
    public void onApprove(RequestContext context, WmsTask task) {
        validateStatusForApprove(task);
        task.setState(ApplicationConstants.WmsTaskState.COMPLETED.getCode());
        task.setStatus(ApplicationConstants.STATUS_APPROVED);
    }

    @Override
    public void onReject(RequestContext context, WmsTask task) {
        validateStatusForReject(task);
        task.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
        task.setStatus(ApplicationConstants.STATUS_REJECTED);
    }

    @Override
    public void onClose(RequestContext context, WmsTask task) {
        validateStatusForCancel(task);
        task.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
        task.setStatus(ApplicationConstants.STATUS_CANCELLED);
    }
}
