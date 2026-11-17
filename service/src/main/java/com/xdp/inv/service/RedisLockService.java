package com.xdp.inv.service;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RedisLockService {

    private final RedissonClient redissonClient;

    private static final long WAIT_TIME = 5;   // seconds
    private static final int ITEM_LOCK_MAX_ATTEMPTS = 3;
    private static final long ITEM_LOCK_WAIT_SECONDS = 2;
    private static final long ITEM_LOCK_RETRY_DELAY_MILLIS = 200;

    public static class LockKeyBuilder {
        public static String itemId(Long cid, Long itemId) {
            return String.format("lock:item:company:%d:id:%d", cid, itemId);
        }

        public static String itemCode(Long cid, String itemCode) {
            return String.format("lock:item:company:%d:code:%s", cid, itemCode);
        }

        public static String itemSite(Long cid, String itemCode, String siteCode) {
            return String.format("lock:company_id:%d:item_code:%s:site_code:%s",
                    cid, itemCode, siteCode);
        }

        public static String itemSite(Long cid, Long itemId, Long siteId) {
            return String.format("lock:company_id:%d:item_site:%d:%d", cid, itemId, siteId);
        }

        public static String itemWarehouse(Long cid, String itemCode, String siteCode, String warehouseCode) {
            return String.format("lock:company_id:%d:item_code:%s:site_code:%s:warehouse_code:%s",
                    cid, itemCode, siteCode, warehouseCode);
        }

        public static String itemWarehouse(
                Long cid,
                Long itemId,
                Long siteId,
                Long warehouseId,
                Long locationId
        ) {
            return String.format("lock:company_id:%d:item_warehouse:%d:%d:%d:%s",
                    cid, itemId, siteId, warehouseId, String.valueOf(locationId));
        }

        public static String lot(Long cid, String lotCode) {
            return String.format("lock:company_id:%d:lot_code:%s", cid, lotCode);
        }

        public static String lot(Long cid, Long lotId) {
            return String.format("lock:company_id:%d:lot_id:%d", cid, lotId);
        }

        public static String lotCatalog(Long cid, Long lotCatalogId) {
            return String.format("lock:company_id:%d:lot_catalog_id:%d", cid, lotCatalogId);
        }

        public static String lotBinding(Long cid, Long lotCatalogId, Long itemId,
                                        Long siteId, Long warehouseId, Long locationId) {
            return String.format("lock:company_id:%d:lot_binding:%d:%d:%d:%d:%s",
                    cid, lotCatalogId, itemId, siteId, warehouseId,
                    locationId == null ? "WAREHOUSE" : "LOCATION-" + locationId);
        }

        public static String invHeader(Long cid, Long headerId) {
            return String.format("lock:company_id:%d:inv_header_id:%d", cid, headerId);
        }

        /**
         * Khoa nghiep vu dung chung cho toan bo dieu chinh theo mot phieu kiem ke.
         */
        public static String audit(Long cid, Long auditId) {
            return String.format("lock:company_id:%d:inv_audit_id:%d", cid, auditId);
        }

        /**
         * Khoa nghiep vu dung chung cho GI-MATERIAL, GR-MATERIAL va GR-PROD.
         * Cac luong phai dung cung key de khong cung cap nhat mot lenh san xuat.
         */
        public static String productionOrder(Long cid, Long productionOrderId) {
            return String.format(
                    "lock:company_id:%d:production_order:%d",
                    cid,
                    productionOrderId
            );
        }

        /**
         * Khóa tuần tự toàn bộ thao tác sync/resync/rollback GR-PO của một tenant.
         */
        public static String grPoMigration(Long cid) {
            return String.format("lock:migration:gr-po:company:%d", cid);
        }

        public static String wmsTask(Long cid, Long taskId) {
            return String.format("lock:company_id:%d:wms_task:%d", cid, taskId);
        }

        public static String wmsTaskCode(Long cid, String taskCode) {
            return String.format("lock:company_id:%d:wms_task_code:%s", cid, taskCode);
        }

        public static String wmsRequest(Long cid, Long requestId) {
            return String.format("lock:company_id:%d:wms_request:%d", cid, requestId);
        }

        public static String wmsRequestCode(Long cid, String requestCode) {
            return String.format("lock:company_id:%d:wms_request_code:%s", cid, requestCode);
        }

        public static String wmsSourceLine(Long cid, String refType, Long refId) {
            return String.format("lock:company_id:%d:wms_source:%s:%d", cid, refType, refId);
        }

        public static String wmsSourceHeader(Long cid, String refType, String refCode) {
            return String.format("lock:company_id:%d:wms_source_header:%s:%s",
                    cid, refType, refCode);
        }

        public static String wmsPickingPool(
                Long cid,
                Long siteId,
                Long warehouseId,
                Long itemId
        ) {
            return String.format(
                    "lock:company_id:%d:wms_picking_pool:%d:%d:%d",
                    cid,
                    siteId,
                    warehouseId,
                    itemId
            );
        }

        public static String itemLocation(Long cid, Long siteId, Long warehouseId, Long locationId, Long itemId,
                                          Long lotId) {
            return String.format("lock:company_id:%d:item_location:%d:%d:%d:%d:%s",
                    cid, siteId, warehouseId, locationId, itemId, String.valueOf(lotId));
        }
    }

    /**
     * Khóa các writer của Item trên mọi pod và chỉ nhả sau khi transaction commit/rollback.
     * Watchdog của Redisson tự gia hạn; retry chỉ dành cho bước lấy khóa, không chạy lại nghiệp vụ.
     */
    public void acquireItemLocksUntilTransactionCompletion(List<String> keys) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Item lock requires an active transaction");
        }

        List<String> sortedKeys = keys.stream()
                .filter(key -> key != null && !key.isBlank())
                .distinct()
                .sorted()
                .toList();
        if (sortedKeys.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.item_validate_lock_key_required);
        }

        Exception lastError = null;
        for (int attempt = 1; attempt <= ITEM_LOCK_MAX_ATTEMPTS; attempt++) {
            List<RLock> acquired = new ArrayList<>();
            try {
                boolean complete = true;
                for (String key : sortedKeys) {
                    RLock lock = redissonClient.getLock(key);
                    // Không truyền leaseTime để watchdog giữ khóa đến khi transaction kết thúc.
                    if (!lock.tryLock(ITEM_LOCK_WAIT_SECONDS, TimeUnit.SECONDS)) {
                        complete = false;
                        break;
                    }
                    acquired.add(lock);
                }

                if (complete) {
                    registerTransactionUnlock(acquired);
                    return;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                releaseReverse(acquired);
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_validate_lock_interrupted);
            } catch (Exception error) {
                lastError = error;
                log.warn("Không thể lấy khóa Item, lần {}/{}, keys={}",
                        attempt, ITEM_LOCK_MAX_ATTEMPTS, sortedKeys, error);
            }

            releaseReverse(acquired);
            if (attempt < ITEM_LOCK_MAX_ATTEMPTS) {
                try {
                    Thread.sleep(ITEM_LOCK_RETRY_DELAY_MILLIS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.item_validate_lock_interrupted);
                }
            }
        }

        log.error("Không thể lấy khóa Item sau {} lần, keys={}",
                ITEM_LOCK_MAX_ATTEMPTS, sortedKeys, lastError);
        throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_lock_timeout);
    }

    private void registerTransactionUnlock(List<RLock> acquired) {
        List<RLock> locks = List.copyOf(acquired);
        try {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    releaseReverse(locks);
                }
            });
        } catch (RuntimeException error) {
            releaseReverse(locks);
            throw error;
        }
    }

    /** Worker nền nhường writer đang bận, không giữ một phần khóa trong lúc chờ. */
    public void tryItemLocksUntilTransactionCompletion(List<String> keys) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Item lock requires an active transaction");
        }
        List<String> sortedKeys = keys.stream().distinct().sorted().toList();
        List<RLock> acquired = new ArrayList<>();
        try {
            for (String key : sortedKeys) {
                RLock lock = redissonClient.getLock(key);
                if (!lock.tryLock()) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.item_validate_lock_timeout);
                }
                acquired.add(lock);
            }
        } catch (RuntimeException failure) {
            releaseReverse(acquired);
            throw failure;
        }
        registerTransactionUnlock(acquired);
    }

    private void releaseReverse(List<RLock> acquired) {
        List<RLock> reverse = new ArrayList<>(acquired);
        Collections.reverse(reverse);
        for (RLock lock : reverse) {
            try {
                if (lock.isHeldByCurrentThread()) {
                    lock.unlock();
                }
            } catch (Exception error) {
                log.error("Không thể nhả khóa Redis", error);
            }
        }
    }

    /**
     * Lấy tập khóa theo thứ tự cố định, watchdog tự gia hạn trong lúc xử lý.
     * Chỉ retry lỗi lấy khóa; nhả tập khóa đã lấy dở trước khi nghỉ rồi thử lại.
     * Action đã bắt đầu thì lỗi phải truyền nguyên về caller, không chạy nghiệp vụ lần hai.
     * Nếu action tham gia transaction ngoài, khóa được giao cho afterCompletion để tránh nhả trước commit.
     */
    public <T> T executeMultiLock(
            List<String> keys,
            Supplier<T> action,
            int retryTimes,
            long waitMillis
    ) {

        List<String> sortedKeys = keys.stream().distinct().sorted().toList();
        for (int attempt = 0; ; attempt++) {
            List<RLock> locks = new ArrayList<>();
            boolean actionStarted = false;
            try {
                for (String key : sortedKeys) {
                    RLock lock = redissonClient.getLock(key);

                    // Không truyền leaseTime để Redisson watchdog tự gia hạn khóa khi
                    // transaction hợp lệ chạy lâu hơn ngưỡng mặc định.
                    boolean locked = lock.tryLock(WAIT_TIME, TimeUnit.SECONDS);

                    if (!locked) {
                        throw new BusinessException(
                                ApplicationConstants.ValidationCode.wms_lock_validate_invalid_key, key);
                    }

                    locks.add(lock);
                }

                actionStarted = true;
                return action.get();
            } catch (InterruptedException interrupted) {
                // Thread bị hủy không được đổi thành một lần retry bình thường.
                Thread.currentThread().interrupt();
                throw new BusinessException(ApplicationConstants.ValidationCode.wms_lock_validate_invalid_retry);
            } catch (RuntimeException failure) {
                if (actionStarted) {
                    throw failure;
                }
                if (attempt >= retryTimes) {
                    log.error("MultiLock không lấy được khóa sau {} lần: {}", attempt + 1, sortedKeys, failure);
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.wms_lock_validate_invalid_key, keys);
                }
                log.warn("MultiLock thử lại lần {} / {}, keys={}", attempt + 1, retryTimes, sortedKeys);
            } finally {
                if (actionStarted && TransactionSynchronizationManager.isActualTransactionActive()
                        && TransactionSynchronizationManager.isSynchronizationActive()) {
                    registerTransactionUnlock(locks);
                } else {
                    releaseReverse(locks);
                }
            }
            // finally đã nhả các khóa lấy dở; không chặn request khác trong lúc backoff.
            try {
                Thread.sleep(waitMillis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new BusinessException(ApplicationConstants.ValidationCode.wms_lock_validate_invalid_retry);
            }
        }
    }

    /**
     * Giu khoa Redis den khi transaction hien tai ket thuc; khong khoa row/query DB.
     * Cac thao tac tao, workflow va cap nhat chi tiet kiem ke dung chung key nay.
     */
    public void acquireTransactionLock(String key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_lock_validate_invalid_key, key);
        }
        RLock lock = redissonClient.getLock(key);
        try {
            if (lock.isHeldByCurrentThread()) {
                return;
            }
            if (!lock.tryLock(WAIT_TIME, TimeUnit.SECONDS)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.wms_lock_validate_invalid_key, key);
            }
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (lock.isHeldByCurrentThread()) {
                        lock.unlock();
                    }
                }
            });
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_lock_validate_invalid_key, key);
        }
    }

    public <T> T execute(String key, Supplier<T> action) {
        RLock lock = redissonClient.getLock(key);

        boolean locked = false;
        try {
            // Watchdog giữ khóa khi action còn chạy, tránh node khác đi vào critical
            // section chỉ vì transaction vượt một lease time cố định.
            locked = lock.tryLock(WAIT_TIME, TimeUnit.SECONDS);

            if (!locked) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_lock_validate_invalid_key, key);
            }

            log.debug("LOCK ACQUIRED: {}", key);

            return action.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_lock_validate_invalid_retry);
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
                log.debug("---> LOCK RELEASED: {}", key);
            }
        }
    }

    public String buildKey(String... parts) {
        return "lock:" + String.join(":", parts);
    }

}
