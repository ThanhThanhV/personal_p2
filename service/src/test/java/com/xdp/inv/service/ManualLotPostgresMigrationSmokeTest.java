package com.xdp.inv.service;

import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Chạy opt-in toàn bộ migration trên PostgreSQL thật và luôn rollback. */
@EnabledIf("databaseConfigured")
class ManualLotPostgresMigrationSmokeTest {

    @Test
    void foundationMigrationExecutesAgainstPostgresAndRollsBack() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                setting("MANUAL_LOT_DB_URL"),
                setting("MANUAL_LOT_DB_USERNAME"),
                setting("MANUAL_LOT_DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            try {
                String schema = "scm_inv_manual_lot_test_" + System.nanoTime();
                try (var statement = connection.createStatement()) {
                    statement.execute("SET LOCAL lock_timeout = '5s'");
                    statement.execute("SET LOCAL statement_timeout = '30s'");
                    statement.execute("CREATE SCHEMA " + schema);
                    statement.execute("CREATE TABLE " + schema + ".item ("
                            + "company_id BIGINT NOT NULL, id BIGINT NOT NULL, name TEXT, "
                            + "code TEXT, unit TEXT, pricing_method TEXT, status INTEGER, "
                            + "lot_managed BOOLEAN NOT NULL DEFAULT FALSE, "
                            + "serial_required BOOLEAN NOT NULL DEFAULT FALSE, "
                            + "serial_supplier_required BOOLEAN NOT NULL DEFAULT FALSE, "
                            + "goods_group_id BIGINT, goods_type_id BIGINT, "
                            + "PRIMARY KEY (id))");
                    statement.execute("CREATE TABLE " + schema + ".inv_transaction ("
                            + "company_id BIGINT NOT NULL, id BIGINT, ref_id BIGINT, ref_code TEXT, "
                            + "ref_header_code TEXT, inv_header_id BIGINT, item_id BIGINT, "
                            + "pricing_method TEXT, site_id BIGINT, warehouse_id BIGINT, "
                            + "location_id BIGINT, location_path TEXT, location_type TEXT, "
                            + "lot_id BIGINT, coa_id BIGINT, sob_id BIGINT, debit TEXT, credit TEXT, "
                            + "quantity NUMERIC, total_amount NUMERIC, cost_variance_amount NUMERIC, "
                            + "adjust_diff_amount NUMERIC, unit_cost NUMERIC, unit TEXT, "
                            + "item_packaging_id BIGINT, packaging_code TEXT, packaging_barcode TEXT, "
                            + "packaging_selection_source TEXT, description TEXT, create_by TEXT, "
                            + "create_date TIMESTAMPTZ, modified_date TIMESTAMPTZ, update_by TEXT)");
                    statement.execute("CREATE TABLE " + schema + ".lot_master ("
                            + "company_id BIGINT NOT NULL, id BIGINT PRIMARY KEY, code TEXT, "
                            + "quantity NUMERIC, available NUMERIC, unit_cost NUMERIC)");
                }
                ClassPathResource migration = new ClassPathResource(
                        "db/migration/V20260915_01__add_manual_lot_catalog_foundation.sql");
                String sql = new String(migration.getInputStream().readAllBytes(),
                        StandardCharsets.UTF_8).replace("scm_inv_service", schema);
                ScriptUtils.executeSqlScript(connection,
                        new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8)));

                verifyCatalogCrudAndSearch(connection, schema);
                verifyItemSuggestReturnsManualLotFlag(connection, schema);
                verifyBindingRequiresItemInSameCompany(connection, schema);
                verifyInvTransactionHeaderList(connection, schema);
            } finally {
                connection.rollback();
            }
        }
    }

    private static void verifyBindingRequiresItemInSameCompany(Connection connection, String schema)
            throws SQLException {
        try (var statement = connection.createStatement()) {
            assertThat(statement.executeUpdate("INSERT INTO " + schema + ".lot_binding ("
                    + "id, company_id, lot_catalog_id, item_id, site_id, warehouse_id, binding_level) "
                    + "VALUES (701, 137, 502, 10, 20, 30, 'WAREHOUSE')")).isEqualTo(1);
        }
        Savepoint wrongCompany = connection.setSavepoint();
        assertThatThrownBy(() -> {
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO " + schema + ".lot_binding ("
                        + "id, company_id, lot_catalog_id, item_id, site_id, warehouse_id, binding_level) "
                        + "VALUES (702, 138, 502, 10, 20, 30, 'WAREHOUSE')");
            }
        }).isInstanceOfSatisfying(SQLException.class,
                error -> assertThat(error.getSQLState()).isEqualTo("23503"));
        connection.rollback(wrongCompany);
    }

    private static void verifyItemSuggestReturnsManualLotFlag(Connection connection, String schema)
            throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE " + schema + ".category ("
                    + "id BIGINT PRIMARY KEY, item_type TEXT, account_id TEXT, "
                    + "cogs_account TEXT, revenue_account TEXT)");
            statement.execute("CREATE TABLE " + schema + ".item_exchange ("
                    + "id BIGINT, company_id BIGINT, item_id BIGINT, status INTEGER, "
                    + "from_unit TEXT, to_unit TEXT, rate NUMERIC, modified_date TIMESTAMPTZ)");
            statement.executeUpdate("INSERT INTO " + schema + ".category VALUES "
                    + "(11, NULL, 'ACC', 'COGS', 'REV'), "
                    + "(12, 'STOCK', NULL, NULL, NULL)");
            statement.executeUpdate("INSERT INTO " + schema
                    + ".item (company_id, id, name, code, unit, pricing_method, status, "
                    + "goods_group_id, goods_type_id, use_manual_lot, lot_managed, "
                    + "serial_required, serial_supplier_required) VALUES "
                    + "(137, 10, 'Item 10', 'ITEM-10', 'EA', 'LOT', 1, 11, 12, "
                    + "TRUE, TRUE, TRUE, TRUE)");
        }

        Query query = Arrays.stream(ItemRepo.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("getSuggest"))
                .findFirst().orElseThrow().getAnnotation(Query.class);
        String sql = query.value()
                .replace("{h-schema}", schema + ".")
                .replace(":companyId", "137")
                .replace(":ignoreItemTypes", "('#')")
                .replace(":itemTypes", "('STOCK')")
                .replace(":itemIds", "(10)")
                .replace(":keyword", "'#'");

        try (var statement = connection.createStatement();
             var result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            assertThat(result.getLong("id")).isEqualTo(10L);
            assertThat(result.getBoolean("useManualLot")).isTrue();
            assertThat(result.getBoolean("lotManaged")).isTrue();
            assertThat(result.getBoolean("serialRequired")).isTrue();
            assertThat(result.getBoolean("serialSupplierRequired")).isTrue();
            assertThat(result.next()).isFalse();
        }
    }

    private static void verifyCatalogCrudAndSearch(Connection connection, String schema)
            throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO " + schema + ".lot_catalog ("
                    + "id, company_id, code, normalized_code, name, valid_from, valid_to, status) "
                    + "VALUES (501, 137, 'LOT-ACTIVE', 'LOT-ACTIVE', 'Active lot', "
                    + "TIMESTAMPTZ '2026-09-01T00:00:00Z', "
                    + "TIMESTAMPTZ '2026-10-01T00:00:00Z', 1), "
                    + "(502, 137, 'LOT-INACTIVE', 'LOT-INACTIVE', 'Inactive lot', "
                    + "TIMESTAMPTZ '2026-09-01T00:00:00Z', "
                    + "TIMESTAMPTZ '2026-10-01T00:00:00Z', 0)");
        }

        List<String> codes = new ArrayList<>();
        try (var statement = connection.prepareStatement("SELECT code FROM " + schema
                + ".lot_catalog WHERE company_id = ? "
                + "AND (UPPER(code) LIKE UPPER(?) OR UPPER(COALESCE(name, '')) LIKE UPPER(?)) "
                + "AND status IN (1, 0) ORDER BY code")) {
            statement.setLong(1, 137L);
            statement.setString(2, "%LOT%");
            statement.setString(3, "%LOT%");
            try (var result = statement.executeQuery()) {
                while (result.next()) {
                    codes.add(result.getString("code"));
                }
            }
        }
        assertThat(codes).containsExactly("LOT-ACTIVE", "LOT-INACTIVE");

        try (var statement = connection.createStatement()) {
            assertThat(statement.executeUpdate("UPDATE " + schema
                    + ".lot_catalog SET status = 0, name = 'Stopped' "
                    + "WHERE company_id = 137 AND id = 501")).isEqualTo(1);
        }

        Savepoint invalidCode = connection.setSavepoint();
        assertThatThrownBy(() -> {
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO " + schema + ".lot_catalog ("
                        + "id, company_id, code, normalized_code, valid_from, valid_to, status) "
                        + "VALUES (503, 137, 'LOT 03', 'LOT 03', "
                        + "TIMESTAMPTZ '2026-09-01T00:00:00Z', "
                        + "TIMESTAMPTZ '2026-10-01T00:00:00Z', 1)");
            }
        }).isInstanceOf(SQLException.class);
        connection.rollback(invalidCode);
    }

    private static void verifyInvTransactionHeaderList(Connection connection, String schema)
            throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE " + schema
                    + ".site (company_id BIGINT, id BIGINT, code TEXT)");
            statement.execute("CREATE TABLE " + schema
                    + ".warehouse (company_id BIGINT, id BIGINT, code TEXT)");
            statement.execute("CREATE TABLE " + schema
                    + ".warehouse_location (company_id BIGINT, id BIGINT, code TEXT)");
            statement.execute("CREATE TABLE " + schema + ".item_warehouse ("
                    + "id BIGINT, company_id BIGINT, item_id BIGINT, site_id BIGINT, "
                    + "warehouse_id BIGINT, location_id BIGINT, status INTEGER, "
                    + "available NUMERIC, modified_date TIMESTAMPTZ)");
            statement.executeUpdate("INSERT INTO " + schema
                    + ".site VALUES (137, 20, 'SITE-20')");
            statement.executeUpdate("INSERT INTO " + schema
                    + ".warehouse VALUES (137, 30, 'WH-30')");
            statement.executeUpdate("INSERT INTO " + schema
                    + ".lot_master (company_id, id, code, quantity, available, unit_cost) VALUES "
                    + "(137, 801, 'AUTO-LOT-01', 10, 10, 5), "
                    + "(137, 901, 'LOT-ACTIVE', 20, 20, 6)");
            statement.executeUpdate("INSERT INTO " + schema + ".inv_transaction ("
                    + "company_id, id, inv_header_id, item_id, site_id, warehouse_id, lot_id, "
                    + "use_manual_lot, selected_lot_catalog_id, quantity, total_amount, unit_cost, "
                    + "unit, create_date) VALUES "
                    + "(137, 1001, 7001, 10, 20, 30, 801, FALSE, NULL, 10, 50, 5, 'EA', NOW()), "
                    + "(137, 1002, 7001, 10, 20, 30, 901, TRUE, 501, 20, 120, 6, 'EA', NOW())");
        }

        Query query = Arrays.stream(InvTransactionRepo.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("findByCompanyIdAndInvHeader"))
                .filter(method -> method.getParameterCount() == 4)
                .findFirst().orElseThrow().getAnnotation(Query.class);
        String sql = query.value()
                .replace("{h-schema}", schema + ".")
                .replace(":invHeaderId", "7001")
                .replace(":keyword", "'#'")
                .replace(":status", "-1")
                .replace(":cid", "137");

        Map<Long, Map<String, Object>> rows = new HashMap<>();
        try (var statement = connection.createStatement();
             var result = statement.executeQuery(sql)) {
            while (result.next()) {
                Map<String, Object> row = new HashMap<>();
                row.put("lotId", result.getObject("lotId"));
                row.put("lotCode", result.getString("lotCode"));
                row.put("useManualLot", result.getBoolean("useManualLot"));
                row.put("selectedLotCatalogId", result.getObject("selectedLotCatalogId"));
                row.put("selectedLotCatalogCode", result.getString("selectedLotCatalogCode"));
                rows.put(result.getLong("id"), row);
            }
        }

        assertThat(rows.get(1001L))
                .containsEntry("lotId", 801L)
                .containsEntry("lotCode", "AUTO-LOT-01")
                .containsEntry("useManualLot", false)
                .containsEntry("selectedLotCatalogId", null)
                .containsEntry("selectedLotCatalogCode", null);
        assertThat(rows.get(1002L))
                .containsEntry("lotId", 901L)
                .containsEntry("lotCode", "LOT-ACTIVE")
                .containsEntry("useManualLot", true)
                .containsEntry("selectedLotCatalogId", 501L)
                .containsEntry("selectedLotCatalogCode", "LOT-ACTIVE");
    }

    static boolean databaseConfigured() {
        return !setting("MANUAL_LOT_DB_URL").isBlank()
                && !setting("MANUAL_LOT_DB_USERNAME").isBlank()
                && !setting("MANUAL_LOT_DB_PASSWORD").isBlank();
    }

    private static String setting(String name) {
        String value = System.getenv(name);
        return value == null ? "" : value.trim();
    }
}
