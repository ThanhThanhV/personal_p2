package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.service.stock.StockCatalogTestFixture;
import com.xdp.inv.migrate.dto.inventory.InventoryV2MergeRequest;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Kiểm tra DDL và merge thật trên PostgreSQL riêng; không chạy writer lên DB công ty. */
@EnabledIfEnvironmentVariable(named = "EXPIRY_POSTGRES_TEST", matches = "true")
class InventoryMigratePostgresIntegrationTest {

    private static final List<String> ORIGINAL_TABLES = List.of("item_site", "item_site_history",
            "item_warehouse", "item_warehouse_history", "lot_master", "lot_history");

    private DriverManagerDataSource isolatedSource() throws Exception {
        String url = System.getenv("EXPIRY_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").contains("/scm_expiry_it");
        DriverManagerDataSource source = new DriverManagerDataSource(url, System.getenv("EXPIRY_TEST_DB_USER"), "");
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement();
                ResultSet rows = sql.executeQuery("SELECT current_database(), current_setting('data_directory')")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString(1)).isEqualTo("scm_expiry_it");
            assertThat(Path.of(rows.getString(2)).toRealPath())
                    .isEqualTo(Path.of(System.getenv("EXPIRY_TEST_DATA_DIRECTORY")).toRealPath());
        }
        return source;
    }

    @Test
    void renamePreservesRowsAndTableIdentityWithRollbackCommitAndRetry() throws Exception {
        String schema = schema();
        try (Connection connection = isolatedSource().getConnection(); Statement sql = connection.createStatement()) {
            try {
                createOriginals(sql, schema);
                for (String table : ORIGINAL_TABLES) {
                    sql.execute("CREATE TABLE " + schema + "." + table + "_v2 (LIKE " + schema + "." + table + " INCLUDING ALL)");
                    sql.execute("INSERT INTO " + schema + "." + table + "_v2(id,company_id,available) VALUES(20,137,20)");
                }
                Map<String, String> originalRows = fingerprint(sql, schema, "");
                Map<String, String> workspaceRows = fingerprint(sql, schema, "_v2");
                Map<String, Long> originalOids = tableOids(sql, schema, "");
                Map<String, Long> workspaceOids = tableOids(sql, schema, "_v2");
                connection.setAutoCommit(false);
                sql.execute(migration(schema));
                connection.rollback();
                assertThat(fingerprint(sql, schema, "_v2")).isEqualTo(workspaceRows);
                sql.execute(migration(schema));
                connection.commit();
                assertThat(fingerprint(sql, schema, "_migrate")).isEqualTo(workspaceRows);
                assertThat(tableOids(sql, schema, "_migrate")).isEqualTo(workspaceOids);
                assertThat(fingerprint(sql, schema, "")).isEqualTo(originalRows);
                assertThat(tableOids(sql, schema, "")).isEqualTo(originalOids);
                assertThat(count(sql, "SELECT COUNT(*) FROM pg_catalog.pg_class WHERE relnamespace='" + schema
                        + "'::REGNAMESPACE AND relname LIKE '%\\_v2' ESCAPE '\\'"))
                        .as("Không còn tên bảng cũ của fixture sau rename").isZero();
                sql.execute(migration(schema));
                connection.commit();
                assertThat(fingerprint(sql, schema, "_migrate")).isEqualTo(workspaceRows);
                assertThat(count(sql, "SELECT COUNT(*) FROM pg_catalog.pg_proc WHERE pronamespace='"
                        + schema + "'::REGNAMESPACE")).isZero();
            } finally {
                connection.rollback();
                connection.setAutoCommit(true);
                sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    @Test
    void renameRejectsBothNamesBeforeAnyChangeAndSupportsMissingOrAlreadyRenamedTables() throws Exception {
        String schema = schema();
        try (Connection connection = isolatedSource().getConnection(); Statement sql = connection.createStatement()) {
            try {
                sql.execute("CREATE SCHEMA " + schema);
                connection.setAutoCommit(false);
                sql.execute(migration(schema));
                connection.commit();
                assertThat(count(sql, "SELECT COUNT(*) FROM pg_catalog.pg_class WHERE relnamespace='" + schema
                        + "'::REGNAMESPACE")).isZero();
                sql.execute("CREATE TABLE " + schema + ".item_site_v2(id BIGINT)");
                sql.execute("CREATE TABLE " + schema + ".lot_history_v2(id BIGINT)");
                sql.execute("CREATE TABLE " + schema + ".lot_history_migrate(id BIGINT)");
                sql.execute("INSERT INTO " + schema + ".lot_history_v2 VALUES(1)");
                sql.execute("INSERT INTO " + schema + ".lot_history_migrate VALUES(2)");
                connection.commit();
                assertThatThrownBy(() -> sql.execute(migration(schema)))
                        .isInstanceOf(SQLException.class).hasMessageContaining("lot_history_v2 / lot_history_migrate");
                connection.rollback();
                assertThat(count(sql, "SELECT COUNT(*) FROM " + schema + ".lot_history_v2 WHERE id=1")).isEqualTo(1);
                assertThat(count(sql, "SELECT COUNT(*) FROM " + schema + ".lot_history_migrate WHERE id=2")).isEqualTo(1);
                assertThat(count(sql, "SELECT COUNT(*) FROM pg_catalog.pg_class WHERE oid=TO_REGCLASS('"
                        + schema + ".item_site_v2')")).as("Chặn trước khi đổi cặp đầu tiên").isEqualTo(1);
                sql.execute("DROP TABLE " + schema + ".lot_history_v2");
                sql.execute("CREATE TABLE " + schema + ".lot_master_migrate(id BIGINT)");
                sql.execute(migration(schema));
                connection.commit();
                assertThat(count(sql, "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='" + schema
                        + "' AND table_name='lot_master_migrate' AND column_name='manufactured_at'"))
                        .as("Bảng migrate đã có cũng nhận cột NSX còn thiếu").isEqualTo(1);
            } finally {
                connection.rollback();
                connection.setAutoCommit(true);
                sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    @Test
    void prefixRenamePreservesRowsAndIdentityAcrossRollbackCommitAndRetry() throws Exception {
        String schema = schema();
        try (Connection connection = isolatedSource().getConnection(); Statement sql = connection.createStatement()) {
            try {
                createOriginals(sql, schema);
                for (String table : ORIGINAL_TABLES) {
                    sql.execute("CREATE TABLE " + schema + "." + table + "_v2 (LIKE " + schema + "."
                            + table + " INCLUDING ALL)");
                    sql.execute("INSERT INTO " + schema + "." + table + "_v2 SELECT * FROM " + schema + "." + table);
                }
                Map<String, String> originalRows = fingerprint(sql, schema, "");
                Map<String, Long> originalOids = tableOids(sql, schema, "");
                Map<String, String> workspaceRows = fingerprint(sql, schema, "_v2");
                Map<String, Long> workspaceOids = tableOids(sql, schema, "_v2");
                connection.setAutoCommit(false);
                sql.execute(migration(schema));
                connection.commit();
                sql.execute(prefixMigration(schema));
                connection.rollback();
                assertThat(fingerprint(sql, schema, "_migrate")).isEqualTo(workspaceRows);
                assertThat(tableOids(sql, schema, "_migrate")).isEqualTo(workspaceOids);
                sql.execute(prefixMigration(schema));
                connection.commit();
                assertThat(fingerprint(sql, schema, "migrate_", "")).isEqualTo(workspaceRows);
                assertThat(tableOids(sql, schema, "migrate_", "")).isEqualTo(workspaceOids);
                assertThat(fingerprint(sql, schema, "")).isEqualTo(originalRows);
                assertThat(tableOids(sql, schema, "")).isEqualTo(originalOids);
                for (String table : ORIGINAL_TABLES) {
                    assertThat(count(sql, "SELECT COUNT(*) FROM pg_class WHERE oid=TO_REGCLASS('"
                            + schema + "." + table + "_migrate')")).isZero();
                }
                sql.execute(prefixMigration(schema));
                connection.commit();
                assertThat(fingerprint(sql, schema, "migrate_", "")).isEqualTo(workspaceRows);
                assertThat(tableOids(sql, schema, "migrate_", "")).isEqualTo(workspaceOids);
            } finally {
                connection.rollback();
                connection.setAutoCommit(true);
                sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    @Test
    void prefixRenameHandlesMissingTablesAndRejectsConflictsBeforeAnyRename() throws Exception {
        String schema = schema();
        try (Connection connection = isolatedSource().getConnection(); Statement sql = connection.createStatement()) {
            try {
                sql.execute("CREATE SCHEMA " + schema);
                connection.setAutoCommit(false);
                sql.execute(prefixMigration(schema));
                connection.commit();
                assertThat(count(sql, "SELECT COUNT(*) FROM pg_class WHERE relnamespace='"
                        + schema + "'::REGNAMESPACE")).isZero();
                sql.execute("CREATE TABLE " + schema + ".item_site_migrate(id BIGINT)");
                sql.execute("CREATE TABLE " + schema + ".lot_history_migrate(id BIGINT)");
                sql.execute("CREATE TABLE " + schema + ".migrate_lot_history(id BIGINT)");
                sql.execute("INSERT INTO " + schema + ".lot_history_migrate VALUES(1)");
                sql.execute("INSERT INTO " + schema + ".migrate_lot_history VALUES(2)");
                connection.commit();
                assertThatThrownBy(() -> sql.execute(prefixMigration(schema)))
                        .isInstanceOf(SQLException.class)
                        .hasMessageContaining("lot_history_migrate / migrate_lot_history");
                connection.rollback();
                assertThat(count(sql, "SELECT COUNT(*) FROM " + schema + ".lot_history_migrate WHERE id=1"))
                        .isEqualTo(1);
                assertThat(count(sql, "SELECT COUNT(*) FROM " + schema + ".migrate_lot_history WHERE id=2"))
                        .isEqualTo(1);
                assertThat(count(sql, "SELECT COUNT(*) FROM pg_class WHERE oid=TO_REGCLASS('"
                        + schema + ".item_site_migrate')")).as("Chặn trước khi đổi cặp đầu tiên").isEqualTo(1);
                assertThat(count(sql, "SELECT COUNT(*) FROM pg_class WHERE oid=TO_REGCLASS('"
                        + schema + ".migrate_item_site')")).isZero();
                sql.execute("DROP TABLE " + schema + ".lot_history_migrate");
                sql.execute(prefixMigration(schema));
                connection.commit();
                assertThat(count(sql, "SELECT COUNT(*) FROM " + schema + ".migrate_lot_history WHERE id=2"))
                        .as("Giữ bảng tiền tố đã có khi chỉ đổi các bảng còn lại").isEqualTo(1);
                assertThat(count(sql, "SELECT COUNT(*) FROM pg_class WHERE oid=TO_REGCLASS('"
                        + schema + ".migrate_item_site')")).isEqualTo(1);
            } finally {
                connection.rollback();
                connection.setAutoCommit(true);
                sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    @Test
    void legacyBridgeDoesNotRecreateSuffixTablesAfterManualPrefixRollout() throws Exception {
        String schema = schema();
        try (Connection connection = isolatedSource().getConnection(); Statement sql = connection.createStatement()) {
            try {
                createOriginals(sql, schema);
                for (String table : ORIGINAL_TABLES) {
                    sql.execute("CREATE TABLE " + schema + "." + table + "_v2 (LIKE " + schema + "."
                            + table + " INCLUDING ALL)");
                    sql.execute("INSERT INTO " + schema + "." + table
                            + "_v2(id,company_id,available) VALUES(50,137,50)");
                    sql.execute("CREATE TABLE " + schema + ".migrate_" + table + " (LIKE " + schema + "."
                            + table + " INCLUDING ALL)");
                    sql.execute("INSERT INTO " + schema + ".migrate_" + table + " SELECT * FROM " + schema + "."
                            + table);
                }
                Map<String, String> legacyRows = fingerprint(sql, schema, "_v2");
                Map<String, Long> legacyOids = tableOids(sql, schema, "_v2");
                Map<String, String> workspaceRows = fingerprint(sql, schema, "migrate_", "");
                Map<String, Long> workspaceOids = tableOids(sql, schema, "migrate_", "");
                connection.setAutoCommit(false);
                sql.execute(migration(schema));
                sql.execute(prefixMigration(schema));
                connection.commit();
                assertThat(fingerprint(sql, schema, "_v2")).isEqualTo(legacyRows);
                assertThat(tableOids(sql, schema, "_v2")).isEqualTo(legacyOids);
                assertThat(fingerprint(sql, schema, "migrate_", "")).isEqualTo(workspaceRows);
                assertThat(tableOids(sql, schema, "migrate_", "")).isEqualTo(workspaceOids);
                for (String table : ORIGINAL_TABLES) {
                    assertThat(count(sql, "SELECT COUNT(*) FROM pg_class WHERE oid=TO_REGCLASS('"
                            + schema + "." + table + "_migrate')")).isZero();
                }
            } finally {
                connection.rollback();
                connection.setAutoCommit(true);
                sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    @Test
    void realMergeUsesAllSixMigrateTablesAndCallerTransactionWithTenantIsolation() throws Exception {
        DriverManagerDataSource source = isolatedSource();
        String schema = schema();
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement()) {
            try {
                createOriginals(sql, schema);
                NamedParameterJdbcTemplate jdbc = fixtureJdbc(source, schema);
                InventoryV2RebuildService rebuild = new InventoryV2RebuildService(jdbc, StockCatalogTestFixture.emptyCatalog());
                InventoryV2MergeService merge = new InventoryV2MergeService(jdbc, rebuild, null, StockCatalogTestFixture.emptyCatalog());
                for (String table : ORIGINAL_TABLES) {
                    rebuild.ensureTable("migrate_" + table);
                    sql.execute("INSERT INTO " + schema + ".migrate_" + table + " SELECT * FROM " + schema + "." + table);
                    sql.execute("UPDATE " + schema + ".migrate_" + table
                            + " SET available=20,on_hand=20,allocated=0 WHERE company_id=137");
                }
                Map<String, String> originalRows = fingerprint(sql, schema, "");
                merge.merge(RequestContext.of(137L, "test"), InventoryV2MergeRequest.builder().check(true).build());
                assertThat(fingerprint(sql, schema, "")).isEqualTo(originalRows);
                TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
                transaction.executeWithoutResult(status -> {
                    merge.merge(RequestContext.of(137L, "test"), InventoryV2MergeRequest.builder().check(false).build());
                    status.setRollbackOnly();
                });
                assertThat(fingerprint(sql, schema, "")).as("Rollback bao trọn cả sáu bảng gốc").isEqualTo(originalRows);
                transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                        InventoryV2MergeRequest.builder().check(false).build()));
                for (String table : ORIGINAL_TABLES) {
                    assertThat(count(sql, "SELECT COUNT(*) FROM " + schema + "." + table
                            + " WHERE company_id=137 AND available=20")).as(table).isEqualTo(1);
                    assertThat(count(sql, "SELECT COUNT(*) FROM " + schema + "." + table
                            + " WHERE company_id=138 AND available=30")).as(table + " tenant khác").isEqualTo(1);
                }
                sql.execute("UPDATE " + schema + ".migrate_lot_master SET expired_date='2026-11-01T00:00:00Z' WHERE company_id=137");
                Map<String, String> committed = fingerprint(sql, schema, "");
                assertThatThrownBy(() -> transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                        InventoryV2MergeRequest.builder().check(false).build())))
                        .isInstanceOf(IllegalStateException.class).hasMessageContaining("Ngày NSX/HSD");
                assertThat(fingerprint(sql, schema, "")).as("Sai ngày lô rollback cả các cặp đã xử lý trước").isEqualTo(committed);
            } finally {
                sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    private static void createOriginals(Statement sql, String schema) throws SQLException {
        sql.execute("CREATE SCHEMA " + schema);
        for (String table : ORIGINAL_TABLES) {
            sql.execute("CREATE TABLE " + schema + "." + table + "(id BIGINT PRIMARY KEY,company_id BIGINT,"
                    + "available NUMERIC,on_hand NUMERIC,item_site_id BIGINT,item_warehouse_id BIGINT,lot_id BIGINT,old_data TEXT,"
                    + "manufactured_at TIMESTAMPTZ,expired_date TIMESTAMPTZ,"
                    + "item_id BIGINT DEFAULT 20,site_id BIGINT DEFAULT 30,warehouse_id BIGINT DEFAULT 40,"
                    + "location_id BIGINT,unit VARCHAR DEFAULT 'EA',status INT DEFAULT 1,"
                    + "inv_header_id BIGINT,inv_transaction_id BIGINT,quantity NUMERIC,command VARCHAR,"
                    + "allocated NUMERIC,allocated_so NUMERIC,allocated_gi NUMERIC,"
                    + "average_cost NUMERIC,unit_cost NUMERIC,total_amount NUMERIC,"
                    + "create_date TIMESTAMPTZ DEFAULT NOW(),trans_date TIMESTAMPTZ)");
            sql.execute("INSERT INTO " + schema + "." + table
                    + "(id,company_id,available,on_hand,item_site_id,item_warehouse_id,lot_id)"
                    + " VALUES(10,137,10,10,10,10,10),(30,138,30,30,30,30,30)");
        }
        sql.execute("CREATE TABLE " + schema + ".item(id BIGINT,company_id BIGINT,code VARCHAR)");
        sql.execute("CREATE TABLE " + schema + ".inv_header(id BIGINT,company_id BIGINT,code VARCHAR,"
                + "status INT,trans_date TIMESTAMPTZ)");
        sql.execute("CREATE TABLE " + schema + ".config(id BIGINT,company_id BIGINT,type VARCHAR,"
                + "config TEXT,status INT,create_date TIMESTAMPTZ)");
        sql.execute("INSERT INTO " + schema + ".config VALUES(1,137,'item_site','{\"type\":\"SITE\"}',1,NOW())");
    }

    /** Chỉ thay schema fixture; mọi SQL, tham số và thứ tự gọi từ service thật vẫn được thực thi. */
    private static NamedParameterJdbcTemplate fixtureJdbc(DataSource source, String schema) {
        return new NamedParameterJdbcTemplate(source) {
            @Override
            public void query(String sql, Map<String, ?> params, RowCallbackHandler callback) {
                super.query(sql.replace("scm_inv_service", schema), parameters(params), callback);
            }

            private Map<String, ?> parameters(Map<String, ?> params) {
                Map<String, Object> result = new HashMap<>(params);
                if ("scm_inv_service".equals(result.get("schema"))) result.put("schema", schema);
                return result;
            }
            @Override
            public int update(String sql, Map<String, ?> params) {
                return super.update(sql.replace("scm_inv_service", schema), parameters(params));
            }
            @Override
            public List<Map<String, Object>> queryForList(String sql, Map<String, ?> params) {
                return super.queryForList(sql.replace("scm_inv_service", schema), parameters(params));
            }
            @Override
            public <T> List<T> queryForList(String sql, Map<String, ?> params, Class<T> type) {
                return super.queryForList(sql.replace("scm_inv_service", schema), parameters(params), type);
            }
            @Override
            public <T> T queryForObject(String sql, Map<String, ?> params, Class<T> type) {
                return super.queryForObject(sql.replace("scm_inv_service", schema), parameters(params), type);
            }
            @Override
            public Map<String, Object> queryForMap(String sql, Map<String, ?> params) {
                return super.queryForMap(sql.replace("scm_inv_service", schema), parameters(params));
            }
        };
    }

    private static Map<String, String> fingerprint(Statement sql, String schema, String suffix) throws SQLException {
        return fingerprint(sql, schema, "", suffix);
    }

    private static Map<String, String> fingerprint(Statement sql, String schema, String prefix, String suffix)
            throws SQLException {
        Map<String, String> result = new LinkedHashMap<>();
        for (String table : ORIGINAL_TABLES) {
            try (ResultSet rows = sql.executeQuery("SELECT JSONB_AGG(TO_JSONB(t) ORDER BY id)::TEXT FROM "
                    + schema + "." + prefix + table + suffix + " t")) {
                assertThat(rows.next()).isTrue();
                result.put(table, rows.getString(1));
            }
        }
        return result;
    }

    private static Map<String, Long> tableOids(Statement sql, String schema, String suffix) throws SQLException {
        return tableOids(sql, schema, "", suffix);
    }

    private static Map<String, Long> tableOids(Statement sql, String schema, String prefix, String suffix)
            throws SQLException {
        Map<String, Long> result = new LinkedHashMap<>();
        for (String table : ORIGINAL_TABLES) {
            result.put(table, count(sql, "SELECT TO_REGCLASS('" + schema + "." + prefix + table + suffix
                    + "')::OID::BIGINT"));
        }
        return result;
    }

    private static long count(Statement sql, String query) throws SQLException {
        try (ResultSet rows = sql.executeQuery(query)) {
            assertThat(rows.next()).isTrue();
            return rows.getLong(1);
        }
    }

    private static String migration(String schema) throws Exception {
        try (InputStream stream = InventoryMigratePostgresIntegrationTest.class.getResourceAsStream(
                "/db/migration/V20261030_00__rename_inventory_work_tables_to_migrate.sql")) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("scm_inv_service", schema);
        }
    }

    private static String prefixMigration(String schema) throws Exception {
        try (InputStream stream = InventoryMigratePostgresIntegrationTest.class.getResourceAsStream(
                "/db/migration/V20261030_01__prefix_inventory_migrate_work_tables.sql")) {
            assertThat(stream).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("scm_inv_service", schema);
        }
    }

    private static String schema() {
        return "inventory_migrate_" + UUID.randomUUID().toString().replace("-", "");
    }
}
