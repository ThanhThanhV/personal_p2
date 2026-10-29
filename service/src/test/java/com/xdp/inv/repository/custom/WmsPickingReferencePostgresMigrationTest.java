package com.xdp.inv.repository.custom;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Chỉ chạy trên DB test riêng; mọi bảng là TEMP và luôn rollback. */
@EnabledIfEnvironmentVariable(named = "WMS_PICKING_MIGRATION_TEST", matches = "true")
class WmsPickingReferencePostgresMigrationTest {

    private static final String MIGRATION =
            "db/migration/V20261016_01__add_inv_transaction_picking_execution_id.sql";

    @Test
    void migratesOnlyStoredSelectionsAndPreservesMetadataAndExistingColumn() throws Exception {
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try {
                createTemporaryTable(connection);
                try (PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO pg_temp.inv_transaction (id, company_id, data) VALUES (?, ?, ?)")) {
                    Map<Long, String> snapshots = new HashMap<>();
                    snapshots.put(1L, null);
                    snapshots.put(2L, "");
                    snapshots.put(3L, "{\"serialPolicy\":{\"required\":true}}");
                    snapshots.put(4L, "{\"pickingExecutionId\":694494440468992,\"serialPolicy\":{\"required\":true}}");
                    snapshots.put(5L, "{\"pickingExecutionId\":\"9223372036854775807\"}");
                    snapshots.put(6L, "legacy metadata pickingExecutionId");
                    snapshots.put(7L, "{\"pickingExecutionId\":30.0}");
                    for (Map.Entry<Long, String> entry : snapshots.entrySet()) {
                        insert.setLong(1, entry.getKey());
                        insert.setLong(2, 137L);
                        insert.setString(3, entry.getValue());
                        insert.addBatch();
                    }
                    insert.executeBatch();
                }

                executeMigration(connection);

                Map<Long, Long> selections = new HashMap<>();
                Map<Long, String> data = new HashMap<>();
                try (var statement = connection.createStatement();
                     var result = statement.executeQuery(
                             "SELECT id, picking_execution_id, data FROM pg_temp.inv_transaction")) {
                    while (result.next()) {
                        selections.put(result.getLong(1), result.getObject(2, Long.class));
                        data.put(result.getLong(1), result.getString(3));
                    }
                }
                assertThat(selections).containsEntry(1L, null).containsEntry(2L, null)
                        .containsEntry(3L, null).containsEntry(6L, null)
                        .containsEntry(4L, 694494440468992L)
                        .containsEntry(5L, Long.MAX_VALUE).containsEntry(7L, 30L);
                assertThat(data.get(4L)).isEqualTo(
                        "{\"pickingExecutionId\":694494440468992,\"serialPolicy\":{\"required\":true}}");
                assertThat(data.get(6L)).isEqualTo("legacy metadata pickingExecutionId");
                try (var statement = connection.createStatement()) {
                    statement.executeUpdate(
                            "UPDATE pg_temp.inv_transaction SET picking_execution_id = 31 WHERE id = 7");
                    statement.executeUpdate(
                            "INSERT INTO pg_temp.inv_transaction (id, company_id) VALUES (8, 138)");
                }

                executeMigration(connection);

                try (var statement = connection.createStatement();
                     var result = statement.executeQuery(
                             "SELECT picking_execution_id FROM pg_temp.inv_transaction WHERE id = 7")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getLong(1)).isEqualTo(31L);
                }
            } finally {
                connection.rollback();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1.1", "\"abc\"", "9223372036854775808", "true", "[]", "null"})
    void invalidExplicitSnapshotStopsMigrationInsteadOfLosingSelection(String value) throws Exception {
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try {
                createTemporaryTable(connection);
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO pg_temp.inv_transaction (id, company_id, data) VALUES (1, 137, ?)")) {
                    statement.setString(1, "{\"pickingExecutionId\":" + value + "}");
                    statement.executeUpdate();
                }

                assertThatThrownBy(() -> executeMigration(connection))
                        .isInstanceOf(SQLException.class)
                        .hasMessageContaining("Invalid GI pickingExecutionId snapshot");
            } finally {
                connection.rollback();
            }
        }
    }

    private Connection openConnection() throws SQLException {
        String url = System.getenv("WMS_PICKING_TEST_DB_URL");
        assertThat(url != null && url.matches("jdbc:postgresql://[^/]+/[^?]*(?i:test)[^?]*(\\?.*)?"))
                .as("Chỉ cho phép URL PostgreSQL của DB test riêng")
                .isTrue();
        Properties properties = new Properties();
        String username = System.getenv("WMS_PICKING_TEST_DB_USERNAME");
        String password = System.getenv("WMS_PICKING_TEST_DB_PASSWORD");
        if (username != null) {
            properties.setProperty("user", username);
        }
        if (password != null) {
            properties.setProperty("password", password);
        }
        return DriverManager.getConnection(url, properties);
    }

    private void createTemporaryTable(Connection connection) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute("SET LOCAL lock_timeout = '5s'");
            statement.execute("SET LOCAL statement_timeout = '30s'");
            statement.execute("CREATE TEMP TABLE inv_transaction ("
                    + "id BIGINT PRIMARY KEY, company_id BIGINT NOT NULL, data TEXT) ON COMMIT DROP");
        }
    }

    private void executeMigration(Connection connection) throws Exception {
        String sql;
        try (var input = new ClassPathResource(MIGRATION).getInputStream()) {
            sql = new String(input.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("scm_inv_service", "pg_temp");
        }
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
