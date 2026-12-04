package com.xdp.inv.repository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Chạy SQL repository trên PostgreSQL riêng; chỉ tạo bảng TEMP và rollback sau mỗi test.
 */
@EnabledIfEnvironmentVariable(named = "INV_HEADER_POSTGRES_TEST", matches = "true")
class InvHeaderTaskSearchPostgresTest {

    private Connection connection;
    private NamedParameterJdbcTemplate jdbc;

    @BeforeEach
    void setUp() throws Exception {
        String url = required("INV_HEADER_TEST_DB_URL");
        assertThat(url).matches(
                "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/scm_inv_header_it(?:\\?stringtype=unspecified)?");
        connection = DriverManager.getConnection(url, required("INV_HEADER_TEST_DB_USER"), "");
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(
                     "SELECT current_database(), current_setting('data_directory')")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString(1)).isEqualTo("scm_inv_header_it");
            assertThat(Path.of(rows.getString(2)).toRealPath())
                    .isEqualTo(Path.of(required("INV_HEADER_TEST_DATA_DIRECTORY")).toRealPath());
        }
        connection.setAutoCommit(false);
        jdbc = new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true));
        jdbc.getJdbcTemplate().execute("SET LOCAL statement_timeout = '10s'");
        jdbc.getJdbcTemplate().execute("""
                CREATE TEMP TABLE inv_header (
                    id BIGINT, company_id BIGINT, code TEXT, type TEXT, ref_code TEXT, ref_type TEXT,
                    application TEXT, trans_code TEXT, trans_type TEXT, trans_date TIMESTAMPTZ,
                    transaction TEXT, period TEXT, currency TEXT, exchange_rate NUMERIC, exchange_type TEXT,
                    exchange_effect_date TIMESTAMPTZ, invoice_no TEXT, document_no TEXT, document_date TIMESTAMPTZ,
                    total_amount NUMERIC, expired_date TIMESTAMPTZ, description TEXT, data JSONB,
                    create_date TIMESTAMPTZ, create_by TEXT, modified_date TIMESTAMPTZ, update_by TEXT,
                    version BIGINT, status INTEGER, request_source_type TEXT, vendor_id BIGINT, customer_id BIGINT
                ) ON COMMIT DROP
                """);
        jdbc.getJdbcTemplate().execute("""
                CREATE TEMP TABLE inv_transaction (
                    company_id BIGINT, inv_header_id BIGINT, site_id BIGINT, warehouse_id BIGINT, item_id BIGINT
                ) ON COMMIT DROP
                """);
        jdbc.getJdbcTemplate().execute("""
                CREATE TEMP TABLE lot_transaction (company_id BIGINT, inv_header_id BIGINT, site_id BIGINT)
                ON COMMIT DROP
                """);
        jdbc.getJdbcTemplate().execute("""
                CREATE TEMP TABLE workflow_task (id BIGINT, root_id BIGINT, status INTEGER) ON COMMIT DROP
                """);
        jdbc.getJdbcTemplate().execute("""
                CREATE TEMP TABLE workflow_task_involve (task_id BIGINT, involve_type TEXT, role TEXT, involve_id TEXT)
                ON COMMIT DROP
                """);
        jdbc.getJdbcTemplate().execute("""
                CREATE TEMP TABLE workflow_group (company_id BIGINT, code TEXT, involve_ids TEXT[]) ON COMMIT DROP
                """);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            try {
                connection.rollback();
            } finally {
                connection.close();
            }
        }
    }

    @Test
    void threeCompletedReceiptsWithNullReferenceAppearInRequestedAndCompletedTabs() {
        for (long id : List.of(1L, 2L, 3L)) {
            header(id, 137L, "requester", "GR", null);
            task(id, id, 2, "user", "requester");
        }

        assertThat(counts("requester")).isEqualTo(new Counts(3, 0, 3, 3));
        assertThat(search("requester", 0)).containsExactlyInAnyOrder(1L, 2L, 3L);
        assertThat(search("requester", 1)).isEmpty();
        assertThat(search("requester", 2)).containsExactlyInAnyOrder(1L, 2L, 3L);
        assertCountsMatchTabs("requester");
    }

    @Test
    void pendingAndCompletedTabsSupportUsersAndGroupsWithoutCountingDuplicateTasks() {
        jdbc.getJdbcTemplate().execute("""
                INSERT INTO workflow_group VALUES (137, 'approvers', ARRAY['approver']),
                    (138, 'other-company', ARRAY['approver']), (137, 'other-users', ARRAY['someone-else'])
                """);
        for (long id : List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L)) {
            header(id, 137L, "requester", "GR", null);
        }
        task(1, 1, 0, "user", "approver");
        task(2, 2, 1, "group", "approvers");
        task(3, 3, 2, "user", "approver");
        task(4, 4, 3, "group", "approvers");
        task(5, 3, 3, "group", "approvers");
        task(6, 5, 1, "user", "someone-else");
        task(7, 6, 1, "group", "other-company");
        task(8, 7, 2, "group", "other-users");

        assertThat(counts("approver")).isEqualTo(new Counts(4, 2, 2, 0));
        assertThat(search("approver", 1)).containsExactlyInAnyOrder(1L, 2L);
        assertThat(search("approver", 2)).containsExactlyInAnyOrder(3L, 4L);
        assertCountsMatchTabs("approver");
    }

    @Test
    void repostDocumentsAreExcludedButNullAndBusinessReferencesRemainVisible() {
        header(1, 137L, "requester", "GR", null);
        header(2, 137L, "requester", "GR", "PO");
        header(3, 137L, "requester", "GR", "DOCUMENT-REPOST");
        task(1, 1, 2, "user", "requester");
        task(2, 2, 1, "user", "requester");
        task(3, 3, 1, "user", "requester");
        task(4, 3, 2, "user", "requester");

        assertThat(counts("requester")).isEqualTo(new Counts(2, 1, 1, 2));
        assertThat(search("requester", -1)).containsExactlyInAnyOrder(1L, 2L);
        assertCountsMatchTabs("requester");
    }

    @Test
    void tabsKeepCompanyTransactionAndRequesterFilters() {
        header(1, 137L, "requester", "GR", null);
        header(2, 138L, "requester", "GR", null);
        header(3, 137L, "requester", "GI", null);
        header(4, 137L, "someone-else", "GR", null);

        assertThat(counts("requester")).isEqualTo(new Counts(1, 0, 0, 1));
        assertThat(search("requester", 0)).containsExactly(1L);
        assertCountsMatchTabs("requester");
        assertThat(counts("unrelated-user")).isEqualTo(new Counts(0, 0, 0, 0));
        assertCountsMatchTabs("unrelated-user");
    }

    private void header(long id, long companyId, String creator, String transaction, String refType) {
        jdbc.update("""
                INSERT INTO inv_header (id, company_id, code, create_by, transaction, ref_type, status)
                VALUES (:id, :companyId, :code, :creator, :transaction, :refType, 1)
                """, new MapSqlParameterSource("id", id).addValue("companyId", companyId)
                .addValue("code", "DOC-" + id).addValue("creator", creator)
                .addValue("transaction", transaction).addValue("refType", refType));
    }

    @Test
    void pendingDocumentFilterKeepsDatesSiteAndWorkflowScopeTogether() {
        header(1, 137L, "requester", "GR", null);
        header(2, 137L, "requester", "GR", null);
        header(3, 138L, "requester", "GR", null);
        header(4, 137L, "requester", "GR", null);
        jdbc.getJdbcTemplate().execute("""
                UPDATE inv_header SET document_date='2026-11-15T00:00:00Z',status=2;
                UPDATE inv_header SET status=1 WHERE id=4;
                INSERT INTO inv_transaction VALUES (137,1,10,20,30),(137,2,11,21,30),(138,3,10,20,30),(137,4,10,20,30)
                """);
        task(1, 1, 0, "user", "approver");
        task(2, 2, 0, "user", "approver");
        task(3, 3, 0, "user", "approver");
        task(4, 4, 0, "user", "approver");
        for (String methodName : List.of("searchAll", "searchWithTask")) {
            Method method = Arrays.stream(InvHeaderRepo.class.getMethods())
                    .filter(candidate -> candidate.getName().equals(methodName)
                            && Page.class.isAssignableFrom(candidate.getReturnType())).findFirst().orElseThrow();
            String sql = method.getAnnotation(Query.class).value().replace("{h-schema}", "pg_temp.");
            MapSqlParameterSource filter = parameters("approver").addValue("statusWork", 1)
                    .addValue("statuses", Set.of(2)).addValue("hasDetailFilter", true)
                    .addValue("siteIds", Set.of(10L)).addValue("readAllSiteIds", Set.of(10L))
                    .addValue("checkFromDate", true).addValue("checkToDate", true)
                    .addValue("fromDocumentDate", OffsetDateTime.parse("2026-11-01T00:00:00+07:00"))
                    .addValue("toDocumentDate", OffsetDateTime.parse("2026-12-01T00:00:00+07:00"));
            assertThat(jdbc.query(sql, filter, (rows, index) -> rows.getLong("id"))).containsExactly(1L);
        }
    }

    private void task(long id, long headerId, int status, String involveType, String involveId) {
        jdbc.update("INSERT INTO workflow_task VALUES (:id, :headerId, :status)",
                new MapSqlParameterSource("id", id).addValue("headerId", headerId).addValue("status", status));
        jdbc.update("INSERT INTO workflow_task_involve VALUES (:id, :type, 'responsible', :involveId)",
                new MapSqlParameterSource("id", id).addValue("type", involveType).addValue("involveId", involveId));
    }

    private void assertCountsMatchTabs(String uid) {
        Counts summary = counts(uid);
        assertThat(search(uid, -1)).hasSize((int) summary.all());
        assertThat(search(uid, 0)).hasSize((int) summary.requested());
        assertThat(search(uid, 1)).hasSize((int) summary.pending());
        assertThat(search(uid, 2)).hasSize((int) summary.completed());
    }

    private List<Long> search(String uid, int statusWork) {
        String methodName = statusWork == -1 ? "searchAll" : "searchWithTask";
        Method method = Arrays.stream(InvHeaderRepo.class.getMethods())
                .filter(candidate -> candidate.getName().equals(methodName)
                        && Page.class.isAssignableFrom(candidate.getReturnType()))
                .findFirst().orElseThrow();
        String sql = method.getAnnotation(Query.class).value().replace("{h-schema}", "pg_temp.");
        return jdbc.query(sql, parameters(uid).addValue("statusWork", statusWork),
                (rows, index) -> rows.getLong("id"));
    }

    private Counts counts(String uid) {
        Method method;
        try {
            method = InvHeaderRepo.class.getMethod("countTaskSummary", Long.class, String.class, Set.class, Set.class);
        } catch (NoSuchMethodException exception) {
            throw new AssertionError(exception);
        }
        String sql = method.getAnnotation(Query.class).value().replace("{h-schema}", "pg_temp.");
        Map<String, Object> row = jdbc.queryForMap(sql, parameters(uid));
        return new Counts(((Number) row.get("countAll")).longValue(),
                ((Number) row.get("countPending")).longValue(),
                ((Number) row.get("countApproved")).longValue(),
                ((Number) row.get("countRequest")).longValue());
    }

    private MapSqlParameterSource parameters(String uid) {
        return new MapSqlParameterSource("cid", 137L).addValue("uid", uid)
                .addValue("keyword", "#").addValue("transactions", Set.of("GR"))
                .addValue("tranTypes", Set.of("#")).addValue("creators", Set.of("#"))
                .addValue("fromDocumentDate", null).addValue("toDocumentDate", null)
                .addValue("checkFromDate", false).addValue("checkToDate", false)
                .addValue("statuses", Set.of(-1)).addValue("hasDetailFilter", false)
                .addValue("siteIds", Set.of(-1L)).addValue("warehouseIds", Set.of(-1L))
                .addValue("itemCodeIds", Set.of(-1L)).addValue("resolvedItemIds", Set.of(-1L))
                .addValue("readAllSiteIds", Set.of(-2L));
    }

    private String required(String name) {
        String value = System.getenv(name);
        assertThat(value).as(name).isNotBlank();
        return value;
    }

    private record Counts(long all, long pending, long completed, long requested) {
    }
}
