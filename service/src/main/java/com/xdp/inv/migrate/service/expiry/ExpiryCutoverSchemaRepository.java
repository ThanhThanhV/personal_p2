package com.xdp.inv.migrate.service.expiry;

import com.xdp.inv.service.ReceiptExpiryPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Đọc catalog theo tập; DDL chỉ lấy từ resource cố định, không nhận SQL/tên object từ client. */
@Repository
public class ExpiryCutoverSchemaRepository {

    static final String HISTORY = "item_expiry_policy_history";
    static final String HISTORY_INDEX = "item_expiry_policy_history_uq_version";
    static final String CURSOR_INDEX = "inv_transaction_idx_company_id_id";
    private static final List<String> TABLES = List.of("item", "inv_header", "inv_transaction", "lot_master",
            "lot_catalog", "migrate_lot_master", HISTORY, HISTORY_INDEX, CURSOR_INDEX);

    private final NamedParameterJdbcTemplate jdbc;
    private final String schema;
    private final String ddl;

    public ExpiryCutoverSchemaRepository(NamedParameterJdbcTemplate jdbc,
            @Value("${DB_SCHEMA:scm_inv_service}") String schema) {
        if (schema == null || !schema.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("DB_SCHEMA không hợp lệ");
        }
        this.jdbc = jdbc;
        this.schema = schema;
        try (InputStream input = new ClassPathResource("db/manual/item-expiry-prepare-schema.sql").getInputStream()) {
            this.ddl = new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("scm_inv_service", schema);
        } catch (IOException exception) {
            throw new IllegalStateException("Thiếu resource DDL chuẩn bị schema HSD", exception);
        }
    }

    record Column(String type, int length, boolean notNull, String defaultValue, boolean generated) {
    }

    record Table(String kind, Map<String, Column> columns) {
    }

    record Index(String table, String name, boolean primary, boolean unique, boolean usable, String keys) {
    }

    record Metadata(Map<String, Table> tables, List<Index> indexes) {
    }

    public Metadata metadata() {
        // pg_catalog giữ cả bảng không có cột và index trùng tên ở sai bảng để chẩn đoán đúng.
        Map<String, Table> tables = new LinkedHashMap<>();
        jdbc.query("""
                SELECT c.relname, c.relkind, a.attname, t.typname, a.atttypmod, a.attnotnull,
                       PG_GET_EXPR(d.adbin, d.adrelid) AS default_value,
                       COALESCE(TO_JSONB(a) ->> 'attidentity', '') = 'a'
                           OR COALESCE(TO_JSONB(a) ->> 'attgenerated', '') <> '' AS generated
                FROM pg_catalog.pg_class c
                JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
                LEFT JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid AND a.attnum > 0 AND NOT a.attisdropped
                LEFT JOIN pg_catalog.pg_type t ON t.oid = a.atttypid
                LEFT JOIN pg_catalog.pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
                WHERE n.nspname = :schema AND c.relname IN (:names)
                ORDER BY c.relname, a.attnum
                """, Map.of("schema", schema, "names", TABLES), rs -> {
            String kind = rs.getString("relkind");
            Table table = tables.computeIfAbsent(rs.getString("relname"),
                    ignored -> new Table(kind, new LinkedHashMap<>()));
            if (rs.getString("attname") != null) {
                table.columns().put(rs.getString("attname"), new Column(rs.getString("typname"),
                        rs.getInt("atttypmod") - 4, rs.getBoolean("attnotnull"),
                        rs.getString("default_value"), rs.getBoolean("generated")));
            }
        });
        List<Index> indexes = jdbc.query("""
                SELECT t.relname AS table_name, c.relname, i.indisprimary, i.indisunique,
                       i.indisvalid AND i.indisready AND i.indpred IS NULL AND am.amname = 'btree' AS usable,
                       (SELECT STRING_AGG(PG_GET_INDEXDEF(i.indexrelid, k, TRUE), ',' ORDER BY k)
                        FROM GENERATE_SERIES(1, i.indnatts) AS k) AS keys
                FROM pg_catalog.pg_index i
                JOIN pg_catalog.pg_class c ON c.oid = i.indexrelid
                JOIN pg_catalog.pg_class t ON t.oid = i.indrelid
                JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
                JOIN pg_catalog.pg_am am ON am.oid = c.relam
                WHERE n.nspname = :schema
                  AND (t.relname IN (:tables) OR c.relname IN (:indexes))
                """, Map.of("schema", schema, "tables", TABLES, "indexes", List.of(HISTORY_INDEX, CURSOR_INDEX)),
                (rs, row) -> new Index(rs.getString("table_name"), rs.getString("relname"),
                        rs.getBoolean("indisprimary"), rs.getBoolean("indisunique"),
                        rs.getBoolean("usable"), rs.getString("keys")));
        return new Metadata(tables, indexes);
    }

    /** Khóa schema độc quyền khi DDL, khóa chia sẻ khi backfill; không chờ một job đang chạy. */
    public boolean acquire(boolean exclusive) {
        jdbc.getJdbcTemplate().execute("SET LOCAL lock_timeout = '5s'");
        jdbc.getJdbcTemplate().execute("SET LOCAL statement_timeout = '55s'");
        String query = exclusive ? "SELECT PG_TRY_ADVISORY_XACT_LOCK(HASHTEXTEXTENDED(:key, 0))"
                : "SELECT PG_TRY_ADVISORY_XACT_LOCK_SHARED(HASHTEXTEXTENDED(:key, 0))";
        return Boolean.TRUE.equals(jdbc.queryForObject(query,
                Map.of("key", ReceiptExpiryPolicy.CUTOVER_MIGRATION_ID + ":schema:" + schema), Boolean.class));
    }

    /** Một lượt thực thi DDL cố định; mọi lỗi đều rollback toàn transaction chuẩn bị schema. */
    public void prepare() {
        jdbc.getJdbcTemplate().execute(ddl);
    }

}
