package com.xdp.inv.wms.operation.handler.workflow;

import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class BaseWmsTaskWorkflowHandler extends AbstractWmsTaskWorkflowHandler {

    @Override
    public boolean supports(WmsTask task) {
        return task != null;
    }

    @Override
    public void onStartTask(RequestContext context, WmsTask task) {
        task.setState(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
    }

    @Override
    public void onApprove(RequestContext context, WmsTask task) {
        validateStatusForApprove(task);
        // Approval mở quyền thực thi; trạng thái hoàn thành phụ thuộc execution thực tế.
        task.setState(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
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
