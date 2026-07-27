package com.xdp.inv.wms.operation.handler.workflow;

import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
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
        // Gửi duyệt chỉ tạo workflow. Nhân viên kho chưa được thực hiện trước khi lib phê duyệt.
        task.setState(ApplicationConstants.WmsTaskState.NEW.getCode());
    }

    @Override
    public void onApprove(RequestContext context, WmsTask task) {
        if (task == null
                || !ApplicationConstants.STATUS_PENDING.equals(task.getStatus())
                || !ApplicationConstants.WmsTaskState.NEW.getCode().equals(task.getState())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.field_status);
        }
        // Approval là quyền bắt đầu lấy hàng; COMPLETED do executeTask quyết định theo từng dòng.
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
