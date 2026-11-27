package com.xdp.inv.migrate.service.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.dto.projection.InventoryDocumentViolation;
import com.xdp.inv.repository.ConfigRepo;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.inv.service.stock.StockCatalogTestFixture;
import java.util.Set;
import java.util.LinkedHashSet;
import static org.mockito.ArgumentMatchers.anySet;
import com.xdp.inv.service.stock.InventoryDocumentValidator.Document;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.xdp.inv.migrate.service.inventory.InventoryDocumentPostgresTest.runFixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;

/** SQL/DDL thật trên PostgreSQL test loopback có guard database/data_directory, không dùng H2/DB công ty. */
@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class InventoryDocumentGuardPostgresTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "inventory-document-guard-test");
    private static final Path MIGRATION = Path.of("src/main/resources/db/migration/"
            + "V20261031_01__enforce_item_site_pricing_scope.sql");

    @ParameterizedTest
    @CsvSource({"NULL,NULL", "70,70", "NULL,0"})
    void rejectsDuplicateItemStorageEvenWhenLotsOrUnitsDiffer(String firstLocation, String secondLocation)
            throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            line(sql, 101, 1, 30, 40, firstLocation, "2");
            line(sql, 102, 1, 30, 40, secondLocation, "3");
            sql.execute("UPDATE fixture.inv_transaction SET unit='BOX',lot_id=999 WHERE id=102");
            assertCode(() -> validator(jdbc, true).validate(CONTEXT, request(1, "GR", false)),
                    ValidationCode.inv_header_duplicate_item_storage);
        });
    }

    @ParameterizedTest
    @CsvSource({"30,40,NULL,30,40,70", "30,40,70,30,40,71", "30,40,NULL,30,41,NULL",
            "30,40,NULL,31,40,NULL"})
    void warehouseAndLocationLevelsAndDifferentBucketsAreIndependent(long firstSite, long firstWarehouse,
            String firstLocation, long secondSite, long secondWarehouse, String secondLocation) throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            line(sql, 101, 1, firstSite, firstWarehouse, firstLocation, "2");
            line(sql, 102, 1, secondSite, secondWarehouse, secondLocation, "3");
            assertThatCode(() -> validator(jdbc, true).validate(CONTEXT, request(1, "GR", false)))
                    .doesNotThrowAnyException();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"GI", "ADJ-OUT", "TRANSFER"})
    void rejectsInsufficientItemSiteAlthoughWarehouseAndLotsHaveEnough(String transaction) throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            stock(sql, 0, "4");
            line(sql, 101, 1, 30, 40, "NULL", "3");
            line(sql, 102, 1, 31, 41, "NULL", "3");
            sql.execute("INSERT INTO fixture.item_warehouse(id,company_id,item_id,available,on_hand)"
                    + " VALUES(600,137,20,99,99)");
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,available) VALUES(700,137,20,99)");
            assertCode(() -> validator(jdbc, true).validate(CONTEXT, request(1, transaction, true)),
                    ValidationCode.item_site_stock_insufficient);
        });
    }

    @Test
    void siteLevelDoesNotBorrowAnotherSiteAndMissingItemSiteDoesNotCreateStock() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            stock(sql, 31, "99");
            line(sql, 101, 1, 30, 40, "NULL", "1");
            assertCode(() -> validator(jdbc, false).validate(CONTEXT, request(1, "GI", true)),
                    ValidationCode.item_site_stock_insufficient);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void consumptionRejectsMissingItemAndItemBelongingOnlyToAnotherCompany(boolean otherCompany) throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            stock(sql, 0, "100");
            line(sql, 101, 1, 30, 40, "NULL", "10");
            sql.execute("DELETE FROM fixture.item WHERE id=20");
            if (otherCompany) {
                sql.execute("INSERT INTO fixture.item(id,company_id,code,unit) VALUES(20,138,'OTHER','EA')");
            }

            // Dòng hàng không được biến mất khỏi nhu cầu chỉ vì JOIN không tìm được master đúng tenant.
            assertCode(() -> validator(jdbc, true).validate(CONTEXT, request(1, "GI", true)),
                    ValidationCode.item_site_stock_source_invalid);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void realJpaRepositorySeesUncommittedJdbcDetailsAndRollsBackTheWholeTransaction(boolean duplicate)
            throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            stock(sql, 0, "5");
            line(sql, 101, 1, 30, 40, "NULL", "3");
            String schema = schema(jdbc);
            DataSource source = jdbc.getJdbcTemplate().getDataSource();
            LocalContainerEntityManagerFactoryBean factoryBean = new LocalContainerEntityManagerFactoryBean();
            factoryBean.setDataSource(source);
            factoryBean.setPackagesToScan("com.xdp.inv");
            factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factoryBean.setJpaPropertyMap(Map.of(
                    "hibernate.default_schema", schema,
                    "hibernate.hbm2ddl.auto", "none",
                    "hibernate.physical_naming_strategy", CamelCaseToUnderscoresNamingStrategy.class.getName()));
            factoryBean.afterPropertiesSet();
            try {
                EntityManagerFactory factory = factoryBean.getObject();
                JpaTransactionManager manager = new JpaTransactionManager(factory);
                manager.setDataSource(source);
                TransactionTemplate transaction = new TransactionTemplate(manager);
                EntityManager entityManager = SharedEntityManagerCreator.createSharedEntityManager(factory);
                InvTransactionRepo repository = new JpaRepositoryFactory(entityManager)
                        .getRepository(InvTransactionRepo.class);
                ConfigService config = mock(ConfigService.class);
                when(config.isCompany(CONTEXT)).thenReturn(true);
                InventoryDocumentValidator validator = new InventoryDocumentValidator(config, repository,
                        new ObjectMapper(), StockCatalogTestFixture.catalog(jdbc, schema(jdbc)));

                // Dòng 102 mới ghi bằng JDBC chưa commit phải được query JPA nhìn thấy ngay trong cùng transaction.
                // Với kho khác, kiểm tổng tồn; với kho trùng, kiểm trùng với dòng 101 đã có trong DB.
                assertCode(() -> transaction.executeWithoutResult(status -> {
                    jdbc.update("INSERT INTO scm_inv_service.inv_transaction(id,company_id,inv_header_id,item_id,"
                                    + "site_id,warehouse_id,unit,quantity) VALUES(102,137,1,20,30,:warehouse,'EA',3)",
                            Map.of("warehouse", duplicate ? 40L : 41L));
                    validator.validate(CONTEXT, request(1, "GI", true));
                }), duplicate ? ValidationCode.inv_header_duplicate_item_storage
                        : ValidationCode.item_site_stock_insufficient);

                // BusinessException phải rollback dòng mới, giữ nguyên dòng cũ, không để commit một phần.
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inv_transaction",
                        Map.of(), Long.class)).isEqualTo(1L);
                assertThat(jdbc.queryForObject("SELECT id FROM scm_inv_service.inv_transaction",
                        Map.of(), Long.class)).isEqualTo(101L);
            } finally {
                factoryBean.destroy();
            }
        });
    }

    @Test
    void sumsImportHeadersWithoutCountingAnotherTenantOrSplitLotAllocationsTwice() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            stock(sql, 0, "5");
            line(sql, 101, 1, 30, 40, "NULL", "3");
            line(sql, 102, 2, 30, 40, "NULL", "3");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,"
                    + "site_id,warehouse_id,unit,quantity) VALUES(201,137,1,101,20,30,40,'EA',1),"
                    + "(202,137,1,101,20,30,40,'EA',2)");
            sql.execute("INSERT INTO fixture.item_site(id,company_id,item_id,site_id,unit,available)"
                    + " VALUES(999,138,20,0,'EA',99)");
            InventoryDocumentValidator validator = validator(jdbc, true);
            assertThatCode(() -> validator.validate(CONTEXT, request(1, "GI", true))).doesNotThrowAnyException();
            assertCode(() -> validator.validate(CONTEXT,
                    List.of(request(1, "GI", true), request(2, "GI", true))),
                    ValidationCode.item_site_stock_insufficient);
        });
    }

    @Test
    void usesStoredBaseQuantityAndDoesNotSubtractApprovedQuantityTwice() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            stock(sql, 0, "2");
            line(sql, 101, 1, 30, 40, "NULL", "1");
            sql.execute("UPDATE fixture.inv_transaction SET unit='BOX',base_unit='EA',base_quantity=10 WHERE id=101");
            InventoryDocumentValidator validator = validator(jdbc, true);
            assertCode(() -> validator.validate(CONTEXT, request(1, "GI", true)),
                    ValidationCode.item_site_stock_insufficient);
            assertThatCode(() -> validator.validate(CONTEXT, request(1, "GI", false))).doesNotThrowAnyException();
        });
    }

    @Test
    void priceRepostDoesNotConsumeStockAgainButStillRejectsDuplicateItemStorage() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            stock(sql, 0, "0");
            line(sql, 101, 1, 30, 40, "NULL", "10");
            InvHeader header = InvHeader.builder().id(1L).companyId(137L).code("REPOST-1").transaction("GI")
                    .refType("DOCUMENT-REPOST").status(5).build();
            InventoryDocumentValidator validator = validator(jdbc, true);
            assertThatCode(() -> validator.validate(CONTEXT, Document.of(header))).doesNotThrowAnyException();
            line(sql, 102, 1, 30, 40, "NULL", "1");
            assertCode(() -> validator.validate(CONTEXT, Document.of(header)),
                    ValidationCode.inv_header_duplicate_item_storage);
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {5, 2, 1})
    void cancellationPreservesLegacyDuplicateLinesAtCreateSubmitAndApproval(int status) throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            stock(sql, 0, "0");
            line(sql, 101, 1, 30, 40, "NULL", "10");
            line(sql, 102, 1, 30, 40, "0", "20");
            InvHeader header = InvHeader.builder().id(1L).companyId(137L).code("CANCEL-1").transaction("GR")
                    .refType("DOCUMENT-CANCEL").status(status).build();
            InventoryDocumentValidator validator = validator(jdbc, true);
            assertThatCode(() -> validator.validate(CONTEXT, Document.of(header))).doesNotThrowAnyException();
            // Phiếu nhập thông thường vẫn chặn đúng bucket NULL/0 trùng; không gộp hoặc bỏ dòng nguồn.
            header.setRefType(null);
            assertCode(() -> validator.validate(CONTEXT, Document.of(header)),
                    ValidationCode.inv_header_duplicate_item_storage);
            assertThat(jdbc.queryForObject("SELECT SUM(quantity) FROM scm_inv_service.inv_transaction",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("30");
        });
    }

    @ParameterizedTest
    @CsvSource({"10,0,false", "10,-1,false", "NULL,10,false", "0,10,false", "0,0,true"})
    void invalidStoredSnapshotCannotHidePositiveDemandButZeroQuantityCostAdjustmentStillWorks(
            String quantity, String baseQuantity, boolean valid) throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            stock(sql, 0, "0");
            line(sql, 101, 1, 30, 40, "NULL", quantity);
            sql.execute("UPDATE fixture.inv_transaction SET base_unit='EA',base_quantity=" + baseQuantity);
            InventoryDocumentValidator validator = validator(jdbc, true);
            if (valid) {
                assertThatCode(() -> validator.validate(CONTEXT, request(1, "ADJ-OUT", true)))
                        .doesNotThrowAnyException();
            } else {
                assertCode(() -> validator.validate(CONTEXT, request(1, "ADJ-OUT", true)),
                        ValidationCode.item_site_stock_source_invalid);
            }
        });
    }

    @Test
    void lotOnlyAdjustmentIsCheckedAndTransferTargetDoesNotConsumeSourceStock() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            stock(sql, 0, "3");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "unit,quantity,ref_type) VALUES(201,137,1,20,30,40,'EA',3,'SOURCE'),"
                    + "(202,137,1,20,31,41,'EA',3,'TARGET')");
            InventoryDocumentValidator validator = validator(jdbc, true);
            assertThatCode(() -> validator.validate(CONTEXT, request(1, "TRANSFER", true))).doesNotThrowAnyException();
            sql.execute("DELETE FROM fixture.lot_transaction WHERE ref_type='TARGET'");
            sql.execute("UPDATE fixture.lot_transaction SET quantity=4");
            assertCode(() -> validator.validate(CONTEXT, request(1, "ADJ-OUT", true)),
                    ValidationCode.item_site_stock_insufficient);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void nativeScopeQueryIncludesInactiveRowsAndUnrelatedItems(boolean company) throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            sql.execute("INSERT INTO fixture.item_site(id,company_id,item_id,site_id,status,type) VALUES(800,137,21,"
                    + (company ? 30 : 0) + ",0,'OLD')");
            String query = ConfigRepo.class.getMethod("hasIncompatibleItemSiteScope", Long.class, boolean.class)
                    .getAnnotation(Query.class).value().replace("{h-schema}", "scm_inv_service.");
            assertThat(jdbc.queryForObject(query, Map.of("companyId", 137L, "company", company), Boolean.class))
                    .isTrue();
            assertThat(jdbc.queryForObject(query, Map.of("companyId", 138L, "company", company), Boolean.class))
                    .isFalse();
        });
    }

    @Test
    void auditDuplicateQueryChecksTheWholeSavedAuditAndKeepsTenantAndAuditBoundaries() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            sql.execute("CREATE TABLE fixture.inv_audit(id bigint,company_id bigint,code text)");
            sql.execute("CREATE TABLE fixture.inv_audit_detail(id bigint,company_id bigint,audit_id bigint,"
                    + "item_id bigint,lot_id bigint)");
            sql.execute("INSERT INTO fixture.inv_audit VALUES(10,137,'AUDIT-10'),(11,137,'AUDIT-11'),"
                    + "(10,138,'OTHER-TENANT')");
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,location_id,code)"
                    + " VALUES(500,137,20,30,40,70,'LOT-1'),(501,137,20,30,40,70,'LOT-2')");
            sql.execute("INSERT INTO fixture.inv_audit_detail VALUES(1,137,10,20,500),(2,137,10,20,501),"
                    + "(3,137,11,20,500),(4,138,10,20,500)");
            String query = InvAuditDetailRepo.class.getMethod("findDuplicateItemStorage", Long.class, Collection.class)
                    .getAnnotation(Query.class).value().replace("{h-schema}", "scm_inv_service.");
            assertThat(jdbc.queryForList(query, Map.of("companyId", 137L, "auditIds", List.of(10L))))
                    .singleElement().satisfies(row -> assertThat(row)
                            .containsEntry("auditCode", "AUDIT-10").containsEntry("lotCode", "LOT-1"));
            assertThat(jdbc.queryForList(query, Map.of("companyId", 137L, "auditIds", List.of(11L)))).isEmpty();
            assertThat(jdbc.queryForList(query, Map.of("companyId", 138L, "auditIds", List.of(10L)))).isEmpty();
            sql.execute("UPDATE fixture.lot_master SET location_id=71 WHERE id=501");
            assertThat(jdbc.queryForList(query, Map.of("companyId", 137L, "auditIds", List.of(10L)))).isEmpty();
        });
    }

    @Test
    void exclusionAllowsManySitesAndStatesButRejectsMixedLevelsEvenForDifferentItems() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            migrate(jdbc);
            sql.execute("INSERT INTO fixture.item_site(id,company_id,item_id,site_id,status,type)"
                    + " VALUES(800,137,20,30,0,'OLD'),(801,137,20,31,5,'NEW'),(802,138,20,0,1,'OTHER')");
            assertThatThrownBy(() -> jdbc.update("INSERT INTO scm_inv_service.item_site"
                    + "(id,company_id,item_id,site_id) VALUES(803,137,21,0)", Map.of()))
                    .hasRootCauseInstanceOf(SQLException.class);
            assertThatThrownBy(() -> jdbc.update(
                    "UPDATE scm_inv_service.item_site SET site_id=0 WHERE id=800", Map.of()))
                    .hasRootCauseInstanceOf(SQLException.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.item_site", Map.of(), Integer.class))
                    .isEqualTo(3);
        });
    }

    @Test
    void migrationStopsForLegacyMixedDataWithoutChangingIt() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            sql.execute("INSERT INTO fixture.item_site(id,company_id,item_id,site_id)"
                    + " VALUES(800,137,20,0),(801,137,20,30)");
            assertThatThrownBy(() -> migrate(jdbc)).hasMessageContaining("COMPANY").hasMessageContaining("SITE");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.item_site", Map.of(), Integer.class))
                    .isEqualTo(2);
        });
    }

    @Test
    void concurrentOppositeLevelsCannotBothCommit() throws Exception {
        runFixture((sql, jdbc, ignored) -> {
            migrate(jdbc);
            String schema = schema(jdbc);
            DataSource source = jdbc.getJdbcTemplate().getDataSource();
            try (Connection first = source.getConnection(); Connection second = source.getConnection();
                 ExecutorService executor = Executors.newSingleThreadExecutor()) {
                first.setAutoCommit(false);
                second.setAutoCommit(false);
                first.createStatement().execute("INSERT INTO " + schema
                        + ".item_site(id,company_id,item_id,site_id) VALUES(800,137,20,0)");
                CountDownLatch attempted = new CountDownLatch(1);
                Future<String> competing = executor.submit(() -> {
                    try (Statement statement = second.createStatement()) {
                        statement.execute("SET LOCAL statement_timeout='5s'");
                        attempted.countDown();
                        statement.execute("INSERT INTO " + schema
                                + ".item_site(id,company_id,item_id,site_id) VALUES(801,137,21,30)");
                        second.commit();
                        return "COMMITTED";
                    } catch (SQLException failure) {
                        second.rollback();
                        return failure.getSQLState();
                    }
                });
                assertThat(attempted.await(5, TimeUnit.SECONDS)).isTrue();
                first.commit();
                assertThat(competing.get(10, TimeUnit.SECONDS)).isEqualTo("23P01");
            }
        });
    }

    private static void migrate(NamedParameterJdbcTemplate jdbc) throws Exception {
        jdbc.getJdbcTemplate().execute(Files.readString(MIGRATION).replace("scm_inv_service", schema(jdbc)));
    }

    private static InventoryDocumentValidator validator(NamedParameterJdbcTemplate jdbc, boolean company) {
        ConfigService config = mock(ConfigService.class);
        when(config.isCompany(CONTEXT)).thenReturn(company);
        InvTransactionRepo repo = mock(InvTransactionRepo.class);
        // Chạy đúng @Query production trên PostgreSQL fixture; chỉ thay cơ chế bootstrap repository.
        // SQL/nhóm lỗi/quy đổi/tồn/tenant đều thực thi thật, không mock kết quả kiểm chứng từ.
        when(repo.findInventoryDocumentViolation(anyLong(), anyBoolean(), anyString(), anyString())).thenAnswer(call -> {
            String query = InvTransactionRepo.class.getMethod("findInventoryDocumentViolation",
                    Long.class, boolean.class, String.class, String.class).getAnnotation(Query.class).value()
                    .replace("{h-schema}", schema(jdbc) + ".");
            List<Map<String, Object>> errors = jdbc.queryForList(query,
                    Map.of("companyId", call.getArgument(0), "company", call.getArgument(1),
                            "documents", call.getArgument(2), "catalog", call.getArgument(3)));
            return errors.isEmpty() ? Optional.empty() : Optional.of(new SpelAwareProxyProjectionFactory()
                    .createProjection(InventoryDocumentViolation.class, errors.getFirst()));
        });
        when(repo.findInventoryDocumentItemIds(anyLong(), anySet())).thenAnswer(call ->
                new LinkedHashSet<>(jdbc.queryForList(InvTransactionRepo.class.getMethod(
                                "findInventoryDocumentItemIds", Long.class, Set.class).getAnnotation(Query.class).value()
                                .replace("{h-schema}", schema(jdbc) + "."),
                        Map.of("companyId", call.getArgument(0), "headerIds", call.getArgument(1)), Long.class)));
        return new InventoryDocumentValidator(config, repo, new ObjectMapper(), StockCatalogTestFixture.catalog(jdbc, schema(jdbc)));
    }

    private static String schema(NamedParameterJdbcTemplate jdbc) {
        // Lấy schema từ metadata fixture, không phụ thuộc bảng item còn dòng sau case xóa master hàng.
        return jdbc.queryForObject("SELECT table_schema FROM information_schema.tables"
                        + " WHERE table_schema='scm_inv_service' AND table_name='inv_transaction'",
                Map.of(), String.class);
    }

    private static Document request(long id, String transaction, boolean stock) {
        return new Document(id, "DOC-" + id, transaction, stock);
    }

    private static void stock(Statement sql, long site, String quantity) throws Exception {
        sql.execute("INSERT INTO fixture.item_site(id,company_id,item_id,site_id,unit,available)"
                + " VALUES(800,137,20," + site + ",'EA'," + quantity + ")");
    }

    private static void line(Statement sql, long id, long header, long site, long warehouse,
                             String location, String quantity) throws Exception {
        sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                + "location_id,unit,quantity) VALUES(" + id + ",137," + header + ",20," + site + "," + warehouse
                + "," + location + ",'EA'," + quantity + ")");
    }

    private static void assertCode(ThrowingAction action, ValidationCode expected) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode()).isEqualTo(expected.getCode()));
    }

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws Exception;
    }
}
