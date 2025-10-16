package com.xdp.inv.cache;

import lombok.RequiredArgsConstructor;
import org.redisson.api.RBloomFilter;
import org.redisson.api.RLock;
import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * BaseCacheAdvancedService nâng cao - hướng tới môi trường sản xuất quy mô lớn.
 * <p>
 * Tính năng nổi bật:
 * - Hỗ trợ xử lý dữ liệu theo lô (batch) theo kích thước có thể cấu hình.
 * - Cơ chế “single-flight” (chống dội cache, chống stampede) cho từng key.
 * - Tùy chọn sử dụng Bloom Filter (để tránh truy vấn DB cho các key chắc chắn không tồn tại).
 * - Hỗ trợ làm mới (refresh) không đồng bộ (async).
 * - Hỗ trợ cơ chế làm mới theo version (nếu dữ liệu thay đổi phiên bản).
 * <p>
 * Ghi chú:
 * - Cấu hình Redisson codec sử dụng serializer nhị phân (Kryo/FST) để đạt hiệu năng cao.
 * - Nên dùng Redis Cluster; đảm bảo phân phối key đều giữa các node.
 */
@RequiredArgsConstructor
public abstract class BaseCacheAdvancedService<T, K> {

    private static final Logger log = LoggerFactory.getLogger(BaseCacheAdvancedService.class);

    final RedissonClient redissonClient;

    // Executor để chạy các tác vụ refresh không đồng bộ
    protected final ExecutorService refreshExecutor = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors());

    // TTL cho khóa lock phân tán (ms) - tránh dội DB khi có nhiều request trùng key
    protected long lockTimeoutMs = 5_000L;

    // Kích thước mỗi lô (batch size)
    protected int batchSize = 1_000;

    // Có bật Bloom Filter hay không
    protected boolean bloomFilterEnabled = true;

    // Cấu hình cho Bloom Filter – số lượng phần tử dự kiến và tỉ lệ sai sót (false positive rate)
    protected long bloomExpectedInsertions = 1_000_000L;
    protected double bloomFpp = 0.01;

    // Bản đồ lưu trữ các yêu cầu đang “inflight” (đang xử lý) để tránh load DB trùng lặp
    private final ConcurrentHashMap<Object, CompletableFuture<Object>> inflight = new ConcurrentHashMap<>();

    // Phương thức bắt buộc override: prefix của cache (ví dụ: "userCache")
    protected abstract String getCachePrefix();

    // Phương thức bắt buộc override: lấy khóa chính (ID) từ entity
    protected abstract K getKey(T value);

    // (Tùy chọn) Lấy code từ entity (nếu có)
    protected String getCode(T value) {
        return null;
    }

    // (Tùy chọn) Lấy version từ entity (để so sánh thay đổi)
    protected Long getVersion(T value) {
        return null;
    }

    // Thời gian TTL mặc định cho cache (1 giờ)
    protected Duration getTTL() {
        return Duration.ofHours(1);
    }

    // Hàm load dữ liệu từ DB theo danh sách id (bắt buộc override)
    protected abstract List<T> loadFromDB(Long companyId, Collection<K> ids);

    // (Tùy chọn) Hàm load dữ liệu từ DB theo danh sách code
    protected List<T> loadFromDBByCodes(Long companyId, Collection<String> codes) {
        return Collections.emptyList();
    }

    // ---------------------------
    // Các helper tạo key
    // ---------------------------
    private String mapKey(Long companyId) {
        return getCachePrefix() + "::company:" + companyId + "::map";
    }

    private String codeMapKey(Long companyId) {
        return getCachePrefix() + "::company:" + companyId + "::codeMap";
    }

    private String bloomKey(Long companyId) {
        return getCachePrefix() + "::company:" + companyId + "::bloom";
    }

    private RMapCache<K, T> mainMap(Long companyId) {
        return redissonClient.getMapCache(mapKey(companyId));
    }

    private RMapCache<String, K> codeMap(Long companyId) {
        return redissonClient.getMapCache(codeMapKey(companyId));
    }

    private RBloomFilter<K> bloomFilter(Long companyId) {
        return redissonClient.getBloomFilter(bloomKey(companyId));
    }

    // ---------------------------
    // Khởi tạo Bloom Filter (gọi khi bootstrap hoặc sync dữ liệu)
    // ---------------------------
    public void initBloomFilter(Long companyId, Collection<K> existingIds) {
        if (!bloomFilterEnabled || existingIds == null || existingIds.isEmpty()) return;
        RBloomFilter<K> bf = bloomFilter(companyId);
        if (!bf.isExists()) {
            bf.tryInit(bloomExpectedInsertions, bloomFpp);
        }
        existingIds.forEach(bf::add);
    }

    // ---------------------------
    // Hàm get có cơ chế single-flight chống stampede
    // ---------------------------
    @SuppressWarnings("unchecked")
    public Optional<T> get(Long companyId, K id) {
        RMapCache<K, T> map = mainMap(companyId);
        T cached = map.get(id);
        if (cached != null) return Optional.of(cached);

        // Kiểm tra bloom filter (nếu bật)
        if (bloomFilterEnabled) {
            RBloomFilter<K> bf = bloomFilter(companyId);
            if (bf.isExists() && !bf.contains(id)) {
                // Nếu Bloom Filter chắc chắn không có -> trả về rỗng luôn
                return Optional.empty();
            }
        }

        // Cơ chế single-flight: tránh nhiều thread cùng truy DB 1 key
        Object key = buildInflightKey(companyId, id);
        CompletableFuture<Object> cf = (CompletableFuture<Object>) inflight.computeIfAbsent(key, k -> {
            CompletableFuture<Object> f = new CompletableFuture<>();
            refreshExecutor.submit(() -> {
                try {
                    // Double-check sau khi được chạy
                    T value = map.get(id);
                    if (value != null) {
                        f.complete(value);
                        return;
                    }
                    // Dùng distributed lock để ngăn các node khác cùng load DB
                    RLock lock = redissonClient.getLock(getLockKey(companyId, id));
                    boolean locked = lock.tryLock(200, lockTimeoutMs, TimeUnit.MILLISECONDS);
                    if (!locked) {
                        // Nếu không lock được thì vẫn load DB nhưng theo best-effort
                        List<T> fromDb = loadFromDB(companyId, List.of(id));
                        T v = fromDb.isEmpty() ? null : fromDb.get(0);
                        if (v != null) put(companyId, v);
                        f.complete(v);
                    } else {
                        try {
                            // Double-check sau khi có lock
                            T afterLock = map.get(id);
                            if (afterLock != null) {
                                f.complete(afterLock);
                            } else {
                                List<T> fromDb = loadFromDB(companyId, List.of(id));
                                T v = fromDb.isEmpty() ? null : fromDb.get(0);
                                if (v != null) {
                                    put(companyId, v);
                                    if (bloomFilterEnabled) bloomFilter(companyId).add(id);
                                }
                                f.complete(v);
                            }
                        } finally {
                            lock.unlock();
                        }
                    }
                } catch (Exception ex) {
                    f.completeExceptionally(ex);
                } finally {
                    inflight.remove(key);
                }
            });
            return f;
        });

        try {
            Object res = cf.get(10, TimeUnit.SECONDS);
            return Optional.ofNullable((T) res);
        } catch (Exception e) {
            log.warn("Không thể tải id {} từ DB", id, e);
            inflight.remove(key);
            return Optional.empty();
        }
    }

    protected Object buildInflightKey(Long companyId, K id) {
        return getCachePrefix() + "::company:" + companyId + "::id:" + id;
    }

    protected String getLockKey(Long companyId, K id) {
        return getCachePrefix() + "::company:" + companyId + "::lock:" + id;
    }

    // ---------------------------
    // getByIds - hỗ trợ lấy nhiều id, có chia lô và fallback DB
    // ---------------------------
    public Map<K, T> getByIds(Long companyId, Collection<K> ids) {
        if (ids == null || ids.isEmpty()) return Collections.emptyMap();

        RMapCache<K, T> map = mainMap(companyId);
        Map<K, T> cached = map.getAll(new HashSet<>(ids));

        Set<K> missing = ids.stream()
                .filter(id -> !cached.containsKey(id))
                .collect(Collectors.toCollection(LinkedHashSet::new));

        // Kiểm tra bằng bloom filter để giảm truy DB
        if (bloomFilterEnabled && !missing.isEmpty()) {
            RBloomFilter<K> bf = bloomFilter(companyId);
            if (bf.isExists()) {
                missing = missing.stream().filter(bf::contains).collect(Collectors.toCollection(LinkedHashSet::new));
            }
        }

        if (!missing.isEmpty()) {
            // Chia nhỏ danh sách thiếu để truy DB theo batch
            List<K> listMissing = new ArrayList<>(missing);
            for (int i = 0; i < listMissing.size(); i += batchSize) {
                int to = Math.min(i + batchSize, listMissing.size());
                List<K> chunk = listMissing.subList(i, to);
                List<T> fromDb = loadFromDB(companyId, chunk);
                if (fromDb != null && !fromDb.isEmpty()) {
                    putAll(companyId, fromDb);
                    Map<K, T> added = fromDb.stream().collect(Collectors.toMap(this::getKey, Function.identity()));
                    cached.putAll(added);
                    if (bloomFilterEnabled) {
                        RBloomFilter<K> bf = bloomFilter(companyId);
                        fromDb.forEach(v -> bf.add(getKey(v)));
                    }
                }
            }
        }
        return cached;
    }

    // ---------------------------
    // put / putAll (ghi cache, chia batch)
    // ---------------------------
    public void put(Long companyId, T value) {
        if (value == null) return;
        mainMap(companyId).fastPut(getKey(value), value, getTTL().toMillis(), TimeUnit.MILLISECONDS);
        String code = getCode(value);
        if (code != null) codeMap(companyId).fastPut(code, getKey(value), getTTL().toMillis(), TimeUnit.MILLISECONDS);
    }

    public void putAll(Long companyId, Collection<T> values) {
        if (values == null || values.isEmpty()) return;
        List<T> list = new ArrayList<>(values);
        for (int i = 0; i < list.size(); i += batchSize) {
            int to = Math.min(i + batchSize, list.size());
            List<T> chunk = list.subList(i, to);
            Map<K, T> kv = chunk.stream().collect(Collectors.toMap(this::getKey, Function.identity()));
            mainMap(companyId).putAll(kv);
            RMapCache<String, K> cm = codeMap(companyId);
            chunk.forEach(v -> {
                String code = getCode(v);
                if (code != null) cm.fastPut(code, getKey(v), getTTL().toMillis(), TimeUnit.MILLISECONDS);
            });
            if (bloomFilterEnabled) {
                RBloomFilter<K> bf = bloomFilter(companyId);
                chunk.forEach(v -> bf.add(getKey(v)));
            }
        }
    }

    // ---------------------------
    // evict / evictAll (xóa cache)
    // ---------------------------
    public void evict(Long companyId, K id) {
        mainMap(companyId).fastRemove(id);
    }

    public void evictAll(Long companyId, Collection<K> ids) {
        if (ids == null || ids.isEmpty()) return;
        List<K> list = new ArrayList<>(ids);
        for (int i = 0; i < list.size(); i += batchSize) {
            int to = Math.min(i + batchSize, list.size());
            List<K> chunk = list.subList(i, to);
            mainMap(companyId).fastRemove((K) chunk.toArray());
        }
    }

    // ---------------------------
    // refreshIfChanged - chỉ refresh những bản ghi có thay đổi (theo version)
    // ---------------------------
    public void refreshIfChanged(Long companyId, Collection<T> newValues) {
        if (newValues == null || newValues.isEmpty()) return;

        List<T> list = new ArrayList<>(newValues);
        for (int i = 0; i < list.size(); i += batchSize) {
            int to = Math.min(i + batchSize, list.size());
            List<T> chunk = list.subList(i, to);
            Set<K> keys = chunk.stream().map(this::getKey).collect(Collectors.toSet());
            Map<K, T> current = mainMap(companyId).getAll(keys);
            List<T> changed = chunk.stream()
                    .filter(v -> isChanged(current.get(getKey(v)), v))
                    .collect(Collectors.toList());
            if (!changed.isEmpty()) putAll(companyId, changed);
        }
    }

    protected boolean isChanged(T oldVal, T newVal) {
        if (oldVal == null) return true;
        Long o = getVersion(oldVal), n = getVersion(newVal);
        if (o != null && n != null) return !Objects.equals(o, n);
        return !Objects.equals(oldVal.hashCode(), newVal.hashCode());
    }

    // ---------------------------
    // refreshInBackground - làm mới cache ngầm (background)
    // ---------------------------
    public void refreshInBackground(Long companyId, Collection<K> ids) {
        refreshExecutor.submit(() -> {
            try {
                Map<K, T> current = mainMap(companyId).getAll(new HashSet<>(ids));
                Set<K> miss = ids.stream().filter(id -> !current.containsKey(id)).collect(Collectors.toSet());
                if (!miss.isEmpty()) {
                    List<T> fromDb = loadFromDB(companyId, miss);
                    if (!fromDb.isEmpty()) putAll(companyId, fromDb);
                }
            } catch (Exception ex) {
                log.warn("Làm mới nền (background refresh) thất bại", ex);
            }
        });
    }

    // Khi bean bị destroy, shutdown executor
    public void shutdown() {
        refreshExecutor.shutdown();
    }

}
