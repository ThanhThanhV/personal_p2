package com.xdp.inv.service.workflow.inv_audit;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.InvAuditRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.InvAuditService;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.support.AuditStorageValidator;
import com.xdp.workflow.sdk.service.WorkflowService;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Field;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

/**
 * Ghép workflow và validator thật; chỉ mock hạ tầng, không giữ private workflow trong facade.
 */
public final class InvAuditWorkflowTestFixture {
    private InvAuditWorkflowTestFixture() {
    }

    public static InvAuditWorkflowHandler wire(InvAuditService facade, Object owner) {
        InvAuditDetailRepo details = dependency(owner, InvAuditDetailRepo.class);
        AuditStorageValidator storage = dependency(owner, AuditStorageValidator.class);
        InvAuditScopeValidator scope = new InvAuditScopeValidator(details, dependency(owner, LotMasterRepo.class),
                dependency(owner, MdInventoryCatalog.class), storage);
        TransactionTemplate transactions = mock(TransactionTemplate.class);
        lenient().doAnswer(call -> {
            call.<Consumer<TransactionStatus>>getArgument(0).accept(null);
            return null;
        }).when(transactions).executeWithoutResult(any());
        LogSyncDataService logs = mock(LogSyncDataService.class);
        lenient().doAnswer(call -> {
            call.<Runnable>getArgument(4).run();
            return null;
        }).when(logs).logProcessVoid(any(), any(), any(), any(), any(), anyBoolean());
        InvAuditWorkflowHandler workflow = new InvAuditWorkflowHandler(dependency(owner, InvAuditRepo.class), details,
                dependency(owner, WorkflowService.class), dependency(owner, RedisLockService.class),
                transactions, logs, scope);
        ReflectionTestUtils.setField(facade, "auditWorkflowHandler", workflow);
        ReflectionTestUtils.setField(facade, "scopeValidator", scope);
        ReflectionTestUtils.setField(facade, "auditStorageValidator", storage);
        return workflow;
    }

    private static <T> T dependency(Object owner, Class<T> type) {
        for (Field field : owner.getClass().getDeclaredFields()) {
            if (field.getType().equals(type)) {
                Object value = ReflectionTestUtils.getField(owner, field.getName());
                if (value != null) {
                    return type.cast(value);
                }
            }
        }
        return mock(type);
    }
}
