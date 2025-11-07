package com.xdp.inv.cache;

import com.xdp.lib.dto.RequestContext;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RLock;
import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * BaseCacheService v2
 * - Multi-tenant cache theo companyId
 * - Cache theo ID / CODE / List / Map
 * - Có TTL + kiểm tra lastModified DB
 * - Có distributed lock (chống stampede)
 * - Có BloomFilter giảm cache-miss
 * - DB snapshot check interval tối ưu
 * - Theo dõi version, checkTime, lastModified
 */
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PROTECTED)
public abstract class BaseCacheServiceV2<ID, DTO> {

    final RedissonClient redissonClient;

    static final Logger log = LoggerFactory.getLogger(BaseCacheService.class);

    /**
     * TTL mặc định (giây)
     */
    static final long DEFAULT_TTL = 3600;

    /**
     * Lock timeout
     */
    static final long LOCK_WAIT_TIME = 10;
    static final long LOCK_LEASE_TIME = 30;

    /**
     * Thời gian giữa 2 lần kiểm DB lastModified
     */
    static final long DB_CHECK_INTERVAL_MS = 60_000;

    /**
     * Cache snapshot cho DB lastModified
     */
    final Map<String, Date> lastCheckTime = new ConcurrentHashMap<>();
    final Map<String, Date> lastModifiedSnapshot = new ConcurrentHashMap<>();

    static final ThreadLocal<SimpleDateFormat> DATE_TIME_FORMAT =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("yyyy-MM-dd HH:mm:ss"));

    // ======================================================
    // ================ ABSTRACT METHODS ====================
    // ======================================================

    protected abstract String getCacheName();

    protected Duration getTtl() {
        return Duration.ofMinutes(10);
    }

    protected abstract DTO getFromDbById(RequestContext context, ID id);

    protected abstract DTO getFromDbByCode(RequestContext context, String code);

    protected abstract List<DTO> getFromDbByIds(RequestContext context, List<ID> ids);

    protected abstract List<DTO> getFromDbByCodes(RequestContext context, List<String> codes);

    protected abstract Date getMaxLastModifiedInDb(RequestContext context);

    protected abstract Date getLastModified(DTO dto);

    protected abstract ID getId(DTO dto);

    protected abstract String getCode(DTO dto);

    // ======================================================
    // ================ TIỆN ÍCH DÙNG CHUNG =================
    // ======================================================

    private String key(RequestContext context, String suffix) {
        return getCacheName() + "::" + context.getCompanyId() + "::" + suffix;
    }

    protected String buildKey(String type, Object value) {
        return type + "::" + value;
    }

    protected RMapCache<String, CacheEntry<List<DTO>>> searchCache(RequestContext context) {
        return redissonClient.getMapCache(key(context, "SEARCH"));
    }

    protected String getMapName(RequestContext context) {
        return getCacheName() + "::" + context.getCompanyId();
    }

    /**
     * Chuẩn hóa Date về định dạng yyyy-MM-dd HH:mm:ss để tránh sai lệch mili-giây / timezone.
     */
    public static Date normalizeDate(Date date) {
        if (date == null) return null;
        try {
            String formatted = DATE_TIME_FORMAT.get().format(date);
            return DATE_TIME_FORMAT.get().parse(formatted);
        } catch (Exception e) {
            return date;
        }
    }

    // ======================================================
    // =============== LOCK TIỆN ÍCH DÙNG CHUNG =============
    // ======================================================

    /**
     * Hàm tiện ích chạy đoạn code có lock (phân tán)
     */
    protected <T> T withLock(String lockKey, Function<RLock, T> function) {
        RLock lock = redissonClient.getLock(lockKey);
        boolean locked = false;
        try {
            locked = lock.tryLock(LOCK_WAIT_TIME, LOCK_LEASE_TIME, TimeUnit.SECONDS);
            if (locked) {
                return function.apply(lock);
            } else {
                log.warn("Không thể acquire lock: {}", lockKey);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
        return null;
    }

    // ======================================================
    // ================ OUTDATED CHECK ======================
    // ======================================================

    /**
     * Kiểm tra entry có outdated so với DB snapshot.
     * Cơ chế:
     * - Nếu đã check DB trong vòng DB_CHECK_INTERVAL_MS thì dùng snapshot
     * - Ngược lại sẽ lấy getMaxLastModifiedInDb() (synchronized) và cập nhật snapshot
     */
    protected boolean isOutdated(RequestContext context, CacheEntry<?> entry) {
        if (entry == null) return true;
        String mapName = getMapName(context);
        Date now = new Date();
        Date lastChecked = lastCheckTime.getOrDefault(mapName, new Date(0));

        if ((now.getTime() - lastChecked.getTime()) < DB_CHECK_INTERVAL_MS) {
            Date snap = lastModifiedSnapshot.get(mapName);
            return snap != null && snap.after(entry.getLastModified());
        }

        synchronized (getClass()) {
            Date dbLast = getMaxLastModifiedInDb(context);
            lastModifiedSnapshot.put(mapName, dbLast);
            lastCheckTime.put(mapName, now);

            if (dbLast == null || entry.getLastModified() == null) return false;
            return normalizeDate(dbLast).after(normalizeDate(entry.getLastModified()));
        }
    }

    /**
     * Kiểm tra cache có lỗi thời không.
     * - Ưu tiên dùng snapshot trong 60s để tránh query DB liên tục.
     * - Chỉ query DB khi hết 60s kể từ lần kiểm tra cuối cùng.
     * - Cache chỉ bị coi là lỗi thời nếu DB có lastModified mới hơn.
     */
    public boolean isOutdated(RequestContext context, CacheEntry<?> entry, String key) {
        Date now = normalizeDate(new Date());

        // Nếu entry hoặc lastModified rỗng => không thể so sánh => coi như hợp lệ
        if (entry == null || entry.getLastModified() == null) return false;

        // Lấy thời điểm kiểm tra gần nhất, mặc định là rất xa nếu chưa có
        Date lastCheck = lastCheckTime.getOrDefault(key, new Date(0));
        long diffSeconds = (now.getTime() - lastCheck.getTime()) / 1000;

        // --- B1. Trong vòng 60 giây => dùng snapshot ---
        if (diffSeconds < 60) {
            Date dbLastKnown = lastModifiedSnapshot.get(key);
            if (dbLastKnown == null) return false;
            // Nếu snapshot DB mới hơn thời điểm cache => cache lỗi thời
            return dbLastKnown.after(entry.getLastModified());
        }

        // --- B2. Hết hạn 60s => query DB thật ---
        Date dbLast = normalizeDate(getMaxLastModifiedInDb(context));
        if (dbLast == null) {
            // Không có dữ liệu DB => cập nhật check time để tránh spam
            lastCheckTime.put(key, now);
            return false;
        }

        // Cập nhật snapshot và thời điểm check
        lastCheckTime.put(key, now);
        lastModifiedSnapshot.put(key, dbLast);

        // --- B3. So sánh DB và cache ---
        boolean outdated = dbLast.after(entry.getLastModified());

        // Nếu không outdated => cập nhật snapshot bằng entry để đồng bộ
        if (!outdated) {
            lastModifiedSnapshot.put(key, entry.getLastModified());
        }

        return outdated;
    }

    // ======================================================
    // ================ BLOOM FILTER ========================
    // ======================================================

    protected RBloomFilter<String> getBloomFilter(RequestContext context) {
        String bloomName = getCacheName() + "::BF::" + context.getCompanyId();
        RBloomFilter<String> bloom = redissonClient.getBloomFilter(bloomName);
        if (!bloom.isExists()) {
            // Init nếu chưa tồn tại: 1 triệu phần tử, false positive 0.01%
            bloom.tryInit(1_000_000L, 0.01);
        }
        return bloom;
    }

    protected void addToBloom(RequestContext context, DTO dto) {
        if (dto == null) return;
        RBloomFilter<String> bloom = getBloomFilter(context);
        bloom.add(buildKey("ID", getId(dto)));
        bloom.add(buildKey("CODE", getCode(dto)));
    }

    protected boolean mightExist(RequestContext context, String key) {
        return getBloomFilter(context).contains(key);
    }

    // ======================================================
    // ================ GET BY ID / CODE ====================
    // ======================================================

    public DTO getById(RequestContext context, ID id) {
        if (id == null) return null;
        String mapName = getMapName(context);
        String keyId = buildKey("ID", id);
        RMapCache<String, CacheEntry<DTO>> cache = redissonClient.getMapCache(mapName);

        CacheEntry<DTO> entry = cache.get(keyId);
        if (entry == null || isOutdated(context, entry)) {

            // ⚡ kiểm tra Bloom Filter trước khi hit DB
            if (!mightExist(context, keyId)) {
                return null; // chắc chắn không tồn tại
            }

            String lockKey = mapName + "::LOCK::" + keyId;
            DTO dto = withLock(lockKey, lock -> {
                CacheEntry<DTO> inside = cache.get(keyId);
                if (inside != null && !isOutdated(context, inside)) {
                    return inside.getData();
                }

                DTO fromDb = getFromDbById(context, id);
                if (fromDb != null) {
                    put(context, fromDb);
                }
                return fromDb;
            });
            return dto != null ? dto : (entry != null ? entry.getData() : null);
        }
        return entry.getData();
    }

    public DTO getByCode(RequestContext context, String code) {
        if (code == null) return null;
        String mapName = getMapName(context);
        String keyCode = buildKey("CODE", code);
        RMapCache<String, CacheEntry<DTO>> cache = redissonClient.getMapCache(mapName);

        CacheEntry<DTO> entry = cache.get(keyCode);
        if (entry == null || isOutdated(context, entry)) {

            if (!mightExist(context, keyCode)) {
                return null;
            }

            String lockKey = mapName + "::LOCK::" + keyCode;
            DTO dto = withLock(lockKey, lock -> {
                CacheEntry<DTO> inside = cache.get(keyCode);
                if (inside != null && !isOutdated(context, inside)) {
                    return inside.getData();
                }

                DTO fromDb = getFromDbByCode(context, code);
                if (fromDb != null) {
                    put(context, fromDb);
                }
                return fromDb;
            });
            return dto != null ? dto : (entry != null ? entry.getData() : null);
        }
        return entry.getData();
    }

    // ======================================================
    // ================ GET LIST & MAP ======================
    // ======================================================

    public List<DTO> getListByIds(RequestContext context, List<ID> ids) {
        if (ids == null || ids.isEmpty()) return Collections.emptyList();
        String mapName = getMapName(context);
        RMapCache<String, CacheEntry<DTO>> cache = redissonClient.getMapCache(mapName);

        List<DTO> result = new ArrayList<>();
        List<ID> missingIds = new ArrayList<>();

        for (ID id : ids) {
            String keyId = buildKey("ID", id);
            CacheEntry<DTO> entry = cache.get(keyId);
            if (entry != null && !isOutdated(context, entry)) {
                result.add(entry.getData());
            } else if (mightExist(context, keyId)) {
                missingIds.add(id);
            }
        }

        if (!missingIds.isEmpty()) {
            List<DTO> dbData = getFromDbByIds(context, missingIds);
            dbData.forEach(dto -> put(context, dto));
            result.addAll(dbData);
        }

        return result;
    }

    public List<DTO> getListByCodes(RequestContext context, List<String> codes) {
        if (codes == null || codes.isEmpty()) return Collections.emptyList();
        String mapName = getMapName(context);
        RMapCache<String, CacheEntry<DTO>> cache = redissonClient.getMapCache(mapName);

        List<DTO> result = new ArrayList<>();
        List<String> missing = new ArrayList<>();

        for (String code : codes) {
            String keyCode = buildKey("CODE", code);
            CacheEntry<DTO> entry = cache.get(keyCode);
            if (entry != null && !isOutdated(context, entry)) {
                result.add(entry.getData());
            } else if (mightExist(context, keyCode)) {
                missing.add(code);
            }
        }

        if (!missing.isEmpty()) {
            List<DTO> dbData = getFromDbByCodes(context, missing);
            dbData.forEach(dto -> put(context, dto));
            result.addAll(dbData);
        }

        return result;
    }

    public Map<ID, DTO> getMapByIds(RequestContext context, List<ID> ids) {
        return getListByIds(context, ids)
                .stream()
                .collect(Collectors.toMap(this::getId, Function.identity(), (a, b) -> a));
    }

    public Map<String, DTO> getMapByCodes(RequestContext context, List<String> codes) {
        return getListByCodes(context, codes)
                .stream()
                .collect(Collectors.toMap(this::getCode, Function.identity(), (a, b) -> a));
    }

    // ======================================================
    // ================ PUT / EVICT / CLEAR =================
    // ======================================================

    public void put(RequestContext context, DTO dto) {
        if (dto == null) return;
        String mapName = getMapName(context);
        RMapCache<String, CacheEntry<DTO>> cache = redissonClient.getMapCache(mapName);

        CacheEntry<DTO> entry = new CacheEntry<>(dto, getLastModified(dto));
        cache.put(buildKey("ID", getId(dto)), entry, DEFAULT_TTL, TimeUnit.SECONDS);
        cache.put(buildKey("CODE", getCode(dto)), entry, DEFAULT_TTL, TimeUnit.SECONDS);

        addToBloom(context, dto);
    }

    public void evictById(RequestContext context, ID id) {
        String mapName = getMapName(context);
        redissonClient.getMapCache(mapName).fastRemove(buildKey("ID", id));
    }

    public void clearAll(RequestContext context) {
        redissonClient.getKeys().deleteByPattern(getMapName(context) + "*");
        getBloomFilter(context).delete();
    }

    // ======================================================
    // ================ CLASS CACHE ENTRY ===================
    // ======================================================

    @Getter
    protected static class CacheEntry<T> {
        private final T data;
        private final Date lastModified;
        private final Date checkTime;
        private final long version;

        public CacheEntry(T data, Date lastModified) {
            this.data = data;
            this.lastModified = lastModified;
            this.checkTime = new Date();
            this.version = System.currentTimeMillis();
        }

    }

}
