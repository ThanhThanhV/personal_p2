package com.xdp.inv.job.service.core;

import com.xdp.inv.job.dto.request.JobRunRequest;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.concurrent.ExecutorService;
import com.xdp.inv.job.repo.JobExecutionLogRepo;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.job.model.JobExecutionLog;
import com.xdp.inv.job.constant.JobExecutionStatus;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JobSubmissionServiceTest {

    @Test
    void returnsQueuedImmediatelyAndCompletesExecutionInWorker() {
        JobManagerService manager = mock(JobManagerService.class);
        JobExecutionLogService logs = mock(JobExecutionLogService.class);
        ExecutorService executor = directExecutor();
        JobRunRequest request = new JobRunRequest();
        when(manager.run(eq("warehouse-monthly-summary"), same(request), eq(true), eq(100L),
                eq("tester"), anyString())).thenReturn(true);

        JobExecutionLogRepo repo = mock(JobExecutionLogRepo.class);
        var response = new JobSubmissionService(manager, logs, executor, repo, new ObjectMapper())
                .submit("warehouse-monthly-summary", request, 100L, "tester");

        assertThat(response.status()).isEqualTo("QUEUED");
        assertThat(response.executionId()).isNotBlank();
        InOrder order = inOrder(logs, manager);
        order.verify(manager).validateSubmission("warehouse-monthly-summary", 100L);
        order.verify(logs).queued(response.executionId(), "warehouse-monthly-summary", 100L, "tester",
                request, "API", null, true);
        order.verify(logs).running(response.executionId());
        order.verify(manager).run("warehouse-monthly-summary", request, true, 100L, "tester", response.executionId());
        order.verify(logs).completeExecution(response.executionId());
    }

    @Test
    void marksSubmissionSkippedWhenAnotherPodOwnsJobLock() {
        JobManagerService manager = mock(JobManagerService.class);
        JobExecutionLogService logs = mock(JobExecutionLogService.class);
        ExecutorService executor = directExecutor();
        when(manager.run(anyString(), any(), eq(true), anyLong(), anyString(), anyString())).thenReturn(false);

        JobExecutionLogRepo repo = mock(JobExecutionLogRepo.class);
        var response = new JobSubmissionService(manager, logs, executor, repo, new ObjectMapper())
                .submit("warehouse-monthly-summary", new JobRunRequest(), 100L, "tester");

        verify(logs).skippedExecution(eq(response.executionId()), contains("node/pod khác"));
        verify(logs, never()).completeExecution(anyString());
    }

    @Test
    void retryCreatesNewExecutionLinkedToPreviousAndReusesPayload() throws Exception {
        JobManagerService manager = mock(JobManagerService.class);
        JobExecutionLogService logs = mock(JobExecutionLogService.class);
        JobExecutionLogRepo repo = mock(JobExecutionLogRepo.class);
        ExecutorService executor = directExecutor();
        JobRunRequest oldRequest = new JobRunRequest();
        oldRequest.getParams().put("year", 2026);
        JobExecutionLog previous = JobExecutionLog.builder()
                .executionId("old-execution")
                .jobCode("warehouse-monthly-summary")
                .companyId(100L)
                .status(JobExecutionStatus.FAILED)
                .triggerSource("UI")
                .attempt(0)
                .params(new ObjectMapper().writeValueAsString(oldRequest))
                .build();
        when(repo.findFirstByExecutionIdAndAttempt("old-execution", 0)).thenReturn(Optional.of(previous));
        when(manager.run(anyString(), any(), eq(true), eq(100L), eq("tester"), anyString())).thenReturn(true);

        var response = new JobSubmissionService(manager, logs, executor, repo, new ObjectMapper())
                .retry("old-execution", 100L, "tester");

        assertThat(response.executionId()).isNotEqualTo("old-execution");
        verify(logs).queued(eq(response.executionId()), eq("warehouse-monthly-summary"), eq(100L),
                eq("tester"), argThat(request -> request instanceof JobRunRequest jobRequest
                        && jobRequest.getParams().get("year").equals(2026)),
                eq("RETRY"), eq("old-execution"), eq(true));
    }

    @Test
    void rejectsInvalidPayloadBeforeCreatingExecutionLog() {
        JobManagerService manager = mock(JobManagerService.class);
        JobExecutionLogService logs = mock(JobExecutionLogService.class);
        JobExecutionLogRepo repo = mock(JobExecutionLogRepo.class);
        JobRunRequest request = new JobRunRequest();
        request.getParams().put("warehouseIds", java.util.List.of(10L));
        doThrow(new IllegalArgumentException("unsupported params"))
                .when(manager).validateRequest("warehouse-monthly-summary", request, true);

        var service = new JobSubmissionService(
                manager, logs, directExecutor(), repo, new ObjectMapper());

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                service.submit("warehouse-monthly-summary", request, 100L, "tester"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unsupported params");
        verify(logs, never()).queued(anyString(), anyString(), anyLong(), anyString(),
                any(), anyString(), any(), anyBoolean());
    }

    private ExecutorService directExecutor() {
        ExecutorService executor = mock(ExecutorService.class);
        doAnswer(invocation -> {
            invocation.getArgument(0, Runnable.class).run();
            return null;
        }).when(executor).execute(any(Runnable.class));
        return executor;
    }
}
