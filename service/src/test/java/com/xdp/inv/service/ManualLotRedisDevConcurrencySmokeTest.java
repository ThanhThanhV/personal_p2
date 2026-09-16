package com.xdp.inv.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Smoke test opt-in với hai Redisson client thật, tương đương hai pod duyệt hai
 * GR cùng catalog/binding. Không truy cập database và không để lại lock sau test.
 */
@EnabledIfSystemProperty(named = "manual.lot.redis.address", matches = ".+")
class ManualLotRedisDevConcurrencySmokeTest {

    @Test
    void twoClientsSerializeManualLotReceipts() throws Exception {
        String address = System.getProperty("manual.lot.redis.address");
        int database = Integer.getInteger("manual.lot.redis.database", 2);
        RedissonClient firstClient = client(address, database);
        RedissonClient secondClient = client(address, database);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            RedisLockService firstService = new RedisLockService(firstClient);
            RedisLockService secondService = new RedisLockService(secondClient);
            long uniqueCatalog = System.nanoTime();
            List<String> keys = List.of(
                    RedisLockService.LockKeyBuilder.lotCatalog(1L, uniqueCatalog),
                    RedisLockService.LockKeyBuilder.lotBinding(
                            1L, uniqueCatalog, 100L, 200L, 300L));
            CountDownLatch firstEntered = new CountDownLatch(1);
            CountDownLatch releaseFirst = new CountDownLatch(1);
            AtomicReference<BigDecimal> quantity = new AtomicReference<>(BigDecimal.ZERO);
            AtomicInteger active = new AtomicInteger();
            AtomicInteger maximumActive = new AtomicInteger();

            Future<BigDecimal> first = executor.submit(() -> firstService.executeMultiLock(keys, () -> {
                maximumActive.accumulateAndGet(active.incrementAndGet(), Math::max);
                BigDecimal snapshot = quantity.get();
                firstEntered.countDown();
                await(releaseFirst);
                BigDecimal result = snapshot.add(new BigDecimal("60"));
                quantity.set(result);
                active.decrementAndGet();
                return result;
            }, 0, 0));
            assertTrue(firstEntered.await(5, TimeUnit.SECONDS));

            Future<BigDecimal> second = executor.submit(() -> secondService.executeMultiLock(keys, () -> {
                maximumActive.accumulateAndGet(active.incrementAndGet(), Math::max);
                BigDecimal result = quantity.get().add(new BigDecimal("40"));
                quantity.set(result);
                active.decrementAndGet();
                return result;
            }, 0, 0));
            Thread.sleep(200);
            assertFalse(second.isDone(), "Redisson client thứ hai phải chờ client thứ nhất");
            releaseFirst.countDown();

            assertEquals(new BigDecimal("60"), first.get(5, TimeUnit.SECONDS));
            assertEquals(new BigDecimal("100"), second.get(5, TimeUnit.SECONDS));
            assertEquals(new BigDecimal("100"), quantity.get());
            assertEquals(1, maximumActive.get());
        } finally {
            executor.shutdownNow();
            firstClient.shutdown();
            secondClient.shutdown();
        }
    }

    private static RedissonClient client(String address, int database) {
        Config config = new Config();
        config.useSingleServer().setAddress(address).setDatabase(database);
        return Redisson.create(config);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timeout khi giữ request GR thứ nhất");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
