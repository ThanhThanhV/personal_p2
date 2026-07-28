package com.xdp.inv.wms.operation.handler.workflow;

import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.core.annotation.Order;

/**
 * Strategy/Handler implementation for managing WMS PUT_AWAY task workflows.
 */
@Component
@Order(100)
@Slf4j
public class PutAwayTaskWorkflowHandler extends AbstractWmsTaskWorkflowHandler {

    @Override
    public boolean supports(WmsTask task) {
        return task != null && ApplicationConstants.WmsTaskType.PUT_AWAY.getCode().equals(task.getTaskType());
    }

    @Override
    public void onStartTask(RequestContext context, WmsTask task) {
        log.info("Starting Put Away Task workflow for task: {}", task.getCode());
        task.setState(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
    }

    @Override
    public void onApprove(RequestContext context, WmsTask task) {
        log.info("Approving Put Away Task workflow for task: {}", task.getCode());
        validateStatusForApprove(task);
        // Duyệt workflow chỉ cho phép nhân viên bắt đầu cất hàng.
        // COMPLETED được executeTask xác lập khi toàn bộ dòng đã thực hiện đủ số lượng.
        task.setState(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
        task.setStatus(ApplicationConstants.STATUS_APPROVED);
    }

    @Override
    public void onReject(RequestContext context, WmsTask task) {
        log.info("Rejecting Put Away Task workflow for task: {}", task.getCode());
        validateStatusForReject(task);
        task.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
        task.setStatus(ApplicationConstants.STATUS_REJECTED);
    }

    @Override
    public void onClose(RequestContext context, WmsTask task) {
        log.info("Closing Put Away Task workflow for task: {}", task.getCode());
        validateStatusForCancel(task);
        task.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
        task.setStatus(ApplicationConstants.STATUS_CANCELLED);
    }
}
