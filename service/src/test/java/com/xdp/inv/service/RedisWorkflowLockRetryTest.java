package com.xdp.inv.service;

import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Kiểm tra retry chỉ lấy khóa, không lặp nghiệp vụ và không nhả khóa trước transaction ngoài.
 */
class RedisWorkflowLockRetryTest {
    private final RedissonClient redisson = mock(RedissonClient.class);
    private final RLock first = mock(RLock.class);
    private final RLock second = mock(RLock.class);
    private final RedisLockService service = new RedisLockService(redisson);

    @AfterEach
    void clearThreadState() {
        Thread.interrupted();
        TransactionSynchronizationManager.clear();
    }

    @Test
    void thuLaiPhaiNhaKhoaLayDoVaLoaiTrungSapThuTuTruocKhiChayMotLan() throws Exception {
        prepare();
        when(second.tryLock(5, TimeUnit.SECONDS)).thenReturn(false, true);
        AtomicInteger actions = new AtomicInteger();
        assertThat(service.executeMultiLock(List.of("b", "a", "a"), actions::incrementAndGet, 2, 0))
                .isEqualTo(1);
        InOrder sequence = inOrder(first, second);
        sequence.verify(first).tryLock(5, TimeUnit.SECONDS);
        sequence.verify(second).tryLock(5, TimeUnit.SECONDS);
        sequence.verify(first).isHeldByCurrentThread();
        sequence.verify(first).unlock();
        sequence.verify(first).tryLock(5, TimeUnit.SECONDS);
        sequence.verify(second).tryLock(5, TimeUnit.SECONDS);
        sequence.verify(second).isHeldByCurrentThread();
        sequence.verify(second).unlock();
        sequence.verify(first).isHeldByCurrentThread();
        sequence.verify(first).unlock();
        assertThat(actions).hasValue(1);
    }

    @Test
    void hetBaLanLayKhoaPhaiBaoLoiVaKhongChayNghiepVu() throws Exception {
        prepare();
        when(second.tryLock(5, TimeUnit.SECONDS)).thenReturn(false);
        AtomicInteger actions = new AtomicInteger();
        assertThatThrownBy(() -> service.executeMultiLock(List.of("a", "b"), actions::incrementAndGet, 2, 0))
                .isInstanceOf(BusinessException.class);
        assertThat(actions).hasValue(0);
        verify(first, times(3)).unlock();
        verify(second, times(3)).tryLock(5, TimeUnit.SECONDS);
    }

    @Test
    void loiNghiepVuPhaiTruyenNguyenKhongRetry() throws Exception {
        prepare();
        IllegalStateException failure = new IllegalStateException("calculation failed");
        AtomicInteger actions = new AtomicInteger();
        assertThatThrownBy(() -> service.executeMultiLock(List.of("a"), () -> {
            actions.incrementAndGet();
            throw failure;
        }, 2, 0)).isSameAs(failure);
        assertThat(actions).hasValue(1);
        verify(first, times(1)).tryLock(5, TimeUnit.SECONDS);
        verify(first).unlock();
    }

    @Test
    void biNgatKhiChoKhoaPhaiDungNgayVaNhaKhoaDaLay() throws Exception {
        prepare();
        when(second.tryLock(5, TimeUnit.SECONDS)).thenThrow(new InterruptedException("cancel"));
        AtomicInteger actions = new AtomicInteger();
        assertThatThrownBy(() -> service.executeMultiLock(List.of("a", "b"), actions::incrementAndGet, 2, 0))
                .isInstanceOf(BusinessException.class);
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        assertThat(actions).hasValue(0);
        verify(first).unlock();
        verify(second, times(1)).tryLock(5, TimeUnit.SECONDS);
    }

    @ParameterizedTest
    @ValueSource(ints = {TransactionSynchronization.STATUS_COMMITTED, TransactionSynchronization.STATUS_ROLLED_BACK})
    void transactionNgoaiSoHuuKhoaDenAfterCompletion(int outcome) throws Exception {
        prepare();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        assertThat(service.executeMultiLock(List.of("a"), () -> "done", 2, 0)).isEqualTo("done");
        verify(first, never()).unlock();
        List<TransactionSynchronization> callbacks = TransactionSynchronizationManager.getSynchronizations();
        assertThat(callbacks).hasSize(1);
        callbacks.forEach(callback -> callback.afterCompletion(outcome));
        verify(first).unlock();
    }

    @Test
    void transactionNgoaiLoiActionVanGiuKhoaDenRollback() throws Exception {
        prepare();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
        IllegalStateException failure = new IllegalStateException("rollback");
        assertThatThrownBy(() -> service.executeMultiLock(List.of("a"), () -> {
            throw failure;
        }, 2, 0)).isSameAs(failure);
        verify(first, never()).unlock();
        TransactionSynchronizationManager.getSynchronizations().forEach(callback ->
                callback.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        verify(first).unlock();
    }

    @Test
    void phaiNhaKhoaTruocBackoffVaDungNeuBiNgatLucNghi() throws Exception {
        prepare();
        when(second.tryLock(5, TimeUnit.SECONDS)).thenReturn(false);
        doAnswer(ignored -> {
            Thread.currentThread().interrupt();
            return null;
        }).when(first).unlock();
        AtomicInteger actions = new AtomicInteger();
        assertThatThrownBy(() -> service.executeMultiLock(List.of("a", "b"), actions::incrementAndGet, 2, 100))
                .isInstanceOf(BusinessException.class);
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        assertThat(actions).hasValue(0);
        verify(first, times(1)).unlock();
        verify(second, times(1)).tryLock(5, TimeUnit.SECONDS);
    }

    private void prepare() throws InterruptedException {
        when(redisson.getLock("a")).thenReturn(first);
        when(redisson.getLock("b")).thenReturn(second);
        when(first.tryLock(5, TimeUnit.SECONDS)).thenReturn(true);
        when(second.tryLock(5, TimeUnit.SECONDS)).thenReturn(true);
        when(first.isHeldByCurrentThread()).thenReturn(true);
        when(second.isHeldByCurrentThread()).thenReturn(true);
    }
}
