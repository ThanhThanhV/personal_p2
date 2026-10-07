package com.xdp.inv.repository;

import org.junit.jupiter.api.Disabled;

import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/** Kiem chung Hibernate update bo sung cot va index vao bang da ton tai. */
@DataJpaTest
@ContextConfiguration(classes = AuditAdjustmentOptionsRepoJpaTest.TestApplication.class,
        initializers = AuditEntitySchemaUpdateTest.PrecreateTables.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:audit_entity_update;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.properties.hibernate.default_schema=scm_inv_service_h2",
        "spring.jpa.hibernate.ddl-auto=update", "spring.flyway.enabled=false", "TZ=Asia/Ho_Chi_Minh"
})
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class AuditEntitySchemaUpdateTest {
    @Autowired EntityManager em;

    static class PrecreateTables implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            // Gia lap DB cu: ba bang da co, nhung chua co cot/index cua migration moi.
            try (var connection = DriverManager.getConnection(
                    "jdbc:h2:mem:audit_entity_update;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
                 var statement = connection.createStatement()) {
                statement.execute("CREATE SCHEMA IF NOT EXISTS scm_inv_service_h2");
                for (String table : new String[]{"inv_transaction", "inv_audit", "inv_audit_detail"}) {
                    statement.execute("CREATE TABLE scm_inv_service_h2." + table + " (id BIGINT PRIMARY KEY)");
                }
            } catch (SQLException exception) {
                throw new IllegalStateException("Khong tao duoc fixture schema cu", exception);
            }
        }
    }

    @Test
    void hibernateUpdateThemCotVaBonIndexKiemKe() {
        em.unwrap(Session.class).doWork(connection -> {
            var metadata = connection.getMetaData();
            try (var columns = metadata.getColumns(null, "scm_inv_service_h2", "inv_transaction", "ref_type")) {
                assertThat(columns.next()).isTrue();
                assertThat(columns.getInt("DATA_TYPE")).isEqualTo(Types.VARCHAR);
                assertThat(columns.getInt("COLUMN_SIZE")).isEqualTo(50);
            }
            try (var columns = metadata.getColumns(null, "scm_inv_service_h2", "inv_audit", "location_id")) {
                assertThat(columns.next()).isTrue();
                assertThat(columns.getInt("DATA_TYPE")).isEqualTo(Types.BIGINT);
            }
            assertIndex(metadata, "inv_transaction", "inv_transaction_idx_ref",
                    "company_id", "ref_type", "ref_id");
            assertIndex(metadata, "inv_audit", "inv_audit_idx_adjustment_picker",
                    "company_id", "status", "id");
            assertIndex(metadata, "inv_audit_detail", "inv_audit_detail_idx_adjustment_picker",
                    "company_id", "id");
            assertIndex(metadata, "inv_audit", "inv_audit_idx_storage",
                    "company_id", "site_id", "warehouse_id", "location_id");
        });
    }

    private void assertIndex(java.sql.DatabaseMetaData metadata, String table, String index, String... expectedColumns)
            throws SQLException {
        Map<Short, String> columns = new TreeMap<>();
        try (var indexes = metadata.getIndexInfo(null, "scm_inv_service_h2", table, false, false)) {
            while (indexes.next()) {
                if (index.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) {
                    columns.put(indexes.getShort("ORDINAL_POSITION"), indexes.getString("COLUMN_NAME"));
                }
            }
        }
        assertThat(columns.values()).containsExactly(expectedColumns);
    }
}
