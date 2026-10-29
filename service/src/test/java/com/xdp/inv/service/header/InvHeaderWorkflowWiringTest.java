package com.xdp.inv.service.header;

import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.InvAuditService;
import com.xdp.inv.repository.ConfigRepo;
import com.xdp.inv.service.header.execution.InvHeaderExecutionService;
import com.xdp.inv.service.header.posting.InvHeaderPostingService;
import com.xdp.inv.service.workflow.inv_header.*;
import com.xdp.inv.service.workflow.inv_header.InvHeaderApprovalService;
import com.xdp.inv.service.workflow.inv_audit.InvAuditWorkflowHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class InvHeaderWorkflowWiringTest {
    @Test
    void springTaoDuocCacBeanKhongVongPhuThuocVaPostingBatBuocCoTransaction() {
        Set<Class<?>> components = Set.of(InvHeaderService.class, InvAuditService.class,
                InvAuditWorkflowHandler.class, InvHeaderDocumentReader.class,
                InvHeaderWorkflowHandler.class, InvHeaderSubmissionService.class, InvHeaderSubmissionValidator.class,
                InvHeaderWorkflowSnapshotService.class, InvHeaderCancellationService.class,
                InvHeaderCompletionValidator.class, InvHeaderWorkflowResources.class,
                InvHeaderWorkflowLockService.class, InvHeaderApprovalService.class,
                InvHeaderPostingService.class, InvHeaderExecutionService.class);
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(TestTransactions.class);
            components.forEach(context::register);
            Set<Class<?>> external = new HashSet<>();
            for (Class<?> component : components) {
                for (Class<?> dependency : component.getConstructors()[0].getParameterTypes()) {
                    if (dependency != ObjectProvider.class && !components.contains(dependency)) {
                        external.add(dependency);
                    }
                }
            }
            external.forEach(type -> registerMock(context, type));
            // Chỉ phục vụ @PersistenceContext trên facade cũ; không có datasource/DB thật.
            context.registerBean(EntityManagerFactory.class, () -> mock(EntityManagerFactory.class));
            context.registerBean(ConfigRepo.class, () -> mock(ConfigRepo.class));
            context.refresh();
            assertThat(context.getBean(InvHeaderService.class)).isNotNull();
            // Cả hai handler cùng triển khai hợp đồng chung vẫn inject đúng facade, không chọn nhầm bean.
            assertThat(context.getBean(InvAuditService.class)).isNotNull();
            assertThat(context.getBean(InvAuditWorkflowHandler.class)).isNotNull();
            assertThat(context.getBean(InvHeaderApprovalService.class)).isNotNull();
            InvHeaderPostingService posting = context.getBean(InvHeaderPostingService.class);
            assertThatThrownBy(() -> posting.post(RequestContext.of(137L, "test"),
                    InvHeaderDTO.builder().id(10L).build(), 2))
                    .isInstanceOf(IllegalTransactionStateException.class);
            assertThatThrownBy(() -> context.getBean(InvHeaderSubmissionService.class)
                    .submit(RequestContext.of(137L, "test"), 10L))
                    .isInstanceOf(IllegalTransactionStateException.class);
            assertThatThrownBy(() -> context.getBean(InvHeaderCancellationService.class)
                    .cancel(RequestContext.of(137L, "test"), 4,
                            WorkflowRequest.builder().rootId(10L).build()))
                    .isInstanceOf(IllegalTransactionStateException.class);
        }
    }

    private static <T> void registerMock(AnnotationConfigApplicationContext context, Class<T> type) {
        // Mock chỉ thay I/O bên ngoài; không để Spring inject tiếp các field của service đã được mock.
        context.getBeanFactory().registerSingleton(type.getName(), mock(type));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class TestTransactions {
        @Bean
        PlatformTransactionManager transactionManager() {
            return new AbstractPlatformTransactionManager() {
                @Override
                protected Object doGetTransaction() {
                    return new Object();
                }

                @Override
                protected void doBegin(Object transaction, TransactionDefinition definition) {
                }

                @Override
                protected void doCommit(DefaultTransactionStatus status) {
                }

                @Override
                protected void doRollback(DefaultTransactionStatus status) {
                }
            };
        }
    }
}
