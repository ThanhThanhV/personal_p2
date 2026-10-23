package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService.LockPlan;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.stubbing.Answer;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InvHeaderWorkflowLifecycleTest {
    @ParameterizedTest
    @CsvSource({"start,false", "start,true", "cancel,false", "cancel,true"})
    void startVaCancelGiuKhoaDenKhiCommitHoacRollback(String operation, boolean fails) {
        InvHeaderWorkflowLockService locks = mock(InvHeaderWorkflowLockService.class);
        InvHeaderSubmissionService submission = mock(InvHeaderSubmissionService.class);
        InvHeaderCancellationService cancellation = mock(InvHeaderCancellationService.class);
        InvHeaderCompletionValidator validator = mock(InvHeaderCompletionValidator.class);
        InvHeaderApprovalService approval = mock(InvHeaderApprovalService.class);
        ArrayList<String> events = new ArrayList<String>();
        AtomicBoolean held = new AtomicBoolean();
        AbstractPlatformTransactionManager manager = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object tx, TransactionDefinition definition) {
                assertThat(held).isTrue();
                events.add("begin");
            }

            @Override
            protected void doCommit(DefaultTransactionStatus status) {
                assertThat(held).isTrue();
                events.add("commit");
            }

            @Override
            protected void doRollback(DefaultTransactionStatus status) {
                assertThat(held).isTrue();
                events.add("rollback");
            }
        };
        RequestContext context = RequestContext.of(137L, "tester");
        WorkflowRequest request = WorkflowRequest.builder().rootId(10L).build();
        LockPlan plan = new InvHeaderWorkflowLockService.LockPlan(10L, List.of("business-lock"), true, false);
        when(locks.execute(eq(plan), any())).thenAnswer(call -> {
            held.set(true);
            events.add("lock");
            try {
                return call.<Supplier<?>>getArgument(1).get();
            } finally {
                held.set(false);
                events.add("unlock");
            }
        });
        Answer<InvHeader> business = call -> {
            assertThat(held).isTrue();
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            events.add("business");
            if (fails) {
                throw new IllegalStateException("business failed");
            }
            return InvHeader.builder().id(10L).build();
        };
        if (operation.equals("start")) {
            when(locks.planStart(context, 10L)).thenReturn(plan);
            when(submission.submit(context, 10L)).thenAnswer(business);
        } else {
            when(locks.planCancel(context, 10L)).thenReturn(plan);
            when(cancellation.cancel(context, 4, request)).thenAnswer(business);
        }
        InvHeaderWorkflowHandler service =
                new InvHeaderWorkflowHandler(locks, new TransactionTemplate(manager), submission, cancellation,
                        validator, approval);
        Runnable action = () -> {
            if (operation.equals("start")) {
                service.start(context, 10L);
            } else {
                service.cancel(context, 4, request);
            }
        };
        if (fails) {
            assertThatThrownBy(action::run).isInstanceOf(IllegalStateException.class);
        } else {
            assertThatCode(action::run).doesNotThrowAnyException();
        }
        assertThat(events).containsExactly("lock", "begin", "business", fails ? "rollback" : "commit", "unlock");
        verify(locks).validateLockedSnapshot(context, plan);
        verifyNoInteractions(validator, approval);
    }
}
