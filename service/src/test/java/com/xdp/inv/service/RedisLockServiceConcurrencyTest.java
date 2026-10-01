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
import java.math.BigDecimal;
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
        lenient().when(redissonClient.getLock("shared-picking-source"))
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
        lenient().when(distributedLock.isHeldByCurrentThread())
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
    void twoManualLotReceiptsWaitAndAccumulateWithoutLostUpdate() throws Exception {
        String catalogKey = RedisLockService.LockKeyBuilder.lotCatalog(1L, 501L);
        String bindingKey = RedisLockService.LockKeyBuilder.lotBinding(1L, 501L, 100L, 200L, 300L, null);
        ReentrantLock catalogLock = new ReentrantLock();
        ReentrantLock bindingLock = new ReentrantLock();
        RLock catalogRedisLock = org.mockito.Mockito.mock(RLock.class);
        RLock bindingRedisLock = org.mockito.Mockito.mock(RLock.class);
        mockLock(catalogKey, catalogRedisLock, catalogLock);
        mockLock(bindingKey, bindingRedisLock, bindingLock);

        CountDownLatch firstRead = new CountDownLatch(1);
        CountDownLatch allowFirstCommit = new CountDownLatch(1);
        AtomicInteger activeApprovals = new AtomicInteger();
        AtomicInteger maximumConcurrentApprovals = new AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<BigDecimal> persistedQuantity =
                new java.util.concurrent.atomic.AtomicReference<>(BigDecimal.ZERO);
        List<String> keys = List.of(catalogKey, bindingKey);

        Future<BigDecimal> first = executor.submit(() -> lockService.executeMultiLock(keys, () -> {
            enterCriticalSection(activeApprovals, maximumConcurrentApprovals);
            BigDecimal current = persistedQuantity.get();
            firstRead.countDown();
            await(allowFirstCommit);
            BigDecimal next = current.add(new BigDecimal("60"));
            persistedQuantity.set(next);
            activeApprovals.decrementAndGet();
            return next;
        }, 0, 0));

        assertTrue(firstRead.await(2, TimeUnit.SECONDS));
        Future<BigDecimal> second = executor.submit(() -> lockService.executeMultiLock(keys, () -> {
            enterCriticalSection(activeApprovals, maximumConcurrentApprovals);
            BigDecimal next = persistedQuantity.get().add(new BigDecimal("40"));
            persistedQuantity.set(next);
            activeApprovals.decrementAndGet();
            return next;
        }, 0, 0));

        Thread.sleep(100);
        assertFalse(second.isDone(), "GR thứ hai phải chờ GR thứ nhất nhả catalog/binding lock");
        allowFirstCommit.countDown();

        assertEquals(new BigDecimal("60"), first.get(2, TimeUnit.SECONDS));
        assertEquals(new BigDecimal("100"), second.get(2, TimeUnit.SECONDS));
        assertEquals(new BigDecimal("100"), persistedQuantity.get());
        assertEquals(1, maximumConcurrentApprovals.get());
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

    @Test
    void buildsStableTenantScopedProductionOrderKey() {
        String first = RedisLockService.LockKeyBuilder.productionOrder(137L, 9001L);
        String same = RedisLockService.LockKeyBuilder.productionOrder(137L, 9001L);
        String anotherCompany = RedisLockService.LockKeyBuilder.productionOrder(138L, 9001L);

        assertEquals("lock:company_id:137:production_order:9001", first);
        assertEquals(first, same);
        assertFalse(first.equals(anotherCompany));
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

    private void mockLock(String key, RLock redisLock, ReentrantLock localLock) throws InterruptedException {
        when(redissonClient.getLock(key)).thenReturn(redisLock);
        when(redisLock.tryLock(anyLong(), eq(TimeUnit.SECONDS))).thenAnswer(invocation ->
                localLock.tryLock(invocation.getArgument(0, Long.class), TimeUnit.SECONDS));
        when(redisLock.isHeldByCurrentThread()).thenAnswer(ignored -> localLock.isHeldByCurrentThread());
        doAnswer(ignored -> {
            localLock.unlock();
            return null;
        }).when(redisLock).unlock();
    }
}
