package com.xdp.inv.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Savepoint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Thuc thi baseline serial tren PostgreSQL that trong schema tam va luon rollback.
 * Test bao phu database moi, item legacy va preflight khong cho xoa bang co du lieu.
 */
@EnabledIf("databaseConfigured")
class SerialSchemaPostgresMigrationSmokeTest {

    private static final String MIGRATION =
            "db/migration/V20260917_01__recreate_serial_schema.sql";

    @Test
    void migrationCreatesFinalSchemaAndConvertsLegacyItemFlags() throws Exception {
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try {
                String freshSchema = schemaName("fresh");
                createBaseTables(connection, freshSchema, false);
                executeMigration(connection, freshSchema);
                verifyFinalSchema(connection, freshSchema);

                String legacySchema = schemaName("legacy");
                createBaseTables(connection, legacySchema, true);
                insertLegacyItems(connection, legacySchema);
                executeMigration(connection, legacySchema);
                verifyFinalSchema(connection, legacySchema);
                verifyLegacyItemConversion(connection, legacySchema);
            } finally {
                connection.rollback();
            }
        }
    }

    @Test
    void migrationStopsBeforeChangesWhenAnySerialTableContainsData() throws Exception {
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try {
                String schema = schemaName("preflight");
                createBaseTables(connection, schema, false);
                try (var statement = connection.createStatement()) {
                    statement.execute("CREATE TABLE " + schema + ".serial (id BIGINT PRIMARY KEY)");
                    statement.executeUpdate("INSERT INTO " + schema + ".serial VALUES (1)");
                }

                Savepoint beforeMigration = connection.setSavepoint();
                assertThatThrownBy(() -> executeMigration(connection, schema))
                        .isInstanceOf(java.sql.SQLException.class)
                        .hasMessageContaining("con du lieu");
                connection.rollback(beforeMigration);

                assertThat(columnExists(connection, schema, "item", "serial_supplier_required"))
                        .as("preflight phai dung truoc khi them cot Item")
                        .isFalse();
                try (var statement = connection.createStatement();
                     var result = statement.executeQuery("SELECT COUNT(*) FROM " + schema + ".serial")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getLong(1)).isEqualTo(1L);
                }
            } finally {
                connection.rollback();
            }
        }
    }

    private static Connection openConnection() throws Exception {
        return DriverManager.getConnection(
                setting("SERIAL_MIGRATION_DB_URL", "MANUAL_LOT_DB_URL"),
                setting("SERIAL_MIGRATION_DB_USERNAME", "MANUAL_LOT_DB_USERNAME"),
                setting("SERIAL_MIGRATION_DB_PASSWORD", "MANUAL_LOT_DB_PASSWORD"));
    }

    private static void createBaseTables(Connection connection, String schema, boolean legacy)
            throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("SET LOCAL lock_timeout = '5s'");
            statement.execute("SET LOCAL statement_timeout = '60s'");
            statement.execute("CREATE SCHEMA " + schema);
            statement.execute("CREATE TABLE " + schema + ".item ("
                    + "id BIGINT PRIMARY KEY, company_id BIGINT NOT NULL"
                    + (legacy
                    ? ", serial_required BOOLEAN, supplier_serial_required BOOLEAN, system_serial BOOLEAN"
                    : "")
                    + ")");
            statement.execute("CREATE TABLE " + schema
                    + ".inv_header (id BIGINT PRIMARY KEY, code VARCHAR(255))");
            statement.execute("CREATE TABLE " + schema
                    + ".inv_transaction (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE " + schema + ".system_sequence ("
                    + "id BIGINT PRIMARY KEY, cid BIGINT, code VARCHAR(50), current_value BIGINT)");
        }
    }

    private static void insertLegacyItems(Connection connection, String schema) throws Exception {
        try (var statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO " + schema + ".item ("
                    + "id, company_id, serial_required, supplier_serial_required, system_serial) VALUES "
                    + "(1, 137, TRUE, FALSE, FALSE), "
                    + "(2, 137, TRUE, TRUE, TRUE), "
                    + "(3, 137, FALSE, TRUE, FALSE), "
                    + "(4, 137, NULL, NULL, NULL)");
        }
    }

    private static void executeMigration(Connection connection, String schema) throws Exception {
        ClassPathResource migration = new ClassPathResource(MIGRATION);
        String sql = new String(migration.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                .replace("scm_inv_service", schema);
        // PostgreSQL JDBC gui ca script trong mot simple-query nen giu nguyen
        // duoc cac khoi DO $$ ... $$; ma ScriptUtils tach sai tai dau cham phay.
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static void verifyFinalSchema(Connection connection, String schema) throws Exception {
        assertThat(tableExists(connection, schema, "serial")).isTrue();
        assertThat(tableExists(connection, schema, "serial_inventory")).isTrue();
        assertThat(tableExists(connection, schema, "serial_transaction")).isTrue();
        assertThat(columnExists(connection, schema, "item", "serial_supplier_required")).isTrue();
        assertThat(columnExists(connection, schema, "inv_transaction", "data")).isTrue();

        assertThat(indexExists(connection, schema, "uk_serial_company_normalized_code")).isTrue();
        assertThat(indexExists(connection, schema, "uk_serial_company_normalized_supplier_code")).isTrue();
        assertThat(indexExists(connection, schema, "uk_serial_inventory_company_serial")).isTrue();
        assertThat(indexExists(connection, schema, "uk_serial_transaction_draft_reservation")).isTrue();
        assertThat(indexExists(connection, schema, "uk_system_sequence_cid_code")).isTrue();

        try (var statement = connection.createStatement()) {
            assertThat(statement.executeUpdate("INSERT INTO " + schema + ".serial ("
                    + "id, company_id, item_id, item_code, serial_code, source_type, state) VALUES "
                    + "(100, 137, 10, 'ITEM-10', 'SERIAL-100', 'system', 'DRAFT')"))
                    .isEqualTo(1);
        }

        assertSqlRejected(connection, "INSERT INTO " + schema + ".serial ("
                + "id, company_id, item_id, item_code, serial_code, source_type, state) VALUES "
                + "(101, 137, 10, 'ITEM-10', 'SERIAL_XXXXXXXX', 'system', 'DRAFT')");
        assertSqlRejected(connection, "INSERT INTO " + schema + ".serial ("
                + "id, company_id, item_id, item_code, serial_code, source_type, state) VALUES "
                + "(102, 137, 10, 'ITEM-10', 'serial-100', 'system', 'DRAFT')");
        assertSqlRejected(connection, "INSERT INTO " + schema + ".serial ("
                + "id, company_id, item_id, item_code, serial_code, source_type, state) VALUES "
                + "(103, 137, 10, 'ITEM-10', 'SERIAL-103', 'supplier', 'DRAFT')");
        assertSqlRejected(connection, "INSERT INTO " + schema + ".item ("
                + "id, company_id, serial_required, serial_supplier_required) VALUES "
                + "(10, 137, FALSE, TRUE)");

        try (var statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO " + schema + ".serial_inventory ("
                    + "id, company_id, item_id, serial_id, state) VALUES "
                    + "(200, 137, 10, 100, 'AVAILABLE')");
            statement.executeUpdate("INSERT INTO " + schema + ".serial_transaction ("
                    + "id, company_id, item_id, serial_id, state) VALUES "
                    + "(300, 137, 10, 100, 'DRAFT')");
        }
        assertSqlRejected(connection, "INSERT INTO " + schema + ".serial_inventory ("
                + "id, company_id, item_id, serial_id, state) VALUES "
                + "(201, 137, 10, 100, 'AVAILABLE')");
        assertSqlRejected(connection, "INSERT INTO " + schema + ".serial_transaction ("
                + "id, company_id, item_id, serial_id, state) VALUES "
                + "(301, 137, 10, 100, 'DRAFT')");
    }

    private static void verifyLegacyItemConversion(Connection connection, String schema)
            throws Exception {
        try (var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT id, serial_required, serial_supplier_required "
                     + "FROM " + schema + ".item ORDER BY id")) {
            assertItemPolicy(result, 1L, true, true);
            assertItemPolicy(result, 2L, true, true);
            assertItemPolicy(result, 3L, false, false);
            assertItemPolicy(result, 4L, false, false);
            assertThat(result.next()).isFalse();
        }
        assertThat(columnExists(connection, schema, "item", "supplier_serial_required")).isFalse();
        assertThat(columnExists(connection, schema, "item", "system_serial")).isFalse();
    }

    private static void assertItemPolicy(
            ResultSet result,
            long id,
            boolean serialRequired,
            boolean serialSupplierRequired
    ) throws Exception {
        assertThat(result.next()).isTrue();
        assertThat(result.getLong("id")).isEqualTo(id);
        assertThat(result.getBoolean("serial_required")).isEqualTo(serialRequired);
        assertThat(result.getBoolean("serial_supplier_required"))
                .isEqualTo(serialSupplierRequired);
    }

    private static void assertSqlRejected(Connection connection, String sql) throws Exception {
        Savepoint beforeInvalidStatement = connection.setSavepoint();
        assertThatThrownBy(() -> {
            try (var statement = connection.createStatement()) {
                statement.executeUpdate(sql);
            }
        }).isInstanceOf(java.sql.SQLException.class);
        connection.rollback(beforeInvalidStatement);
    }

    private static boolean tableExists(
            Connection connection,
            String schema,
            String table
    ) throws Exception {
        try (var result = connection.getMetaData().getTables(null, schema, table, null)) {
            return result.next();
        }
    }

    private static boolean columnExists(
            Connection connection,
            String schema,
            String table,
            String column
    ) throws Exception {
        try (var result = connection.getMetaData().getColumns(null, schema, table, column)) {
            return result.next();
        }
    }

    private static boolean indexExists(
            Connection connection,
            String schema,
            String index
    ) throws Exception {
        try (var statement = connection.prepareStatement("SELECT EXISTS ("
                + "SELECT 1 FROM pg_indexes WHERE schemaname = ? AND indexname = ?)")) {
            statement.setString(1, schema);
            statement.setString(2, index);
            try (var result = statement.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }

    private static String schemaName(String scenario) {
        return "scm_inv_serial_" + scenario + "_" + Long.toUnsignedString(System.nanoTime());
    }

    static boolean databaseConfigured() {
        return !setting("SERIAL_MIGRATION_DB_URL", "MANUAL_LOT_DB_URL").isBlank()
                && !setting("SERIAL_MIGRATION_DB_USERNAME", "MANUAL_LOT_DB_USERNAME").isBlank()
                && !setting("SERIAL_MIGRATION_DB_PASSWORD", "MANUAL_LOT_DB_PASSWORD").isBlank();
    }

    private static String setting(String primary, String fallback) {
        String value = System.getenv(primary);
        if (value == null || value.isBlank()) {
            value = System.getenv(fallback);
        }
        return value == null ? "" : value.trim();
    }
}
