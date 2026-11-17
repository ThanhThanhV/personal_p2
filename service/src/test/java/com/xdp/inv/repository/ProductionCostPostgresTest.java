package com.xdp.inv.repository;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.ProductionCostData.Change;
import com.xdp.inv.dto.ProductionCostData.Line;
import com.xdp.inv.model.ProductionCostSnapshot;
import com.xdp.inv.service.ProductionCostService;
import com.xdp.inv.service.ProductionCostServiceTest;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.header.InvHeaderWriter.Patch;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ProductionCostUpdateResult;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.dto.request.ProductionTransactionCostRequest;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;
import jakarta.persistence.EntityManager;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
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
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** SQL và transaction thật trên PostgreSQL local riêng, schema ngẫu nhiên; không đọc cấu hình DB runtime. */
@EnabledIfEnvironmentVariable(named = "PRODUCTION_COST_POSTGRES_TEST", matches = "true")
class ProductionCostPostgresTest {

    private final RequestContext context = RequestContext.builder().companyId(137L).requester("cost-it")
            .requestTime(Instant.parse("2026-10-30T03:00:00Z")).build();
    private JdbcTemplate jdbc;
    private String schema;
    private ProductionCostService service;
    private ProductionCostRepository repository;
    private TransactionTemplate transactions;
    private ValidatorFactory validators;

    @BeforeEach
    void setUp() throws Exception {
        String url = System.getenv("PRODUCTION_COST_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").endsWith("/postgres");
        Path expectedData = Path.of(System.getenv("PRODUCTION_COST_TEST_DATA_DIRECTORY")).toRealPath();
        assertThat(expectedData.getParent().getFileName().toString()).startsWith("scm-production-cost-it-");
        DriverManagerDataSource source = new DriverManagerDataSource(url,
                System.getenv("PRODUCTION_COST_TEST_DB_USER"), "");
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery("SELECT current_setting('data_directory')")) {
            assertThat(row.next()).isTrue();
            assertThat(Path.of(row.getString(1)).toRealPath()).isEqualTo(expectedData);
        }

        schema = "production_cost_" + UUID.randomUUID().toString().replace("-", "");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE SCHEMA " + schema);
        jdbc.execute(sql("""
                CREATE TABLE {{schema}}.inv_header (
                    id bigint PRIMARY KEY,company_id bigint,code text,transaction text,trans_type text,status integer,
                    canceled boolean,ref_type text,ref_code text,production_order_id bigint,production_order_code text,
                    total_amount numeric(38,6),version bigint,update_by text,modified_date timestamptz,data text);
                CREATE TABLE {{schema}}.inv_transaction (
                    id bigint PRIMARY KEY,company_id bigint,inv_header_id bigint,ref_id bigint,ref_type text,
                    prd_ord_id bigint,prd_ord_code text,quantity numeric(38,6),unit text,base_quantity numeric(38,12),
                    unit_cost numeric(38,6),total_amount numeric(38,6),version bigint,update_by text,
                    modified_date timestamptz,data text,status integer DEFAULT 1,item_id bigint DEFAULT 50);
                CREATE TABLE {{schema}}.item(id bigint,company_id bigint,code text,name text);
                CREATE TABLE {{schema}}.inv_accounting(
                    id bigint PRIMARY KEY, company_id bigint, inv_transaction_id bigint, lot_transaction_id bigint,
                    type text, ref_type text, accounting text, coa_id bigint, sob_id bigint, segment_id text,
                    amount numeric(38,6), status integer DEFAULT 1, version bigint, description text, hash text,
                    create_by text, create_date timestamptz, update_by text, modified_date timestamptz);
                INSERT INTO {{schema}}.item VALUES(50,137,'FG-01','Thành phẩm thử nghiệm'),
                    (50,999,'OTHER-TENANT','Private tenant item');
                CREATE TABLE {{schema}}.lot_transaction(id bigint,unit_cost numeric,quantity numeric);
                INSERT INTO {{schema}}.lot_transaction VALUES(800,0,6.5);
                INSERT INTO {{schema}}.inv_header
                    (id,company_id,code,transaction,trans_type,status,production_order_id,production_order_code,
                     total_amount,version,data) VALUES
                    (1,137,'GR-TEST','GR','GR-PROD',1,88,'PRO-88',42,3,'{"marker":"original"}'),
                    (2,137,'GR-SECOND','GR','GR-PROD',1,88,'PRO-88',7,4,NULL),
                    (3,999,'GR-TEST','GR','GR-PROD',1,88,'PRO-88',0,0,NULL),
                    (4,137,'GI-TEST','GI','GI-MATERIAL',1,88,'PRO-88',0,0,NULL),
                    (5,137,'GR-DRAFT','GR','GR-PROD',5,88,'PRO-88',0,0,NULL);
                INSERT INTO {{schema}}.inv_transaction
                    (id,company_id,inv_header_id,ref_id,ref_type,quantity,unit,base_quantity,unit_cost,total_amount,
                     version,data) VALUES
                    (11,137,1,99,'MRP-INV-REQ',2.5,'BOX',250,NULL,NULL,0,'{"serialPolicy":"preserve"}'),
                    (12,137,1,100,'MRP-INV-REQ',3,'BOX',300,7,21,0,NULL),
                    (21,137,2,99,'MRP-INV-REQ',4,'BOX',400,NULL,0,0,NULL),
                    (31,999,3,99,'MRP-INV-REQ',10,'BOX',1000,NULL,0,0,NULL),
                    (41,137,4,99,'MRP-INV-REQ',10,'BOX',1000,NULL,0,0,NULL),
                    (51,137,5,99,'MRP-INV-REQ',10,'BOX',1000,NULL,0,0,NULL);
                INSERT INTO {{schema}}.inv_transaction
                    (id,company_id,inv_header_id,ref_id,ref_type,quantity,unit,unit_cost,total_amount,version,status)
                    VALUES(13,137,1,99,'MRP-INV-REQ',1,'BOX',9999,9999,0,0);
                INSERT INTO {{schema}}.inv_accounting
                    (id,company_id,inv_transaction_id,type,accounting,coa_id,sob_id,segment_id,amount,version,hash)
                SELECT t.id*10+p.offset_id,t.company_id,t.id,p.type,p.account,5,7,'SEG',
                    CASE WHEN t.id=12 THEN 21 WHEN t.id=11 AND p.type='DEBIT' THEN NULL ELSE 0 END,
                    3+p.offset_id,'original-hash'
                FROM {{schema}}.inv_transaction t
                CROSS JOIN (VALUES(0,'DEBIT','155'),(1,'CREDIT','154')) p(offset_id,type,account)
                WHERE t.id IN (11,12,21,31,41,51);
                INSERT INTO {{schema}}.inv_accounting
                    (id,company_id,inv_transaction_id,type,ref_type,accounting,amount,status,version)
                VALUES(112,137,11,'DEBIT',NULL,'155',321,0,0),
                    (113,137,11,'DEBIT','COGS','632',13,1,0),
                    (114,137,11,'CREDIT','COGS','155',13,1,0);
                """));
        String migration = Files.readString(Path.of("src/main/resources/db/migration/"
                + "V20261030_02__create_production_cost_snapshot.sql"));
        jdbc.execute(migration.replace("scm_inv_service", schema));
        String accountingMigration = Files.readString(Path.of("src/main/resources/db/migration/"
                + "V20261030_03__snapshot_production_cost_accounting.sql"));
        jdbc.execute(accountingMigration.replace("scm_inv_service", schema));

        InvHeaderWriter writer = new InvHeaderWriter(source, mock(EntityManager.class),
                mock(HistoricalStockValidator.class), mock(InventoryDocumentValidator.class));
        ReflectionTestUtils.setField(writer, "schema", schema);
        repository = new ProductionCostRepository(new NamedParameterJdbcTemplate(source),
                new ObjectMapper(), source, writer);
        ReflectionTestUtils.setField(repository, "schema", schema);
        validators = Validation.buildDefaultValidatorFactory();
        ProductionCostService target = new ProductionCostService(repository, mock(RedisLockService.class),
                validators.getValidator(), mock(MdInventoryCatalog.class));
        ProxyFactory proxy = new ProxyFactory(target);
        DataSourceTransactionManager transactionManager = new DataSourceTransactionManager(source);
        transactions = new TransactionTemplate(transactionManager);
        proxy.addAdvice(new TransactionInterceptor(transactionManager,
                new AnnotationTransactionAttributeSource()));
        service = (ProductionCostService) proxy.getProxy();
    }

    @AfterEach
    void tearDown() {
        if (validators != null) {
            validators.close();
        }
        if (jdbc != null && schema != null) {
            jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"code", "id", "orderCode"})
    void selectorsSnapshotOriginalValuesAndPriceAllMatchedReceiptsWithoutTouchingOtherData(String selector) {
        ProductionCostUpdateRequest request = by(selector);

        List<ProductionCostUpdateResult> results = service.updateCosts(context, List.of(request));

        int expectedUpdates = "code".equals(selector) ? 1 : 2;
        assertThat(results).hasSize(expectedUpdates);
        assertThat(results).allSatisfy(result -> assertThat(result.getUpdatedAccountingRows()).isEqualTo(2));
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=11"))
                .isEqualByComparingTo("1997");
        assertThat(decimal("SELECT total_amount FROM {{schema}}.inv_header WHERE id=1"))
                .isEqualByComparingTo("5013.5");
        assertThat(decimal("SELECT quantity FROM {{schema}}.inv_transaction WHERE id=11"))
                .isEqualByComparingTo("2.5");
        assertThat(decimal("SELECT base_quantity FROM {{schema}}.inv_transaction WHERE id=11"))
                .isEqualByComparingTo("250");
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isEqualTo(expectedUpdates);
        assertThat(jdbc.queryForObject(sql("SELECT old_unit_cost IS NULL AND old_total_amount IS NULL "
                + "AND old_header_total_amount=42 AND transaction_snapshot->'unit_cost'='null'::jsonb "
                + "AND transaction_snapshot->'total_amount'='null'::jsonb "
                + "AND transaction_snapshot->>'data' LIKE '%serialPolicy%' "
                + "AND request_snapshot->>'prdOrdCode'='PRO-88' "
                + "AND header_snapshot->>'version'='3' AND create_by='cost-it' "
                + "FROM {{schema}}.production_cost_snapshot WHERE inv_transaction_id=11"), Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject(sql("SELECT version FROM {{schema}}.inv_header WHERE id=1"), Long.class))
                .isEqualTo(4L);
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.lot_transaction WHERE id=800")).isZero();
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_accounting "
                + "WHERE id IN (110,111) AND amount=4992.5 AND coa_id=5 AND sob_id=7 AND segment_id='SEG' "
                + "AND hash='original-hash' AND update_by='cost-it'"), Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject(sql("SELECT jsonb_array_length(accounting_snapshot)=2 "
                + "AND accounting_snapshot->0->'amount'='null'::jsonb "
                + "AND accounting_snapshot->1->>'amount'='0.000000' "
                + "AND accounting_snapshot_by='cost-it' FROM {{schema}}.production_cost_snapshot "
                + "WHERE inv_transaction_id=11"), Boolean.class)).isTrue();
        assertThat(decimal("SELECT amount FROM {{schema}}.inv_accounting WHERE id=112"))
                .isEqualByComparingTo("321");
        assertThat(decimal("SELECT amount FROM {{schema}}.inv_accounting WHERE id=113"))
                .isEqualByComparingTo("13");
        assertThat(decimal("SELECT amount FROM {{schema}}.inv_accounting WHERE id=310")).isZero();
        assertThat(decimal("SELECT total_amount FROM {{schema}}.inv_transaction WHERE id=12"))
                .isEqualByComparingTo("21");
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=13"))
                .isEqualByComparingTo("9999");
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_transaction "
                + "WHERE id IN (31,41,51) AND unit_cost IS NULL"), Integer.class)).isEqualTo(3);

        List<ProductionCostUpdateResult> retry = service.updateCosts(context, List.of(request));
        assertThat(retry).allSatisfy(result -> {
            assertThat(result.getUpdatedTransactions()).isZero();
            assertThat(result.getUnchangedTransactions()).isEqualTo(1);
            assertThat(result.getUpdatedAccountingRows()).isZero();
        });
        assertThat(jdbc.queryForObject(sql("SELECT version FROM {{schema}}.inv_header WHERE id=1"), Long.class))
                .isEqualTo(4L);
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isEqualTo(expectedUpdates);
        assertThat(jdbc.queryForObject(sql("SELECT version FROM {{schema}}.inv_accounting WHERE id=110"), Long.class))
                .isEqualTo(4L);
    }

    @Test
    void retryRepairsAccountingFromTheOldApiWithoutRewritingTheOriginalPriceSnapshotOrHeader() {
        Change legacyChange = new Change(11L, 0L, 9001L,
                new BigDecimal("1997"), new BigDecimal("4992.5"),
                ProductionCostServiceTest.cost("1997"));
        transactions.executeWithoutResult(status -> {
            repository.insertSnapshots(context, 9000L, List.of(legacyChange));
            repository.updateCosts(context, List.of(legacyChange));
            repository.updateHeaderTotals(context, List.of(new Patch(1L, 3L,
                    Map.of("total_amount", new BigDecimal("5013.5")))));
        });
        RequestContext repairContext = RequestContext.builder().companyId(137L).requester("account-repair")
                .requestTime(Instant.parse("2026-10-30T04:00:00Z")).build();

        List<ProductionCostUpdateResult> results = service.updateCosts(repairContext, List.of(by("code")));

        assertThat(results).singleElement().satisfies(result -> {
            assertThat(result.getUpdatedTransactions()).isZero();
            assertThat(result.getUnchangedTransactions()).isEqualTo(1);
            assertThat(result.getUpdatedAccountingRows()).isEqualTo(2);
        });
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(sql("SELECT batch_id=9000 AND create_by='cost-it' "
                + "AND accounting_snapshot_by='account-repair' "
                + "AND accounting_snapshot_date > create_date AND old_header_total_amount=42 "
                + "AND transaction_snapshot->'unit_cost'='null'::jsonb "
                + "FROM {{schema}}.production_cost_snapshot WHERE inv_transaction_id=11"), Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject(sql("SELECT version FROM {{schema}}.inv_transaction WHERE id=11"), Long.class))
                .isEqualTo(1L);
        assertThat(jdbc.queryForObject(sql("SELECT version FROM {{schema}}.inv_header WHERE id=1"), Long.class))
                .isEqualTo(4L);
        assertThat(service.updateCosts(repairContext, List.of(by("code"))).getFirst().getUpdatedAccountingRows())
                .isZero();
        assertThat(jdbc.queryForObject(sql("SELECT version FROM {{schema}}.inv_accounting WHERE id=110"), Long.class))
                .isEqualTo(4L);
    }

    @Test
    void accountingWriteFailureRollsBackBothSidesSnapshotsPricesAndHeader() {
        jdbc.execute(sql("""
                CREATE FUNCTION {{schema}}.reject_accounting() RETURNS trigger LANGUAGE plpgsql AS $body$
                BEGIN RAISE EXCEPTION 'forced credit write failure'; END; $body$;
                CREATE TRIGGER reject_accounting BEFORE UPDATE ON {{schema}}.inv_accounting
                    FOR EACH ROW WHEN (NEW.type='CREDIT') EXECUTE FUNCTION {{schema}}.reject_accounting();
                """));

        assertThatThrownBy(() -> service.updateCosts(context, List.of(by("id"))))
                .isInstanceOf(RuntimeException.class);

        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isZero();
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=11")).isNull();
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=21")).isNull();
        assertThat(decimal("SELECT amount FROM {{schema}}.inv_accounting WHERE id=110")).isNull();
        assertThat(decimal("SELECT amount FROM {{schema}}.inv_accounting WHERE id=111")).isZero();
        assertThat(decimal("SELECT total_amount FROM {{schema}}.inv_header WHERE id=1")).isEqualByComparingTo("42");
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "duplicate", "lot"})
    void invalidAccountingOnASelectedReceiptRejectsTheWholeBatch(String problem) {
        if ("missing".equals(problem)) {
            jdbc.update(sql("DELETE FROM {{schema}}.inv_accounting WHERE id=211"));
        } else if ("duplicate".equals(problem)) {
            jdbc.update(sql("INSERT INTO {{schema}}.inv_accounting "
                    + "(id,company_id,inv_transaction_id,type,accounting,amount,version) "
                    + "VALUES(212,137,21,'DEBIT','155',0,0)"));
        } else {
            jdbc.update(sql("UPDATE {{schema}}.inv_accounting SET lot_transaction_id=800 WHERE id=211"));
        }

        assertThatThrownBy(() -> service.updateCosts(context, List.of(by("id"))))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ProductionCostValidation.ACCOUNTING_INVALID.getCode()));

        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isZero();
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=11")).isNull();
        assertThat(decimal("SELECT amount FROM {{schema}}.inv_accounting WHERE id=110")).isNull();
    }

    @Test
    void lineOrderIdentityWorksAndCannotBeOverriddenByLegacyHeaderIdentity() {
        jdbc.update(sql("UPDATE {{schema}}.inv_transaction SET prd_ord_id=89,prd_ord_code='PRO-89' WHERE id=11"));
        ProductionCostUpdateRequest request = by("id");
        request.setProductionOrderId(89L);
        request.getTransactions().getFirst().setPrdOrdId(89L);
        request.getTransactions().getFirst().setPrdOrdCode("PRO-89");
        assertThat(service.updateCosts(context, List.of(request))).hasSize(1);
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=21")).isNull();

        ProductionCostUpdateRequest mismatched = by("code");
        assertThatThrownBy(() -> service.updateCosts(context, List.of(mismatched)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void omittedTypeResolvesStoredSourceAcrossReceiptsAndRetryPreservesSnapshots() {
        jdbc.update(sql("UPDATE {{schema}}.inv_transaction SET ref_type='STORED-SOURCE' WHERE id IN (11,21)"));
        ProductionCostUpdateRequest request = by("id");
        request.getTransactions().getFirst().setRefType(null);

        assertThat(service.updateCosts(context, List.of(request))).hasSize(2)
                .allSatisfy(result -> assertThat(result.getUpdatedTransactions()).isEqualTo(1));
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot "
                + "WHERE old_unit_cost IS NULL AND transaction_snapshot->>'ref_type'='STORED-SOURCE' "
                + "AND request_snapshot->>'refType' IS NULL"), Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_transaction "
                + "WHERE id IN (11,21) AND ref_type='STORED-SOURCE' AND unit_cost=1997"), Integer.class))
                .isEqualTo(2);
        assertThat(decimal("SELECT total_amount FROM {{schema}}.inv_header WHERE id=1"))
                .isEqualByComparingTo("5013.5");
        assertThat(decimal("SELECT total_amount FROM {{schema}}.inv_header WHERE id=2"))
                .isEqualByComparingTo("7988");

        assertThat(service.updateCosts(context, List.of(request)))
                .allSatisfy(result -> assertThat(result.getUnchangedTransactions()).isEqualTo(1));
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject(sql("SELECT version FROM {{schema}}.inv_header WHERE id=1"), Long.class))
                .isEqualTo(4L);
    }

    @Test
    void ambiguousTypeInLaterSelectorLeavesEarlierReceiptAndSnapshotsUnchanged() {
        jdbc.update(sql("""
                INSERT INTO {{schema}}.inv_transaction
                    (id,company_id,inv_header_id,ref_id,ref_type,quantity,unit,unit_cost,version)
                VALUES(22,137,2,99,'OTHER-SOURCE',1,'BOX',NULL,0)
                """));
        ProductionCostUpdateRequest first = by("code");
        ProductionCostUpdateRequest second = by("code");
        second.setInvHeaderCode("GR-SECOND");
        second.getTransactions().getFirst().setRefType(null);

        assertThatThrownBy(() -> service.updateCosts(context, List.of(first, second)))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ProductionCostValidation.REFERENCE_AMBIGUOUS.getCode()));

        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_transaction "
                + "WHERE id IN (11,21,22) AND unit_cost IS NULL AND version=0"), Integer.class)).isEqualTo(3);
        assertThat(decimal("SELECT total_amount FROM {{schema}}.inv_header WHERE id=1")).isEqualByComparingTo("42");
    }

    @Test
    void actualDatabaseFailureAtFinalHeaderWriteRollsBackSnapshotsAndAllLinePrices() {
        jdbc.execute(sql("""
                CREATE FUNCTION {{schema}}.reject_price() RETURNS trigger LANGUAGE plpgsql AS $body$
                BEGIN RAISE EXCEPTION 'forced final header failure'; END; $body$;
                CREATE TRIGGER reject_price BEFORE UPDATE ON {{schema}}.inv_header
                    FOR EACH ROW EXECUTE FUNCTION {{schema}}.reject_price();
                """));

        assertThatThrownBy(() -> service.updateCosts(context, List.of(by("id"))))
                .isInstanceOf(BusinessException.class);

        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_transaction "
                + "WHERE id IN (11,21) AND unit_cost IS NULL AND version=0"), Integer.class)).isEqualTo(2);
        assertThat(decimal("SELECT total_amount FROM {{schema}}.inv_header WHERE id=1")).isEqualByComparingTo("42");
        assertThat(jdbc.queryForObject(sql("SELECT version FROM {{schema}}.inv_header WHERE id=1"), Long.class))
                .isEqualTo(3L);
    }

    @Test
    void concurrentSamePriceRequestsUseDatabaseLocksAndProduceOneSnapshotPerLine() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<List<ProductionCostUpdateResult>> first = executor.submit(() -> {
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return service.updateCosts(context, List.of(by("id")));
            });
            Future<List<ProductionCostUpdateResult>> second = executor.submit(() -> {
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return service.updateCosts(context, List.of(by("id")));
            });
            start.countDown();
            int firstCount = first.get(20, TimeUnit.SECONDS).stream()
                    .mapToInt(ProductionCostUpdateResult::getUpdatedTransactions).sum();
            int secondCount = second.get(20, TimeUnit.SECONDS).stream()
                    .mapToInt(ProductionCostUpdateResult::getUpdatedTransactions).sum();
            assertThat(List.of(firstCount, secondCount)).containsExactlyInAnyOrder(2, 0);
            assertThat(jdbc.queryForObject(
                    sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                    .isEqualTo(2);
            assertThat(jdbc.queryForObject(sql("SELECT version FROM {{schema}}.inv_header WHERE id=1"), Long.class))
                    .isEqualTo(4L);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void missingLineInSecondSelectorLeavesAllReceiptsUnchanged() {
        ProductionCostUpdateRequest second = ProductionCostServiceTest.request("1997");
        second.setInvHeaderCode("GR-SECOND");
        second.getTransactions().getFirst().setRefId(11111L);

        assertThatThrownBy(() -> service.updateCosts(context,
                List.of(ProductionCostServiceTest.request("1997"), second))).isInstanceOf(BusinessException.class);

        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isZero();
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=11")).isNull();
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=21")).isNull();
    }

    @Test
    void itemLabelsComeFromTheSameTenantAndMissingCatalogDoesNotHideReceiptLines() {
        List<Line> lines = transactions.execute(
                status -> repository.lockLines(context, List.of(1L)));

        assertThat(lines).hasSize(2).allSatisfy(line -> {
            assertThat(line.itemCode()).isEqualTo("FG-01");
            assertThat(line.itemName()).isEqualTo("Thành phẩm thử nghiệm");
            assertThat(line.unit()).isEqualTo("BOX");
        });
        jdbc.update(sql("DELETE FROM {{schema}}.item WHERE company_id=137"));
        List<Line> legacyLines = transactions.execute(
                status -> repository.lockLines(context, List.of(1L)));
        assertThat(legacyLines).hasSize(2).allSatisfy(line -> {
            assertThat(line.itemCode()).isNull();
            assertThat(line.itemName()).isNull();
        });
        assertThat(service.updateCosts(context, List.of(by("code"))).getFirst().getUpdatedTransactions()).isEqualTo(1);
    }

    @Test
    void knownDraftReceiptReportsInvalidStateRatherThanMissingReceipt() {
        ProductionCostUpdateRequest request = by("code");
        request.setInvHeaderCode("GR-DRAFT");

        assertThatThrownBy(() -> service.updateCosts(context, List.of(request)))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ProductionCostValidation.HEADER_INVALID.getCode()));
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"empty", "legacy", "flyway"})
    void entityCreatesOrUpgradesSnapshotSchemaAndKeepsTheFlywayContract(String mode) {
        if ("empty".equals(mode)) {
            // Schema UUID đã được guard ở setUp; chỉ xóa bảng fixture trống để tái hiện tenant thiếu bảng.
            jdbc.execute(sql("DROP TABLE {{schema}}.production_cost_snapshot"));
        } else if ("legacy".equals(mode)) {
            Change oldApi = new Change(11L, 0L, 9001L,
                    new BigDecimal("1997"), new BigDecimal("4992.5"),
                    ProductionCostServiceTest.cost("1997"));
            transactions.executeWithoutResult(status -> {
                repository.insertSnapshots(context, 9000L, List.of(oldApi));
                repository.updateCosts(context, List.of(oldApi));
                repository.updateHeaderTotals(context, List.of(new Patch(1L, 3L,
                        Map.of("total_amount", new BigDecimal("5013.5")))));
            });
            jdbc.execute(sql("""
                    ALTER TABLE {{schema}}.production_cost_snapshot DROP COLUMN accounting_snapshot,
                        DROP COLUMN accounting_snapshot_by, DROP COLUMN accounting_snapshot_date;
                    DROP INDEX {{schema}}.idx_production_cost_snapshot_header;
                    DROP INDEX {{schema}}.idx_production_cost_snapshot_batch;
                    """));
        }
        // Kiểm chứng Hibernate update thực tế, không mock metadata hoặc coi annotation tồn tại là đã tạo bảng.
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.url", System.getenv("PRODUCTION_COST_TEST_DB_URL"))
                .applySetting("hibernate.connection.username", System.getenv("PRODUCTION_COST_TEST_DB_USER"))
                .applySetting("hibernate.connection.password", "")
                .applySetting("hibernate.connection.pool_size", 2)
                .applySetting("hibernate.default_schema", schema)
                .applySetting("hibernate.physical_naming_strategy", PhysicalNamingStrategySnakeCaseImpl.class)
                .applySetting("hibernate.hbm2ddl.auto", "flyway".equals(mode) ? "validate" : "update")
                .applySetting("hibernate.hbm2ddl.halt_on_error", true).build();
        try (SessionFactory factory = new MetadataSources(registry).addAnnotatedClass(ProductionCostSnapshot.class)
                .buildMetadata().buildSessionFactory()) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns "
                    + "WHERE table_schema=? AND table_name='production_cost_snapshot'", Integer.class, schema))
                    .isEqualTo(19);
            assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                    + "WHERE table_schema=? AND table_name='production_cost_snapshot' AND data_type='jsonb'",
                    String.class, schema)).containsExactlyInAnyOrder("header_snapshot", "transaction_snapshot",
                    "request_snapshot", "accounting_snapshot");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns "
                    + "WHERE table_schema=? AND table_name='production_cost_snapshot' AND data_type='numeric' "
                    + "AND numeric_precision=38 AND numeric_scale=6", Integer.class, schema)).isEqualTo(5);
            assertThat(jdbc.queryForObject("SELECT character_maximum_length FROM information_schema.columns "
                    + "WHERE table_schema=? AND table_name='production_cost_snapshot' "
                    + "AND column_name='inv_header_code'",
                    Integer.class, schema)).isEqualTo(50);
            assertThat(jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname=? "
                    + "AND tablename='production_cost_snapshot'", String.class, schema)).contains(
                    "uk_production_cost_snapshot_transaction", "idx_production_cost_snapshot_header",
                    "idx_production_cost_snapshot_batch");
            assertThat(jdbc.queryForList("SELECT c.conname FROM pg_constraint c JOIN pg_class t ON t.oid=c.conrelid "
                    + "JOIN pg_namespace n ON n.oid=t.relnamespace WHERE n.nspname=? "
                    + "AND t.relname='production_cost_snapshot'", String.class, schema)).contains(
                    "ck_production_cost_snapshot_old_cost", "ck_production_cost_snapshot_new_cost");

            ProductionCostUpdateResult result = service.updateCosts(context, List.of(by("code"))).getFirst();
            assertThat(result.getUpdatedTransactions()).isEqualTo("legacy".equals(mode) ? 0 : 1);
            assertThat(result.getUpdatedAccountingRows()).isEqualTo(2);
            Long snapshotId = jdbc.queryForObject(sql("SELECT id FROM {{schema}}.production_cost_snapshot "
                    + "WHERE inv_transaction_id=11"), Long.class);
            try (Session session = factory.openSession()) {
                ProductionCostSnapshot snapshot = session.find(ProductionCostSnapshot.class, snapshotId);
                assertThat(snapshot.getCompanyId()).isEqualTo(137L);
                assertThat(snapshot.getOldUnitCost()).isNull();
                assertThat(snapshot.getOldHeaderTotalAmount()).isEqualByComparingTo("42");
                assertThat(snapshot.getUnitCost()).isEqualByComparingTo("1997");
                assertThat(snapshot.getRequestSnapshot()).containsEntry("refType", "MRP-INV-REQ");
                assertThat(snapshot.getTransactionSnapshot()).containsEntry("unit_cost", null);
                assertThat(snapshot.getAccountingSnapshot()).hasSize(2);
                assertThat(snapshot.getAccountingSnapshotBy()).isEqualTo("cost-it");
                assertThat(snapshot.getCreateDate()).isEqualTo(context.getRequestTime());
            }
            assertThatThrownBy(() -> jdbc.update(sql("""
                    INSERT INTO {{schema}}.production_cost_snapshot
                        (id,batch_id,company_id,inv_header_id,inv_header_code,inv_transaction_id,
                         unit_cost,total_amount,header_snapshot,transaction_snapshot,request_snapshot,
                         create_by,create_date)
                    VALUES(9002,9000,137,1,'GR-TEST',11,1997,4992.5,'{}','{}','{}','test',NOW())
                    """))).isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"lines", "accounting"})
    void batchValidationListsBothBadReceiptsWithoutSavingAnyPartOfTheBatch(String phase) {
        if ("lines".equals(phase)) {
            jdbc.update(sql("UPDATE {{schema}}.inv_transaction SET quantity=0 WHERE id IN (11,21)"));
        } else {
            jdbc.update(sql("DELETE FROM {{schema}}.inv_accounting WHERE id IN (111,211)"));
        }

        assertThatThrownBy(() -> service.updateCosts(context, List.of(by("id"))))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(ProductionCostValidation.BATCH_INVALID.getCode());
                    String details = (String) failure.getArgs()[0];
                    assertThat(details.lines().toList()).hasSize(2).allSatisfy(line ->
                            assertThat(line).startsWith("- ").contains("FG-01"));
                    assertThat(details).contains("GR-TEST", "GR-SECOND").doesNotContain("\n\n");
                });

        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"),
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_transaction "
                + "WHERE id IN (11,21) AND unit_cost IS NULL AND version=0"), Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_accounting "
                + "WHERE id IN (110,210) AND (amount IS NULL OR amount=0) AND version=3"), Integer.class)).isEqualTo(2);
        assertThat(decimal("SELECT total_amount FROM {{schema}}.inv_header WHERE id=1"))
                .isEqualByComparingTo("42");
        assertThat(decimal("SELECT total_amount FROM {{schema}}.inv_header WHERE id=2"))
                .isEqualByComparingTo("7");
    }

    @Test
    void originalBetaPayloadPricesTheLegacyAndTypedReceiptsWithTheirAccountingAndPreservesSourceMetadata()
            throws Exception {
        // Tái hiện hai dòng beta bằng fixture riêng: dòng đầu thiếu ref_type/LSX dòng, LSX còn ở header.
        // Không đọc hoặc ghi dữ liệu beta từ test này; mọi bảng nằm trong schema UUID của PostgreSQL test.
        jdbc.execute(sql("""
                UPDATE {{schema}}.inv_header SET company_id=665005190681088 WHERE company_id=137;
                UPDATE {{schema}}.inv_transaction SET company_id=665005190681088 WHERE company_id=137;
                UPDATE {{schema}}.inv_accounting SET company_id=665005190681088 WHERE company_id=137;
                UPDATE {{schema}}.item SET company_id=665005190681088 WHERE company_id=137;
                UPDATE {{schema}}.inv_header SET code='GR-PROD_20261027_00001',
                    production_order_id=698621846807808,production_order_code='PRD-2026-10-000002' WHERE id=1;
                UPDATE {{schema}}.inv_header SET code='GR-PROD_20261028_00004',
                    production_order_id=698706545669632,production_order_code='PRD-ORD-2026-10-000003' WHERE id=2;
                UPDATE {{schema}}.inv_transaction SET ref_id=698697862964736,ref_type=NULL,
                    prd_ord_id=NULL,prd_ord_code=NULL,quantity=100,total_amount=0 WHERE id=11;
                UPDATE {{schema}}.inv_transaction SET ref_id=699042365629952,ref_type='MRP-INV-REQ',
                    prd_ord_id=698706545669632,prd_ord_code='PRD-ORD-2026-10-000003',quantity=198.03 WHERE id=21;
                UPDATE {{schema}}.inv_transaction SET status=0 WHERE id=12;
                """));
        RequestContext betaFixture = RequestContext.builder().companyId(665005190681088L).requester("legacy-test")
                .requestTime(Instant.parse("2026-10-30T04:00:00Z")).build();
        List<ProductionCostUpdateRequest> requests = new ObjectMapper().readValue("""
                [{"invHeaderCode":"GR-PROD_20261027_00001","transactions":[{"unitCost":3119.6742,
                  "refId":698697862964736,"refType":"MRP-INV-REQ","prdOrdCode":"PRD-2026-10-000002",
                  "prdOrdId":698621846807808}]},
                 {"invHeaderCode":"GR-PROD_20261028_00004","transactions":[{"unitCost":3119.6742,
                  "refId":699042365629952,"refType":"MRP-INV-REQ","prdOrdCode":"PRD-ORD-2026-10-000003",
                  "prdOrdId":698706545669632}]}]
                """, new TypeReference<>() {
                });

        List<ProductionCostUpdateResult> results = service.updateCosts(betaFixture, requests);

        assertThat(results).hasSize(2).allSatisfy(receipt -> {
            assertThat(receipt.getUpdatedTransactions()).isEqualTo(1);
            assertThat(receipt.getUpdatedAccountingRows()).isEqualTo(2);
        });
        assertThat(results.getFirst().getTotalAmount()).isEqualByComparingTo("311967.420000");
        assertThat(results.getLast().getTotalAmount()).isEqualByComparingTo("617789.081826");
        assertThat(jdbc.queryForObject(sql("SELECT ref_type IS NULL AND prd_ord_id IS NULL AND prd_ord_code IS NULL "
                + "FROM {{schema}}.inv_transaction WHERE id=11"), Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject(sql("SELECT transaction_snapshot->'ref_type'='null'::jsonb "
                + "AND request_snapshot->>'refType'='MRP-INV-REQ' AND jsonb_array_length(accounting_snapshot)=2 "
                + "FROM {{schema}}.production_cost_snapshot WHERE inv_transaction_id=11"), Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_accounting "
                + "WHERE id IN (110,111) AND amount=311967.42"), Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_accounting "
                + "WHERE id IN (210,211) AND amount=617789.081826"), Integer.class)).isEqualTo(2);
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=31")).isNull();

        assertThat(service.updateCosts(betaFixture, requests)).allSatisfy(receipt -> {
            assertThat(receipt.getUpdatedTransactions()).isZero();
            assertThat(receipt.getUnchangedTransactions()).isEqualTo(1);
            assertThat(receipt.getUpdatedAccountingRows()).isZero();
        });
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject(sql("SELECT version FROM {{schema}}.inv_transaction WHERE id=11"), Long.class))
                .isEqualTo(1L);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void headerReferenceIsOnlyUsedForMatchingAndNeverWrittenIntoTheSourceLine(String storedType) {
        jdbc.update(sql("UPDATE {{schema}}.inv_header SET ref_type='MRP-INV-REQ' WHERE id=1"));
        jdbc.update(sql("UPDATE {{schema}}.inv_transaction SET ref_type=?,prd_ord_id=NULL,prd_ord_code=NULL "
                + "WHERE id=11"), storedType);
        ProductionCostUpdateRequest request = by("code");
        request.getTransactions().getFirst().setPrdOrdId(null);
        request.getTransactions().getFirst().setPrdOrdCode(null);

        List<ProductionCostUpdateResult> result = service.updateCosts(context, List.of(request));

        assertThat(result).singleElement().satisfies(receipt -> {
            assertThat(receipt.getUpdatedTransactions()).isEqualTo(1);
            assertThat(receipt.getUpdatedAccountingRows()).isEqualTo(2);
            assertThat(receipt.getTotalAmount()).isEqualByComparingTo("5013.5");
        });
        assertThat(jdbc.queryForObject(sql("SELECT ref_type FROM {{schema}}.inv_transaction WHERE id=11"),
                String.class)).isEqualTo(storedType);
        assertThat(jdbc.queryForObject(sql("SELECT header_snapshot->>'ref_type' "
                + "FROM {{schema}}.production_cost_snapshot WHERE inv_transaction_id=11"), String.class))
                .isEqualTo("MRP-INV-REQ");
        assertThat(jdbc.queryForObject(sql("SELECT transaction_snapshot->>'ref_type' "
                + "FROM {{schema}}.production_cost_snapshot WHERE inv_transaction_id=11"), String.class))
                .isEqualTo(storedType);
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_accounting "
                + "WHERE id IN (110,111) AND amount=4992.5"), Integer.class)).isEqualTo(2);
    }

    @Test
    void conflictingHeaderReferenceIsNotIgnoredWhenLineHasNoReferenceType() {
        jdbc.update(sql("UPDATE {{schema}}.inv_header SET ref_type='OTHER-SOURCE' WHERE id=1"));
        jdbc.update(sql("UPDATE {{schema}}.inv_transaction SET ref_type=NULL WHERE id=11"));

        assertThatThrownBy(() -> service.updateCosts(context, List.of(by("code"))))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ProductionCostValidation.LINE_NOT_FOUND.getCode()));

        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=11")).isNull();
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isZero();
    }

    @ParameterizedTest(name = "selector={0}, fields={1}")
    @MethodSource("payloadCombinations")
    void fullAndPartialPayloadsFindTheSameSourcesAndUpdateOnlyTheirPricesAndAccounting(
            String selector, String shape) {
        ProductionCostUpdateRequest request = by("all".equals(selector) ? "code" : selector);
        if ("all".equals(selector)) {
            request.setProductionOrderId(88L);
            request.setProductionOrderCode("PRO-88");
        }
        ProductionTransactionCostRequest cost = request.getTransactions().getFirst();
        if (!"full".equals(shape) && !"noLineOrder".equals(shape)) {
            cost.setRefType(null);
        }
        if ("noLineOrder".equals(shape) || "minimal".equals(shape) || "orderCodeOnly".equals(shape)) {
            cost.setPrdOrdId(null);
        }
        if ("noLineOrder".equals(shape) || "minimal".equals(shape) || "orderIdOnly".equals(shape)) {
            cost.setPrdOrdCode(null);
        }

        List<ProductionCostUpdateResult> result = service.updateCosts(context, List.of(request));

        int receipts = "code".equals(selector) || "all".equals(selector) ? 1 : 2;
        assertThat(result).hasSize(receipts).allSatisfy(receipt -> {
            assertThat(receipt.getUpdatedTransactions()).isEqualTo(1);
            assertThat(receipt.getUpdatedAccountingRows()).isEqualTo(2);
        });
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=11"))
                .isEqualByComparingTo("1997");
        assertThat(decimal("SELECT total_amount FROM {{schema}}.inv_header WHERE id=1"))
                .isEqualByComparingTo("5013.5");
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot "
                + "WHERE accounting_snapshot IS NOT NULL"), Integer.class)).isEqualTo(receipts);
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_accounting "
                + "WHERE id IN (110,111) AND amount=4992.5"), Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.inv_transaction "
                + "WHERE id IN (31,41,51) AND unit_cost IS NULL"), Integer.class)).isEqualTo(3);
        if (receipts == 1) {
            assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=21")).isNull();
            assertThat(decimal("SELECT amount FROM {{schema}}.inv_accounting WHERE id=210")).isZero();
        } else {
            assertThat(decimal("SELECT amount FROM {{schema}}.inv_accounting WHERE id=210"))
                    .isEqualByComparingTo("7988");
        }
    }

    private static Stream<Arguments> payloadCombinations() {
        return Stream.of("code", "id", "orderCode", "all").flatMap(selector -> Stream.of(
                        "full", "noRefType", "noLineOrder", "orderIdOnly", "orderCodeOnly", "minimal")
                .map(shape -> Arguments.of(selector, shape)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"refId", "refType", "prdOrdId", "prdOrdCode", "productionOrderId", "productionOrderCode"})
    void suppliedWrongFieldsAreNeverDiscardedToForceAMatch(String field) {
        ProductionCostUpdateRequest request = by("code");
        ProductionTransactionCostRequest cost = request.getTransactions().getFirst();
        cost.setRefType(null);
        ProductionCostValidation expected = ProductionCostValidation.LINE_NOT_FOUND;
        switch (field) {
            case "refId" -> cost.setRefId(777L);
            case "refType" -> cost.setRefType("WRONG-TYPE");
            case "prdOrdId" -> cost.setPrdOrdId(777L);
            case "prdOrdCode" -> cost.setPrdOrdCode("WRONG-ORDER");
            case "productionOrderId" -> {
                request.setProductionOrderId(777L);
                expected = ProductionCostValidation.HEADER_NOT_FOUND;
            }
            case "productionOrderCode" -> {
                request.setProductionOrderCode("WRONG-ORDER");
                expected = ProductionCostValidation.HEADER_NOT_FOUND;
            }
            default -> throw new IllegalArgumentException(field);
        }
        ProductionCostValidation failureCode = expected;

        assertThatThrownBy(() -> service.updateCosts(context, List.of(request)))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(failureCode.getCode()));

        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isZero();
        assertThat(decimal("SELECT unit_cost FROM {{schema}}.inv_transaction WHERE id=11")).isNull();
        assertThat(decimal("SELECT amount FROM {{schema}}.inv_accounting WHERE id=110")).isNull();
    }

    private ProductionCostUpdateRequest by(String selector) {
        ProductionCostUpdateRequest request = ProductionCostServiceTest.request("1997");
        if (!"code".equals(selector)) {
            request.setInvHeaderCode(null);
            if ("id".equals(selector)) {
                request.setProductionOrderId(88L);
            } else {
                request.setProductionOrderCode("PRO-88");
            }
        }
        return request;
    }

    private BigDecimal decimal(String query) {
        return jdbc.queryForObject(sql(query), BigDecimal.class);
    }

    private String sql(String query) {
        return query.replace("{{schema}}", schema);
    }
}
