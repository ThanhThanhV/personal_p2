package com.xdp.inv.service;

import com.xdp.lib.exceptions.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class RedisLockService {

    private final RedissonClient redissonClient;

    private static final long WAIT_TIME = 5;   // seconds
    private static final long LEASE_TIME = 30; // seconds

    public static class LockKeyBuilder {
        public static String itemSite(Long cid, Long itemId, Long siteId) {
            return String.format("lock:company_id:%d:item_id:%d:site_id:%d",
                    cid, itemId, siteId);
        }

        public static String itemWarehouse(Long cid, Long itemId, Long siteId, Long warehouseId) {
            return String.format("lock:company_id:%d:item_id:%d:site_id:%d:warehouse_id:%d",
                    cid, itemId, siteId, warehouseId);
        }

        public static String lot(Long cid, Long lotMasterId) {
            return String.format("lock:company_id:%d:lot_master_id:%d", cid, lotMasterId);
        }
    }

    public <T> T executeMultiLock(List<String> keys, Supplier<T> action) {
        // SORT de tranh deadlock
        List<String> sortedKeys = keys.stream()
                .sorted()
                .toList();

        List<RLock> locks = new ArrayList<>();

        try {
            // acquire all locks
            for (String key : sortedKeys) {
                RLock lock = redissonClient.getLock(key);
                boolean locked = lock.tryLock(WAIT_TIME, LEASE_TIME, TimeUnit.SECONDS);

                if (!locked) {
                    throw new BusinessException("---> Cannot acquire lock: " + key);
                }

                locks.add(lock);
            }

            return action.get();

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("Lock interrupted", e);

        } finally {
            // release reverse order
            Collections.reverse(locks);
            for (RLock lock : locks) {
                if (lock.isHeldByCurrentThread()) {
                    lock.unlock();
                }
            }
        }
    }

    public <T> T execute(String key, Supplier<T> action) {
        RLock lock = redissonClient.getLock(key);

        boolean locked = false;
        try {
            locked = lock.tryLock(WAIT_TIME, LEASE_TIME, TimeUnit.SECONDS);

            if (!locked) {
                throw new BusinessException("---> Cannot acquire lock: " + key);
            }

            log.debug("LOCK ACQUIRED: {}", key);

            return action.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("---> Lock interrupted: " + key, e);
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
                log.debug("---> LOCK RELEASED: {}", key);
            }
        }
    }

    public void executeVoid(String key, Runnable action) {
        execute(key, () -> {
            action.run();
            return null;
        });
    }

    public <T> T executeWithRetry(String key, Supplier<T> action, int retryTimes, long waitMillis) {
        int attempt = 0;

        while (true) {
            try {
                return execute(key, action);
            } catch (Exception e) {
                attempt++;

                if (attempt > retryTimes) {
                    log.error("LOCK FAILED after {} attempts: {}", retryTimes, key);
                    throw e;
                }

                log.warn("Retry lock {} - attempt {}", key, attempt);

                try {
                    Thread.sleep(waitMillis);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new BusinessException("Retry interrupted", ex);
                }
            }
        }
    }

    public boolean tryLock(String key) {
        RLock lock = redissonClient.getLock(key);
        return lock.tryLock();
    }

    public void unlock(String key) {
        RLock lock = redissonClient.getLock(key);
        if (lock.isHeldByCurrentThread()) {
            lock.unlock();
        }
    }

    public String buildKey(String... parts) {
        return "lock:" + String.join(":", parts);
    }

}
