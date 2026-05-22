package com.xdp.inv.job.service.core;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class JobLockService {

    RedissonClient redissonClient;

    public boolean runWithLock(
            String lockKey,
            long waitTimeSeconds,
            long leaseTimeSeconds,
            int retryAttempts,
            long retryDelayMs,
            Runnable runnable
    ) {
        int maxAttempts = Math.max(retryAttempts, 1);

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            boolean executed = tryRunOnce(
                    lockKey,
                    waitTimeSeconds,
                    leaseTimeSeconds,
                    runnable
            );

            if (executed) {
                return true;
            }

            if (attempt < maxAttempts) {
                log.info("---> [JobLock] Retry acquire lock key={}, attempt={}/{}",
                        lockKey,
                        attempt + 1,
                        maxAttempts);

                sleep(retryDelayMs);
            }
        }

        log.warn("---> [JobLock] Cannot acquire lock after {} attempts, key={}",
                maxAttempts,
                lockKey);

        return false;
    }

    private boolean tryRunOnce(
            String lockKey,
            long waitTimeSeconds,
            long leaseTimeSeconds,
            Runnable runnable
    ) {
        RLock lock = redissonClient.getLock(lockKey);
        boolean locked = false;

        try {
            locked = lock.tryLock(
                    waitTimeSeconds,
                    leaseTimeSeconds,
                    TimeUnit.SECONDS
            );

            if (!locked) {
                log.info("---> [JobLock] Locked by another instance, key={}", lockKey);
                return false;
            }

            runnable.run();
            return true;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("---> [JobLock] Interrupted while acquiring lock, key={}", lockKey);
            return false;

        } catch (Exception e) {
            log.error("---> [JobLock] Error while running locked task, key={}", lockKey, e);
            throw e;

        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private void sleep(long delayMs) {
        if (delayMs <= 0) {
            return;
        }

        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

}