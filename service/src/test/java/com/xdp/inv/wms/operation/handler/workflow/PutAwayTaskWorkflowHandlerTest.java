package com.xdp.inv.wms.operation.handler.workflow;

import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PutAwayTaskWorkflowHandlerTest {

    private final PutAwayTaskWorkflowHandler handler = new PutAwayTaskWorkflowHandler();

    @Test
    void approvesPendingInProgressTaskWithoutCompletingPhysicalExecution() {
        WmsTask task = WmsTask.builder()
                .code("PUT-GR-001")
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .status(ApplicationConstants.STATUS_PENDING)
                .state(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode())
                .build();

        handler.onApprove(RequestContext.of(1L, "tester"), task);

        assertEquals(ApplicationConstants.STATUS_APPROVED, task.getStatus());
        assertEquals(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode(), task.getState());
    }

    @Test
    void rejectsApprovalWhenTaskIsNotWaitingForWorkflowApproval() {
        WmsTask task = WmsTask.builder()
                .code("PUT-GR-001")
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode())
                .build();

        assertThrows(
                BusinessException.class,
                () -> handler.onApprove(RequestContext.of(1L, "tester"), task)
        );
    }
}
