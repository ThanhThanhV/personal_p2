package com.xdp.inv.job.service.core;

import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class JobLockServiceTest {

    @Test
    void usesWatchdogAndExecutesExactlyOnceWhenLockIsAcquired() throws Exception {
        RedissonClient redisson = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        when(redisson.getLock("job:partition-create")).thenReturn(lock);
        when(lock.tryLock(0, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        AtomicInteger executions = new AtomicInteger();

        boolean executed = new JobLockService(redisson).runWithLock(
                "job:partition-create", 0, 1, 0, executions::incrementAndGet);

        assertThat(executed).isTrue();
        assertThat(executions).hasValue(1);
        verify(lock).tryLock(0, TimeUnit.SECONDS);
        verify(lock).unlock();
        verify(lock, never()).tryLock(anyLong(), anyLong(), any(TimeUnit.class));
    }

    @Test
    void skipsExecutionWhenAnotherPodOwnsTheLock() throws Exception {
        RedissonClient redisson = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        when(redisson.getLock("job:partition-create")).thenReturn(lock);
        when(lock.tryLock(0, TimeUnit.SECONDS)).thenReturn(false);
        Runnable task = mock(Runnable.class);

        boolean executed = new JobLockService(redisson).runWithLock(
                "job:partition-create", 0, 1, 0, task);

        assertThat(executed).isFalse();
        verifyNoInteractions(task);
        verify(lock, never()).unlock();
    }
}
