package com.xdp.inv.migrate.service.syncaudit;

import com.xdp.inv.migrate.dto.syncaudit.SyncAuditSearchRequest;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** SQL thật trên PostgreSQL loopback riêng, không cấu hình hoặc dữ liệu của beta/prod. */
@EnabledIfEnvironmentVariable(named = "SYNC_AUDIT_POSTGRES_TEST", matches = "true")
class SyncAuditPostgresTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "tester");
    private DriverManagerDataSource dataSource;
    private NamedParameterJdbcTemplate jdbc;
    private SyncAuditService service;
    private String schema;

    @BeforeEach
    void setUp() throws Exception {
        String url = System.getenv("WAC_TEST_DB_URL");
        assertThat(url).isEqualTo("jdbc:postgresql://127.0.0.1:55443/scm_wac_it");
        dataSource = new DriverManagerDataSource(url, System.getenv("WAC_TEST_DB_USER"), "");
        schema = "sync_audit_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            try (ResultSet result = statement.executeQuery(
                    "SELECT current_database(),current_setting('data_directory')")) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).isEqualTo("scm_wac_it");
                assertThat(Path.of(result.getString(2)).toRealPath())
                        .isEqualTo(Path.of(System.getenv("WAC_TEST_DATA_DIRECTORY")).toRealPath());
            }
            statement.execute("CREATE SCHEMA " + schema);
            statement.execute("CREATE TABLE " + schema
                    + ".inv_audit(id BIGINT,company_id BIGINT,code TEXT,status INT)");
            statement.execute("CREATE TABLE " + schema + ".inv_header(id BIGINT,company_id BIGINT,code TEXT,"
                    + "transaction TEXT,trans_type TEXT,status INT,create_date TIMESTAMPTZ)");
            statement.execute("CREATE TABLE " + schema + ".log_sync_data(id BIGINT PRIMARY KEY,company_id BIGINT,"
                    + "code TEXT,type TEXT,state TEXT,method TEXT,create_date TIMESTAMPTZ,start_date TIMESTAMPTZ,"
                    + "end_date TIMESTAMPTZ,time_sync NUMERIC,message_error TEXT,stack_trace TEXT,status INT)");
        }
        jdbc = spy(new NamedParameterJdbcTemplate(dataSource) {
            @Override
            public List<Map<String, Object>> queryForList(String sql, Map<String, ?> params) {
                return super.queryForList(sql.replace("scm_inv_service", schema), params);
            }
        });
        service = new SyncAuditService(new SyncAuditRepository(jdbc));
    }

    @AfterEach
    void tearDown() throws Exception {
        if (schema != null && schema.matches("sync_audit_[a-f0-9]{32}")) {
            try (Connection connection = dataSource.getConnection();
                 Statement statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }

    @Test
    void tenOldErrorsDoNotHideNewSuccessEvenWhenOldEndDateOrIdIsGreater() {
        jdbc.getJdbcTemplate().execute("INSERT INTO " + schema + ".log_sync_data"
                + "(id,company_id,code,type,state,create_date,end_date,status,message_error)"
                + " SELECT n,137,'GR-01','GR_PO','ERROR','2026-10-01','2026-10-31',0,'Thiếu tài khoản'"
                + " FROM generate_series(101,110) n");
        log(1, 137, "GR-01", "GR-PO", "SUCCESS", "2026-10-02", null, "private-success-payload");
        log(1000, 138, "GR-01", "GR-PO", "ERROR", "2026-10-30", null, "other tenant");
        // Đối chứng lỗi cũ: ưu tiên end_date sẽ lấy lại ERROR, dù lượt SUCCESS được tạo sau.
        List<Map<String, Object>> oldOrdering = jdbc.getJdbcTemplate().queryForList(
                "SELECT state FROM " + schema + ".log_sync_data WHERE company_id=137"
                        + " ORDER BY COALESCE(end_date,start_date,create_date) DESC,id DESC LIMIT 1");
        assertThat(oldOrdering.getFirst().get("state")).isEqualTo("ERROR");
        Map<String, Object> result = service.search(CONTEXT, null);
        Map<?, ?> row = first(result);
        assertThat(result.get("totalElements")).isEqualTo(1L);
        assertThat(row.get("state")).isEqualTo("SUCCESS");
        assertThat(row.get("log_id")).isEqualTo(1L);
        assertThat(row.get("attempt_count")).isEqualTo(11L);
        assertThat(row.get("error_count")).isEqualTo(10L);
        assertThat(row.get("message_error")).isNull();
        assertThat(result.toString()).doesNotContain("other tenant", "private-success-payload", "stack_trace");
        verify(jdbc, times(1)).queryForList(anyString(), anyMap());
    }

    @Test
    void latestErrorAndInitAreNotOverriddenByOlderSuccessAndTypesStaySeparate() {
        log(1, 137, "SAME", "GI", "SUCCESS", "2026-10-01", null, null);
        log(2, 137, "SAME", "GI", "ERROR", "2026-10-02", null, "Thiếu tồn");
        log(3, 137, "SAME", "AUDIT", "INIT", "2026-10-02", null, null);
        Map<String, Object> result = service.search(CONTEXT, null);
        assertThat(result.get("totalElements")).isEqualTo(2L);
        assertThat((List<?>) result.get("content")).extracting(value -> (String) ((Map<?, ?>) value).get("state"))
                .containsExactly("INIT", "ERROR");
        assertThat(result.get("summary")).isEqualTo(Map.of(
                "SUCCESS", 0L, "APPROVED", 0L, "ERROR", 1L, "FAILED", 0L, "INIT", 1L, "UNKNOWN", 0L));
    }

    @Test
    void groupsWarehouseApprovalWithSourceSyncByDocumentTypeButLeavesGlSeparate() {
        jdbc.getJdbcTemplate().execute("INSERT INTO " + schema + ".inv_header VALUES"
                + "(1,137,'GR-1','GR','GR-PO',1,'2026-10-01'),"
                + "(2,138,'GR-1','GI','GI-SO',1,'2026-10-02')");
        log(1, 137, "GR-1", "GR_PO", "ERROR", "2026-10-01", null, "Thiếu thông tin");
        log(2, 137, "GR-1", "GR", "SUCCESS", "2026-10-02", null, null);
        log(3, 137, "GR-1", "SYNC_ERP_GL", "ERROR", "2026-10-03", null, "Lỗi GL riêng");
        SyncAuditSearchRequest request = SyncAuditSearchRequest.builder().types(List.of("GR-PO")).build();

        Map<?, ?> row = first(service.search(CONTEXT, request));
        assertThat(row.get("type")).isEqualTo("GR-PO");
        assertThat(row.get("raw_type")).isEqualTo("GR");
        assertThat(row.get("state")).isEqualTo("SUCCESS");
        assertThat(row.get("attempt_count")).isEqualTo(2L);
        request.setCodes(List.of("GR-1"));
        assertThat(service.history(CONTEXT, request).get("totalElements")).isEqualTo(2L);
        assertThat(service.search(CONTEXT, null).get("totalElements")).isEqualTo(2L);
        assertThat(service.types(CONTEXT, 0, 50).get("totalElements")).isEqualTo(2L);
    }

    @Test
    void createdDateNullIsLastAndEqualDatesUseLargestId() {
        log(99, 137, "GR-1", "GR", "ERROR", null, "2026-10-30", null);
        log(1, 137, "GR-1", "GR", "ERROR", "2026-10-01", null, null);
        log(2, 137, "GR-1", "GR", "APPROVED", "2026-10-01", null, null);
        assertThat(first(service.search(CONTEXT, null)).get("log_id")).isEqualTo(2L);
    }

    @Test
    void filteringOlderSuccessOrDateDoesNotResurrectItAfterNewFailure() {
        log(1, 137, "GR-1", "GR", "SUCCESS", "2026-10-01", null, null);
        log(2, 137, "GR-1", "GR", "ERROR", "2026-10-03", null, "Sai giá");
        Map<String, Object> result = service.search(CONTEXT, SyncAuditSearchRequest.builder()
                .states(List.of("SUCCESS")).build());
        assertThat(result.get("content")).isEqualTo(List.of());
        assertThat(result.get("totalElements")).isEqualTo(0L);
        assertThat(((Map<?, ?>) result.get("summary")).get("ERROR")).isEqualTo(1L);
        result = service.search(CONTEXT, SyncAuditSearchRequest.builder()
                .toDate(LocalDate.of(2026, 10, 2)).build());
        assertThat(result.get("totalElements")).isEqualTo(0L);
    }

    @Test
    void historyIncludesInactiveFailuresAndLatestFlagSurvivesStateFilteringAndPagination() {
        log(1, 137, "GR-1", "GR", "ERROR", "2026-10-01", null, "Thiếu mã hàng");
        log(2, 137, "GR-1", "GR", "ERROR", "2026-10-02", null, "Thiếu kho");
        log(3, 137, "GR-1", "GR", "SUCCESS", "2026-10-03", null, null);
        SyncAuditSearchRequest request = SyncAuditSearchRequest.builder().codes(List.of("GR-1"))
                .states(List.of("ERROR")).size(1).build();
        Map<String, Object> result = service.history(CONTEXT, request);
        assertThat(result.get("totalElements")).isEqualTo(2L);
        assertThat(result.get("totalPages")).isEqualTo(2L);
        assertThat(first(result).get("message_error")).isEqualTo("Thiếu kho");
        assertThat(first(result).get("is_latest")).isEqualTo(false);
        request.setPage(1);
        assertThat(first(service.history(CONTEXT, request)).get("message_error")).isEqualTo("Thiếu mã hàng");
        request.setPage(Integer.MAX_VALUE);
        result = service.history(CONTEXT, request);
        assertThat(result.get("content")).isEqualTo(List.of());
        assertThat(result.get("totalElements")).isEqualTo(2L);
    }

    @Test
    void auditResolvesBusinessCodeAndIdWithinTenantAndCombinesBothLogFormats() {
        jdbc.getJdbcTemplate().execute("INSERT INTO " + schema + ".inv_audit VALUES"
                + "(123,137,'AUD_001',1),(124,138,'OTHER_AUDIT',1)");
        log(1, 137, "123", "AUDIT", "ERROR", "2026-10-01", null, "Sai vị trí");
        log(2, 137, "AUD_001", "AUDIT", "SUCCESS", "2026-10-02", null, null);
        log(3, 137, "124", "AUDIT", "ERROR", "2026-10-03", null, "Không ánh xạ tenant khác");
        for (String code : List.of("123", "AUD_001")) {
            SyncAuditSearchRequest filter = SyncAuditSearchRequest.builder()
                    .codes(List.of(code)).types(List.of("AUDIT")).build();
            Map<?, ?> latest = first(service.search(CONTEXT, filter));
            assertThat(latest.get("state")).isEqualTo("SUCCESS");
            assertThat(latest.get("code")).isEqualTo("AUD_001");
            assertThat(latest.get("attempt_count")).isEqualTo(2L);
            assertThat(service.history(CONTEXT, filter).get("totalElements")).isEqualTo(2L);
        }
        assertThat(service.search(CONTEXT,
                SyncAuditSearchRequest.builder().keyword("other_audit").build()).get("totalElements")).isEqualTo(0L);
    }

    @Test
    void keywordIsLiteralAndLogDatesUseVietnameseDayBoundaries() {
        log(1, 137, "GR_%_01", "CUSTOM_NEW_TYPE", "SUCCESS", "2026-09-30 17:00:00+00", null, null);
        log(2, 137, "GR_X_01", "CUSTOM_NEW_TYPE", "SUCCESS", "2026-10-01 16:59:59+00", null, null);
        log(3, 137, "OUTSIDE", "CUSTOM_NEW_TYPE", "SUCCESS", "2026-10-01 17:00:00+00", null, null);
        SyncAuditSearchRequest request = SyncAuditSearchRequest.builder()
                .fromDate(LocalDate.of(2026, 10, 1)).toDate(LocalDate.of(2026, 10, 1)).build();
        assertThat(service.search(CONTEXT, request).get("totalElements")).isEqualTo(2L);
        request.setKeyword("_%");
        assertThat(first(service.search(CONTEXT, request)).get("code")).isEqualTo("GR_%_01");
    }

    @Test
    void supportsLargeLedgerAndKeepsCountForEmptyPagesWithSingleQuery() {
        jdbc.getJdbcTemplate().execute("INSERT INTO " + schema + ".log_sync_data"
                + "(id,company_id,code,type,state,create_date,status)"
                + " SELECT n,137,'GR-'||n,'GR','SUCCESS','2026-10-01',1 FROM generate_series(1,66000) n");
        Map<String, Object> result = service.search(CONTEXT,
                SyncAuditSearchRequest.builder().size(500).page(131).build());
        assertThat(result.get("totalElements")).isEqualTo(66_000L);
        assertThat(result.get("totalPages")).isEqualTo(132L);
        assertThat((List<?>) result.get("content")).hasSize(500);
        verify(jdbc, times(1)).queryForList(anyString(), anyMap());
    }

    @Test
    void typesAreDynamicCanonicalAndCompanyScoped() {
        log(1, 137, "GR-1", "GR_PO", "SUCCESS", "2026-10-01", null, null);
        log(2, 137, "GR-1", "GR-PO", "ERROR", "2026-10-02", null, "Lỗi");
        log(3, 137, "X", "SYNC_ERP_GL", "SUCCESS", "2026-10-01", null, null);
        log(4, 138, "Y", "SECRET_OTHER_TYPE", "SUCCESS", "2026-10-01", null, null);
        Map<String, Object> result = service.types(CONTEXT, 0, 50);
        List<?> types = (List<?>) result.get("content");
        assertThat(types).extracting(row -> (String) ((Map<?, ?>) row).get("type"))
                .containsExactly("GR-PO", "SYNC_ERP_GL");
        assertThat(((Map<?, ?>) types.getFirst()).get("attempt_count")).isEqualTo(2L);
        assertThat(service.types(CONTEXT, 1, 50).get("totalElements")).isEqualTo(2L);
        assertThat(service.types(CONTEXT, 1, 50).get("content")).isEqualTo(List.of());
    }

    @Test
    void indexMigrationIsIdempotentAndDoesNotChangeLogRows() throws Exception {
        log(1, 137, "GR-1", "GR", "ERROR", "2026-10-01", null, "Thiếu tồn");
        String migration;
        try (InputStream stream = getClass().getResourceAsStream(
                "/db/migration/V20261031_02__sync_audit_latest_log_index.sql")) {
            assertThat(stream).isNotNull();
            migration = new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("scm_inv_service", schema);
        }
        jdbc.getJdbcTemplate().execute(migration);
        jdbc.getJdbcTemplate().execute(migration);
        Map<?, ?> row = first(service.search(CONTEXT, null));
        assertThat(row.get("state")).isEqualTo("ERROR");
        assertThat(row.get("attempt_count")).isEqualTo(1L);
        String definition = jdbc.getJdbcTemplate().queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE schemaname=? AND indexname='log_sync_data_idx_latest_audit'",
                String.class, schema);
        assertThat(definition).contains("company_id, type, code, create_date DESC NULLS LAST, id DESC",
                "INCLUDE (state)");
    }

    @Test
    void unknownStateIsExplicitRatherThanAssumedSuccessful() {
        log(1, 137, "GR-1", "GR", "CUSTOM_UNFINISHED", "2026-10-01", null, null);
        Map<?, ?> row = first(service.search(CONTEXT, null));
        assertThat(row.get("state")).isEqualTo("UNKNOWN");
        assertThat(row.get("raw_state")).isEqualTo("CUSTOM_UNFINISHED");
        assertThat(row.get("success_count")).isEqualTo(0L);
    }

    private void log(long id, long company, String code, String type, String state,
                     String created, String ended, String message) {
        jdbc.getJdbcTemplate().update("INSERT INTO " + schema + ".log_sync_data"
                        + "(id,company_id,code,type,state,create_date,end_date,message_error,method,status)"
                        + " VALUES(?,?,?,?,?,CAST(? AS timestamptz),CAST(? AS timestamptz),?,'Test.process',0)",
                id, company, code, type, state, created, ended, message);
    }

    private static Map<?, ?> first(Map<String, Object> result) {
        return (Map<?, ?>) ((List<?>) result.get("content")).getFirst();
    }
}
