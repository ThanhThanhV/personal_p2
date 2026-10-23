package com.xdp.inv.service.workflow.inv_audit;

import com.xdp.inv.model.InvAudit;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.InvAuditRepo;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.workflow.sdk.service.WorkflowService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InvAuditWorkflowTransactionTest {
    @ParameterizedTest
    @ValueSource(strings = {"start", "cancel", "finish"})
    void workflowAuditMoTransactionTruocKhoaVaLogSauCommit(String operation) {
        ArrayList<String> events = new ArrayList<String>();
        AbstractPlatformTransactionManager manager = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected boolean isExistingTransaction(Object tx) {
                return TransactionSynchronizationManager.isActualTransactionActive();
            }

            @Override
            protected void doBegin(Object tx, TransactionDefinition definition) {
                events.add("begin");
            }

            @Override
            protected void doCommit(DefaultTransactionStatus status) {
                events.add("commit");
            }

            @Override
            protected void doRollback(DefaultTransactionStatus status) {
                events.add("rollback");
            }
        };
        InvAuditRepo headers = mock(InvAuditRepo.class);
        InvAuditDetailRepo details = mock(InvAuditDetailRepo.class);
        RedisLockService locks = mock(RedisLockService.class);
        WorkflowService externalWorkflow = mock(WorkflowService.class);
        InvAuditScopeValidator scope = mock(InvAuditScopeValidator.class);
        LogSyncDataService logs = mock(LogSyncDataService.class);
        RequestContext requestContext = RequestContext.of(137L, "tester");
        InvAudit header = InvAudit.builder().id(10L).companyId(137L).code("AUDIT-1").name("Audit")
                .status(operation.equals("start") ? 5 : 2).build();
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            events.add("lock");
            return null;
        }).when(locks).acquireTransactionLock(anyString());
        if (operation.equals("finish")) {
            when(headers.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(header));
            when(headers.saveAndFlush(header)).thenAnswer(call -> {
                events.add("write");
                return header;
            });
            doAnswer(call -> {
                events.add("log-start");
                call.<Runnable>getArgument(4).run();
                events.add("log-end");
                return null;
            }).when(logs).logProcessVoid(any(), any(), any(), any(), any(), anyBoolean());
        } else {
            when(headers.findByIdAndCompanyId(10L, 137L)).thenReturn(Optional.of(header));
            when(headers.save(header)).thenAnswer(call -> {
                events.add("write");
                return header;
            });
        }
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(TxConfiguration.class, InvAuditWorkflowService.class);
            context.registerBean(PlatformTransactionManager.class, () -> manager);
            context.registerBean(TransactionTemplate.class, () -> new TransactionTemplate(manager));
            context.registerBean(InvAuditRepo.class, () -> headers);
            context.registerBean(InvAuditDetailRepo.class, () -> details);
            context.registerBean(RedisLockService.class, () -> locks);
            context.registerBean(WorkflowService.class, () -> externalWorkflow);
            context.registerBean(InvAuditScopeValidator.class, () -> scope);
            context.registerBean(LogSyncDataService.class, () -> logs);
            context.refresh();
            InvAuditWorkflowService service = context.getBean(InvAuditWorkflowService.class);
            WorkflowRequest request = WorkflowRequest.builder().rootId(10L).build();
            switch (operation) {
                case "start" -> service.start(requestContext, 10L);
                case "cancel" -> service.cancel(requestContext, 4, request);
                default -> service.finish(requestContext, 1, request);
            }
            if (operation.equals("finish")) {
                assertThat(events).containsExactly("log-start", "begin", "lock", "write", "commit", "log-end");
                verify(details).updateWorkflowStatus(137L, 10L, 1, requestContext.getRequestTime(), "tester");
                verify(headers, times(1)).saveAndFlush(header);
            } else {
                assertThat(events).containsExactly("begin", "lock", "write", "commit");
                verify(headers, times(1)).save(header);
            }
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class TxConfiguration {
    }
}
