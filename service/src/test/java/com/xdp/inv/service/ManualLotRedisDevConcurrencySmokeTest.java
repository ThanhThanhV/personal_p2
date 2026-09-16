package com.xdp.inv.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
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
@EnabledIf("redisConfigured")
class ManualLotRedisDevConcurrencySmokeTest {

    @Test
    void twoClientsSerializeManualLotReceipts() throws Exception {
        String address = setting("manual.lot.redis.address", "MANUAL_LOT_REDIS_ADDRESS");
        int database = integerSetting(
                "manual.lot.redis.database", "MANUAL_LOT_REDIS_DATABASE", 2);
        long companyId = longSetting(
                "manual.lot.company-id", "MANUAL_LOT_COMPANY_ID", 137L);
        RedissonClient firstClient = client(address, database);
        RedissonClient secondClient = client(address, database);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            RedisLockService firstService = new RedisLockService(firstClient);
            RedisLockService secondService = new RedisLockService(secondClient);
            long uniqueCatalog = System.nanoTime();
            List<String> keys = List.of(
                    RedisLockService.LockKeyBuilder.lotCatalog(companyId, uniqueCatalog),
                    RedisLockService.LockKeyBuilder.lotBinding(
                            companyId, uniqueCatalog, 100L, 200L, 300L, null));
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

    static boolean redisConfigured() {
        String address = setting("manual.lot.redis.address", "MANUAL_LOT_REDIS_ADDRESS");
        return address != null && !address.isBlank();
    }

    private static String setting(String property, String environment) {
        String value = System.getProperty(property);
        return value != null && !value.isBlank() ? value : System.getenv(environment);
    }

    private static int integerSetting(String property, String environment, int defaultValue) {
        String value = setting(property, environment);
        return value == null || value.isBlank() ? defaultValue : Integer.parseInt(value);
    }

    private static long longSetting(String property, String environment, long defaultValue) {
        String value = setting(property, environment);
        return value == null || value.isBlank() ? defaultValue : Long.parseLong(value);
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
