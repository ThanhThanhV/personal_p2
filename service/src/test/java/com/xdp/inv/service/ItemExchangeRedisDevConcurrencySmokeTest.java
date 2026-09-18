package com.xdp.inv.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Smoke test opt-in tren Redis that: hai client tuong duong hai pod cung sua
 * mot cau hinh Item. Khoa phai song den afterCompletion cua transaction.
 */
@EnabledIfEnvironmentVariable(named = "ITEM_EXCHANGE_REDIS_AUDIT", matches = "true")
class ItemExchangeRedisDevConcurrencySmokeTest {

    @Test
    void itemWriterLockIsSharedAcrossClientsAndReleasedAfterTransaction() throws Exception {
        String address = required("ITEM_EXCHANGE_REDIS_ADDRESS");
        int database = Integer.parseInt(System.getenv().getOrDefault("ITEM_EXCHANGE_REDIS_DATABASE", "2"));
        RedissonClient firstClient = client(address, database);
        RedissonClient secondClient = client(address, database);
        String unique = "EXCHANGE-SMOKE-" + UUID.randomUUID();
        List<String> keys = List.of(
                RedisLockService.LockKeyBuilder.itemId(137L, Math.abs(System.nanoTime())),
                RedisLockService.LockKeyBuilder.itemCode(137L, unique));
        try {
            TransactionSynchronizationManager.setActualTransactionActive(true);
            TransactionSynchronizationManager.initSynchronization();
            new RedisLockService(firstClient).acquireItemLocksUntilTransactionCompletion(keys);

            assertThat(secondClient.getLock(keys.get(0)).tryLock(150, TimeUnit.MILLISECONDS)).isFalse();
            assertThat(secondClient.getLock(keys.get(1)).tryLock(150, TimeUnit.MILLISECONDS)).isFalse();

            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);

            var firstKey = secondClient.getLock(keys.get(0));
            var secondKey = secondClient.getLock(keys.get(1));
            assertThat(firstKey.tryLock(1, TimeUnit.SECONDS)).isTrue();
            assertThat(secondKey.tryLock(1, TimeUnit.SECONDS)).isTrue();
            secondKey.unlock();
            firstKey.unlock();
        } finally {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.getSynchronizations()
                        .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
                TransactionSynchronizationManager.clearSynchronization();
            }
            TransactionSynchronizationManager.setActualTransactionActive(false);
            firstClient.shutdown();
            secondClient.shutdown();
        }
    }

    private static RedissonClient client(String address, int database) {
        Config config = new Config();
        config.useSingleServer().setAddress(address).setDatabase(database);
        return Redisson.create(config);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing " + name);
        return value;
    }
}