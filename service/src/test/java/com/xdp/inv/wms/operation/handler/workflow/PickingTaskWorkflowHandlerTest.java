package com.xdp.inv.wms.operation.handler.workflow;

import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PickingTaskWorkflowHandlerTest {

    private final PickingTaskWorkflowHandler handler = new PickingTaskWorkflowHandler();
    private final RequestContext context = RequestContext.of(1L, "tester");

    @Test
    void approvalReleasesPickingForExecutionInsteadOfCompletingIt() {
        WmsTask task = WmsTask.builder()
                .id(10L)
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .status(ApplicationConstants.STATUS_PENDING)
                .build();

        handler.onApprove(context, task);

        assertEquals(ApplicationConstants.STATUS_APPROVED, task.getStatus());
        assertEquals(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode(), task.getState());
    }

    @Test
    void submittingPickingDoesNotExecuteOrCompleteIt() {
        WmsTask task = WmsTask.builder()
                .id(10L)
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .status(ApplicationConstants.STATUS_NEW)
                .build();

        handler.onStartTask(context, task);

        assertEquals(ApplicationConstants.WmsTaskState.NEW.getCode(), task.getState());
    }
}
