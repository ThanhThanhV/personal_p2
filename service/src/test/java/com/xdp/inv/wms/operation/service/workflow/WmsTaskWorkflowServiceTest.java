package com.xdp.inv.wms.operation.service.workflow;

import com.xdp.inv.wms.operation.service.workflow.WmsTaskWorkflowService;

import com.xdp.inv.wms.operation.handler.workflow.WmsTaskWorkflowHandler;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsTaskWorkflowServiceTest {

    @Mock
    private WmsTaskWorkflowHandler handler;

    @Mock
    private WmsTaskRepo taskRepo;

    private WmsTaskWorkflowService service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new WmsTaskWorkflowService(List.of(handler), taskRepo);
        context = RequestContext.of(1L, "tester");
    }

    @Test
    void startTaskStartsWorkflowAndMovesTaskToPending() {
        WmsTask task = newTask(ApplicationConstants.STATUS_NEW,
                ApplicationConstants.WmsTaskState.NEW.getCode());

        when(taskRepo.findFirstByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(task));
        when(handler.supports(task)).thenReturn(true);
        when(taskRepo.save(task)).thenReturn(task);

        WmsTask result = service.startTask(context, 10L);

        verify(handler).startWorkflow(context, task);
        verify(handler).onStartTask(context, task);
        assertEquals(ApplicationConstants.STATUS_PENDING, result.getStatus());
    }

    @Test
    void startTaskRejectsTaskThatAlreadyStarted() {
        WmsTask task = newTask(ApplicationConstants.STATUS_PENDING,
                ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());

        when(taskRepo.findFirstByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(task));

        assertThrows(BusinessException.class, () -> service.startTask(context, 10L));

        verify(handler, never()).startWorkflow(any(), any());
        verify(taskRepo, never()).save(any());
    }

    private WmsTask newTask(Integer status, String state) {
        return WmsTask.builder()
                .id(10L)
                .companyId(1L)
                .code("TSK-PUT-GR-001")
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .status(status)
                .state(state)
                .build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"tsk-01", "TSK 01", "TSK@01"})
    void invalidStoredCodeBlocksSubmissionAndApprovalWithoutChangingState(String code) {
        WmsTask task = newTask(ApplicationConstants.STATUS_NEW, "NEW");
        task.setCode(code);
        when(taskRepo.findFirstByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(task));

        assertThrows(BusinessException.class, () -> service.startTask(context, 10L));
        assertEquals(ApplicationConstants.STATUS_NEW, task.getStatus());
        task.setStatus(ApplicationConstants.STATUS_PENDING);
        assertThrows(BusinessException.class, () -> service.approve(context, 10L));
        assertEquals(ApplicationConstants.STATUS_PENDING, task.getStatus());
        verify(handler, never()).startWorkflow(any(), any());
        verify(handler, never()).onApprove(any(), any());
        verify(taskRepo, never()).save(any());
    }
}
