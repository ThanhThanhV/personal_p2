package com.xdp.inv.migrate.service.expiry;

import com.xdp.inv.service.ReceiptExpiryPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * I/O theo tập cho cutover HSD. Mỗi query giới hạn theo company và keyset/ID của batch.
 * Không gọi service kho, không tính lại tồn/ngày lô; tham gia transaction của use case.
 */
@Repository
public class ExpiryCutoverRepository {

    private final NamedParameterJdbcTemplate jdbc;
    private final String schema;

    public ExpiryCutoverRepository(NamedParameterJdbcTemplate jdbc,
            @Value("${DB_SCHEMA:scm_inv_service}") String schema) {
        if (schema == null || !schema.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("DB_SCHEMA không hợp lệ");
        }
        this.jdbc = jdbc;
        this.schema = schema;
    }

    public record Policy(Boolean managed, String method, Integer days, Long version) {
    }

    public record ItemRow(long id, Policy policy, Long revision) {
        public ItemRow(long id, Policy policy) {
            this(id, policy, null);
        }
    }

    public record ReceiptRow(long id, Long itemId, Long headerId, boolean missingHeader,
            Boolean existingItem, String transaction, Integer status, String refType,
            String data, Instant transDate, Instant manufacturedAt, Instant expiredAt) {
        public ReceiptRow(long id, Long itemId, Long headerId, boolean missingHeader,
                String transaction, Integer status, String refType, String data,
                Instant transDate, Instant manufacturedAt, Instant expiredAt) {
            this(id, itemId, headerId, missingHeader, null, transaction, status, refType,
                    data, transDate, manufacturedAt, expiredAt);
        }

        public ReceiptRow withExistingItem(boolean exists) {
            return new ReceiptRow(id, itemId, headerId, missingHeader, exists, transaction, status, refType,
                    data, transDate, manufacturedAt, expiredAt);
        }
    }

    public record HistoryMatch(long count, Long version) {
    }

    /**
     * Query cũ đọc danh mục Kho; thay bằng SDK MD ở use case.
    public long[] highWater(long companyId) {
        return jdbc.queryForObject(sql("""
                SELECT COALESCE((SELECT MAX(id) FROM {schema}.item WHERE company_id = :cid), 0),
                       COALESCE((SELECT MAX(id) FROM {schema}.inv_transaction WHERE company_id = :cid), 0)
                """), Map.of("cid", companyId), (rs, row) -> new long[]{rs.getLong(1), rs.getLong(2)});
    }
    */
    /** Khóa riêng các lần chạy API cùng company; fail nhanh để caller retry nguyên checkpoint. */
    public boolean acquire(long companyId) {
        jdbc.getJdbcTemplate().execute("SET LOCAL lock_timeout = '5s'");
        jdbc.getJdbcTemplate().execute("SET LOCAL statement_timeout = '55s'");
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT PG_TRY_ADVISORY_XACT_LOCK(HASHTEXTEXTENDED(:lockKey, 0))
                """, Map.of("lockKey", ReceiptExpiryPolicy.CUTOVER_MIGRATION_ID + ":" + companyId), Boolean.class));
    }

    /**
     * Query cũ đọc danh mục Kho; thay bằng SDK MD ở use case.
    public List<ItemRow> items(MapSqlParameterSource params, boolean lock) {
        String query = """
                SELECT i.id, i.expiry_managed, i.expiry_calculation_method, i.expiry_days, i.expiry_policy_version
                FROM {schema}.item i
                WHERE i.company_id = :cid AND i.id > :itemAfter AND i.id <= :itemThrough
                ORDER BY i.id LIMIT :batchSize
                """;
        return jdbc.query(sql(query + (lock ? " FOR UPDATE OF i" : "")), params,
                (rs, row) -> new ItemRow(rs.getLong("id"), policy(rs, "expiry_policy_version")));
    }
    */
    /**
     * Query cũ đọc danh mục Kho; thay bằng SDK MD ở use case.
    public Map<Long, Policy> latestPolicies(long companyId, Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return jdbc.query(sql("""
                SELECT DISTINCT ON (h.item_id) h.*
                FROM {schema}.item_expiry_policy_history h
                WHERE h.company_id = :cid AND h.item_id IN (:ids)
                ORDER BY h.item_id, h.policy_version DESC, h.id DESC
                """), Map.of("cid", companyId, "ids", ids),
                (rs, row) -> Map.entry(rs.getLong("item_id"), policy(rs, "policy_version")))
                .stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }
    */
    public long transactionHighWater(long companyId) {
        Long value = jdbc.queryForObject(sql("""
                SELECT COALESCE(MAX(id),0) FROM {schema}.inv_transaction WHERE company_id=:cid
                """), Map.of("cid", companyId), Long.class);
        return value == null ? 0L : value;
    }

    public List<ReceiptRow> receipts(long companyId, List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.query(sql("""
                SELECT t.id, t.item_id, t.inv_header_id, h.id IS NULL AS missing_header,
                       h.transaction, h.status, h.ref_type,
                       CASE WHEN h.transaction = 'GR' AND h.status = 2
                                 AND h.ref_type IS DISTINCT FROM 'DOCUMENT-CANCEL' THEN t.data END AS data,
                       h.trans_date, t.manufactured_at, t.expired_at
                FROM {schema}.inv_transaction t
                LEFT JOIN {schema}.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
                WHERE t.company_id = :cid AND t.id IN (:ids)
                ORDER BY t.id
                """), Map.of("cid", companyId, "ids", ids), (rs, row) -> new ReceiptRow(rs.getLong("id"),
                rs.getObject("item_id", Long.class), rs.getObject("inv_header_id", Long.class),
                rs.getBoolean("missing_header"), rs.getString("transaction"),
                rs.getObject("status", Integer.class), rs.getString("ref_type"), rs.getString("data"),
                instant(rs, "trans_date"), instant(rs, "manufactured_at"), instant(rs, "expired_at")));
    }

    public List<Long> transactionIds(MapSqlParameterSource params) {
        return jdbc.queryForList(sql("""
                SELECT t.id FROM {schema}.inv_transaction t
                WHERE t.company_id = :cid AND t.id > :transactionAfter AND t.id <= :transactionThrough
                ORDER BY t.id LIMIT :batchSize
                """), params, Long.class);
    }

    /** Header trước transaction, tăng dần ID; APPROVED và DOCUMENT-CANCEL không bị khóa. */
    public void lockReceipts(long companyId, List<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        Map<String, Object> params = Map.of("cid", companyId, "ids", ids);
        jdbc.queryForList(sql("""
                SELECT h.id FROM {schema}.inv_header h
                WHERE h.company_id = :cid AND h.transaction = 'GR' AND h.status IN (2, 5)
                  AND h.ref_type IS DISTINCT FROM 'DOCUMENT-CANCEL'
                  AND EXISTS (SELECT 1 FROM {schema}.inv_transaction t
                              WHERE t.company_id = :cid AND t.id IN (:ids) AND t.inv_header_id = h.id)
                ORDER BY h.id FOR UPDATE OF h
                """), params, Long.class);
        jdbc.queryForList(sql("""
                SELECT t.id FROM {schema}.inv_transaction t
                JOIN {schema}.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
                WHERE t.company_id = :cid AND t.id IN (:ids)
                  AND h.transaction = 'GR' AND h.status IN (2, 5)
                  AND h.ref_type IS DISTINCT FROM 'DOCUMENT-CANCEL'
                ORDER BY t.id FOR UPDATE OF t
                """), params, Long.class);
    }

    /**
     * Query cũ đọc danh mục Kho; thay bằng SDK MD ở use case.
    public List<ReceiptRow> receipts(long companyId, List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.query(sql("""
                SELECT t.id, t.item_id, t.inv_header_id, h.id IS NULL AS missing_header,
                       i.id IS NOT NULL AS existing_item, h.transaction, h.status, h.ref_type,
                       CASE WHEN h.transaction = 'GR' AND h.status = 2
                                 AND h.ref_type IS DISTINCT FROM 'DOCUMENT-CANCEL' THEN t.data END AS data,
                       h.trans_date, t.manufactured_at, t.expired_at
                FROM {schema}.inv_transaction t
                LEFT JOIN {schema}.inv_header h ON h.company_id = t.company_id AND h.id = t.inv_header_id
                LEFT JOIN {schema}.item i ON i.company_id = t.company_id AND i.id = t.item_id
                WHERE t.company_id = :cid AND t.id IN (:ids)
                ORDER BY t.id
                """), Map.of("cid", companyId, "ids", ids), (rs, row) -> new ReceiptRow(rs.getLong("id"),
                rs.getObject("item_id", Long.class), rs.getObject("inv_header_id", Long.class),
                rs.getBoolean("missing_header"), rs.getBoolean("existing_item"), rs.getString("transaction"),
                rs.getObject("status", Integer.class), rs.getString("ref_type"), rs.getString("data"),
                instant(rs, "trans_date"), instant(rs, "manufactured_at"), instant(rs, "expired_at")));
    }
    */
    /** DB tổng hợp số history khớp, không tải toàn bộ lịch sử của từng Item về RAM. */
    /**
     * Query cũ đọc danh mục Kho; thay bằng SDK MD ở use case.
    public Map<Long, HistoryMatch> matchingPolicies(long companyId, String candidates) {
        return jdbc.query(sql("""
                SELECT p.id, COUNT(h.id) AS matches, MIN(h.policy_version) AS policy_version
                FROM JSONB_TO_RECORDSET(CAST(:plans AS JSONB)) AS p(
                    id BIGINT, item_id BIGINT, managed BOOLEAN, method TEXT, days INTEGER)
                LEFT JOIN {schema}.item_expiry_policy_history h
                  ON h.company_id = :cid AND h.item_id = p.item_id AND h.policy_version > 0
                 AND h.expiry_managed IS NOT DISTINCT FROM p.managed
                 AND h.expiry_calculation_method IS NOT DISTINCT FROM p.method
                 AND h.expiry_days IS NOT DISTINCT FROM p.days
                 AND (h.reason IS NULL OR h.reason NOT LIKE 'ITEM_EXPIRY_CUTOVER_V1:%')
                GROUP BY p.id
                """), Map.of("cid", companyId, "plans", candidates),
                (rs, row) -> Map.entry(rs.getLong("id"), new HistoryMatch(rs.getLong("matches"),
                        rs.getObject("policy_version", Long.class))))
                .stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }
    */
    /**
     * Query cũ đọc danh mục Kho; thay bằng SDK MD ở use case.
    public Collection<Long> historyCollisions(Collection<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return List.of();
        }
        // PK history toàn cục: chỉ trả ID Item đang migrate bị collision, không đọc nội dung tenant khác.
        return jdbc.queryForList(sql("""
                SELECT -h.id FROM {schema}.item_expiry_policy_history h WHERE h.id IN (:ids)
                """), Map.of("ids", itemIds.stream().map(id -> -id).toList()), Long.class);
    }
    */
    /** Ghi theo tập sau khi TOÀN BỘ plan đã hợp lệ; không save/query trong vòng xử lý từng dòng. */
    /**
     * Query cũ đọc danh mục Kho; thay bằng SDK MD ở use case.
    public int updateItems(long companyId, String plans) {
        return jdbc.update(sql("""
                UPDATE {schema}.item i
                SET expiry_managed = p.managed, expiry_calculation_method = p.method,
                    expiry_days = p.days, expiry_policy_version = p.policy_version
                FROM JSONB_TO_RECORDSET(CAST(:plans AS JSONB)) AS p(
                    id BIGINT, managed BOOLEAN, method TEXT, days INTEGER, policy_version BIGINT)
                WHERE i.company_id = :cid AND i.id = p.id
                """), Map.of("cid", companyId, "plans", plans));
    }
    */
    /**
     * Query cũ đọc danh mục Kho; thay bằng SDK MD ở use case.
    public int insertHistories(long companyId, String plans, String requester) {
        return jdbc.update(sql("""
                INSERT INTO {schema}.item_expiry_policy_history
                    (id, company_id, item_id, policy_version, expiry_managed, expiry_calculation_method,
                     expiry_days, source, reason, create_by, create_date, update_by, modified_date, status, version)
                SELECT -p.id, :cid, p.id, p.policy_version, p.managed, p.method, p.days, 'MIGRATION',
                       'ITEM_EXPIRY_CUTOVER_V1: current configuration; no historical receipt policy inferred',
                       :requester, CURRENT_TIMESTAMP, :requester, CURRENT_TIMESTAMP, 1, 0
                FROM JSONB_TO_RECORDSET(CAST(:plans AS JSONB)) AS p(
                    id BIGINT, managed BOOLEAN, method TEXT, days INTEGER, policy_version BIGINT)
                """), Map.of("cid", companyId, "plans", plans, "requester", requester));
    }
    */
    public int updateSnapshots(long companyId, String plans) {
        return jdbc.update(sql("""
                UPDATE {schema}.inv_transaction t
                SET data = JSONB_SET(CASE WHEN p.empty_data THEN '{}'::JSONB ELSE t.data::JSONB END,
                                    '{expiryPolicy}', CASE WHEN p.restore_version
                                        THEN (t.data::JSONB -> 'expiryPolicy') || p.policy ELSE p.policy END)::TEXT
                FROM JSONB_TO_RECORDSET(CAST(:plans AS JSONB)) AS p(
                    id BIGINT, item_id BIGINT, header_id BIGINT, original_data TEXT,
                    empty_data BOOLEAN, restore_version BOOLEAN, policy JSONB),
                     {schema}.inv_header h
                WHERE t.company_id = :cid AND t.id = p.id AND t.item_id = p.item_id
                  AND t.inv_header_id = p.header_id AND t.data IS NOT DISTINCT FROM p.original_data
                  AND h.company_id = t.company_id AND h.id = t.inv_header_id
                  AND h.transaction = 'GR' AND h.status = 2
                  AND h.ref_type IS DISTINCT FROM 'DOCUMENT-CANCEL'
                """), Map.of("cid", companyId, "plans", plans));
    }

    private String sql(String template) {
        return template.replace("{schema}", schema);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
