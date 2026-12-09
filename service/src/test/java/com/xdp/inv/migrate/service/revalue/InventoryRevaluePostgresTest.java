package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueResult;
import com.xdp.inv.migrate.service.inventory.InventoryResyncLockService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.backdate.BackdatedInventoryDispatcher;
import com.xdp.inv.service.backdate.BackdatedInventoryQueue;
import com.xdp.inv.service.backdate.BackdatedInventoryWorker;
import com.xdp.inv.config.JsonObjectConfig;
import com.xdp.inv.config.ThreadPoolConfig;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import jakarta.persistence.EntityManager;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.event.TransactionalEventListenerFactory;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyBoolean;

/**
 * PostgreSQL riêng/schema UUID, JDBC/transaction/writer thật; không khởi động service hoặc ghi DB công ty.
 */
@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class InventoryRevaluePostgresTest {

    private static final List<String> TABLES =
            List.of("item", "item_exchange", "config", "inv_header", "inv_transaction",
                    "lot_transaction", "inv_accounting", "item_site", "item_site_history", "item_warehouse",
                    "item_warehouse_history", "lot_master", "lot_history", "warehouse_monthly_summary", "site",
                    "warehouse");

    private final RequestContext context = RequestContext.builder().companyId(137L).requester("revalue-it")
            .requestTime(Instant.parse("2026-10-30T03:00:00Z")).build();
    private JdbcTemplate jdbc;
    private TransactionTemplate transactions;
    private InventoryRevalueService service;
    private InventoryRevalueRepository repository;
    private String schema;
    private InvHeaderWriter writer;

    @BeforeEach
    void setup() throws Exception {
        String url = System.getenv("WAC_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").endsWith("/scm_wac_it");
        DriverManagerDataSource source = new DriverManagerDataSource(
                url + "?stringtype=unspecified&connectTimeout=5&socketTimeout=30",
                System.getenv("WAC_TEST_DB_USER"), "");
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
                            + schema + "." + table + ",CAST(:rows AS jsonb))",
                    Map.of("rows", RevalueRows.JSON.valueToTree(fixture.all(table)).toString()));
        }
        jdbc.execute(Files.readString(
                        Path.of("src/main/resources/db/migration/V20261030_04__inventory_revaluation_audit.sql"))
                .replace("scm_inv_service", schema));
        writer = new InvHeaderWriter(source, mock(EntityManager.class),
                mock(HistoricalStockValidator.class), mock(InventoryDocumentValidator.class));
        ReflectionTestUtils.setField(writer, "schema", schema);
        repository = new InventoryRevalueRepository(named, source, writer);
        ReflectionTestUtils.setField(repository, "schema", schema);
        RevalueSourcePolicy sources = new RevalueSourcePolicy();
        service = new InventoryRevalueService(repository, mock(InventoryResyncLockService.class),
                mock(RedisLockService.class), mock(RevaluePeriodGuard.class), sources);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(source));
        jdbc.execute("CREATE TABLE " + schema + ".log_sync_data (id bigint PRIMARY KEY,company_id bigint,code text,"
                + "type text,method text,state text,status integer,start_date timestamptz,end_date timestamptz,"
                + "time_sync double precision,message_error text,stack_trace text,create_date timestamptz,"
                + "modified_date timestamptz,create_by text,update_by text,version bigint)");
        jdbc.execute(Files.readString(
                        Path.of("src/main/resources/db/migration/V20261110_01__inventory_backdated_replay_queue.sql"))
                .replace("scm_inv_service", schema));
    }

    @AfterEach
    void cleanup() {
        if (schema != null && jdbc != null) {
            jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test
    void completingPendingCancellationEnqueuesReplayInTheSameTransaction() {
        BackdatedInventoryQueue queue = new BackdatedInventoryQueue(new JsonObjectConfig().objectMapper(),
                mock(ApplicationEventPublisher.class));
        ReflectionTestUtils.setField(queue, "schema", schema);
        writer.setBackdatedQueue(queue);
        jdbc.update("UPDATE " + schema + ".inv_header SET status=2 WHERE id=5");
        InvHeaderDTO cancel = InvHeaderDTO.builder().id(5L).companyId(137L).code("GR-2").transaction("GR")
                .refType("DOCUMENT-CANCEL").refCode("GR-1").version(0L).status(2)
                .transDate(Instant.parse("2026-07-10T00:00:00+07:00")).build();

        transactions.executeWithoutResult(status -> {
            Connection connection = DataSourceUtils.getConnection(
                    jdbc.getDataSource());
            try {
                writer.completeCancellation(connection, context, List.of(cancel));
            } finally {
                DataSourceUtils.releaseConnection(connection, jdbc.getDataSource());
            }
            assertThat(count("log_sync_data")).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT (replay_payload->>'refreshMonthly')::boolean FROM "
                    + schema + ".log_sync_data", Boolean.class)).isTrue();
            assertThat(jdbc.queryForObject("SELECT status FROM " + schema + ".inv_header WHERE id=5", Integer.class))
                    .isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(count("log_sync_data")).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM " + schema + ".inv_header WHERE id=5", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void backdatedReceiptRepricesDownstreamIssueTransferAdjustmentAndAccounting() {
        BackdatedInventoryQueue queue = new BackdatedInventoryQueue(new JsonObjectConfig().objectMapper(),
                mock(ApplicationEventPublisher.class));
        ReflectionTestUtils.setField(queue, "schema", schema);
        writer.setBackdatedQueue(queue);
        // GR-2 adds 25 at 200 to the existing lot of 100 at 100, before GI-1.
        // Its posting already added the physical stock; the downstream cost and history are still stale.
        jdbc.update("UPDATE " + schema + ".inv_header SET status=2,trans_date=? WHERE id=5",
                "2026-06-11T00:00:00+07:00");
        jdbc.update("UPDATE " + schema + ".inv_transaction SET lot_id=501 WHERE id=105");
        jdbc.update("DELETE FROM " + schema + ".lot_transaction WHERE id=1006");
        jdbc.update("UPDATE " + schema + ".lot_history SET lot_id=501,site_id=1,warehouse_id=10 WHERE id=2006");
        jdbc.update("UPDATE " + schema + ".lot_master SET available=75 WHERE id=501");
        jdbc.update("DELETE FROM " + schema + ".lot_master WHERE id=503");
        jdbc.update("INSERT INTO " + schema + ".warehouse_monthly_summary(id,company_id,item_id,site_id,warehouse_id,"
                + "unit,month_date,opening_qty,import_qty,export_qty,closing_qty,version,status) "
                + "VALUES(9901,137,20,1,10,'EA','2026-06-01',0,999,0,999,0,1)");
        transactions.executeWithoutResult(status -> writer.post(context, InvHeaderDTO.builder()
                .id(5L).companyId(137L).code("GR-2").transaction("GR").transType("GR-DR")
                .transDate(Instant.parse("2026-06-11T00:00:00+07:00")).version(0L).status(1).build()));
        assertThat(jdbc.queryForObject("SELECT state FROM " + schema + ".log_sync_data", String.class)).isEqualTo(
                "INIT");
        assertThat(jdbc.queryForObject("SELECT status FROM " + schema + ".inv_header WHERE id=5",
                Integer.class)).isEqualTo(1);
        worker(service).drain(137L);
        assertThat(jdbc.queryForObject("SELECT state||COALESCE(message_error,'') FROM " + schema + ".log_sync_data",
                String.class))
                .isEqualTo("SUCCESS");
        Map<Long, String> downstream = Map.of(102L, "2400", 103L, "2400", 104L, "600", 106L, "1200");
        downstream.forEach((line, expectedAmount) -> {
            assertThat(decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=" + line))
                    .isEqualByComparingTo(expectedAmount);
            assertThat(decimal("SELECT total_amount FROM " + schema + ".inv_header WHERE id=(SELECT inv_header_id FROM "
                    + schema + ".inv_transaction WHERE id=" + line + ")")).isEqualByComparingTo(expectedAmount);
            assertThat(jdbc.queryForList("SELECT amount FROM " + schema + ".inv_accounting WHERE inv_transaction_id="
                    + line, BigDecimal.class)).hasSize(2).allSatisfy(amount ->
                    assertThat(amount).isEqualByComparingTo(expectedAmount));
        });
        assertThat(jdbc.queryForList("SELECT unit_cost FROM " + schema
                + ".lot_transaction WHERE id IN (1003,1004,1005)", BigDecimal.class)).hasSize(3)
                .allSatisfy(cost -> assertThat(cost).isEqualByComparingTo("120"));
        assertThat(decimal("SELECT available FROM " + schema + ".lot_history WHERE id=2002")).isEqualByComparingTo(
                "105");
        assertThat(
                decimal("SELECT available FROM " + schema + ".item_site_history WHERE id=3002")).isEqualByComparingTo(
                "105");
        assertThat(decimal("SELECT on_hand FROM " + schema + ".item_warehouse_history WHERE id=4003"))
                .isEqualByComparingTo("85");
        assertThat(decimal("SELECT available FROM " + schema + ".item_site WHERE id=200")).isEqualByComparingTo("90");
        assertThat(decimal("SELECT average_cost FROM " + schema + ".item_site WHERE id=200")).isEqualByComparingTo(
                "120");
        assertThat(decimal("SELECT import_qty FROM " + schema + ".warehouse_monthly_summary WHERE id=9901"))
                .isEqualByComparingTo("125");
        assertThat(decimal("SELECT closing_amount FROM " + schema + ".warehouse_monthly_summary WHERE id=9901"))
                .isEqualByComparingTo("10200");
        assertThat(decimal("SELECT closing_amount FROM " + schema
                + ".warehouse_monthly_summary WHERE warehouse_id=11 AND month_date='2026-07-01'"))
                .isEqualByComparingTo("1800");
        // Tháng không có movement vẫn phải có checkpoint nối đúng lượng/tiền đầu-cuối kỳ.
        assertThat(jdbc.queryForList("SELECT month_date FROM " + schema + ".warehouse_monthly_summary"
                + " WHERE warehouse_id=10 AND month_date BETWEEN '2026-06-01' AND '2026-08-01'"
                + " ORDER BY month_date", LocalDate.class))
                .containsExactly(LocalDate.of(2026, 6, 1), LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 1));
        assertThat(decimal("SELECT opening_qty FROM " + schema
                + ".warehouse_monthly_summary WHERE warehouse_id=10 AND month_date='2026-07-01'"))
                .isEqualByComparingTo("85");
        assertThat(decimal("SELECT closing_amount FROM " + schema
                + ".warehouse_monthly_summary WHERE warehouse_id=10 AND month_date='2026-08-01'"))
                .isEqualByComparingTo("9000");
        assertThat(jdbc.queryForObject("SELECT replay_payload->'result'->>'glStatus' FROM " + schema
                + ".log_sync_data", String.class)).isEqualTo("DEFERRED");
        assertThat(jdbc.queryForList("SELECT jsonb_array_elements_text(replay_payload->'result'->'glDocuments') FROM "
                + schema + ".log_sync_data", String.class)).containsExactly("ADJ-1", "GI-1", "GI-2", "TR-1");
        assertThat(
                jdbc.queryForObject("SELECT create_by||'/'||update_by FROM " + schema + ".log_sync_data", String.class))
                .isEqualTo("system/system");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + schema
                + ".lot_transaction WHERE inv_transaction_id=105", Long.class)).isZero();
        assertThat(count("inventory_revaluation_run")).isEqualTo(1);
        worker(service).drain(137L);
        assertThat(count("inventory_revaluation_run")).isEqualTo(1);
    }

    @Test
    void cancelledIssueRepairsLegacyHistoryAndPublishesMonthlyCheckpointAtomically() {
        RevalueRows fixture = RevalueFixture.neutralIssuePair();
        fixture.get("lot_history", 2008).put("inv_transaction_id", 1009)
                .put("site_id", 1).put("warehouse_id", 10).put("unit", "EA");
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbc);
        for (String table : TABLES) {
            jdbc.execute("TRUNCATE " + schema + "." + table);
            named.update("INSERT INTO " + schema + "." + table
                            + " SELECT * FROM jsonb_populate_recordset(NULL::" + schema
                            + "." + table + ",CAST(:rows AS jsonb))",
                    Map.of("rows", RevalueRows.JSON.valueToTree(fixture.all(table)).toString()));
        }
        transactions.executeWithoutResult(status -> service.replayBackdated(context, 901L, Set.of(20L), true));
        assertThat(jdbc.queryForObject("SELECT inv_transaction_id FROM " + schema
                + ".lot_history WHERE id=2008", Long.class)).isEqualTo(108L);
        assertThat(decimal("SELECT available FROM " + schema + ".lot_master WHERE id=501"))
                .isEqualByComparingTo("50");
        assertThat(decimal("SELECT closing_amount FROM " + schema
                + ".warehouse_monthly_summary WHERE warehouse_id=10 AND month_date='2026-08-01'"))
                .isEqualByComparingTo("9705.882353");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema
                + ".inventory_revaluation_change WHERE table_name='lot_history' AND row_id=2008"
                + " AND (before_data->>'inv_transaction_id')::bigint=1009"
                + " AND (changed_fields->>'inv_transaction_id')::bigint=108", Long.class)).isEqualTo(1L);
        transactions.executeWithoutResult(status -> {
            RevalueRows snapshot = repository.snapshot(137L, Set.of(20L));
            new InventoryRevalueCalculator(snapshot, Set.of(20L)).calculateBackdated(true);
            assertThat(snapshot.changes()).isEmpty();
        });
    }

    @Test
    void backgroundFailureRollsBackDataKeepsApprovalAndCanRetryWithinTenant() {
        jdbc.update("INSERT INTO " + schema + ".log_sync_data(id,company_id,code,type,state,status,replay_payload) "
                + "VALUES(9001,137,'GR-1','INV-BACKDATE','INIT',1,'{\"itemIds\":[20],\"refreshMonthly\":true}')");
        InventoryRevalueService failing = mock(InventoryRevalueService.class);
        when(failing.replayBackdated(any(), anyLong(), any(), anyBoolean())).thenAnswer(call -> {
            jdbc.update("UPDATE " + schema + ".item_site SET available=-123");
            throw new IllegalStateException("Hàng ITEM không đủ tồn khi tính lại phiếu GI-1");
        });
        BackdatedInventoryWorker worker = worker(failing);
        worker.drain(137L);
        assertThat(jdbc.queryForObject("SELECT state FROM " + schema + ".log_sync_data", String.class)).isEqualTo(
                "ERROR");
        assertThat(jdbc.queryForObject("SELECT message_error FROM " + schema + ".log_sync_data", String.class))
                .contains("ITEM", "GI-1");
        assertThat(jdbc.queryForObject("SELECT available FROM " + schema + ".item_site",
                BigDecimal.class)).isEqualByComparingTo("90");
        assertThat(jdbc.queryForObject("SELECT status FROM " + schema + ".inv_header WHERE id=1",
                Integer.class)).isEqualTo(1);
        assertThatThrownBy(() -> worker.retry(RequestContext.of(138L, "other"), 9001L))
                .isInstanceOf(BusinessException.class);
        worker.retry(context, 9001L);
        worker(service).drain(137L);
        assertThat(jdbc.queryForObject("SELECT state FROM " + schema + ".log_sync_data", String.class)).isEqualTo(
                "SUCCESS");
        assertThat(jdbc.queryForObject("SELECT replay_payload->'lastError'->>'message' FROM " + schema
                + ".log_sync_data", String.class)).contains("ITEM", "GI-1");
    }

    @Test
    void retryAdmissionFailsQuicklyWhenAnotherTransactionHoldsTheJob() throws Exception {
        jdbc.update("INSERT INTO " + schema + ".log_sync_data(id,company_id,code,type,state,status,replay_payload) "
                + "VALUES(9007,137,'GR-1','INV-BACKDATE','ERROR',0,'{\"itemIds\":[20]}')");
        BackdatedInventoryWorker worker = worker(service);
        try (Connection blocker = jdbc.getDataSource().getConnection();
             Statement statement = blocker.createStatement();
             ExecutorService requests = Executors.newSingleThreadExecutor()) {
            blocker.setAutoCommit(false);
            statement.execute("SELECT id FROM " + schema + ".log_sync_data WHERE id=9007 FOR UPDATE");
            try {
                Future<?> retry = requests.submit(() -> worker.retry(context, 9007L));
                assertThatThrownBy(() -> retry.get(5, TimeUnit.SECONDS))
                        .isInstanceOf(ExecutionException.class)
                        .rootCause().isInstanceOfSatisfying(SQLException.class,
                                failure -> assertThat(failure.getSQLState()).isEqualTo("55P03"));
            } finally {
                blocker.rollback();
            }
        }
        assertThat(jdbc.queryForObject("SELECT state FROM " + schema
                + ".log_sync_data WHERE id=9007", String.class)).isEqualTo("ERROR");
        assertThat(count("inventory_revaluation_run")).isZero();
    }

    @Test
    void approvalRollbackDropsTheJobAndCommitRunsItOnTheSpringDispatcher() throws Exception {
        TenantManager tenants = mock(TenantManager.class);
        try (AnnotationConfigApplicationContext spring = new AnnotationConfigApplicationContext();
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            spring.registerBean(TransactionalEventListenerFactory.class);
            BackdatedInventoryQueue queue = new BackdatedInventoryQueue(new JsonObjectConfig().objectMapper(), spring);
            ReflectionTestUtils.setField(queue, "schema", schema);
            spring.registerBean(BackdatedInventoryDispatcher.class,
                    () -> new BackdatedInventoryDispatcher(tenants, worker(service), queue, executor));
            spring.refresh();
            writer.setBackdatedQueue(queue);
            jdbc.update("UPDATE " + schema + ".inv_header SET status=2 WHERE id=1");
            Supplier<InvHeaderDTO> approval = () -> InvHeaderDTO.builder().id(1L).companyId(137L)
                    .code("GR-1").transaction("GR").transDate(Instant.parse("2026-06-10T00:00:00+07:00"))
                    .version(0L).status(1).build();

            transactions.executeWithoutResult(status -> {
                writer.post(context, approval.get());
                status.setRollbackOnly();
            });
            executor.submit(() -> {
            }).get(15, TimeUnit.SECONDS);
            verifyNoInteractions(tenants);
            assertThat(count("log_sync_data")).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM " + schema + ".inv_header WHERE id=1", Integer.class))
                    .isEqualTo(2);

            transactions.executeWithoutResult(status -> {
                writer.post(context, approval.get());
                assertThat(jdbc.queryForObject("SELECT state FROM " + schema + ".log_sync_data", String.class))
                        .isEqualTo("INIT");
            });
            executor.submit(() -> {
            }).get(15, TimeUnit.SECONDS);
            verify(tenants).setCurrentTenant("137");
            verify(tenants).clear();
            assertThat(jdbc.queryForObject("SELECT state FROM " + schema + ".log_sync_data", String.class))
                    .isEqualTo("SUCCESS");
            assertThat(count("inventory_revaluation_run")).isEqualTo(1);
        }
    }

    @Test
    void lockedQueueTableDoesNotRollBackApprovalAndCanEnrollAfterCommit() throws Exception {
        TenantManager tenants = mock(TenantManager.class);
        try (AnnotationConfigApplicationContext spring = new AnnotationConfigApplicationContext();
             ExecutorService executor = Executors.newSingleThreadExecutor();
             Connection blocker = jdbc.getDataSource().getConnection();
             Statement lock = blocker.createStatement()) {
            BackdatedInventoryQueue queue = new BackdatedInventoryQueue(new JsonObjectConfig().objectMapper(), spring);
            ReflectionTestUtils.setField(queue, "schema", schema);
            BackdatedInventoryWorker worker = worker(service);
            spring.registerBean(TransactionalEventListenerFactory.class);
            spring.registerBean(BackdatedInventoryDispatcher.class,
                    () -> new BackdatedInventoryDispatcher(tenants, worker, queue, executor));
            spring.refresh();
            writer.setBackdatedQueue(queue);
            jdbc.update("UPDATE " + schema + ".inv_header SET status=2 WHERE id=1");
            blocker.setAutoCommit(false);
            lock.execute("LOCK TABLE " + schema + ".log_sync_data IN ACCESS EXCLUSIVE MODE");
            CountDownLatch releaseExecutor = new CountDownLatch(1);
            executor.submit(() -> {
                releaseExecutor.await(15, TimeUnit.SECONDS);
                return null;
            });
            try {
                transactions.executeWithoutResult(status -> writer.post(context, InvHeaderDTO.builder()
                        .id(1L).companyId(137L).code("GR-1").transaction("GR")
                        .transDate(Instant.parse("2026-06-10T00:00:00+07:00")).version(0L).status(1).build()));
                assertThat(
                        jdbc.queryForObject("SELECT status FROM " + schema + ".inv_header WHERE id=1", Integer.class))
                        .isEqualTo(1);
            } finally {
                blocker.rollback();
                releaseExecutor.countDown();
            }
            executor.submit(() -> {
            }).get(15, TimeUnit.SECONDS);
            executor.submit(() -> {
            }).get(15, TimeUnit.SECONDS);
            assertThat(jdbc.queryForObject("SELECT state FROM " + schema + ".log_sync_data", String.class))
                    .isEqualTo("SUCCESS");
            assertThat(count("inventory_revaluation_run")).isEqualTo(1);
        }
    }

    @Test
    void saturatedReplayPoolRejectsInsteadOfRunningOnApprovalThread() {
        try (ExecutorService executor = new ThreadPoolConfig().inventoryReplayPool()) {
            CountDownLatch release = new CountDownLatch(1);
            executor.submit(() -> {
                release.await(15, TimeUnit.SECONDS);
                return null;
            });
            try {
                for (int index = 0; index < 32; index++) {
                    executor.submit(() -> {
                    });
                }
                assertThatThrownBy(() -> executor.submit(() -> {
                }))
                        .isInstanceOf(RejectedExecutionException.class);
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void databaseFailureLogsSqlStateAndRollsBackOnlyReplay() {
        jdbc.update("INSERT INTO " + schema + ".log_sync_data(id,company_id,code,type,state,status,replay_payload) "
                + "VALUES(9003,137,'GR-1','INV-BACKDATE','INIT',1,'{\"itemIds\":[20]}')");
        InventoryRevalueService failing = mock(InventoryRevalueService.class);
        when(failing.replayBackdated(any(), anyLong(), any(), anyBoolean())).thenAnswer(call -> {
            jdbc.update("UPDATE " + schema + ".item_site SET available=-123");
            jdbc.execute("SELECT * FROM " + schema + ".missing_replay_table");
            return Map.of();
        });
        worker(failing).drain(137L);
        assertThat(jdbc.queryForObject("SELECT state FROM " + schema + ".log_sync_data", String.class)).isEqualTo(
                "ERROR");
        assertThat(jdbc.queryForObject("SELECT replay_payload->'lastError'->'details'->>'sqlState' FROM "
                + schema + ".log_sync_data", String.class)).isEqualTo("42P01");
        assertThat(decimal("SELECT available FROM " + schema + ".item_site")).isEqualByComparingTo("90");
    }

    @ParameterizedTest
    @ValueSource(strings = {"VERSION", "NON_VERSIONED_COLUMN", "PHANTOM"})
    void concurrentApprovalInvalidatesTheReplaySnapshotBeforeAnyWrites(String mutation) throws Exception {
        jdbc.update("INSERT INTO " + schema + ".log_sync_data(id,company_id,code,type,state,status,replay_payload) "
                + "VALUES(9004,137,'GR-1','INV-BACKDATE','INIT',1,'{\"itemIds\":[20]}')");
        RedisLockService locks = mock(RedisLockService.class);
        InventoryResyncLockService stockLocks = mock(InventoryResyncLockService.class);
        when(stockLocks.keys(any(), any())).thenReturn(List.of("stock"));
        InventoryRevalueService replayer = new InventoryRevalueService(repository, stockLocks,
                locks, mock(RevaluePeriodGuard.class), new RevalueSourcePolicy());
        try (ExecutorService concurrent = Executors.newSingleThreadExecutor()) {
            doAnswer(call -> {
                String sql = switch (mutation) {
                    case "VERSION" -> "UPDATE " + schema + ".inv_header SET version=version+1 WHERE id=2";
                    case "NON_VERSIONED_COLUMN" -> "UPDATE " + schema
                            + ".inv_header SET description='concurrent writer' WHERE id=2";
                    case "PHANTOM" -> "INSERT INTO " + schema
                            + ".inv_transaction(id,company_id,item_id,inv_header_id,status) VALUES(999,137,20,1,0)";
                    default -> throw new IllegalArgumentException(mutation);
                };
                concurrent.submit(() -> jdbc.update(sql)).get(10, TimeUnit.SECONDS);
                return null;
            }).when(locks).tryItemLocksUntilTransactionCompletion(anyList());
            worker(replayer).drain(137L);
        }
        assertThat(count("inventory_revaluation_run")).isZero();
        assertThat(
                jdbc.queryForObject("SELECT version FROM " + schema + ".inv_header WHERE id=2", Long.class)).isEqualTo(
                "VERSION".equals(mutation) ? 1 : 0);
        assertThat(jdbc.queryForObject("SELECT state FROM " + schema + ".log_sync_data", String.class)).isEqualTo(
                "INIT");
        assertThat(jdbc.queryForObject("SELECT replay_payload->'lastError'->'details'->'issues'->0->>'rule' FROM "
                + schema + ".log_sync_data", String.class)).isEqualTo("PLAN_STALE");
    }

    @Test
    void queuesOnlyEarlierPostingOfSameItemInCurrentMonthBatch() {
        BackdatedInventoryQueue queue = new BackdatedInventoryQueue(new JsonObjectConfig().objectMapper(),
                mock(ApplicationEventPublisher.class));
        ReflectionTestUtils.setField(queue, "schema", schema);
        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        Instant monthStart = LocalDate.now(zone).withDayOfMonth(1).atStartOfDay(zone).toInstant();
        jdbc.update("UPDATE " + schema + ".inv_header SET status=2 WHERE id IN (1,5)");
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            queue.record(connection, context, List.of(
                    new BackdatedInventoryQueue.Posting(1L, "GR-1", 0L, monthStart, true),
                    new BackdatedInventoryQueue.Posting(5L, "GR-2", 0L, monthStart.plusSeconds(60), true)));
            return null;
        });
        assertThat(jdbc.queryForList("SELECT code FROM " + schema + ".log_sync_data", String.class)).containsExactly(
                "GR-1");
        assertThat(jdbc.queryForObject("SELECT replay_payload->>'refreshMonthly' FROM " + schema
                + ".log_sync_data", String.class)).isEqualTo("true");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLOSED", "OPEN", "ROLLED_OVER"})
    void replayAlwaysRefreshesMonthlySummaryIncludingLegacyJobsAndOpenCurrentMonth(String scenario) {
        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        LocalDate month = LocalDate.now(zone).withDayOfMonth(1);
        boolean closed = "CLOSED".equals(scenario);
        boolean rolledOver = "ROLLED_OVER".equals(scenario);
        LocalDate postingDay = rolledOver ? month.minusDays(1) : month;
        OffsetDateTime closedAt = month.atStartOfDay(zone).toOffsetDateTime();
        jdbc.update("UPDATE " + schema + ".inv_header SET trans_date=? WHERE id=6",
                postingDay.plusDays(rolledOver ? 0 : 1).atStartOfDay(zone).toOffsetDateTime());
        jdbc.update("INSERT INTO " + schema + ".warehouse_monthly_summary"
                        + "(id,company_id,item_id,site_id,warehouse_id,unit,month_date,opening_qty,closing_qty,"
                        + "opening_amount,closing_amount,closed,closed_date,version,status)"
                        + " VALUES(9902,137,20,1,10,'EA',?,999,999,999,999,?,?,0,1)",
                month, closed, closed ? closedAt : null);
        // Dựng lại kỳ đang mở cũng phải giữ nguyên checkpoint của công ty khác.
        jdbc.update("INSERT INTO " + schema + ".warehouse_monthly_summary"
                        + "(id,company_id,item_id,month_date,closing_qty,closed,status) VALUES(9903,138,20,?,999,true,1)",
                month);
        jdbc.update("INSERT INTO " + schema + ".log_sync_data(id,company_id,code,type,state,status,replay_payload) "
                        + "VALUES(9005,137,'GR-1','INV-BACKDATE','INIT',1,"
                        + "jsonb_build_object('itemIds',jsonb_build_array(20),'date',CAST(? AS text),'refreshMonthly',false))",
                postingDay.atStartOfDay(zone).toInstant().toString());

        worker(service).drain(137L);

        assertThat(jdbc.queryForObject("SELECT state||COALESCE(message_error,'') FROM " + schema
                + ".log_sync_data WHERE id=9005", String.class)).isEqualTo("SUCCESS");
        assertThat(jdbc.queryForObject("SELECT replay_payload->'result'->>'refreshSummaries' FROM " + schema
                + ".log_sync_data WHERE id=9005", String.class)).isEqualTo("true");
        assertThat(decimal("SELECT opening_qty FROM " + schema + ".warehouse_monthly_summary WHERE id=9902"))
                .isEqualByComparingTo(rolledOver ? "75" : "85");
        assertThat(decimal("SELECT closing_qty FROM " + schema + ".warehouse_monthly_summary WHERE id=9902"))
                .isEqualByComparingTo("75");
        assertThat(decimal("SELECT closing_amount FROM " + schema + ".warehouse_monthly_summary WHERE id=9902"))
                // Giá báo cáo tháng theo kho, khác giá vốn WAC liên kho trên phiếu.
                .isEqualByComparingTo("9705.882353");
        assertThat(jdbc.queryForObject("SELECT closed FROM " + schema + ".warehouse_monthly_summary WHERE id=9902",
                Boolean.class)).isEqualTo(closed);
        if (closed) {
            assertThat(jdbc.queryForObject("SELECT closed_date FROM " + schema
                    + ".warehouse_monthly_summary WHERE id=9902", OffsetDateTime.class).toInstant()).isEqualTo(
                    closedAt.toInstant());
        }
        assertThat(decimal("SELECT closing_qty FROM " + schema + ".warehouse_monthly_summary WHERE id=9903"))
                .isEqualByComparingTo("999");
    }

    private BackdatedInventoryWorker worker(InventoryRevalueService replayer) {
        RedisLockService locks = mock(RedisLockService.class);
        when(locks.executeMultiLock(anyList(), any(), anyInt(), anyLong())).thenAnswer(call -> {
            Supplier<?> action = call.getArgument(1);
            return action.get();
        });
        BackdatedInventoryWorker worker = new BackdatedInventoryWorker(new NamedParameterJdbcTemplate(jdbc),
                transactions.getTransactionManager(), locks, replayer, new JsonObjectConfig().objectMapper());
        ReflectionTestUtils.setField(worker, "schema", schema);
        return worker;
    }

    @Test
    void lockConflictStaysQueuedForPollingInsteadOfRequiringManualRetry() {
        jdbc.update("INSERT INTO " + schema + ".log_sync_data(id,company_id,code,type,state,status,replay_payload) "
                + "VALUES(9002,137,'GR-1','INV-BACKDATE','INIT',1,'{\"itemIds\":[20]}')");
        InventoryRevalueService busy = mock(InventoryRevalueService.class);
        when(busy.replayBackdated(any(), anyLong(), any(), anyBoolean()))
                .thenThrow(RevalueRows.error("COMPANY_VALUATION_BUSY", "inventory", null, "Đang chờ khóa định giá"));
        worker(busy).drain(137L);
        assertThat(jdbc.queryForObject("SELECT state FROM " + schema + ".log_sync_data", String.class)).isEqualTo(
                "INIT");
        assertThat(jdbc.queryForObject("SELECT replay_payload->>'attempts' FROM " + schema + ".log_sync_data",
                String.class))
                .isEqualTo("1");
    }

    @Test
    void wmsReleaseDoesNotQueueUntilPhysicalPosting() {
        BackdatedInventoryQueue queue = new BackdatedInventoryQueue(new JsonObjectConfig().objectMapper(),
                mock(ApplicationEventPublisher.class));
        ReflectionTestUtils.setField(queue, "schema", schema);
        writer.setBackdatedQueue(queue);
        jdbc.update("UPDATE " + schema + ".inv_header SET status=2 WHERE id=1");
        InvHeaderDTO header = InvHeaderDTO.builder().id(1L).companyId(137L).code("GR-1").transaction("GI")
                .transDate(Instant.parse("2026-06-10T00:00:00+07:00")).version(0L).status(1)
                .data(Map.of("wmsGiExecutionState", "RELEASED")).build();
        transactions.executeWithoutResult(status -> writer.post(context, header));
        assertThat(count("log_sync_data")).isZero();
        header.setData(Map.of("wmsGiExecutionState", "POSTED"));
        transactions.executeWithoutResult(status -> writer.post(context, header));
        assertThat(count("log_sync_data")).isEqualTo(1);
    }

    @Test
    void recoverySnapshotOmitsUnusedPayloadWhileMergeSnapshotKeepsFullAuditImages() {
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
        assertThat(
                decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=106")).isEqualByComparingTo(
                "1400");
        assertThat(decimal("SELECT amount FROM " + schema + ".inv_accounting WHERE id=1060")).isEqualByComparingTo(
                "1400");
        assertThat(decimal("SELECT total_amount FROM " + schema + ".inv_header WHERE id=6")).isEqualByComparingTo(
                "1400");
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
        assertThatThrownBy(
                () -> transactions.execute(status -> service.revalue(context, request))).hasMessageContaining(
                "Nguồn đã thay đổi");
        assertThat(checksum()).isEqualTo(original);
        assertThat(count("inventory_revaluation_run")).isZero();
    }

    @Test
    void summaryAfterBackdateAcceptsRepeatedAllocationReferencesButStillRejectsQuantityMismatch() {
        RevalueRows fixture = RevalueFixture.company();
        fixture.get("lot_transaction", 1002).put("quantity", 15);
        RevalueFixture.allocation(fixture, 1008, 102, 2, 501, 10, 5, 100, "", "");
        fixture.get("item_site_history", 3002).put("transaction_ids", "[102,102]");
        fixture.get("lot_transaction", 1001).put("status", 0);
        fixture.get("inv_transaction", 101).put("lot_id", 501);
        fixture.get("lot_history", 2001).put("site_id", 1).put("warehouse_id", 10);
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbc);
        for (String table : TABLES) {
            jdbc.execute("TRUNCATE " + schema + "." + table);
            named.update("INSERT INTO " + schema + "." + table
                            + " SELECT * FROM jsonb_populate_recordset(NULL::" + schema
                            + "." + table + ",CAST(:rows AS jsonb))",
                    Map.of("rows", RevalueRows.JSON.valueToTree(fixture.all(table)).toString()));
        }
        transactions.executeWithoutResult(status -> service.replayBackdated(context, 902L, Set.of(20L), true));
        String afterBackdate = checksum();
        Set<Long> protectedItems = transactions.execute(status -> service.refreshProtectedSummaries(context));
        assertThat(protectedItems).containsExactly(20L);
        assertThat(checksum()).isEqualTo(afterBackdate);
        assertThat(jdbc.queryForObject("SELECT transaction_ids FROM " + schema
                + ".item_site_history WHERE id=3002", String.class)).isEqualTo("[102,102]");

        jdbc.update("UPDATE " + schema + ".item_site_history SET quantity=21 WHERE id=3002");
        String invalidSource = checksum();
        assertThatThrownBy(() -> transactions.execute(status -> service.refreshProtectedSummaries(context)))
                .hasMessageContaining("quantity");
        assertThat(checksum()).isEqualTo(invalidSource);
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
    @ValueSource(booleans = {false, true})
    void summaryBatchesKeepOneTransactionAndRollbackEarlierBatchesWhenLaterDataIsInvalid(boolean corruptLast) {
        NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbc);
        for (String table : TABLES) {
            jdbc.execute("TRUNCATE " + schema + "." + table);
        }
        for (int index = 0; index < 17; index++) {
            RevalueRows fixture = RevalueFixture.company();
            new InventoryRevalueCalculator(fixture, Set.of(20L)).calculateBackdated(true);
            long offset = index * 10000L;
            for (String table : TABLES) {
                if ("warehouse_monthly_summary".equals(table)
                        || index > 0 && List.of("site", "warehouse").contains(table)) {
                    continue;
                }
                List<ObjectNode> copies = fixture.all(table).stream().map(row -> {
                    ObjectNode copy = row.deepCopy();
                    if (!List.of("site", "warehouse").contains(table)) {
                        for (String field : List.of("id", "item_id", "inv_header_id", "inv_transaction_id",
                                "lot_id", "item_site_id", "item_warehouse_id", "lot_transaction_id", "ref_id")) {
                            if (copy.hasNonNull(field)) {
                                copy.put(field, copy.path(field).asLong() + offset);
                            }
                        }
                        if ("inv_header".equals(table)) {
                            copy.put("code", copy.path("code").asText() + "-" + offset);
                        }
                        if (copy.hasNonNull("transaction_ids")) {
                            String originalIds = row.path("transaction_ids").asText();
                            long transactionId = Long.parseLong(originalIds.substring(1, originalIds.length() - 1));
                            copy.put("transaction_ids", "[" + (transactionId + offset) + "]");
                        }
                    }
                    return copy;
                }).toList();
                named.update("INSERT INTO " + schema + "." + table
                                + " SELECT * FROM jsonb_populate_recordset(NULL::" + schema
                                + "." + table + ",CAST(:rows AS jsonb))",
                        Map.of("rows", RevalueRows.JSON.valueToTree(copies).toString()));
            }
        }
        if (corruptLast) {
            jdbc.update("UPDATE " + schema + ".lot_history SET available=999 WHERE item_id=160020 AND id=162001");
        }
        String before = checksum(false);
        if (corruptLast) {
            assertThatThrownBy(() -> transactions.execute(status -> service.refreshProtectedSummaries(context)))
                    .isInstanceOf(RuntimeException.class);
            assertThat(count("warehouse_monthly_summary")).isZero();
        } else {
            Set<Long> protectedItems = transactions.execute(status -> service.refreshProtectedSummaries(context));
            assertThat(protectedItems).hasSize(17);
            assertThat(jdbc.queryForObject("SELECT count(DISTINCT item_id) FROM " + schema
                    + ".warehouse_monthly_summary", Long.class)).isEqualTo(17L);
        }
        assertThat(checksum(false)).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(longs = {101, 102, 105, 106})
    void summaryRefreshRecreatesCheckpointsWithPeriodSnapshotsWithoutChangingPostedMoney(long transactionId) {
        jdbc.update("UPDATE " + schema + ".inv_transaction SET pricing_method='AVERAGE_PERIOD' WHERE id=?",
                transactionId);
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
                +
                "export_amount,closing_amount,average_cost) ORDER BY month_date,site_id,warehouse_id,location_id,item_id)"
                + "::text,'[]') FROM " + schema + ".warehouse_monthly_summary", String.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR-PO", "GR-PROD"})
    void zeroExternalReceiptThenLaterCorrectionUpdatesTheSameWholeChainAndAudit(String type) {
        jdbc.update("UPDATE " + schema + ".inv_header SET trans_type=? WHERE id=1", type);
        InventoryRevalueRequest zero = RevalueFixture.request("GR-1", 101, "0");
        InventoryRevalueResult zeroPreview = transactions.execute(status -> service.revalue(context, zero));
        assertThat(zeroPreview.externalSourceReconciliations()).hasSize(1);
        assertThat(zeroPreview.externalSourceReconciliations().getFirst().status()).isEqualTo(
                "PENDING_SOURCE_RECONCILIATION");
        apply(zero, zeroPreview, "ZERO-PRICE");
        transactions.execute(status -> service.revalue(context, zero));
        assertThat(decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=102")).isZero();
        assertThat(
                decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=106")).isEqualByComparingTo(
                "500");

        InventoryRevalueRequest corrected = RevalueFixture.request("GR-1", 101, "120");
        corrected.getDocuments().getFirst().setExpectedVersion(jdbc.queryForObject(
                "SELECT version FROM " + schema + ".inv_header WHERE id=1", Long.class));
        corrected.getDocuments().getFirst().getItems().getFirst().setExpectedVersion(jdbc.queryForObject(
                "SELECT version FROM " + schema + ".inv_transaction WHERE id=101", Long.class));
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, corrected));
        apply(corrected, preview, "ACTUAL-PRICE");
        transactions.execute(status -> service.revalue(context, corrected));
        assertThat(decimal("SELECT amount FROM " + schema + ".inv_accounting WHERE id=1020")).isEqualByComparingTo(
                "2400");
        assertThat(
                decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=106")).isEqualByComparingTo(
                "1400");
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
            named.update(
                    "INSERT INTO " + schema + "." + entry.getKey() + " SELECT * FROM jsonb_populate_recordset(NULL::"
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
        assertThatThrownBy(
                () -> transactions.execute(status -> service.revalue(context, request))).hasMessageContaining("Flyway");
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
        jdbc.update("INSERT INTO " + schema +
                ".inv_transaction(id,company_id,inv_header_id,item_id,status,version,quantity,unit)"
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
        jdbc.update(
                "INSERT INTO " + schema + ".inv_header(id,company_id,code,status,version) VALUES(999,999,'GR-1',1,0)");
        jdbc.update("INSERT INTO " + schema +
                ".inv_transaction(id,company_id,inv_header_id,item_id,status,version,quantity,unit_cost,total_amount)"
                + " VALUES(99999,999,999,20,1,0,2,123,246)");
        InventoryRevalueRequest request = RevalueFixture.request("GR-1", 101, "120");
        InventoryRevalueResult preview = transactions.execute(status -> service.revalue(context, request));
        apply(request, preview, "TENANT");
        transactions.execute(status -> service.revalue(context, request));
        assertThat(
                decimal("SELECT total_amount FROM " + schema + ".inv_transaction WHERE id=99999")).isEqualByComparingTo(
                "246");
        assertThat(jdbc.queryForObject("SELECT version FROM " + schema + ".inv_transaction WHERE id=99999",
                Long.class)).isZero();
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
