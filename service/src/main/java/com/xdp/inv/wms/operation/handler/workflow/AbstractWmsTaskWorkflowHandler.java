package com.xdp.inv.wms.operation.handler.workflow;

import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.workflow.sdk.service.WorkflowService;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

/**
 * Abstract Base Class for managing WMS Task Workflows.
 */
@Slf4j
public abstract class AbstractWmsTaskWorkflowHandler implements WmsTaskWorkflowHandler {

    @Autowired
    protected WorkflowService workflowService;

    @Override
    public void startWorkflow(RequestContext context, WmsTask task) {
        String entity = StringUtils.toEntityName(WmsTask.class);
        Map<String, Object> variables = MapUtils.processMapperData(JsonObject.mapFrom(task).getMap());
        workflowService.startRequest(context, task.getId(), entity, getWorkflowRootType(task), task.getCode(), variables);
    }

    @Override
    public void cancelWorkflow(RequestContext context, WmsTask task) {
        String entityName = StringUtils.toEntityName(WmsTask.class);
        workflowService.cancelRequest(context, task.getId(), entityName, getWorkflowRootType(task));
    }

    @Override
    public String getWorkflowRootType(WmsTask task) {
        if (task != null && task.getTaskType() != null) {
            return task.getTaskType();
        }
        return "WMS_TASK";
    }

    protected void validateStatusForApprove(WmsTask task) {
        if (task == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_blank_header);
        }

        boolean waitingForApproval = ApplicationConstants.STATUS_PENDING.equals(task.getStatus());
        boolean readyForExecution = ApplicationConstants.WmsTaskState.NEW.getCode().equals(task.getState())
                || ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode().equals(task.getState());

        if (!waitingForApproval || !readyForExecution) {
            log.error(
                    "Failed to approve Task {}: invalid status/state {}/{}",
                    task.getCode(),
                    task.getStatus(),
                    task.getState()
            );
            throw new BusinessException(ApplicationConstants.ValidationCode.field_status);
        }
    }

    protected void validateStatusForReject(WmsTask task) {
        validateStatusForCancel(task);
    }

    protected void validateStatusForCancel(WmsTask task) {
        if (task == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_blank_header);
        }
        if (ApplicationConstants.WmsTaskState.COMPLETED.getCode().equals(task.getState())) {
            log.error("Safety Guard Exception: Blocked cancellation of already COMPLETED WMS Task {}", task.getCode());
            throw new BusinessException(ApplicationConstants.ValidationCode.field_status_approved);
        }
    }
}
