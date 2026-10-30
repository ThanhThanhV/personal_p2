package com.xdp.inv.production.cost;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ProductionCostUpdateResult;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;
import jakarta.persistence.EntityManager;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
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
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
                """));
        String migration = Files.readString(Path.of("src/main/resources/db/migration/"
                + "V20261030_02__create_production_cost_snapshot.sql"));
        jdbc.execute(migration.replace("scm_inv_service", schema));

        InvHeaderWriter writer = new InvHeaderWriter(source, mock(EntityManager.class),
                mock(HistoricalStockValidator.class));
        ReflectionTestUtils.setField(writer, "schema", schema);
        repository = new ProductionCostRepository(new NamedParameterJdbcTemplate(source),
                new ObjectMapper(), source, writer);
        ReflectionTestUtils.setField(repository, "schema", schema);
        validators = Validation.buildDefaultValidatorFactory();
        ProductionCostService target = new ProductionCostService(repository, mock(RedisLockService.class),
                validators.getValidator());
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
        });
        assertThat(jdbc.queryForObject(sql("SELECT version FROM {{schema}}.inv_header WHERE id=1"), Long.class))
                .isEqualTo(4L);
        assertThat(jdbc.queryForObject(sql("SELECT COUNT(*) FROM {{schema}}.production_cost_snapshot"), Integer.class))
                .isEqualTo(expectedUpdates);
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
        List<ProductionCostRepository.Line> lines = transactions.execute(
                status -> repository.lockLines(context, List.of(1L)));

        assertThat(lines).hasSize(2).allSatisfy(line -> {
            assertThat(line.itemCode()).isEqualTo("FG-01");
            assertThat(line.itemName()).isEqualTo("Thành phẩm thử nghiệm");
            assertThat(line.unit()).isEqualTo("BOX");
        });
        jdbc.update(sql("DELETE FROM {{schema}}.item WHERE company_id=137"));
        List<ProductionCostRepository.Line> legacyLines = transactions.execute(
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
