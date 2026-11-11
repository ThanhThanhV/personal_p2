package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueResult;
import com.xdp.inv.migrate.service.inventory.InventoryResyncLockService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.lib.dto.RequestContext;
import jakarta.persistence.EntityManager;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** PostgreSQL riêng/schema UUID, JDBC/transaction/writer thật; không khởi động service hoặc ghi DB công ty. */
@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class InventoryRevaluePostgresTest {

    private static final List<String> TABLES = List.of("item", "item_exchange", "config", "inv_header", "inv_transaction",
            "lot_transaction", "inv_accounting", "item_site", "item_site_history", "item_warehouse",
            "item_warehouse_history", "lot_master", "lot_history", "warehouse_monthly_summary", "site", "warehouse");

    private final RequestContext context = RequestContext.builder().companyId(137L).requester("revalue-it")
            .requestTime(Instant.parse("2026-10-30T03:00:00Z")).build();
    private JdbcTemplate jdbc;
    private TransactionTemplate transactions;
    private InventoryRevalueService service;
    private InventoryRevalueRepository repository;
    private String schema;

    @BeforeEach
    void setup() throws Exception {
        String url = System.getenv("WAC_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").endsWith("/scm_wac_it");
        DriverManagerDataSource source = new DriverManagerDataSource(url, System.getenv("WAC_TEST_DB_USER"), "");
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement();
             ResultSet check = sql.executeQuery("SELECT current_database(),current_setting('data_directory')")) {
            assertThat(check.next()).isTrue();
            assertThat(Path.of(check.getString(2)).toRealPath())
                    .isEqualTo(Path.of(System.getenv("WAC_TEST_DATA_DIRECTORY")).toRealPath());
        }
        schema = "revalue_it_" + UUID.randomUUID().toString().replace("-", "");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE SCHEMA " + schema);
        // Superset cố định mô phỏng đúng kiểu PG tiền/snapshot, giữ TEXT JSON như converter runtime.
        String columns = """
                (id bigint PRIMARY KEY,company_id bigint,item_id bigint,site_id bigint,warehouse_id bigint,
                 location_id bigint,location_type text,inv_header_id bigint,inv_transaction_id bigint,
                 lot_transaction_id bigint,lot_id bigint,item_site_id bigint,item_warehouse_id bigint,
                 ref_id bigint,ref_type text,ref_code text,code text,name text,type text,action text,command text,
                 transaction text,trans_type text,application text,currency text,unit text,base_unit text,pricing_method text,
                 data text,old_data text,transaction_ids text,config text,accounting text,segment_id text,description text,
                 coa_id bigint,sob_id bigint,status integer,version bigint,stock boolean,canceled boolean,
                 quantity numeric(38,12),base_quantity numeric(38,12),unit_cost numeric(38,6),
                 unit_cost_at_time numeric(38,6),standard_cost numeric(38,6),average_cost numeric(38,6),
                 last_cost numeric(38,6),total_amount numeric(38,6),amount numeric(38,6),cost_variance_amount numeric(38,6),
                 available numeric(38,12),on_hand numeric(38,12),allocated numeric(38,12),
                 opening_qty numeric(38,6),import_qty numeric(38,6),export_qty numeric(38,6),closing_qty numeric(38,6),
                 opening_amount numeric(38,6),import_amount numeric(38,6),export_amount numeric(38,6),
                 closing_amount numeric(38,6),month_date date,trans_date timestamptz,expired_date date,
                 closed boolean,closed_date timestamptz,create_date timestamptz,modified_date timestamptz,
                 create_by text,update_by text)
                """;
        RevalueRows fixture = RevalueFixture.company();
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(source);
        for (String table : TABLES) {
            jdbc.execute("CREATE TABLE " + schema + "." + table + columns);
            named.update("INSERT INTO " + schema + "." + table + " SELECT * FROM jsonb_populate_recordset(NULL::"
                    + schema + "." + table + ",CAST(:rows AS jsonb))", Map.of("rows", RevalueRows.JSON.valueToTree(fixture.all(table)).toString()));
        }
        jdbc.execute(Files.readString(Path.of("src/main/resources/db/migration/V20261030_04__inventory_revaluation_audit.sql"))
                .replace("scm_inv_service", schema));
        InvHeaderWriter writer = new InvHeaderWriter(source, mock(EntityManager.class),
                mock(HistoricalStockValidator.class), mock(InventoryDocumentValidator.class));
        ReflectionTestUtils.setField(writer, "schema", schema);
        repository = new InventoryRevalueRepository(named, source, writer);
        ReflectionTestUtils.setField(repository, "schema", schema);
        RevalueSourcePolicy sources = new RevalueSourcePolicy();
        service = new InventoryRevalueService(repository, mock(InventoryResyncLockService.class),
                mock(RedisLockService.class), mock(RevaluePeriodGuard.class), sources);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(source));
    }

    @AfterEach
    void cleanup() {
        if (schema != null && jdbc != null) {
            jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test
    void workspaceSnapshotsOmitLargeItemPayloadAndKeepFullDocumentAuditImages() {
        for (String table : List.of("item_site", "item_site_history", "item_warehouse", "item_warehouse_history",
                "lot_master", "lot_history")) {
            jdbc.execute("CREATE TABLE " + schema + ".migrate_" + table + " (LIKE " + schema + "." + table
                    + " INCLUDING ALL)");
            jdbc.execute("INSERT INTO " + schema + ".migrate_" + table + " SELECT * FROM " + schema + "." + table);
        }
        jdbc.update("UPDATE " + schema + ".item SET description=repeat('x',200000)");
        jdbc.update("UPDATE " + schema + ".inv_transaction SET description='audit before image' WHERE id=101");
        List<Long> items = jdbc.queryForList("SELECT id FROM " + schema + ".item WHERE company_id=137", Long.class);

        RevalueRows recovery = transactions.execute(status -> repository.workspaceSnapshot(137L, items, false));
        RevalueRows merge = transactions.execute(status -> repository.workspaceSnapshot(137L, items, true));

        assertThat(recovery.all("item")).isNotEmpty().allMatch(row -> !row.has("description"));
        assertThat(merge.all("item")).isNotEmpty().allMatch(row -> !row.has("description") && row.has("_row_digest"));
        assertThat(merge.get("inv_transaction", 101).path("description").asText()).isEqualTo("audit before image");
        assertThat(recovery.get("inv_transaction", 101).has("description")).isFalse();
        assertThat(recovery.all("inv_accounting")).isEmpty();
        assertThat(merge.all("inv_accounting")).isNotEmpty();
        for (String table : List.of("item", "inv_header", "inv_transaction", "lot_transaction", "item_site",
                "item_site_history", "item_warehouse", "item_warehouse_history", "lot_master", "lot_history")) {
            assertThat(recovery.all(table)).hasSameSizeAs(merge.all(table));
            for (ObjectNode row : recovery.all(table)) {
                ObjectNode full = merge.get(table, RevalueRows.id(row));
                row.fields().forEachRemaining(field -> assertThat(field.getValue())
                        .as(table + "." + field.getKey()).isEqualTo(full.get(field.getKey())));
            }
        }

        RevalueRows beforeProof = transactions.execute(status -> repository.publishedWorkspaceProof(137L, items));
        jdbc.update("UPDATE " + schema + ".inv_transaction SET description=repeat('y',33000000) WHERE id=101");
        RevalueRows afterProof = transactions.execute(status -> repository.publishedWorkspaceProof(137L, items));
        ObjectNode rowProof = afterProof.get("inv_transaction", 101);
        assertThat(rowProof.properties()).hasSize(2);
        assertThat(rowProof.path("_row_digest").asText())
                .isNotEqualTo(beforeProof.get("inv_transaction", 101).path("_row_digest").asText());
    }

    @Test
    void checkCommitsNothingThenApplyWritesWholeChainAndRetryDoesNotWriteAgain() {
        String original = checksum();
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, request));
        assertThat(preview.readyToApply()).isTrue();
        assertThat(checksum()).isEqualTo(original);
        assertThat(count("inventory_revaluation_run")).isZero();

        apply(request, preview, "RUN-1");
        InventoryRevalueResult applied = transactions.execute(status -> service.revalue(context, request));
        assertThat(applied.status()).isEqualTo("APPLIED");
        assertThat(decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=106")).isEqualByComparingTo("1400");
        assertThat(decimal("SELECT amount FROM " + schema + ".inv_accounting WHERE id=1060")).isEqualByComparingTo("1400");
        assertThat(decimal("SELECT total_amount FROM " + schema + ".inv_header WHERE id=6")).isEqualByComparingTo("1400");
        assertThat(jdbc.queryForObject("SELECT data::jsonb->>'inventoryRevaluationEngine' FROM " + schema
                + ".inv_transaction WHERE id=106", String.class)).isEqualTo(InventoryRevalueCalculator.ENGINE);
        assertThat(jdbc.queryForObject("SELECT old_data::jsonb->>'audit' FROM " + schema
                + ".lot_history WHERE id=2002", String.class)).isEqualTo("keep");
        assertThat(count("inventory_revaluation_run")).isEqualTo(1);
        assertThat(count("inventory_revaluation_change")).isGreaterThan(20);
        String after = checksum();
        InventoryRevalueResult retry = transactions.execute(status -> service.revalue(context, request));
        // JSONB chuẩn hóa 0.000000 thành 0; so toàn response với số theo giá trị, không theo kiểu node Java.
        assertThat(RevalueRows.JSON.valueToTree(retry).equals((left, right) -> left.isNumber() && right.isNumber()
                ? left.decimalValue().compareTo(right.decimalValue()) : left.equals(right) ? 0 : 1,
                RevalueRows.JSON.valueToTree(applied))).isTrue();
        assertThat(checksum()).isEqualTo(after);
        assertThat(count("inventory_revaluation_run")).isEqualTo(1);
    }

    @Test
    void exceptionAtFinalHeaderRollsBackSourceDownstreamSummariesAndAudit() {
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, request));
        jdbc.execute("CREATE FUNCTION " + schema + ".reject_header() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "RAISE EXCEPTION 'injected final writer failure'; END $$");
        jdbc.execute("CREATE TRIGGER reject_final BEFORE UPDATE ON " + schema
                + ".inv_header FOR EACH ROW EXECUTE FUNCTION " + schema + ".reject_header()");
        String original = checksum();
        apply(request, preview, "FAIL-1");
        assertThatThrownBy(() -> transactions.execute(status -> service.revalue(context, request)))
                .isInstanceOf(RuntimeException.class);
        assertThat(checksum()).isEqualTo(original);
        assertThat(count("inventory_revaluation_run")).isZero();
        assertThat(count("inventory_revaluation_change")).isZero();
    }

    @Test
    void checkActuallyRunsFinalWriterAndRollsBackWhenDatabaseRejectsIt() {
        jdbc.execute("CREATE FUNCTION " + schema + ".reject_preview() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "RAISE EXCEPTION 'injected preview failure'; END $$");
        jdbc.execute("CREATE TRIGGER reject_preview BEFORE UPDATE ON " + schema
                + ".inv_header FOR EACH ROW EXECUTE FUNCTION " + schema + ".reject_preview()");
        String before = checksum();
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        assertThatThrownBy(() -> transactions.execute(status -> service.revalue(context, request)))
                .isInstanceOf(RuntimeException.class);
        assertThat(checksum()).isEqualTo(before);
        assertThat(count("inventory_revaluation_run")).isZero();
        assertThat(count("inventory_revaluation_change")).isZero();
    }

    @Test
    void changesAfterPreviewBlockApplyAndNoPartialDataIsWritten() {
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, request));
        jdbc.update("UPDATE " + schema + ".inv_transaction SET description='changed',version=version+1 WHERE id=106");
        String original = checksum();
        apply(request, preview, "STALE-1");
        assertThatThrownBy(() -> transactions.execute(status -> service.revalue(context, request))).hasMessageContaining("Nguồn đã thay đổi");
        assertThat(checksum()).isEqualTo(original);
        assertThat(count("inventory_revaluation_run")).isZero();
    }

    @Test
    void summaryRefreshNeverRepricesPreviouslyAppliedIssues() {
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, request));
        apply(request, preview, "SUMMARY-1");
        transactions.execute(status -> service.revalue(context, request));
        String after = checksum();
        Set<Long> protectedItems = transactions.execute(status -> service.refreshProtectedSummaries(context));
        assertThat(protectedItems).containsExactly(20L);
        assertThat(checksum()).isEqualTo(after);
    }

    @ParameterizedTest
    @ValueSource(longs = {101, 102, 105, 106})
    void summaryRefreshRecreatesCheckpointsWithPeriodSnapshotsWithoutChangingPostedMoney(long transactionId) {
        jdbc.update("UPDATE " + schema + ".inv_transaction SET pricing_method='AVERAGE_PERIOD' WHERE id=?", transactionId);
        // Mô phỏng nguồn đã qua WAC/merge phục hồi như beta: giá kỳ và ledger phải đồng nhất trước job báo cáo.
        transactions.executeWithoutResult(status -> {
            RevalueRows recovered = repository.snapshot(context.getCompanyId(), Set.of(20L));
            new InventoryRevalueCalculator(recovered, Set.of(20L))
                    .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null));
            repository.write(context, recovered.changes());
        });
        String expectedSummary = summaryValues();
        jdbc.execute("DELETE FROM " + schema + ".warehouse_monthly_summary");
        String sourceBefore = checksum(false);
        long auditRunsBefore = count("inventory_revaluation_run");
        long auditChangesBefore = count("inventory_revaluation_change");

        Set<Long> protectedItems = transactions.execute(status -> service.refreshProtectedSummaries(context));

        assertThat(protectedItems).containsExactly(20L);
        assertThat(summaryValues()).isEqualTo(expectedSummary);
        assertThat(checksum(false)).isEqualTo(sourceBefore);
        assertThat(count("inventory_revaluation_run")).isEqualTo(auditRunsBefore);
        assertThat(count("inventory_revaluation_change")).isEqualTo(auditChangesBefore);
        String afterRefresh = checksum();
        transactions.execute(status -> service.refreshProtectedSummaries(context));
        assertThat(checksum()).isEqualTo(afterRefresh);
    }

    private String summaryValues() {
        return jdbc.queryForObject("SELECT COALESCE(jsonb_agg(jsonb_build_array(month_date,site_id,warehouse_id,"
                + "location_id,item_id,opening_qty,import_qty,export_qty,closing_qty,opening_amount,import_amount,"
                + "export_amount,closing_amount,average_cost) ORDER BY month_date,site_id,warehouse_id,location_id,item_id)"
                + "::text,'[]') FROM " + schema + ".warehouse_monthly_summary", String.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR-PO", "GR-PROD"})
    void zeroExternalReceiptThenLaterCorrectionUpdatesTheSameWholeChainAndAudit(String type) {
        jdbc.update("UPDATE " + schema + ".inv_header SET trans_type=? WHERE id=1", type);
        InventoryRevalueRequest zero = RevalueFixture.request("GR-1", 101, "0");
        InventoryRevalueResult zeroPreview = transactions.execute(status -> service.revalue(context, zero));
        assertThat(zeroPreview.externalSourceReconciliations()).hasSize(1);
        assertThat(zeroPreview.externalSourceReconciliations().getFirst().status()).isEqualTo("PENDING_SOURCE_RECONCILIATION");
        apply(zero, zeroPreview, "ZERO-PRICE");
        transactions.execute(status -> service.revalue(context, zero));
        assertThat(decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=102")).isZero();
        assertThat(decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=106")).isEqualByComparingTo("500");

        InventoryRevalueRequest corrected = RevalueFixture.request("GR-1", 101, "120");
        corrected.getDocuments().getFirst().setExpectedVersion(jdbc.queryForObject(
                "SELECT version FROM " + schema + ".inv_header WHERE id=1", Long.class));
        corrected.getDocuments().getFirst().getItems().getFirst().setExpectedVersion(jdbc.queryForObject(
                "SELECT version FROM " + schema + ".inv_transaction WHERE id=101", Long.class));
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, corrected));
        apply(corrected, preview, "ACTUAL-PRICE");
        transactions.execute(status -> service.revalue(context, corrected));
        assertThat(decimal("SELECT amount FROM " + schema + ".inv_accounting WHERE id=1020")).isEqualByComparingTo("2400");
        assertThat(decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=106")).isEqualByComparingTo("1400");
        assertThat(count("inventory_revaluation_run")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT result->'externalSourceReconciliations'->0->>'status' FROM "
                + schema + ".inventory_revaluation_run WHERE request_id='ACTUAL-PRICE'", String.class))
                .isEqualTo("PENDING_SOURCE_RECONCILIATION");
    }

    @Test
    void cancellationRetainsNegativeAccountingConventionThroughRealWriterAndAudit() {
        RevalueRows fixture = RevalueFixture.company();
        RevalueFixture.header(fixture, 7, "CANCEL-GI-2", "GI", "2026-08-10", 1250);
        fixture.get("inv_header", 7).put("ref_type", "DOCUMENT-CANCEL").put("ref_code", "GI-2");
        RevalueFixture.line(fixture, 107, 7, 10, 125, 1250, 10);
        fixture.get("inv_transaction", 107).put("ref_id", 106);
        fixture.get("inv_accounting", 1070).put("amount", -1250);
        fixture.get("inv_accounting", 1071).put("amount", -1250);
        RevalueFixture.allocation(fixture, 1008, 107, 7, 501, 10, 10, 125, "", "");
        RevalueFixture.history(fixture, 2008, 7, 107, 501, 10, 60, 100, 125, "INCREASE");
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbc);
        Map<String, Set<Long>> newIds = Map.of("inv_header", Set.of(7L), "inv_transaction", Set.of(107L),
                "inv_accounting", Set.of(1070L, 1071L), "lot_transaction", Set.of(1008L),
                "lot_history", Set.of(2008L), "item_site_history", Set.of(3008L),
                "item_warehouse_history", Set.of(4008L));
        // Fixture setup theo tập mỗi bảng; writer nghiệp vụ vẫn là implementation thật cần kiểm.
        for (Map.Entry<String, Set<Long>> entry : newIds.entrySet()) {
            String json = RevalueRows.JSON.valueToTree(fixture.all(entry.getKey()).stream()
                    .filter(row -> entry.getValue().contains(RevalueRows.id(row))).toList()).toString();
            named.update("INSERT INTO " + schema + "." + entry.getKey() + " SELECT * FROM jsonb_populate_recordset(NULL::"
                    + schema + "." + entry.getKey() + ",CAST(:rows AS jsonb))", Map.of("rows", json));
        }
        jdbc.update("UPDATE " + schema + ".lot_master SET available=60 WHERE id=501");
        jdbc.update("UPDATE " + schema + ".inv_header SET status=4,canceled=true WHERE id=6");
        jdbc.update("UPDATE " + schema + ".item_site SET available=100 WHERE id=200");
        jdbc.update("UPDATE " + schema + ".item_warehouse SET on_hand=85,available=78 WHERE id=301");
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, request));
        apply(request, preview, "CANCEL-NEGATIVE-ACCOUNTING");
        transactions.execute(status -> service.revalue(context, request));
        assertThat(decimal("SELECT amount FROM " + schema + ".inv_accounting WHERE id=1070"))
                .isEqualByComparingTo("-1400");
        assertThat(decimal("SELECT amount FROM " + schema + ".inv_accounting WHERE id=1071"))
                .isEqualByComparingTo("-1400");
        assertThat(decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=107"))
                .isEqualByComparingTo("1400");
        assertThat(count("inventory_revaluation_run")).isEqualTo(1);
    }

    @Test
    void missingAuditSchemaAllowsCheckButNeverApplyOrDdl() {
        jdbc.execute("DROP TABLE " + schema + ".inventory_revaluation_change");
        jdbc.execute("DROP TABLE " + schema + ".inventory_revaluation_run");
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, request));
        assertThat(preview.readyToApply()).isFalse();
        apply(request, preview, "NO-SCHEMA");
        assertThatThrownBy(() -> transactions.execute(status -> service.revalue(context, request))).hasMessageContaining("Flyway");
        assertThat(repository.auditReady()).isFalse();
    }

    @Test
    void auditTablePresenceAloneCannotMakeAnIncompatibleSchemaReadyToApply() {
        jdbc.execute("ALTER TABLE " + schema + ".inventory_revaluation_run DROP COLUMN plan_digest");
        String before = checksum();
        assertThat(repository.auditReady()).isTrue();
        assertThatThrownBy(() -> transactions.execute(status -> service.revalue(context,
                RevalueFixture.request("GR-1", 101, "120"))))
                .hasMessageContaining("Thiếu bảng/cột");
        assertThat(checksum()).isEqualTo(before);
        assertThat(count("inventory_revaluation_run")).isZero();
    }

    @Test
    void phantomMovementInsertedAfterCheckMakesPlanStale() {
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, request));
        jdbc.update("INSERT INTO " + schema + ".inv_transaction(id,company_id,inv_header_id,item_id,status,version,quantity,unit)"
                + " VALUES(99999,137,1,20,1,0,1,'EA')");
        String changed = checksum();
        apply(request, preview, "PHANTOM");
        assertThatThrownBy(() -> transactions.execute(status -> service.revalue(context, request)))
                .hasMessageContaining("Nguồn đã thay đổi");
        assertThat(checksum()).isEqualTo(changed);
        assertThat(count("inventory_revaluation_run")).isZero();
    }

    @Test
    void concurrentWriterIsRejectedAtPublishWithoutWaitingOrPartialWrites() throws Exception {
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, request));
        String before = checksum();
        DataSource source = (DataSource) ReflectionTestUtils.getField(repository, "dataSource");
        try (Connection writer = source.getConnection(); Statement sql = writer.createStatement()) {
            writer.setAutoCommit(false);
            sql.executeUpdate("UPDATE " + schema + ".inv_transaction SET unit_cost=unit_cost WHERE id=105");
            apply(request, preview, "CONCURRENT");
            assertThatThrownBy(() -> transactions.execute(status -> service.revalue(context, request)))
                    .hasMessageContaining("DB chưa chấp nhận kế hoạch");
            writer.rollback();
        }
        assertThat(checksum()).isEqualTo(before);
        assertThat(count("inventory_revaluation_run")).isZero();
    }

    @Test
    void anotherMigrationHoldingCompanyLockIsRejectedInsteadOfWaitingWithRedisHeld() throws Exception {
        String before = checksum();
        DataSource source = (DataSource) ReflectionTestUtils.getField(repository, "dataSource");
        try (Connection other = source.getConnection(); Statement sql = other.createStatement()) {
            other.setAutoCommit(false);
            sql.execute("SELECT pg_advisory_xact_lock(137)");
            assertThatThrownBy(() -> transactions.execute(status -> service.revalue(context,
                    RevalueFixture.request("GR-1", 101, "120"))))
                    .hasMessageContaining("thao tác migrate/định giá khác giữ khóa");
            other.rollback();
        }
        assertThat(checksum()).isEqualTo(before);
        assertThat(count("inventory_revaluation_run")).isZero();
    }

    @Test
    void sameReceiptCodeAndItemInOtherCompanyRemainUntouched() {
        jdbc.update("INSERT INTO " + schema + ".inv_header(id,company_id,code,status,version) VALUES(999,999,'GR-1',1,0)");
        jdbc.update("INSERT INTO " + schema + ".inv_transaction(id,company_id,inv_header_id,item_id,status,version,quantity,unit_cost,total_amount)"
                + " VALUES(99999,999,999,20,1,0,2,123,246)");
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, request));
        apply(request, preview, "TENANT");
        transactions.execute(status -> service.revalue(context, request));
        assertThat(decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=99999")).isEqualByComparingTo("246");
        assertThat(jdbc.queryForObject("SELECT version FROM " + schema + ".inv_transaction WHERE id=99999", Long.class)).isZero();
    }

    @Test
    void sameRequestIdWithDifferentPriceCannotApplyAgain() {
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, request));
        apply(request, preview, "DUPLICATE");
        transactions.execute(status -> service.revalue(context, request));
        String after = checksum();
        request.getDocuments().getFirst().getItems().getFirst().setNewUnitCost(new BigDecimal("130"));
        assertThatThrownBy(() -> transactions.execute(status -> service.revalue(context, request)))
                .hasMessageContaining("nội dung khác");
        assertThat(checksum()).isEqualTo(after);
    }

    private void apply(InventoryRevalueRequest request, InventoryRevalueResult preview, String requestId) {
        request.setCheck(false);
        request.setExpectedPlanDigest(preview.planDigest());
        request.setRequestId(requestId);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + schema + "." + table, Long.class);
    }

    private BigDecimal decimal(String sql) {
        return jdbc.queryForObject(sql, BigDecimal.class);
    }

    private String checksum() {
        return checksum(true);
    }

    private String checksum(boolean includeSummary) {
        StringBuilder result = new StringBuilder();
        for (String table : TABLES) {
            if (!includeSummary && "warehouse_monthly_summary".equals(table)) {
                continue;
            }
            result.append(jdbc.queryForObject("SELECT COALESCE(jsonb_agg(to_jsonb(t) ORDER BY id)::text,'[]') FROM "
                    + schema + "." + table + " t", String.class));
        }
        return result.toString();
    }
}
