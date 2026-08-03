package com.xdp.inv.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisLockServiceConcurrencyTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RLock distributedLock;

    private ExecutorService executor;
    private RedisLockService lockService;
    private CountDownLatch secondLockAttempt;
    private AtomicInteger lockAttempts;

    @BeforeEach
    void setUp() throws InterruptedException {
        executor = Executors.newFixedThreadPool(2);
        lockService = new RedisLockService(redissonClient);
        secondLockAttempt = new CountDownLatch(1);
        lockAttempts = new AtomicInteger();

        ReentrantLock localLock = new ReentrantLock();
        when(redissonClient.getLock("shared-picking-source"))
                .thenReturn(distributedLock);
        lenient().when(distributedLock.tryLock(
                anyLong(),
                eq(TimeUnit.SECONDS)
        )).thenAnswer(invocation -> {
            if (lockAttempts.incrementAndGet() == 2) {
                secondLockAttempt.countDown();
            }

            return localLock.tryLock(
                    invocation.getArgument(0, Long.class),
                    TimeUnit.SECONDS
            );
        });
        when(distributedLock.isHeldByCurrentThread())
                .thenAnswer(ignored -> localLock.isHeldByCurrentThread());
        lenient().doAnswer(ignored -> {
            localLock.unlock();
            return null;
        }).when(distributedLock).unlock();
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    void samePickingSourceCannotExecuteTwoCriticalSectionsAtOnce() throws Exception {
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        AtomicInteger activeExecutions = new AtomicInteger();
        AtomicInteger maximumConcurrentExecutions = new AtomicInteger();

        Future<Integer> first = executor.submit(() -> lockService.executeMultiLock(
                List.of("shared-picking-source"),
                () -> {
                    enterCriticalSection(
                            activeExecutions,
                            maximumConcurrentExecutions
                    );
                    firstEntered.countDown();
                    await(releaseFirst);
                    activeExecutions.decrementAndGet();
                    return 1;
                },
                0,
                0
        ));

        assertTrue(firstEntered.await(2, TimeUnit.SECONDS));

        Future<Integer> second = executor.submit(() -> {
            secondStarted.countDown();

            return lockService.executeMultiLock(
                    List.of("shared-picking-source"),
                    () -> {
                        enterCriticalSection(
                                activeExecutions,
                                maximumConcurrentExecutions
                        );
                        activeExecutions.decrementAndGet();
                        return 2;
                    },
                    0,
                    0
            );
        });

        assertTrue(secondStarted.await(2, TimeUnit.SECONDS));
        assertTrue(secondLockAttempt.await(2, TimeUnit.SECONDS));
        assertFalse(second.isDone());

        releaseFirst.countDown();

        assertEquals(1, first.get(2, TimeUnit.SECONDS));
        assertEquals(2, second.get(2, TimeUnit.SECONDS));
        assertEquals(1, maximumConcurrentExecutions.get());
    }

    @Test
    void retriesOnlyLockAcquisitionAndRunsBusinessActionOnce() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        AtomicInteger actionRuns = new AtomicInteger();
        when(distributedLock.tryLock(anyLong(), eq(TimeUnit.SECONDS)))
                .thenAnswer(ignored -> attempts.incrementAndGet() >= 2);

        int result = lockService.executeMultiLock(
                List.of("shared-picking-source"),
                () -> {
                    actionRuns.incrementAndGet();
                    return 7;
                },
                2,
                1
        );

        assertEquals(7, result);
        assertEquals(2, attempts.get());
        assertEquals(1, actionRuns.get());
    }

    private void enterCriticalSection(
            AtomicInteger activeExecutions,
            AtomicInteger maximumConcurrentExecutions
    ) {
        int current = activeExecutions.incrementAndGet();
        maximumConcurrentExecutions.accumulateAndGet(current, Math::max);
    }

    private void await(CountDownLatch latch) {
        try {
            if (!latch.await(2, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timeout khi chờ test concurrency");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
