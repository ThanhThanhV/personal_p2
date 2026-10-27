package com.xdp.inv.service.workflow;

import com.xdp.inv.model.InvAudit;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.InvAuditRepo;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.workflow.inv_audit.InvAuditScopeValidator;
import com.xdp.inv.service.workflow.inv_audit.InvAuditWorkflowHandler;
import com.xdp.inv.service.workflow.inv_header.InvHeaderCancellationService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderCompletionValidator;
import com.xdp.inv.service.workflow.inv_header.InvHeaderSubmissionService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowHandler;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService;
import com.xdp.inv.service.workflow.inv_header.InvHeaderWorkflowLockService.LockPlan;
import com.xdp.inv.service.workflow.inv_header.InvHeaderApprovalService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.workflow.sdk.service.WorkflowService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ResolvableType;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Gọi hợp đồng chung qua bean Spring thật, dùng transaction manager JDBC và RedisLockService thật.
 * <p>Chỉ Connection/Redis I/O và nghiệp vụ bên dưới được mô phỏng; kiểm commit/rollback, connection
 * gắn với thread, thời điểm nhả khóa và lỗi commit không phát callback/log thành công.
 * Đây là test lifecycle transaction, không thay cho kiểm chứng SQL/JPA trên PostgreSQL thật.</p>
 */
class WorkflowHandlerTransactionTest {
    @ParameterizedTest
    @CsvSource({
            "HEADER,start,success", "HEADER,start,business-failure", "HEADER,start,commit-failure",
            "HEADER,cancel,success", "HEADER,cancel,business-failure", "HEADER,cancel,commit-failure",
            "HEADER,finish,success", "HEADER,finish,business-failure", "HEADER,finish,commit-failure",
            "AUDIT,start,success", "AUDIT,start,business-failure", "AUDIT,start,commit-failure",
            "AUDIT,cancel,success", "AUDIT,cancel,business-failure", "AUDIT,cancel,commit-failure",
            "AUDIT,finish,success", "AUDIT,finish,business-failure", "AUDIT,finish,commit-failure",
            "AUDIT,updateAudit,success", "AUDIT,updateAudit,business-failure", "AUDIT,updateAudit,commit-failure"
    })
    void hopDongChungGiuDungTransactionVaKhoa(String document, String command, String outcome) throws Exception {
        boolean audit = document.equals("AUDIT");
        boolean logged = audit && command.equals("finish");
        List<String> events = new ArrayList<>();
        AtomicBoolean held = new AtomicBoolean();
        RequestContext context = RequestContext.of(137L, "approver");
        RequestContext.clear();
        RequestContext caller = RequestContext.current();
        Instant previousTime = Instant.parse("2026-10-20T00:00:00Z");
        caller.setCompanyId(999L);
        caller.setRequester("caller");
        caller.setRequestTime(previousTime);
        Runnable assertCallbackContext = () -> {
            if (command.equals("finish")) {
                assertThat(RequestContext.current().getCompanyId()).isEqualTo(context.getCompanyId());
                assertThat(RequestContext.current().getRequester()).isEqualTo(context.getRequester());
                assertThat(RequestContext.current().getRequestTime()).isEqualTo(context.getRequestTime());
            }
        };
        WorkflowRequest request = WorkflowRequest.builder().rootId(10L).build();
        IllegalStateException businessFailure = new IllegalStateException("business failed");
        SQLException commitFailure = new SQLException("commit failed");
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        doAnswer(call -> {
            if (!call.getArgument(0, Boolean.class)) {
                assertThat(held.get()).isEqualTo(!audit);
                events.add("begin");
            }
            return null;
        }).when(connection).setAutoCommit(anyBoolean());
        doAnswer(call -> {
            assertThat(held.get()).isTrue();
            assertCallbackContext.run();
            events.add("commit");
            if (outcome.equals("commit-failure")) {
                throw commitFailure;
            }
            return null;
        }).when(connection).commit();
        doAnswer(call -> {
            assertThat(held.get()).isTrue();
            assertCallbackContext.run();
            events.add("rollback");
            return null;
        }).when(connection).rollback();

        RedissonClient redisson = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        when(redisson.getLock(anyString())).thenReturn(lock);
        when(lock.isHeldByCurrentThread()).thenAnswer(call -> held.get());
        when(lock.tryLock(anyLong(), eq(TimeUnit.SECONDS))).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isEqualTo(audit);
            held.set(true);
            events.add("lock");
            return true;
        });
        doAnswer(call -> {
            assertThat(held.getAndSet(false)).isTrue();
            events.add("unlock");
            return null;
        }).when(lock).unlock();
        RedisLockService redisLocks = new RedisLockService(redisson);
        DataSourceTransactionManager manager = new DataSourceTransactionManager(dataSource);
        TransactionTemplate transactions = new TransactionTemplate(manager);

        InvHeaderWorkflowLockService headerLocks = mock(InvHeaderWorkflowLockService.class);
        InvHeaderSubmissionService submission = mock(InvHeaderSubmissionService.class);
        InvHeaderCancellationService cancellation = mock(InvHeaderCancellationService.class);
        InvHeaderCompletionValidator completion = mock(InvHeaderCompletionValidator.class);
        InvHeaderApprovalService approval = mock(InvHeaderApprovalService.class);
        InvHeader header = InvHeader.builder().id(10L).build();
        InvHeaderDTO dto = InvHeaderDTO.builder().id(10L).build();
        LockPlan plan = new LockPlan(10L, List.of("header-lock"), false, false);
        when(headerLocks.planStart(context, 10L)).thenReturn(plan);
        when(headerLocks.planCancel(context, 10L)).thenReturn(plan);
        when(headerLocks.plan(context, ApplicationConstants.STATUS_APPROVED, 10L)).thenReturn(plan);
        when(headerLocks.execute(eq(plan), any())).thenAnswer(call ->
                redisLocks.executeMultiLock(plan.keys(), call.<Supplier<?>>getArgument(1), 0, 0));
        when(completion.validate(context, ApplicationConstants.STATUS_APPROVED, 10L)).thenReturn(dto);

        InvAuditRepo auditHeaders = mock(InvAuditRepo.class);
        InvAuditDetailRepo auditDetails = mock(InvAuditDetailRepo.class);
        InvAuditScopeValidator auditScope = mock(InvAuditScopeValidator.class);
        InvAudit auditHeader = InvAudit.builder().id(10L).companyId(137L).code("AUDIT-1").name("Kiểm kê")
                .status(command.equals("start") ? ApplicationConstants.STATUS_NEW : ApplicationConstants.STATUS_PENDING)
                .build();
        when(auditHeaders.findByIdAndCompanyId(10L, 137L)).thenReturn(Optional.of(auditHeader));
        when(auditHeaders.findByCompanyIdAndId(137L, 10L)).thenReturn(Optional.of(auditHeader));

        Runnable write = () -> {
            assertThat(held.get()).isTrue();
            assertCallbackContext.run();
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            ConnectionHolder holder = (ConnectionHolder) TransactionSynchronizationManager.getResource(dataSource);
            assertThat(holder).isNotNull();
            assertThat(holder.getConnection()).isSameAs(connection);
            events.add("write");
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    assertThat(held.get()).isTrue();
                    assertCallbackContext.run();
                    events.add("afterCommit");
                }

                @Override
                public void afterCompletion(int status) {
                    assertCallbackContext.run();
                    events.add("completed:" + status);
                }
            });
            if (outcome.equals("business-failure")) {
                throw businessFailure;
            }
        };
        when(submission.submit(context, 10L)).thenAnswer(call -> {
            write.run();
            return header;
        });
        when(cancellation.cancel(context, ApplicationConstants.STATUS_CANCELLED, request)).thenAnswer(call -> {
            write.run();
            return header;
        });
        doAnswer(call -> {
            write.run();
            return null;
        }).when(approval).complete(context, ApplicationConstants.STATUS_APPROVED, dto);
        when(auditHeaders.save(auditHeader)).thenAnswer(call -> {
            write.run();
            return auditHeader;
        });
        when(auditHeaders.saveAndFlush(auditHeader)).thenAnswer(call -> {
            // Chạy callback audit thật của superclass như lúc JPA flush, không chỉ kiểm DTO truyền vào repo.
            ReflectionTestUtils.invokeMethod(auditHeader, "updateDate");
            assertThat(auditHeader.getUpdateBy()).isEqualTo(context.getRequester());
            assertThat(auditHeader.getModifiedDate()).isEqualTo(context.getRequestTime());
            write.run();
            return auditHeader;
        });
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            events.add("details");
            return null;
        }).when(auditDetails).updateWorkflowStatus(eq(137L), eq(10L), any(), any(), any());
        LogSyncDataService logs = mock(LogSyncDataService.class);
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertCallbackContext.run();
            events.add("log-start");
            try {
                call.<Runnable>getArgument(4).run();
                events.add("log-success");
            } catch (RuntimeException failure) {
                events.add("log-error");
                throw failure;
            } finally {
                assertCallbackContext.run();
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                assertThat(held.get()).isFalse();
            }
            return null;
        }).when(logs).logProcessVoid(any(), any(), any(), any(), any(), anyBoolean());

        try (AnnotationConfigApplicationContext beans = new AnnotationConfigApplicationContext()) {
            beans.register(Transactions.class);
            beans.registerBean(DataSourceTransactionManager.class, () -> manager);
            beans.registerBean(InvHeaderWorkflowHandler.class, () -> new InvHeaderWorkflowHandler(headerLocks,
                    transactions, submission, cancellation, completion, approval));
            beans.registerBean(InvAuditWorkflowHandler.class, () -> new InvAuditWorkflowHandler(auditHeaders,
                    auditDetails, mock(WorkflowService.class), redisLocks, transactions, logs, auditScope));
            beans.refresh();
            // Hai implementation cùng tồn tại; generic phải phân biệt đúng bean, không dùng raw type/cast entity.
            WorkflowHandler<InvHeader> headerHandler = beans.<WorkflowHandler<InvHeader>>getBeanProvider(
                    ResolvableType.forClassWithGenerics(WorkflowHandler.class, InvHeader.class)).getObject();
            WorkflowHandler<InvAudit> auditHandler = beans.<WorkflowHandler<InvAudit>>getBeanProvider(
                    ResolvableType.forClassWithGenerics(WorkflowHandler.class, InvAudit.class)).getObject();
            Runnable action = () -> {
                if (command.equals("updateAudit")) {
                    beans.getBean(InvAuditWorkflowHandler.class).updateAudit(context, true, request);
                    return;
                }
                WorkflowHandler<?> handler = audit ? auditHandler : headerHandler;
                switch (command) {
                    case "start" -> assertThat(handler.start(context, 10L)).isSameAs(audit ? auditHeader : header);
                    case "cancel" -> assertThat(handler.cancel(context, ApplicationConstants.STATUS_CANCELLED, request))
                            .isSameAs(audit ? auditHeader : header);
                    default -> handler.finish(context, ApplicationConstants.STATUS_APPROVED, request);
                }
            };
            if (outcome.equals("success")) {
                assertThatCode(action::run).doesNotThrowAnyException();
                verify(connection, times(1)).commit();
                verify(connection, never()).rollback();
                assertThat(events).contains("afterCommit", "completed:" + TransactionSynchronization.STATUS_COMMITTED);
            } else if (outcome.equals("business-failure")) {
                assertThatThrownBy(action::run).isSameAs(businessFailure);
                verify(connection, times(1)).rollback();
                verify(connection, never()).commit();
                assertThat(events).contains("completed:" + TransactionSynchronization.STATUS_ROLLED_BACK);
                assertThat(events).doesNotContain("afterCommit");
            } else {
                // Driver báo lỗi commit có thể không xác định được kết quả DB: trả lỗi, không phát thành công.
                assertThatThrownBy(action::run).isInstanceOf(TransactionSystemException.class).hasCause(commitFailure);
                verify(connection, times(1)).commit();
                assertThat(events).contains("completed:" + TransactionSynchronization.STATUS_UNKNOWN);
                assertThat(events).doesNotContain("afterCommit");
            }
            assertThat(events.stream().filter("write"::equals).count()).isEqualTo(1);
            assertThat(events.indexOf("lock") < events.indexOf("begin")).isEqualTo(!audit);
            assertThat(events.indexOf("unlock")).isGreaterThan(events.indexOf(
                    outcome.equals("business-failure") ? "rollback" : "commit"));
            if (logged) {
                assertThat(events.indexOf("details")).isLessThan(events.indexOf("write"));
                assertThat(events.getLast()).isEqualTo(outcome.equals("success") ? "log-success" : "log-error");
                verify(auditDetails, times(1)).updateWorkflowStatus(137L, 10L, ApplicationConstants.STATUS_APPROVED,
                        context.getRequestTime(), context.getRequester());
                verify(auditHeaders, times(1)).saveAndFlush(auditHeader);
                verify(auditHeaders, never()).save(any());
            }
            verify(lock, times(1)).unlock();
            verify(connection, times(1)).close();
            assertThat(held.get()).isFalse();
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(TransactionSynchronizationManager.hasResource(dataSource)).isFalse();
            assertThat(caller.getCompanyId()).isEqualTo(999L);
            assertThat(caller.getRequester()).isEqualTo("caller");
            assertThat(caller.getRequestTime()).isEqualTo(previousTime);
        } finally {
            RequestContext.clear();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class Transactions {
    }
}
