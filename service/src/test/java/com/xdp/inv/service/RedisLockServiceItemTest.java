package com.xdp.inv.service;

import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RedisLockServiceItemTest {

    private final RedissonClient redissonClient = mock(RedissonClient.class);
    private final RedisLockService service = new RedisLockService(redissonClient);

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void keepsSortedLocksUntilTransactionCompletion() throws Exception {
        RLock codeLock = mock(RLock.class);
        RLock idLock = mock(RLock.class);
        when(redissonClient.getLock("lock:item:company:10:code:ITEM-01"))
                .thenReturn(codeLock);
        when(redissonClient.getLock("lock:item:company:10:id:100"))
                .thenReturn(idLock);
        when(codeLock.tryLock(2, TimeUnit.SECONDS)).thenReturn(true);
        when(idLock.tryLock(2, TimeUnit.SECONDS)).thenReturn(true);
        when(codeLock.isHeldByCurrentThread()).thenReturn(true);
        when(idLock.isHeldByCurrentThread()).thenReturn(true);

        service.acquireItemLocksUntilTransactionCompletion(List.of(
                "lock:item:company:10:id:100",
                "lock:item:company:10:code:ITEM-01",
                "lock:item:company:10:id:100"));

        verify(codeLock, never()).unlock();
        verify(idLock, never()).unlock();

        TransactionSynchronizationManager.getSynchronizations().forEach(sync ->
                sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));

        InOrder releaseOrder = inOrder(idLock, codeLock);
        releaseOrder.verify(idLock).unlock();
        releaseOrder.verify(codeLock).unlock();
    }

    @Test
    void retriesOnlyLockAcquisitionAndFailsAfterBoundedAttempts() throws Exception {
        RLock lock = mock(RLock.class);
        when(redissonClient.getLock("lock:item:company:10:id:100")).thenReturn(lock);
        when(lock.tryLock(2, TimeUnit.SECONDS)).thenReturn(false);

        assertThatThrownBy(() -> service.acquireItemLocksUntilTransactionCompletion(
                List.of("lock:item:company:10:id:100")))
                .isInstanceOf(BusinessException.class);

        verify(lock, times(3)).tryLock(2, TimeUnit.SECONDS);
        verify(lock, never()).unlock();
        verifyNoMoreInteractions(lock);
    }

    @Test
    void refusesToAcquireOutsideATransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);

        assertThatThrownBy(() -> service.acquireItemLocksUntilTransactionCompletion(
                List.of("lock:item:company:10:id:100")))
                .isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(redissonClient);
    }

    @ParameterizedTest
    @ValueSource(ints = {TransactionSynchronization.STATUS_COMMITTED, TransactionSynchronization.STATUS_ROLLED_BACK})
    void concurrentItemWritersWaitUntilFirstTransactionCompletes(int completionStatus) throws Exception {
        String key = RedisLockService.LockKeyBuilder.itemCode(137L, "TPS-01");
        ReentrantLock localLock = new ReentrantLock();
        RLock redisLock = mock(RLock.class);
        CountDownLatch firstAcquired = new CountDownLatch(1);
        CountDownLatch allowCompletion = new CountDownLatch(1);
        CountDownLatch secondAttempted = new CountDownLatch(1);
        CountDownLatch secondAcquired = new CountDownLatch(1);
        AtomicInteger attempts = new AtomicInteger();
        when(redissonClient.getLock(key)).thenReturn(redisLock);
        when(redisLock.tryLock(anyLong(), eq(TimeUnit.SECONDS))).thenAnswer(call -> {
            if (attempts.incrementAndGet() == 2) {
                secondAttempted.countDown();
            }
            return localLock.tryLock(call.getArgument(0, Long.class), TimeUnit.SECONDS);
        });
        when(redisLock.isHeldByCurrentThread()).thenAnswer(call -> localLock.isHeldByCurrentThread());
        doAnswer(call -> {
            localLock.unlock();
            return null;
        }).when(redisLock).unlock();

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                TransactionSynchronizationManager.initSynchronization();
                TransactionSynchronizationManager.setActualTransactionActive(true);
                try {
                    service.acquireItemLocksUntilTransactionCompletion(List.of(key));
                    firstAcquired.countDown();
                    assertThat(allowCompletion.await(5, TimeUnit.SECONDS)).isTrue();
                } finally {
                    TransactionSynchronizationManager.getSynchronizations().forEach(
                            callback -> callback.afterCompletion(completionStatus));
                    TransactionSynchronizationManager.clear();
                }
                return null;
            });
            try {
                assertThat(firstAcquired.await(5, TimeUnit.SECONDS)).isTrue();
                var second = executor.submit(() -> {
                    TransactionSynchronizationManager.initSynchronization();
                    TransactionSynchronizationManager.setActualTransactionActive(true);
                    try {
                        service.acquireItemLocksUntilTransactionCompletion(List.of(key));
                        secondAcquired.countDown();
                    } finally {
                        TransactionSynchronizationManager.getSynchronizations().forEach(
                                callback -> callback.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
                        TransactionSynchronizationManager.clear();
                    }
                    return null;
                });
                assertThat(secondAttempted.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(secondAcquired.getCount()).isEqualTo(1);
                allowCompletion.countDown();
                first.get(5, TimeUnit.SECONDS);
                second.get(5, TimeUnit.SECONDS);
                assertThat(secondAcquired.getCount()).isZero();
                assertThat(localLock.isLocked()).isFalse();
            } finally {
                allowCompletion.countDown();
            }
        }
    }
}
