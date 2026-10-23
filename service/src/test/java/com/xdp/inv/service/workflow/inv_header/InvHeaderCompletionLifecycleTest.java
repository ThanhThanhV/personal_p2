package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService.LockPlan;
import com.xdp.inv.service.workflow.inv_header.handler.InvHeaderCompletionHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InvHeaderCompletionLifecycleTest {
    @ParameterizedTest
    @ValueSource(strings = {"success", "handler-failure", "commit-failure"})
    void khoaVaAuditPhaiBaoCaCommitHoacRollback(String scenario) {
        RequestContext.clear();
        RequestContext caller = RequestContext.current();
        caller.setCompanyId(999L);
        caller.setRequester("caller");
        Instant oldTime = Instant.parse("2026-10-20T00:00:00Z");
        caller.setRequestTime(oldTime);
        RequestContext request = RequestContext.of(137L, "approver");
        request.setRequestTime(Instant.parse("2026-10-23T01:00:00Z"));
        InvHeaderWorkflowLockService locks = mock(InvHeaderWorkflowLockService.class);
        InvHeaderCompletionValidator validator = mock(InvHeaderCompletionValidator.class);
        InvHeaderCompletionHandlerFactory factory = mock(InvHeaderCompletionHandlerFactory.class);
        InvHeaderCompletionHandler handler = mock(InvHeaderCompletionHandler.class);
        LockPlan plan = new InvHeaderWorkflowLockService.LockPlan(10L, List.of("business-key"), false, false);
        InvHeaderDTO dto = InvHeaderDTO.builder().id(10L).build();
        AtomicBoolean held = new AtomicBoolean();
        ArrayList<String> events = new ArrayList<String>();
        Runnable assertProtected = () -> {
            assertThat(held).isTrue();
            assertThat(RequestContext.current().getCompanyId()).isEqualTo(137L);
            assertThat(RequestContext.current().getRequester()).isEqualTo("approver");
            assertThat(RequestContext.current().getRequestTime()).isEqualTo(request.getRequestTime());
        };
        AbstractPlatformTransactionManager transactions = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {
                assertProtected.run();
                events.add("begin");
            }

            @Override
            protected void doCommit(DefaultTransactionStatus status) {
                assertProtected.run();
                events.add("commit");
                if (scenario.equals("commit-failure")) {
                    throw new IllegalStateException("commit failed");
                }
            }

            @Override
            protected void doRollback(DefaultTransactionStatus status) {
                assertProtected.run();
                events.add("rollback");
            }
        };
        when(locks.plan(request, 1, 10L)).thenAnswer(call -> {
            assertThat(RequestContext.current().getRequester()).isEqualTo("approver");
            return plan;
        });
        when(locks.execute(eq(plan), any())).thenAnswer(call -> {
            held.set(true);
            events.add("lock");
            try {
                return call.<Supplier<?>>getArgument(1).get();
            } finally {
                events.add("unlock");
                held.set(false);
            }
        });
        when(validator.validate(request, 1, 10L)).thenReturn(dto);
        when(factory.select(request, 1, dto)).thenReturn(handler);
        doAnswer(call -> {
            assertProtected.run();
            events.add("handler");
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    assertProtected.run();
                    events.add("afterCommit");
                }
            });
            if (scenario.equals("handler-failure")) {
                throw new IllegalStateException("handler failed");
            }
            return null;
        }).when(handler).complete(request, 1, dto);
        InvHeaderCompletionService service =
                new InvHeaderCompletionService(locks, new TransactionTemplate(transactions), validator, factory);
        try {
            WorkflowRequest command = WorkflowRequest.builder().rootId(10L).build();
            if (scenario.equals("success")) {
                service.finish(request, 1, command);
                assertThat(events).containsExactly("lock", "begin", "handler", "commit", "afterCommit", "unlock");
            } else {
                assertThatThrownBy(() -> service.finish(request, 1, command)).isInstanceOf(IllegalStateException.class);
                assertThat(events).doesNotContain("afterCommit");
                if (scenario.equals("handler-failure")) {
                    assertThat(events).containsExactly("lock", "begin", "handler", "rollback", "unlock");
                } else {
                    assertThat(events).containsExactly("lock", "begin", "handler", "commit", "rollback", "unlock");
                }
            }
            verify(locks).validateLockedSnapshot(request, plan);
            assertThat(caller.getCompanyId()).isEqualTo(999L);
            assertThat(caller.getRequester()).isEqualTo("caller");
            assertThat(caller.getRequestTime()).isEqualTo(oldTime);
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        } finally {
            RequestContext.clear();
        }
    }
}
