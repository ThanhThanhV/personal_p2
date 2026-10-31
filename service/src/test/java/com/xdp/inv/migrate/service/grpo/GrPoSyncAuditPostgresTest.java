package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.migrate.service.syncaudit.GrPoSyncAuditService;

import com.xdp.inv.migrate.dto.syncaudit.GrPoSyncAuditRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Kiểm tra SQL thật trên cluster test riêng; không đọc cấu hình hoặc dữ liệu runtime. */
@EnabledIfEnvironmentVariable(named = "GR_PO_AUDIT_POSTGRES_TEST", matches = "true")
class GrPoSyncAuditPostgresTest {

    @Test
    void newerWarehouseApprovalWinsOldSyncFailureByCreationAndPendingIsNotSuccess() throws Exception {
        fixture("text", (statement, jdbc, service) -> {
            statement.execute("INSERT INTO fixture.inv_header VALUES"
                    + "(1,137,'GR-01',1,'scm-po-service','GR-PO','2026-10-01',NULL)");
            statement.execute("INSERT INTO fixture.log_sync_data"
                    + "(id,company_id,code,state,method,create_date,end_date,type) VALUES"
                    + "(99,137,'GR-01','ERROR','old slow sync','2026-10-01','2026-10-30','GR-PO'),"
                    + "(1,137,'GR-01','SUCCESS','approved','2026-10-02','2026-10-02','GR'),"
                    + "(2,138,'GR-01','ERROR','other tenant','2026-10-03','2026-10-03','GR'),"
                    + "(3,137,'GR-02','SUCCESS','unrelated GR','2026-10-03','2026-10-03','GR'),"
                    + "(4,137,'GR-03','INIT','running','2026-10-03',NULL,'GR_PO')");
            Map<String, Object> result = service.search(RequestContext.of(137L, "test"),
                    GrPoSyncAuditRequest.builder()
                            .states(List.of("SYNCED", "NOT_IN_INV", "SYNC_ERROR", "SYNC_PENDING")).build());
            assertThat(result.get("summary")).isEqualTo(Map.of(
                    "SYNCED", 1L, "NOT_IN_INV", 2L, "SYNC_ERROR", 0L, "SYNC_PENDING", 1L));
            List<?> rows = (List<?>) result.get("content");
            Map<?, ?> approved = (Map<?, ?>) rows.stream()
                    .filter(row -> "GR-01".equals(((Map<?, ?>) row).get("code"))).findFirst().orElseThrow();
            assertThat(approved.get("log_id")).isEqualTo(1L);
            assertThat(approved.get("log_type")).isEqualTo("GR");
            assertThat(approved.get("inventory_approved")).isEqualTo(true);
            Map<?, ?> pending = (Map<?, ?>) rows.stream()
                    .filter(row -> "GR-03".equals(((Map<?, ?>) row).get("code"))).findFirst().orElseThrow();
            assertThat(pending.get("can_sync_again")).isEqualTo(false);
            assertThat(pending.get("suggested_action")).isEqualTo("WAIT_OR_INSPECT");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"text", "json", "jsonb"})
    void readsReceiptMarkersForAllSupportedStorageTypes(String storageType) throws Exception {
        fixture(storageType, (statement, jdbc, service) -> {
            statement.execute("INSERT INTO fixture.inv_header VALUES"
                    + "(1,137,'GR-01',1,'scm-po-service','GR-PO',NOW(),"
                    + "'{\"grPoSourceCode\":\"GR-01\",\"grPoManual\":false}'),"
                    + "(2,137,'GR-02',1,'scm-po-service','GR-PO',NOW(),NULL),"
                    + "(3,137,'GR-03',1,'scm-po-service','GR-PO',NOW(),'{\"grPoManual\":true}'),"
                    + "(4,137,'GR-04',1,'scm-po-service','GR-PO',NOW(),'{\"grPoSourceCode\":\"OTHER\"}'),"
                    + "(5,138,'GR-03',1,'scm-po-service','GR-PO',NOW(),NULL)");
            Map<String, Object> result = service.search(RequestContext.of(137L, "test"), allStates());
            assertThat(result.get("summary")).isEqualTo(Map.of("SYNCED", 2L, "NOT_IN_INV", 2L, "SYNC_ERROR", 0L, "SYNC_PENDING", 0L));
            List<?> content = (List<?>) result.get("content");
            assertThat(content).hasSize(4);
            assertThat(content).filteredOn(row -> "SYNCED".equals(((Map<?, ?>) row).get("sync_state")))
                    .extracting(row -> (String) ((Map<?, ?>) row).get("code")).containsExactly("GR-02", "GR-01");
        });
    }

    @Test
    void treatsBlankLegacyTextAsNoMarkers() throws Exception {
        fixture("text", (statement, jdbc, service) -> {
            statement.execute("INSERT INTO fixture.inv_header VALUES"
                    + "(1,137,'GR-01',1,'scm-po-service','GR-PO',NOW(),'   ')");
            Map<String, Object> result = service.search(RequestContext.of(137L, "test"), allStates());
            assertThat(result.get("summary")).isEqualTo(Map.of("SYNCED", 1L, "NOT_IN_INV", 3L, "SYNC_ERROR", 0L, "SYNC_PENDING", 0L));
        });
    }

    @Test
    void missingLogColumnReportsExactColumnTableAndBatch() throws Exception {
        fixture("text", (statement, jdbc, service) -> {
            statement.execute("ALTER TABLE fixture.log_sync_data DROP COLUMN method");
            assertThatThrownBy(() -> service.search(RequestContext.of(137L, "test"), allStates()))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("scm_inv_service.log_sync_data")
                    .hasMessageContaining("Thiếu cột \"method\"")
                    .hasMessageContaining("SQLSTATE 42703")
                    .hasMessageContaining("GR-01");
        });
    }

    @Test
    void missingLogTableReportsSchemaInsteadOfGenericError() throws Exception {
        fixture("text", (statement, jdbc, service) -> {
            statement.execute("DROP TABLE fixture.log_sync_data");
            assertThatThrownBy(() -> service.search(RequestContext.of(137L, "test"), allStates()))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("scm_inv_service.log_sync_data")
                    .hasMessageContaining("Không tìm thấy bảng")
                    .hasMessageContaining("SQLSTATE 42P01");
        });
    }

    @Test
    void malformedTextReportsInvalidJsonWithoutExposingStoredValue() throws Exception {
        fixture("text", (statement, jdbc, service) -> {
            statement.execute("INSERT INTO fixture.inv_header VALUES"
                    + "(1,137,'GR-01',1,'scm-po-service','GR-PO',NOW(),'private-invalid-json')");
            assertThatThrownBy(() -> service.search(RequestContext.of(137L, "test"), allStates()))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("JSON hợp lệ")
                    .hasMessageContaining("scm_inv_service.inv_header")
                    .hasMessageContaining("SQLSTATE 22P02")
                    .hasMessageContaining("GR-01")
                    .hasMessageNotContaining("private-invalid-json");
        });
    }

    @Test
    void readsSixtySixThousandCodesWithArrayBindingAndKeepsLatestReceiptLogAndStatePaging() throws Exception {
        List<Map<String, Object>> headers = IntStream.rangeClosed(1, 66_000)
                .mapToObj(index -> Map.<String, Object>of("id", (long) index, "code", "GR-" + index)).toList();
        fixture("text", headers, (statement, jdbc, service) -> {
            statement.execute("INSERT INTO fixture.inv_header VALUES"
                    + "(1,137,'GR-66000',1,'scm-po-service','GR-PO','2026-10-01',NULL),"
                    + "(2,137,'GR-66000',5,'scm-po-service','GR-PO','2026-10-02',NULL),"
                    + "(3,138,'GR-66000',1,'scm-po-service','GR-PO','2026-10-03',NULL)");
            statement.execute("INSERT INTO fixture.log_sync_data(id,company_id,code,state,method,end_date,type)"
                    + " VALUES(10,137,'GR-66000','ERROR','old','2026-10-01','GR-PO'),"
                    + "(11,137,'GR-66000','SUCCESS','latest','2026-10-02','GR-PO'),"
                    + "(12,138,'GR-66000','ERROR','other-tenant','2026-10-03','GR-PO'),"
                    + "(13,137,'GR-1','FAILED','retry','2026-10-02','GR_PO')");

            GrPoSyncAuditRequest request = GrPoSyncAuditRequest.builder()
                    .states(List.of("SYNCED", "SYNC_ERROR")).size(1).build();
            Map<String, Object> result = service.search(RequestContext.of(137L, "test"), request);

            assertThat(result.get("summary"))
                    .isEqualTo(Map.of("SYNCED", 1L, "SYNC_ERROR", 1L, "NOT_IN_INV", 65_998L, "SYNC_PENDING", 0L));
            assertThat(result.get("totalElements")).isEqualTo(2L);
            assertThat(result.get("totalPages")).isEqualTo(2L);
            Map<?, ?> row = (Map<?, ?>) ((List<?>) result.get("content")).getFirst();
            assertThat(row.get("code")).isEqualTo("GR-66000");
            assertThat(row.get("inv_header_id")).isEqualTo(2L);
            assertThat(row.get("log_id")).isEqualTo(11L);
            assertThat(row.get("log_method")).isEqualTo("latest");
            request.setPage(1);
            result = service.search(RequestContext.of(137L, "test"), request);
            row = (Map<?, ?>) ((List<?>) result.get("content")).getFirst();
            assertThat(row.get("code")).isEqualTo("GR-1");
            assertThat(row.get("sync_state")).isEqualTo("SYNC_ERROR");
        });
    }

    private static GrPoSyncAuditRequest allStates() {
        return GrPoSyncAuditRequest.builder().states(List.of("SYNCED", "NOT_IN_INV", "SYNC_ERROR")).build();
    }

    private static void fixture(String storageType, Scenario scenario) throws Exception {
        Date date = Date.from(Instant.parse("2026-10-01T00:00:00Z"));
        List<Map<String, Object>> headers = List.of(
                Map.of("id", 1L, "code", "GR-01", "document_date", date),
                Map.of("id", 2L, "code", "GR-02", "document_date", date),
                Map.of("id", 3L, "code", "GR-03", "document_date", date),
                Map.of("id", 4L, "code", "GR-04", "document_date", date));
        fixture(storageType, headers, scenario);
    }

    private static void fixture(String storageType, List<Map<String, Object>> headers, Scenario scenario)
            throws Exception {
        String url = System.getenv("WAC_TEST_DB_URL");
        assertThat(url).isIn("jdbc:postgresql://127.0.0.1:15485/scm_wac_it",
                "jdbc:postgresql://127.0.0.1:55443/scm_wac_it");
        DriverManagerDataSource source = new DriverManagerDataSource(url,
                System.getenv("WAC_TEST_DB_USER"), "");
        String schema = "gr_po_audit_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = source.getConnection(); Statement raw = connection.createStatement()) {
            try (ResultSet check = raw.executeQuery("SELECT current_database(), current_setting('data_directory')")) {
                assertThat(check.next()).isTrue();
                assertThat(check.getString(1)).isEqualTo("scm_wac_it");
                assertThat(Path.of(check.getString(2)).toRealPath())
                        .isEqualTo(Path.of(System.getenv("WAC_TEST_DATA_DIRECTORY")).toRealPath());
            }
            raw.execute("CREATE SCHEMA " + schema);
            try {
                raw.execute("CREATE TABLE " + schema + ".inv_header(id BIGINT, company_id BIGINT, code TEXT,"
                        + " status INT, application TEXT, trans_type TEXT, create_date TIMESTAMPTZ, data "
                        + storageType + ")");
                raw.execute("CREATE TABLE " + schema + ".log_sync_data(id BIGINT, company_id BIGINT, code TEXT,"
                        + " state TEXT, method TEXT, start_date TIMESTAMPTZ, end_date TIMESTAMPTZ,"
                        + " create_date TIMESTAMPTZ, type TEXT, message_error TEXT, stack_trace TEXT)");
                NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(source) {
                    @Override
                    public List<Map<String, Object>> queryForList(String sql, Map<String, ?> params) {
                        return super.queryForList(sql.replace("scm_inv_service", schema), params);
                    }
                };
                GrPoMigrationReferenceSupport sources = mock(GrPoMigrationReferenceSupport.class);
                when(sources.sourceHeaders(eq(137L), any())).thenReturn(headers);
                Statement fixtureStatement = (Statement) Proxy.newProxyInstance(
                        Statement.class.getClassLoader(), new Class<?>[]{Statement.class}, (proxy, method, args) -> {
                            if (args != null && args.length > 0 && args[0] instanceof String sql) {
                                args[0] = sql.replace("fixture.", schema + ".");
                            }
                            return method.invoke(raw, args);
                        });
                scenario.run(fixtureStatement, jdbc, new GrPoSyncAuditService(jdbc, sources));
            } finally {
                raw.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }

    @FunctionalInterface
    private interface Scenario {
        void run(Statement statement, NamedParameterJdbcTemplate jdbc, GrPoSyncAuditService service) throws Exception;
    }
}
