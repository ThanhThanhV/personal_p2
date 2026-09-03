package com.xdp.inv.service;

import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
}
