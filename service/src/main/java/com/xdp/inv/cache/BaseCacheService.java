package com.xdp.inv.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.RequestContext;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RMapCache;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.text.SimpleDateFormat;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * BaseCacheService
 * <p>
 * Cache theo ID, PAYLOAD (tìm kiếm)
 * Có TTL, Bloom Filter, Pub/Sub đồng bộ giữa các instance
 * Theo dõi lastModified / version để phát hiện thay đổi
 * Giảm truy vấn DB bằng snapshot cache lastModified
 * Selective invalidation: chỉ xoá cache khi bản ghi cụ thể thay đổi
 * Mở rộng linh hoạt, có thể kế thừa cho mọi Entity có ID / companyId
 * Sẵn sàng chạy trên hệ thống lớn (ERP, Finance, Multi-Tenant)
 */
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public abstract class BaseCacheService<T, ID> {

    final RedissonClient redissonClient;

    final ObjectMapper objectMapper = new ObjectMapper();

    // Snapshot để giảm truy vấn DB lặp lại
    final Map<String, Date> lastCheckTime = new ConcurrentHashMap<>();
    final Map<String, Date> lastModifiedSnapshot = new ConcurrentHashMap<>();

    static final ThreadLocal<SimpleDateFormat> DATE_TIME_FORMAT =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("yyyy-MM-dd HH:mm:ss"));

    // ======================================================
    // ================ CẤU HÌNH TRỪU TƯỢNG =================
    // ======================================================

    protected abstract String getCacheName();

    protected Duration getTtl() {
        return Duration.ofMinutes(10);
    }

    protected abstract List<T> loadFromDbByIds(RequestContext context, Set<ID> ids);

    protected abstract List<T> loadFromDbByCodes(RequestContext context, Set<String> codes);

    protected abstract ID getId(T item);

    protected abstract String getCode(T item);

    protected abstract Long getVersion(T item);

    protected abstract Date getLastModified(T item);

    /**
     * Lấy mốc thời gian mới nhất trong DB để phát hiện thay đổi
     */
    protected abstract Date getMaxLastModifiedDateInDB(RequestContext context);

    // ======================================================
    // ================ CẤU TRÚC DỮ LIỆU CACHE ==============
    // ======================================================

    @Getter
    protected static class CacheEntry<T> {
        private final T data;
        private final Long version;
        private final Date lastModified;
        private final Date cacheTime;

        public CacheEntry(T data, Long version, Date lastModified) {
            this.data = data;
            this.version = version;
            this.lastModified = normalizeDate(lastModified);
            this.cacheTime = normalizeDate(new Date());
        }
    }

    // ======================================================
    // ================ REDIS STRUCTURE ======================
    // ======================================================

    private String key(RequestContext context, String suffix) {
        return getCacheName() + "::" + context.getCompanyId() + "::" + suffix;
    }

    protected RMapCache<ID, CacheEntry<T>> entityCache(RequestContext context) {
        return redissonClient.getMapCache(key(context, "ENTITY"));
    }

    protected RMapCache<String, ID> codeToIdCache(RequestContext context) {
        return redissonClient.getMapCache(key(context, "CODE_TO_ID"));
    }

    protected RMapCache<String, CacheEntry<List<T>>> searchCache(RequestContext context) {
        return redissonClient.getMapCache(key(context, "SEARCH"));
    }

    protected RBloomFilter<String> bloom(RequestContext context) {
        String bloomName = key(context, "BLOOM");
        RBloomFilter<String> bloom = redissonClient.getBloomFilter(bloomName);
        if (!bloom.isExists()) bloom.tryInit(1_000_000, 0.0001);
        return bloom;
    }

    // ======================================================
    // ================ GET BY ID ===========================
    // ======================================================

    public T getById(RequestContext context, ID id) {
        if (id == null) return null;
        RMapCache<ID, CacheEntry<T>> map = entityCache(context);
        CacheEntry<T> entry = map.get(id);

        if (entry != null && !isOutdated(context, entry)) {
            return entry.getData();
        }

        List<T> dbItems = loadFromDbByIds(context, Set.of(id));
        if (dbItems.isEmpty()) return null;
        T data = dbItems.getFirst();
        put(context, data);
        return data;
    }

    // ======================================================
    // ================ GET BY CODE =========================
    // ======================================================

    public T getByCode(RequestContext context, String code) {
        if (code == null) return null;
        RMapCache<String, ID> codeMap = codeToIdCache(context);
        ID id = codeMap.get(code);

        if (id != null) {
            T cached = getById(context, id);
            if (cached != null) return cached;
        }

        List<T> dbList = loadFromDbByCodes(context, Set.of(code));
        if (dbList.isEmpty()) return null;
        T data = dbList.getFirst();
        put(context, data);
        codeMap.put(code, getId(data), getTtl().toSeconds(), TimeUnit.SECONDS);
        return data;
    }

    // ======================================================
    // ================ GET BY IDS / CODES ==================
    // ======================================================

    public Map<ID, T> getByIdsAsMap(RequestContext context, List<ID> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();

        RMapCache<ID, CacheEntry<T>> map = entityCache(context);
        Map<ID, CacheEntry<T>> cached = map.getAll(new HashSet<>(ids));

        Set<ID> missing = ids.stream()
                .filter(id -> !cached.containsKey(id) || isOutdated(context, cached.get(id)))
                .collect(Collectors.toSet());

        if (!missing.isEmpty()) {
            List<T> dbData = loadFromDbByIds(context, missing);
            dbData.forEach(i -> put(context, i));
            cached.putAll(dbData.stream().collect(Collectors.toMap(this::getId,
                    i -> new CacheEntry<>(i, getVersion(i), getLastModified(i)))));
        }

        return cached.values().stream()
                .map(CacheEntry::getData)
                .collect(Collectors.toMap(this::getId, Function.identity()));
    }

    public Map<String, T> getByCodesAsMap(RequestContext context, Set<String> codes) {
        if (codes == null || codes.isEmpty()) return Map.of();
        List<T> dbData = loadFromDbByCodes(context, codes);
        dbData.forEach(i -> put(context, i));
        return dbData.stream().collect(Collectors.toMap(this::getCode, Function.identity(), (a, b) -> a));
    }

    // ======================================================
    // ================ PUT / UPDATE ========================
    // ======================================================

    public void put(RequestContext context, T item) {
        entityCache(context).put(getId(item),
                new CacheEntry<>(item, getVersion(item), getLastModified(item)),
                getTtl().toSeconds(), TimeUnit.SECONDS);

        codeToIdCache(context).put(getCode(item), getId(item),
                getTtl().toSeconds(), TimeUnit.SECONDS);

        bloom(context).add(getId(item).toString());
        publishChange(context, getId(item));
    }

    public void putAll(RequestContext context, List<T> items) {
        if (items == null || items.isEmpty()) return;
        Map<ID, CacheEntry<T>> data = items.stream()
                .collect(Collectors.toMap(this::getId,
                        i -> new CacheEntry<>(i, getVersion(i), getLastModified(i))));
        entityCache(context).putAll(data);
        RBloomFilter<String> bf = bloom(context);
        items.forEach(i -> bf.add(getId(i).toString()));
        publishChange(context, null);
    }

    // ======================================================
    // ================ EVICT / CLEAR =======================
    // ======================================================

    public void evict(RequestContext context, ID id) {
        entityCache(context).fastRemove(id);
        publishChange(context, id);
    }

    public void evictAll(RequestContext context, Collection<ID> ids) {
        if (ids == null || ids.isEmpty()) return;
        entityCache(context).fastRemove((ID) ids.toArray());
        publishChange(context, null);
    }

    public void clear(RequestContext context) {
        entityCache(context).clear();
        codeToIdCache(context).clear();
        searchCache(context).clear();
        bloom(context).delete();
        publishChange(context, null);
    }

    // ======================================================
    // ================ HELPER ==============================
    // ======================================================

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
        Date dbLast = normalizeDate(getMaxLastModifiedDateInDB(context));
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

    /**
     * Overload mặc định dùng companyId làm key cache.
     */
    public boolean isOutdated(RequestContext context, CacheEntry<?> entry) {
        return isOutdated(context, entry, getCacheName() + context.getCompanyId());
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
    // ================ PUB/SUB ĐỒNG BỘ =====================
    // ======================================================

    private String getChannel(RequestContext context) {
        return "CACHE::SYNC::" + getCacheName() + "::" + context.getCompanyId();
    }

    protected void publishChange(RequestContext context, ID id) {
        RTopic topic = redissonClient.getTopic(getChannel(context));
        String message = (id == null) ? "UPDATED:ALL" : "UPDATED:" + id;
        topic.publish(message);
    }

    public void subscribeForSync(RequestContext context) {
        RTopic topic = redissonClient.getTopic(getChannel(context));
        topic.addListener(String.class, (ch, msg) -> {
            if (msg.startsWith("UPDATED:")) {
                String idPart = msg.substring("UPDATED:".length());
                if ("ALL".equals(idPart)) {
                    clear(context);
                    System.out.println("[CacheSync] Full refresh for " + getCacheName());
                } else {
                    try {
                        ID id = parseId(idPart);
                        entityCache(context).fastRemove(id);
                        System.out.println("[CacheSync] Removed cache for ID: " + id);
                    } catch (Exception ignored) {
                    }
                }
            }
        });
    }

    @SuppressWarnings("unchecked")
    protected ID parseId(String raw) {
        return (ID) raw;
    }

}
