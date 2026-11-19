package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.service.StockLimitService;
import com.xdp.inv.service.stock.HistoricalStockValidator;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.posting.InvHeaderPostingService;
import com.xdp.inv.service.header.execution.InvHeaderExecutionService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Chạy bộ lập khóa, workflow, guard PENDING và transaction thật trên hai thread.
 * Chỉ Redis/DB I/O được mô phỏng; chặn commit bằng latch để chứng minh request sau chưa vào calculation.
 */
class InvHeaderApprovalConcurrencyTest {
    @ParameterizedTest
    @CsvSource({"100,false,false", "101,false,false", "100,true,false", "101,false,true"})
    void coreChoHetCommitHoacRollbackMoiXuLyRequestSau(
            Long secondId, boolean firstCommitFails, boolean companyPricing) throws Exception {
        CountDownLatch committing = new CountDownLatch(1);
        CountDownLatch allowCommit = new CountDownLatch(1);
        CountDownLatch contended = new CountDownLatch(1);
        AtomicInteger calculations = new AtomicInteger();
        AtomicInteger commits = new AtomicInteger();
        AtomicInteger rollbacks = new AtomicInteger();
        Map<Long, Integer> statuses = new ConcurrentHashMap<>(Map.of(100L, 2, 101L, 2));
        Map<String, ReentrantLock> localLocks = new ConcurrentHashMap<>();
        RedissonClient redisson = mock(RedissonClient.class);
        when(redisson.getLock(anyString())).thenAnswer(call -> {
            ReentrantLock local = localLocks.computeIfAbsent(call.getArgument(0), key -> new ReentrantLock());
            RLock lock = mock(RLock.class);
            when(lock.tryLock(anyLong(), eq(TimeUnit.SECONDS))).thenAnswer(attempt -> {
                if (local.isLocked() && !local.isHeldByCurrentThread()) {
                    contended.countDown();
                }
                return local.tryLock(attempt.getArgument(0, Long.class), TimeUnit.SECONDS);
            });
            when(lock.isHeldByCurrentThread()).thenAnswer(ignored -> local.isHeldByCurrentThread());
            doAnswer(ignored -> {
                local.unlock();
                return null;
            }).when(lock).unlock();
            return lock;
        });
        AbstractPlatformTransactionManager manager = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {
            }

            @Override
            protected void doCommit(DefaultTransactionStatus transactionStatus) {
                if (commits.incrementAndGet() == 1) {
                    committing.countDown();
                    await(allowCommit);
                    if (firstCommitFails) {
                        throw new IllegalStateException("commit failed");
                    }
                }
            }

            @Override
            protected void doRollback(DefaultTransactionStatus transactionStatus) {
                rollbacks.incrementAndGet();
            }
        };
        manager.setRollbackOnCommitFailure(true);
        InvHeaderDocumentReader documents = mock(InvHeaderDocumentReader.class);
        when(documents.findById(any(), anyLong())).thenAnswer(call -> {
            Long id = call.getArgument(1);
            return InvHeader.builder().id(id).companyId(137L).transaction("GI").transType("GI-OTHER")
                    .requestSourceType("DIRECT").status(statuses.get(id)).build();
        });
        when(documents.findInvTransactions(any(), anyLong())).thenAnswer(call -> List.of(
                InvTransaction.builder().itemId(1L)
                        .siteId(companyPricing && Long.valueOf(101L).equals(call.getArgument(1)) ? 9L : 2L)
                        .warehouseId(3L).build()));
        WmsGiExecutionPolicyService policy = mock(WmsGiExecutionPolicyService.class);
        ObjectProvider<WmsGiExecutionPolicyService> policies = provider(policy);
        ConfigService configuration = mock(ConfigService.class);
        when(configuration.isCompany(any(RequestContext.class))).thenReturn(companyPricing);
        InvHeaderWorkflowLockService locks = new InvHeaderWorkflowLockService(documents,
                new RedisLockService(redisson), null, policies, null, configuration, null);
        InvHeaderCompletionValidator validator = mock(InvHeaderCompletionValidator.class);
        when(validator.validate(any(), eq(1), anyLong())).thenAnswer(call -> {
            Long id = call.getArgument(2);
            return InvHeaderDTO.builder().id(id).companyId(137L).transaction("GI")
                    .status(statuses.get(id)).requestSourceType("DIRECT").build();
        });
        InvHeaderPostingService posting = mock(InvHeaderPostingService.class);
        doAnswer(call -> {
            RequestContext context = call.getArgument(0);
            InvHeaderDTO header = call.getArgument(1);
            assertThat(RequestContext.current().getRequester()).isEqualTo(context.getRequester());
            calculations.incrementAndGet();
            // Mô phỏng trạng thái chỉ nhìn thấy sau commit, không cập nhật ngay trong handler mock.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    statuses.put(header.getId(), header.getStatus());
                }
            });
            return null;
        }).when(posting).post(any(), any(), eq(2));
        InvHeaderApprovalService approval = new InvHeaderApprovalService(documents,
                mock(InvHeaderExecutionService.class), posting, null, null, null, policies,
                mock(HistoricalStockValidator.class), mock(StockLimitService.class));
        InvHeaderWorkflowHandler workflow = new InvHeaderWorkflowHandler(locks, new TransactionTemplate(manager),
                null, null, validator, approval);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = executor.submit(() -> workflow.finish(RequestContext.of(137L, "first"), 1,
                    WorkflowRequest.builder().rootId(100L).build()));
            assertThat(committing.await(5, TimeUnit.SECONDS)).isTrue();
            Future<?> second = executor.submit(() -> workflow.finish(RequestContext.of(137L, "second"), 1,
                    WorkflowRequest.builder().rootId(secondId).build()));
            assertThat(contended.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(second.isDone()).isFalse();
            assertThat(calculations).hasValue(1);
            allowCommit.countDown();
            if (firstCommitFails) {
                assertThatThrownBy(() -> first.get(5, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                        .hasCauseInstanceOf(IllegalStateException.class);
            } else {
                first.get(5, TimeUnit.SECONDS);
            }
            if (secondId.equals(100L) && !firstCommitFails) {
                assertThatThrownBy(() -> second.get(5, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                        .hasCauseInstanceOf(BusinessException.class);
                assertThat(calculations).hasValue(1);
            } else {
                second.get(5, TimeUnit.SECONDS);
                assertThat(calculations).hasValue(2);
            }
            assertThat(statuses.get(secondId)).isEqualTo(1);
            assertThat(rollbacks).hasValue(secondId.equals(100L) ? 1 : 0);
            assertThat(localLocks.values()).allMatch(lock -> !lock.isLocked());
        } finally {
            allowCommit.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Không nhận được tín hiệu cho commit");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T bean) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(bean);
        return provider;
    }
}
