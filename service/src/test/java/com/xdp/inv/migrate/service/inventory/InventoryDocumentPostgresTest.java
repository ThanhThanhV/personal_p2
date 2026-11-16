package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.service.stock.StockCatalogTestFixture;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.constant.MigrationConstants;
import com.xdp.inv.migrate.dto.inventory.InventoryV2MergeRequest;
import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;
import com.xdp.inv.migrate.service.revalue.InventoryWorkspaceValuation;
import com.xdp.inv.migrate.service.wac.WacMigrationService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.inv.service.stock.InventoryDocumentValidator;
import com.xdp.lib.dto.RequestContext;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * SQL thật trên cluster test riêng, schema ngẫu nhiên; không khởi động ứng dụng/Flyway.
 */
@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class InventoryDocumentPostgresTest {

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void bulkLotReplayMaterializesLatestOnceWithoutStatisticsAndPreservesPricePolicy(boolean fromHeader)
            throws Exception {
        runFixture((sql, jdbc, service) -> {
            // Mô phỏng workspace rỗng vừa được nạp hơn nghìn lô như beta nspace, chưa có ANALYZE sau INSERT.
            sql.execute("ANALYZE fixture.migrate_lot_master");
            sql.execute("ANALYZE fixture.migrate_lot_history");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " VALUES(1,137,'GR-BULK','GR','GR','2026-10-01')");
            sql.execute("INSERT INTO fixture.migrate_lot_master"
                    + "(id,company_id,item_id,site_id,warehouse_id,unit,quantity,available,unit_cost,total_amount)"
                    + " SELECT n,137,20,30,40,'EA',10,0,33,330 FROM generate_series(10000,11399) n");
            sql.execute("INSERT INTO fixture.migrate_lot_history"
                    + "(id,company_id,inv_header_id,lot_id,item_id,site_id,warehouse_id,unit,quantity,available,"
                    + "unit_cost,command,trans_date)"
                    + " SELECT n+10000,137,1,n,20,30,40,'EA',10,0,20,'INCREASE','2026-10-01'::timestamptz"
                    + " FROM generate_series(10000,11399) n");

            AtomicReference<JsonNode> executedPlan = new AtomicReference<>();
            NamedParameterJdbcTemplate explained = new NamedParameterJdbcTemplate(jdbc.getJdbcTemplate()) {
                @Override
                public <T> T queryForObject(String statement, Map<String, ?> params, Class<T> type) {
                    return jdbc.queryForObject(statement, params, type);
                }

                @Override
                public List<Map<String, Object>> queryForList(String statement, Map<String, ?> params) {
                    return jdbc.queryForList(statement, params);
                }

                @Override
                public int update(String statement, Map<String, ?> params) {
                    if (statement.contains("WITH latest") && statement.contains("migrate_lot_master l")) {
                        String plan = jdbc.queryForObject("EXPLAIN (ANALYZE, FORMAT JSON) " + statement, params,
                                String.class);
                        try {
                            executedPlan.set(new ObjectMapper().readTree(plan).get(0).get("Plan"));
                        } catch (JsonProcessingException failure) {
                            throw new IllegalStateException("Không đọc được EXPLAIN PostgreSQL test", failure);
                        }
                        return 1400;
                    }
                    return jdbc.update(statement, params);
                }
            };
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            transaction.executeWithoutResult(status -> {
                jdbc.update("SET LOCAL statement_timeout='10s'", Map.of());
                ReflectionTestUtils.invokeMethod(
                        new InventoryV2RebuildService(explained, StockCatalogTestFixture.migrationCatalog(explained)),
                        "replayLots",
                        137L, "test", WacRecalculateRequest.builder().rebuildFromHeader(fromHeader).build());
            });

            assertThat(executedPlan.get()).isNotNull();
            assertThat(executedPlan.get().findParents("Subplan Name").stream()
                    .filter(node -> "CTE latest".equals(node.path("Subplan Name").asText())).toList())
                    .hasSize(1).allMatch(node -> node.path("Actual Loops").asInt() == 1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_lot_master"
                            + " WHERE company_id=137 AND available=10 AND unit_cost=:cost AND total_amount=:amount",
                    Map.of("cost", fromHeader ? 33 : 20, "amount", fromHeader ? 330 : 200), Integer.class))
                    .isEqualTo(1400);
            assertThat(jdbc.queryForObject("SELECT available FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=138 AND id=9999", Map.of(), BigDecimal.class)).isEqualByComparingTo("77");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master",
                    Map.of(), Integer.class)).isZero();
        });
    }

    @Test
    void invoiceValueOnlyAdjustmentRunsThroughHeaderCheckApplyAndMergeWithPreservedPeriodMoney() throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, true, true, 30);
            sql.execute(
                    "INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,type,trans_date,total_amount)"
                            + " VALUES(3,137,'ADJ-VALUE','ADJ-OUT','ADJ-OUT','INVOICE','2026-10-03',50)");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,quantity,unit,unit_cost,total_amount,pricing_method)"
                    + " VALUES(103,137,3,20,30,40,500,0,'EA',99,50,'AVERAGE_PERIOD')");
            sql.execute(
                    "INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,site_id,"
                            +
                            "warehouse_id,lot_id,quantity,unit,unit_cost,unit_cost_at_time) VALUES(203,137,3,103,20,30,40,500,0,'EA',99,20)");
            sql.execute("INSERT INTO fixture.inv_accounting(id,company_id,inv_transaction_id,type,accounting,amount)"
                    + " VALUES(305,137,103,'DEBIT','156',50),(306,137,103,'CREDIT','331',50)");
            WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
            ReflectionTestUtils.setField(wac, "inventoryV2RebuildService",
                    new InventoryV2RebuildService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc)));
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            assertThat(transaction.execute(status -> wac.recalculateAll(RequestContext.of(137L, "test"),
                            WacRecalculateRequest.builder().rebuildFromHeader(true).check(true).build()))
                    .get("readyToRecalculate")).isEqualTo(true);
            transaction.executeWithoutResult(status -> wac.recalculateAll(RequestContext.of(137L, "test"),
                    WacRecalculateRequest.builder().rebuildFromHeader(true).check(false).build()));
            transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(false).build()));
            assertDecimal(jdbc, "item_site", "available", "8");
            assertDecimal(jdbc, "item_site", "average_cost", "23.75");
            assertDecimal(jdbc, "lot_master", "available", "8");
            assertDecimal(jdbc, "lot_master", "unit_cost", "30");
            assertThat(jdbc.queryForObject("SELECT closing_amount FROM scm_inv_service.warehouse_monthly_summary"
                    + " WHERE month_date='2026-10-01'", Map.of(), BigDecimal.class)).isEqualByComparingTo("190");
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 17})
    void fullRecoveryAndMergePreservePeriodPricesWhileRestoringLotAndWac(int issuePrice) throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, true, true, 30);
            sql.execute("UPDATE fixture.inv_transaction SET pricing_method='AVERAGE_PERIOD'");
            sql.execute("UPDATE fixture.inv_accounting SET amount=300 WHERE id IN (301,302)");
            sql.execute("UPDATE fixture.inv_header SET total_amount=300 WHERE id=1");
            sql.execute("UPDATE fixture.inv_transaction SET unit_cost=" + issuePrice + ",total_amount="
                    + issuePrice * 2 + " WHERE id=102");
            sql.execute("UPDATE fixture.inv_accounting SET amount=" + issuePrice * 2 + " WHERE id IN (303,304)");
            WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
            ReflectionTestUtils.setField(wac, "inventoryV2RebuildService",
                    new InventoryV2RebuildService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc)));
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            Map<String, Object> check =
                    transaction.execute(status -> wac.recalculateAll(RequestContext.of(137L, "test"),
                            WacRecalculateRequest.builder().rebuildFromHeader(true).check(true).build()));
            assertThat(check.toString()).contains("PRESERVED_PENDING_PERIOD_RUN");
            transaction.executeWithoutResult(status -> wac.recalculateAll(RequestContext.of(137L, "test"),
                    WacRecalculateRequest.builder().rebuildFromHeader(true).check(false).build()));
            transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(false).build()));
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=102",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo(String.valueOf(issuePrice * 2));
            assertThat(jdbc.queryForObject("SELECT amount FROM scm_inv_service.inv_accounting WHERE id=303",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo(String.valueOf(issuePrice * 2));
            assertThat(jdbc.queryForObject("SELECT unit_cost FROM scm_inv_service.lot_transaction WHERE id=201",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("20");
            assertDecimal(jdbc, "lot_master", "unit_cost", "30");
            assertDecimal(jdbc, "item_site", "average_cost", "30");
        });
    }

    @ParameterizedTest
    @CsvSource({"all,true", "differences,true", "differences,false", "history,true", "gr,true", "gi,true"})
    void headerRebuildCheckUsesApprovedSourceAndReturnsSameFailureAsApply(String endpoint, boolean check) throws
            Exception {
        runFixture((sql, jdbc, ignored) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_header SET trans_date='2026-10-02' WHERE id=1");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " VALUES(2,137,'GI-BEFORE-RECEIPT','GI','GI','2026-10-01')");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,unit,quantity,unit_cost,total_amount) VALUES(102,137,2,20,30,40,500,'EA',2,20,40)");
            InventoryV2RebuildService physical =
                    new InventoryV2RebuildService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
            physical.prepareWorkspace();
            WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
            ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", physical);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            String before = workspaceSnapshot(jdbc);
            WacRecalculateRequest preview =
                    WacRecalculateRequest.builder().rebuildFromHeader(true).check(check).build();
            Map<String, Object> checkFailure = transaction.execute(status -> {
                try {
                    callHeaderWac(endpoint, wac, preview);
                    throw new AssertionError("Check phải phát hiện giao dịch xuất trước nhập dù workspace đang rỗng");
                } catch (InventoryWorkspaceValidationException failure) {
                    // Outer transaction vẫn commit được; savepoint phải tự hoàn tác mọi workspace dựng dở.
                    assertThat(workspaceSnapshot(jdbc)).isEqualTo(before);
                    return failure.getReport();
                }
            });
            Map<String, Object> applyFailure = transaction.execute(status -> {
                try {
                    wac.recalculateAll(RequestContext.of(137L, "test"),
                            WacRecalculateRequest.builder().rebuildFromHeader(true).check(false).build());
                    throw new AssertionError("Apply phải bị chặn cùng nguyên nhân như check");
                } catch (InventoryWorkspaceValidationException failure) {
                    status.setRollbackOnly();
                    return failure.getReport();
                }
            });
            assertThat(stableRebuildIssues(checkFailure)).isEqualTo(stableRebuildIssues(applyFailure));
            assertThat(checkFailure.toString()).contains("GI-BEFORE-RECEIPT");
            assertThat(workspaceSnapshot(jdbc)).isEqualTo(before);
            assertThat(preview.getCheck()).isTrue();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"all", "differences"})
    void validHeaderRebuildCheckTrialsSixPairsAndMoneyThenPreservesWorkspaceOnCommit(String endpoint) throws Exception {
        runFixture((sql, jdbc, service) -> {
            editedReceiptWorkspace(sql, jdbc, service, false, false, 30);
            String before = workspaceSnapshot(jdbc);
            WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
            ReflectionTestUtils.setField(wac, "inventoryV2RebuildService",
                    new InventoryV2RebuildService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc)));
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            Map<String, Object> result = transaction.execute(status -> callHeaderWac(endpoint, wac,
                    WacRecalculateRequest.builder().rebuildFromHeader(true).check(true).build()));
            assertThat(result).containsEntry("checkOnly", true).containsEntry("readyToRecalculate", true)
                    .containsEntry("checkMode", "FULL_REBUILD_ROLLBACK")
                    .containsEntry("workspaceChangesCommitted", false);
            assertThat(((Map<?, ?>) result.get("documentValuation")).get("sourceWritesEnabled")).isEqualTo(false);
            assertThat(workspaceSnapshot(jdbc)).isEqualTo(before);
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("200");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inventory_revaluation_run",
                    Map.of(), Long.class)).isZero();
        });
    }

    private static Map<String, Object> callHeaderWac(String endpoint, WacMigrationService wac,
                                                     WacRecalculateRequest request) {
        RequestContext context = RequestContext.of(137L, "test");
        return switch (endpoint) {
            case "differences" -> wac.checkDifferences(context, request);
            case "history" -> wac.recalculateHistory(context, request);
            case "gr" -> wac.calculateGrAverageCost(context, request);
            case "gi" -> wac.recalculateGiCost(context, request);
            default -> wac.recalculateAll(context, request);
        };
    }

    private static JsonNode stableRebuildIssues(Map<String, Object> report) {
        JsonNode issues = new ObjectMapper().valueToTree(report.get("issues"));
        for (JsonNode issue : issues) {
            for (JsonNode detail : issue.path("details")) {
                // ID workspace vừa sinh thay đổi mỗi lượt. Mọi định danh nguồn, rule, ngày và số dư phải khớp.
                ((ObjectNode) detail).remove(List.of("history_id", "parent_id"));
            }
        }
        return issues;
    }

    @ParameterizedTest
    @CsvSource({"true,true,30", "true,false,30", "false,true,30", "false,false,30",
            "true,true,0", "true,false,0", "false,true,0", "false,false,0"})
    void fullWacAndMergeRepairEditedReceiptHeaderAccountingAndLaterIssueWithNoMaster(
            boolean hasLotId, boolean hasAllocation, int price) throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, hasLotId, hasAllocation, price);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));

            assertDecimal(jdbc, "migrate_lot_master", "available", "8");
            assertDecimal(jdbc, "migrate_lot_master", "unit_cost", String.valueOf(price));
            assertDecimal(jdbc, "migrate_item_site", "average_cost", String.valueOf(price));
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("200");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master", Map.of(),
                    Long.class)).isZero();

            assertThat(transaction.execute(status -> merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(true).build())).get("readyToMerge")).isEqualTo(true);
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("200");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inventory_revaluation_run",
                    Map.of(), Long.class)).isZero();
            transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(false).build()));

            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo(BigDecimal.valueOf(price * 10L));
            assertThat(jdbc.queryForObject("SELECT amount FROM scm_inv_service.inv_accounting WHERE id=301",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo(BigDecimal.valueOf(price * 10L));
            assertThat(jdbc.queryForObject("SELECT amount FROM scm_inv_service.inv_accounting WHERE id=302",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo(BigDecimal.valueOf(price * 10L));
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=102",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo(BigDecimal.valueOf(price * 2L));
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=2",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo(BigDecimal.valueOf(price * 2L));
            assertThat(jdbc.queryForObject("SELECT amount FROM scm_inv_service.inv_accounting WHERE id=303",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo(BigDecimal.valueOf(price * 2L));
            assertThat(jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), Long.class)).isPositive();
            assertThat(jdbc.queryForObject("SELECT pricing_method FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), String.class)).isNull();
            assertThat(jdbc.queryForObject("SELECT before_data->'pricing_method'='null'::jsonb"
                            +
                            " FROM scm_inv_service.inventory_revaluation_change WHERE table_name='inv_transaction' AND row_id=101",
                    Map.of(), Boolean.class)).isTrue();
            assertThat(jdbc.queryForObject("SELECT closing_amount FROM scm_inv_service.warehouse_monthly_summary"
                    + " WHERE company_id=137 AND month_date='2026-10-01'", Map.of(), BigDecimal.class))
                    .isEqualByComparingTo(BigDecimal.valueOf(price * 8L));
            transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(false).build()));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inventory_revaluation_run",
                    Map.of(), Long.class)).isEqualTo(1);
        });
    }

    @Test
    void mergeCheckAndApplyRejectTheSameAccountingErrorWithoutChangingData() throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, true, true, 30);
            sql.execute("DELETE FROM fixture.inv_accounting WHERE id=302");
            String before = mergeSnapshot(jdbc);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            InventoryWorkspaceValidationException check = assertThrows(InventoryWorkspaceValidationException.class,
                    () -> transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                            InventoryV2MergeRequest.builder().check(true).build())));
            assertThat(check.getReport().get("issues").toString()).contains("WAC_PLAN_STALE");
            assertThat(mergeSnapshot(jdbc)).isEqualTo(before);
            InventoryWorkspaceValidationException apply = assertThrows(InventoryWorkspaceValidationException.class,
                    () -> transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                            InventoryV2MergeRequest.builder().check(false).build())));
            assertThat(check.getReport()).isEqualTo(apply.getReport());
            assertThat(check.getMessage()).isEqualTo(apply.getMessage());
            assertThat(mergeSnapshot(jdbc)).isEqualTo(before);
            assertThatThrownBy(() -> rerunCompleteWac(jdbc, service))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class,
                            failure -> assertThat(failure.getReport().toString()).contains("ACCOUNTING_STRUCTURE"));
            assertThat(mergeSnapshot(jdbc)).isEqualTo(before);
        });
    }

    private static String mergeSnapshot(NamedParameterJdbcTemplate jdbc) {
        StringBuilder snapshot = new StringBuilder(workspaceSnapshot(jdbc));
        for (String table : List.of("inv_header", "inv_transaction", "lot_transaction", "inv_accounting",
                "item_site", "item_site_history", "item_warehouse", "item_warehouse_history", "lot_master",
                "lot_history", "warehouse_monthly_summary", "inventory_revaluation_run",
                "inventory_revaluation_change")) {
            snapshot.append(jdbc.queryForObject("SELECT COALESCE(jsonb_agg(to_jsonb(t)"
                    + " ORDER BY to_jsonb(t)::text)::text,'[]') FROM "
                    + "scm_inv_service." + table + " t", Map.of(), String.class));
        }
        return snapshot.toString();
    }

    @Test
    void failureAtFinalHeaderDuringMoneyMergeRollsBackAllSixPairsAccountingSummariesAndAudit() throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, false, false, 30);
            String before = workspaceSnapshot(jdbc);
            sql.execute("CREATE FUNCTION fixture.reject_final() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                    +
                    "IF EXISTS(SELECT 1 FROM fixture.lot_master) THEN RAISE EXCEPTION 'injected money merge failure'; "
                    + "END IF; RETURN NEW; END $$");
            sql.execute("CREATE TRIGGER reject_final BEFORE UPDATE ON fixture.inv_header FOR EACH ROW"
                    + " EXECUTE FUNCTION fixture.reject_final()");
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            assertThatThrownBy(
                    () -> transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                            InventoryV2MergeRequest.builder().check(false).build()))).hasMessageContaining(
                    "Không chốt được tổng/version");
            for (String table : List.of("item_site", "item_site_history", "item_warehouse", "item_warehouse_history",
                    "lot_master", "lot_history", "warehouse_monthly_summary", "inventory_revaluation_run")) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service." + table,
                        Map.of(), Long.class)).as(table).isZero();
            }
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("200");
            assertThat(jdbc.queryForObject("SELECT amount FROM scm_inv_service.inv_accounting WHERE id=301",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("200");
            assertThat(jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), Long.class)).isNull();
            assertThat(workspaceSnapshot(jdbc)).isEqualTo(before);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"inv_transaction", "lot_transaction"})
    void priceChangedAfterFullWacWithoutVersionChangeBlocksMerge(String table) throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, true, true, 30);
            sql.execute("UPDATE fixture." + table + " SET unit_cost=31"
                    + ("inv_transaction".equals(table) ? ",total_amount=310 WHERE id=101" : " WHERE id=201"));
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            InventoryWorkspaceValidationException preview = assertThrows(InventoryWorkspaceValidationException.class,
                    () -> transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                            InventoryV2MergeRequest.builder().check(true).build())));
            assertThat(preview.getReport().toString())
                    .contains("inventory_migrate_lot_source_changed", "current_unit_cost");
            assertThatThrownBy(
                    () -> transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                            InventoryV2MergeRequest.builder().check(false).build())))
                    .isInstanceOf(InventoryWorkspaceValidationException.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master", Map.of(),
                    Long.class)).isZero();
        });
    }

    @Test
    void missingMoneyAuditSchemaFailsMergeCheckWithoutCreatingTables() throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, false, false, 30);
            sql.execute("DROP TABLE fixture.inventory_revaluation_change");
            sql.execute("DROP TABLE fixture.inventory_revaluation_run");
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            InventoryWorkspaceValidationException preview = assertThrows(InventoryWorkspaceValidationException.class,
                    () -> transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                            InventoryV2MergeRequest.builder().check(true).build())));
            assertThat(preview.getReport().toString()).contains("AUDIT_SCHEMA_MISSING", "V20261030_04");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master", Map.of(),
                    Long.class)).isZero();
        });
    }

    @Test
    void missingMonthlyPartitionReturnsSameMergeErrorAndRollsBackCheckAndApply() throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, false, false, 30);
            sql.execute("DROP TABLE fixture.warehouse_monthly_summary");
            sql.execute("CREATE TABLE fixture.warehouse_monthly_summary"
                    + " (LIKE fixture.item_site INCLUDING DEFAULTS) PARTITION BY RANGE(month_date)");
            String before = workspaceSnapshot(jdbc);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            InventoryWorkspaceValidationException preview = assertThrows(InventoryWorkspaceValidationException.class,
                    () -> transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                            InventoryV2MergeRequest.builder().check(true).build())));
            assertThat(preview.getReport().toString())
                    .contains("MERGE_DATABASE_WRITE", "warehouse_monthly_summary", "SQLSTATE=23514", "rollback");
            InventoryWorkspaceValidationException apply = assertThrows(InventoryWorkspaceValidationException.class,
                    () -> transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                            InventoryV2MergeRequest.builder().check(false).build())));
            assertThat(apply.getReport()).isEqualTo(preview.getReport());
            assertThat(apply.getMessage()).isEqualTo(preview.getMessage());
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("200");
            assertThat(jdbc.queryForObject("SELECT amount FROM scm_inv_service.inv_accounting WHERE id=301",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("200");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master", Map.of(),
                    Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inventory_revaluation_run",
                    Map.of(), Long.class)).isZero();
            assertThat(workspaceSnapshot(jdbc)).isEqualTo(before);
        });
    }

    @Test
    void recoveryMergeChecksAndCommitsWithoutMasterDataPeriodDependency() throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, false, false, 30);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            Map<String, Object> preview = transaction.execute(status -> merge.merge(RequestContext.of(137L, "system"),
                    InventoryV2MergeRequest.builder().check(true).build()));
            assertThat(preview).isNotNull();
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("200");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inventory_revaluation_run",
                    Map.of(), Long.class)).isZero();
            transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "system"),
                    InventoryV2MergeRequest.builder().check(false).build()));
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("300");
            assertThat(jdbc.queryForObject("SELECT amount FROM scm_inv_service.inv_accounting WHERE id=301",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("300");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inventory_revaluation_run",
                    Map.of(), Long.class)).isPositive();
        });
    }

    @Test
    void replacedWacPlanSincePrepareRequiresTheCorrectPublicationToken() throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, false, false, 30);
            InventoryWorkspaceValuation valuation =
                    (InventoryWorkspaceValuation) ReflectionTestUtils.getField(merge, "valuation");
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            assertThatThrownBy(() -> transaction.executeWithoutResult(status -> valuation.apply(
                    RequestContext.of(137L, "test"), List.of(), "1900-01-01")))
                    .isInstanceOf(InventoryWorkspaceValidationException.class)
                    .hasMessageContaining("Bản WAC đã được thay thế");
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("200");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inventory_revaluation_run",
                    Map.of(), Long.class)).isZero();
        });
    }

    @Test
    void priceFromBoxReceiptFlowsThroughTransferAdjustmentAndIssueWithEveryMasterMissing() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_header SET total_amount=200 WHERE id=1");
            sql.execute("UPDATE fixture.inv_transaction SET quantity=1,unit='BOX',base_unit='EA',base_quantity=10,"
                    + "unit_cost=300,total_amount=300 WHERE id=101");
            sql.execute(
                    "INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date,total_amount) VALUES"
                            + "(2,137,'TR-LATER','TRANSFER','TRANSFER','2026-10-02',80),"
                            + "(3,137,'ADJ-LATER','ADJ-OUT','ADJ-OUT','2026-10-03',20),"
                            + "(4,137,'GI-LATER','GI','GI','2026-10-04',40)");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "unit,quantity,unit_cost,total_amount) VALUES(102,137,2,20,30,40,'EA',4,20,80),"
                    + "(103,137,3,20,30,41,'EA',1,20,20),(104,137,4,20,30,40,'EA',2,20,40)");
            sql.execute(
                    "INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,site_id,"
                            + "warehouse_id,lot_id,unit,quantity,unit_cost,unit_cost_at_time,ref_type,ref_code) VALUES"
                            + "(201,137,1,101,20,30,40,500,'BOX',1,200,200,NULL,NULL),"
                            + "(202,137,2,102,20,30,40,500,'EA',4,20,20,'source','PAIR'),"
                            + "(203,137,2,102,20,30,41,600,'EA',4,20,20,'target','PAIR'),"
                            + "(204,137,3,103,20,30,41,600,'EA',1,20,20,NULL,NULL),"
                            + "(205,137,4,104,20,30,40,500,'EA',2,20,20,NULL,NULL)");
            sql.execute(
                    "INSERT INTO fixture.inv_accounting(id,company_id,inv_transaction_id,type,accounting,amount) VALUES"
                            + "(301,137,101,'DEBIT','156',200),(302,137,101,'CREDIT','331',200),"
                            + "(303,137,102,'DEBIT','156',80),(304,137,102,'CREDIT','156',80),"
                            + "(305,137,103,'DEBIT','811',20),(306,137,103,'CREDIT','156',20),"
                            + "(307,137,104,'DEBIT','632',40),(308,137,104,'CREDIT','156',40)");
            String schema = fixtureSchema(jdbc);
            sql.execute(Files.readString(
                            Path.of("src/main/resources/db/migration/V20261030_04__inventory_revaluation_audit.sql"))
                    .replace("scm_inv_service", schema));
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
            ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", service);
            transaction.executeWithoutResult(status -> wac.recalculateAll(RequestContext.of(137L, "test"),
                    WacRecalculateRequest.builder().rebuildFromHeader(true).build()));
            InvHeaderWriter writer =
                    new InvHeaderWriter(jdbc.getJdbcTemplate().getDataSource(), mock(EntityManager.class),
                            mock(HistoricalStockValidator.class), mock(InventoryDocumentValidator.class));
            ReflectionTestUtils.setField(writer, "schema", schema);
            InventoryV2MergeService merge = new InventoryV2MergeService(jdbc, service,
                    new InventoryWorkspaceValuation(jdbc, writer, mock(RedisLockService.class)),
                    StockCatalogTestFixture.migrationCatalog(jdbc));
            transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(false).build()));
            assertThat(jdbc.queryForList("SELECT total_amount FROM scm_inv_service.inv_header ORDER BY id", Map.of(),
                    BigDecimal.class)).usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("300"), new BigDecimal("120"),
                            new BigDecimal("30"), new BigDecimal("60"));
            assertThat(jdbc.queryForList("SELECT amount FROM scm_inv_service.inv_accounting ORDER BY id", Map.of(),
                    BigDecimal.class)).usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("300"), new BigDecimal("300"),
                            new BigDecimal("120"), new BigDecimal("120"), new BigDecimal("30"), new BigDecimal("30"),
                            new BigDecimal("60"), new BigDecimal("60"));
            assertThat(jdbc.queryForObject("SELECT unit_cost FROM scm_inv_service.lot_transaction WHERE id=201",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("300");
            assertThat(jdbc.queryForObject("SELECT average_cost FROM scm_inv_service.item_site WHERE item_id=20",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("30");
            assertThat(jdbc.queryForObject("SELECT SUM(available) FROM scm_inv_service.lot_master",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("7");
        });
    }

    private static InventoryV2MergeService editedReceiptWorkspace(Statement sql, NamedParameterJdbcTemplate jdbc,
                                                                  InventoryV2RebuildService service, boolean hasLotId,
                                                                  boolean hasAllocation, int price) throws Exception {
        receipt(sql, 1, 500, 10, 20);
        sql.execute("UPDATE fixture.inv_header SET total_amount=200 WHERE id=1");
        sql.execute("UPDATE fixture.inv_transaction SET pricing_method=NULL,unit_cost=" + price
                + ",total_amount=" + price * 10 + ",lot_id=" + (hasLotId ? "500" : "NULL") + " WHERE id=101");
        sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date,total_amount)"
                + " VALUES(2,137,'GI-LATER','GI','GI','2026-10-02',40)");
        sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                + "unit,quantity,unit_cost,total_amount) VALUES(102,137,2,20,30,40,'EA',2,20,40)");
        sql.execute("INSERT INTO fixture.inv_accounting(id,company_id,inv_transaction_id,type,accounting,amount) VALUES"
                + "(301,137,101,'DEBIT','156',200),(302,137,101,'CREDIT','331',200),"
                + "(303,137,102,'DEBIT','632',40),(304,137,102,'CREDIT','156',40)");
        if (hasAllocation) {
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,"
                    + "site_id,warehouse_id,lot_id,unit,quantity,unit_cost,unit_cost_at_time)"
                    + " VALUES(201,137,1,101,20,30,40," + (hasLotId ? "500" : "NULL") + ",'EA',10,20,20)");
        }
        String schema = fixtureSchema(jdbc);
        sql.execute(Files.readString(
                        Path.of("src/main/resources/db/migration/V20261030_04__inventory_revaluation_audit.sql"))
                .replace("scm_inv_service", schema));
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                jdbc.getJdbcTemplate().getDataSource()));
        WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
        ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", service);
        transaction.executeWithoutResult(status -> wac.recalculateAll(RequestContext.of(137L, "test"),
                WacRecalculateRequest.builder().rebuildFromHeader(true).build()));
        InvHeaderWriter writer = new InvHeaderWriter(jdbc.getJdbcTemplate().getDataSource(), mock(EntityManager.class),
                mock(HistoricalStockValidator.class), mock(InventoryDocumentValidator.class));
        ReflectionTestUtils.setField(writer, "schema", schema);
        return new InventoryV2MergeService(jdbc, service, new InventoryWorkspaceValuation(jdbc, writer,
                mock(RedisLockService.class)), StockCatalogTestFixture.migrationCatalog(jdbc));
    }

    @Test
    void recoveryMergeRepairsClosedMonthlyQuantitySnapshotWithoutUsingItAsAnInputGate() throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, true, true, 30);
            sql.execute("INSERT INTO fixture.warehouse_monthly_summary(id,company_id,item_id,site_id,warehouse_id,"
                    +
                    "month_date,unit,closed,opening_qty,import_qty,export_qty,closing_qty,opening_amount,import_amount,"
                    + "export_amount,closing_amount,average_cost,version) VALUES"
                    + "(800,137,20,30,40,'2026-10-01','EA',true,999,999,999,999,999,999,999,999,999,7),"
                    + "(801,138,20,30,40,'2026-10-01','EA',true,77,77,77,77,77,77,77,77,77,7)");
            rerunCompleteWac(jdbc, service);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));

            Map<String, Object> check = transaction.execute(status -> merge.merge(RequestContext.of(137L, "system"),
                    InventoryV2MergeRequest.builder().check(true).build()));
            assertThat(check.get("readyToMerge")).isEqualTo(true);
            assertThat(((Map<?, ?>) check.get("documentValuation")).get("recalculatedAtMerge")).isEqualTo(false);
            assertThat(jdbc.queryForObject(
                    "SELECT closing_qty FROM scm_inv_service.warehouse_monthly_summary WHERE id=800",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("999");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inventory_revaluation_run",
                    Map.of(), Long.class)).isZero();

            transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "system"),
                    InventoryV2MergeRequest.builder().check(false).build()));

            Map<String, Object> summary = jdbc.queryForMap("SELECT * FROM scm_inv_service.warehouse_monthly_summary"
                    + " WHERE id=800", Map.of());
            assertThat((BigDecimal) summary.get("opening_qty")).isEqualByComparingTo("0");
            assertThat((BigDecimal) summary.get("import_qty")).isEqualByComparingTo("10");
            assertThat((BigDecimal) summary.get("export_qty")).isEqualByComparingTo("2");
            assertThat((BigDecimal) summary.get("closing_qty")).isEqualByComparingTo("8");
            assertThat((BigDecimal) summary.get("closing_amount")).isEqualByComparingTo("240");
            assertThat(summary.get("closed")).isEqualTo(true);
            assertThat(summary.get("version")).isEqualTo(8L);
            assertThat(summary.get("update_by")).isEqualTo("system");
            assertThat(jdbc.queryForObject(
                    "SELECT closing_qty FROM scm_inv_service.warehouse_monthly_summary WHERE id=801",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("77");
            assertThat(jdbc.queryForObject("SELECT before_data->>'closing_qty'"
                    + " FROM scm_inv_service.inventory_revaluation_change WHERE company_id=137"
                    + " AND table_name='warehouse_monthly_summary' AND row_id=800", Map.of(), BigDecimal.class))
                    .isEqualByComparingTo("999");
            assertDecimal(jdbc, "lot_master", "available", "8");
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=2",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("60");
            Long audits = jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inventory_revaluation_run",
                    Map.of(), Long.class);
            transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "system"),
                    InventoryV2MergeRequest.builder().check(false).build()));
            assertThat(jdbc.queryForObject("SELECT version FROM scm_inv_service.warehouse_monthly_summary WHERE id=800",
                    Map.of(), Long.class)).isEqualTo(8L);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inventory_revaluation_run",
                    Map.of(), Long.class)).isEqualTo(audits);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void eightUncoveredRecordsExplainFourLinesAndFourAllocationsInBothMergeModes(boolean check) throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, true, true, 30);
            sql.execute("UPDATE fixture.item SET code='TPS200432'");
            sql.execute("INSERT INTO fixture.site(id,company_id,code) VALUES(30,137,'NM01')");
            sql.execute("INSERT INTO fixture.warehouse(id,company_id,code) VALUES(40,137,'KHO01')");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date) VALUES"
                    + "(3,137,'GI-OTHER_20260930_00007','GI','GI','2026-10-03'),"
                    + "(4,137,'GI-OTHER_20260930_00008','GI','GI','2026-10-04'),"
                    + "(5,137,'GI-OTHER_20260930_00009','GI','GI','2026-10-05')");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,unit,quantity,unit_cost,total_amount) VALUES"
                    + "(103,137,3,20,30,40,500,'EA',1,30,30),(104,137,3,20,30,40,500,'EA',1,30,30),"
                    + "(105,137,4,20,30,40,500,'EA',1,30,30),(106,137,5,20,30,40,500,'EA',1,30,30)");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,"
                    + "site_id,warehouse_id,lot_id,unit,quantity,unit_cost,unit_cost_at_time)"
                    +
                    " SELECT id+100,company_id,inv_header_id,id,item_id,site_id,warehouse_id,lot_id,unit,quantity,30,30"
                    + " FROM fixture.inv_transaction WHERE company_id=137 AND id BETWEEN 103 AND 106");
            String before = workspaceSnapshot(jdbc);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));

            assertThatThrownBy(() -> transaction.executeWithoutResult(status -> merge.merge(
                    RequestContext.of(137L, "system"), InventoryV2MergeRequest.builder()
                            .check(check).allowEmptySource(true).build())))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure -> {
                        assertThat(failure.getReport().get("totalErrors")).isEqualTo(8L);
                        assertThat(failure.getReport().get("message").toString()).contains("Chưa thể merge")
                                .doesNotContain("đã qua kiểm tra");
                        assertThat(failure.getMessage()).contains("8 bản ghi giao dịch đã duyệt",
                                "chưa được đưa vào bản dựng WAC");
                        Map<?, ?> group = (Map<?, ?>) ((List<?>) failure.getReport().get("issues")).getFirst();
                        List<?> details = (List<?>) group.get("details");
                        assertThat(details).hasSize(8).allSatisfy(value -> {
                            Map<?, ?> detail = (Map<?, ?>) value;
                            assertThat(detail.get("reasonCode")).isEqualTo("SOURCE_NOT_IN_WORKSPACE");
                            assertThat(detail.get("reasonMessage").toString()).contains("Phiếu GI-OTHER_20260930_",
                                    "hàng TPS200432", "NM01/KHO01", "chạy lại WAC toàn bộ");
                        });
                    });
            assertThat(workspaceSnapshot(jdbc)).isEqualTo(before);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master",
                    Map.of(), Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("200");
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedMoneyWriteRollsBackRepairsToExistingMonthlyCheckpointsInBothModes(boolean check) throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, true, true, 30);
            sql.execute("INSERT INTO fixture.warehouse_monthly_summary(id,company_id,item_id,site_id,warehouse_id,"
                    +
                    "month_date,unit,closed,opening_qty,import_qty,export_qty,closing_qty,opening_amount,import_amount,"
                    + "export_amount,closing_amount,average_cost,version) VALUES"
                    + "(800,137,20,30,40,'2026-10-01','EA',true,999,999,999,999,999,999,999,999,999,7)");
            rerunCompleteWac(jdbc, service);
            sql.execute("CREATE FUNCTION fixture.reject_monthly_money() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                    + "RAISE EXCEPTION 'injected failure after monthly quantity repair'; END $$");
            sql.execute("CREATE TRIGGER reject_monthly_money BEFORE UPDATE ON fixture.inv_header FOR EACH ROW"
                    + " EXECUTE FUNCTION fixture.reject_monthly_money()");
            String before = mergeSnapshot(jdbc);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));

            assertThatThrownBy(() -> transaction.executeWithoutResult(status -> merge.merge(
                    RequestContext.of(137L, "system"), InventoryV2MergeRequest.builder().check(check).build())))
                    .isInstanceOf(InventoryWorkspaceValidationException.class);

            assertThat(mergeSnapshot(jdbc)).isEqualTo(before);
        });
    }

    private static void rerunCompleteWac(NamedParameterJdbcTemplate jdbc, InventoryV2RebuildService service) {
        WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
        ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", service);
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                jdbc.getJdbcTemplate().getDataSource()));
        transaction.executeWithoutResult(status -> wac.recalculateAll(RequestContext.of(137L, "system"),
                WacRecalculateRequest.builder().rebuildFromHeader(true).check(false).build()));
    }

    @Test
    void largeNonValuationMetadataStaysOnDatabaseAndItsDigestStillBlocksStalePublication() throws Exception {
        runFixture((sql, jdbc, service) -> {
            InventoryV2MergeService merge = editedReceiptWorkspace(sql, jdbc, service, true, true, 30);
            sql.execute("UPDATE fixture.item SET data=repeat('X',33000000) WHERE company_id=137 AND id=20");
            rerunCompleteWac(jdbc, service);
            sql.execute("UPDATE fixture.migrate_lot_master SET data=repeat('Y',33000000) WHERE company_id=137");
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            transaction.executeWithoutResult(status -> InventoryWorkspaceValuation.stage(jdbc,
                    RequestContext.of(137L, "system")));

            assertThat(transaction.execute(status -> merge.merge(RequestContext.of(137L, "system"),
                    InventoryV2MergeRequest.builder().check(true).build())).get("readyToMerge")).isEqualTo(true);

            sql.execute("UPDATE fixture.migrate_lot_master SET data='changed' WHERE company_id=137");
            assertThatThrownBy(() -> transaction.executeWithoutResult(status -> merge.merge(
                    RequestContext.of(137L, "system"), InventoryV2MergeRequest.builder().check(false).build())))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class,
                            failure -> assertThat(failure.getReport().toString()).contains("WAC_PLAN_STALE"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master",
                    Map.of(), Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("200");
        });
    }

    private static String workspaceSnapshot(NamedParameterJdbcTemplate jdbc) {
        StringBuilder snapshot = new StringBuilder();
        for (String table : List.of("item_site", "item_site_history", "item_warehouse", "item_warehouse_history",
                "lot_master", "lot_history")) {
            snapshot.append(jdbc.queryForObject("SELECT COALESCE(jsonb_agg(to_jsonb(t) ORDER BY id)::text,'[]') FROM "
                    + "scm_inv_service.migrate_" + table + " t WHERE company_id=137", Map.of(), String.class));
        }
        return snapshot.toString();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void editedReceiptPriceWinsOverOldLotSnapshotWhenMasterIsMissing(boolean hasLotId) throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_transaction SET unit_cost=30,total_amount=300,lot_id="
                    + (hasLotId ? "500" : "NULL") + " WHERE id=101");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,"
                    + "site_id,warehouse_id,lot_id,unit,quantity,unit_cost,unit_cost_at_time)"
                    + " VALUES(201,137,1,101,20,30,40," + (hasLotId ? "500" : "NULL") + ",'EA',10,20,20)");

            rebuild(service);

            assertDecimal(jdbc, "migrate_lot_master", "available", "10");
            assertDecimal(jdbc, "migrate_lot_master", "unit_cost", "30");
            assertDecimal(jdbc, "migrate_lot_master", "total_amount", "300");
            assertDecimal(jdbc, "migrate_lot_history", "total_amount", "300");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master", Map.of(),
                    Long.class)).isZero();
        });
    }

    @Test
    void resyncRecreatesSixTablesRepricesLaterIssuesAndPreservesOtherItemsAndWorkspace() throws Exception {
        runFixture((sql, jdbc, service) -> {
            resyncSource(sql);
            service.prepareWorkspace();
            sql.execute("INSERT INTO fixture.item(id,company_id,code,unit) VALUES(21,137,'OTHER','EA')");
            sql.execute(
                    "INSERT INTO fixture.lot_master(id,company_id,item_id,code,quantity,available,unit_cost,total_amount)"
                            + " VALUES(700,137,21,'lot_item_20261001_00000001',77,77,1,77)");
            sql.execute(
                    "INSERT INTO fixture.item_site(id,company_id,item_id,site_id,available) VALUES(701,137,21,0,77)");
            sql.execute("INSERT INTO fixture.item_warehouse(id,company_id,item_id,on_hand,available)"
                    + " VALUES(702,137,21,77,77)");
            seedResyncWorkspace(sql);

            resync(jdbc, service, false, () -> {
            });

            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE id=500", Map.of(),
                    String.class)).isEqualTo("LOT_ITEM_20261001_00000002");
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE id=501", Map.of(),
                    String.class)).isEqualTo("LOT_ITEM_20261002_00000001");
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=103",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("120");
            assertThat(jdbc.queryForList("SELECT amount FROM scm_inv_service.inv_accounting ORDER BY id", Map.of()))
                    .allSatisfy(row -> assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("120"));
            // Lô giữ giá riêng theo receipt; giá vốn GI dùng WAC 30 của cả hàng, không ép hai loại giá bằng nhau.
            assertThat(jdbc.queryForObject("SELECT SUM(total_amount) FROM scm_inv_service.lot_master"
                    + " WHERE company_id=137 AND item_id=20", Map.of(), BigDecimal.class))
                    .isEqualByComparingTo("520");
            assertThat(jdbc.queryForObject("SELECT unit_cost FROM scm_inv_service.lot_history WHERE inv_header_id=3",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("30");
            assertThat(jdbc.queryForObject("SELECT unit_cost FROM scm_inv_service.lot_transaction WHERE id=9998",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("999");
            for (String table : List.of("item_site", "item_warehouse")) {
                assertThat(jdbc.queryForObject("SELECT available FROM scm_inv_service." + table
                        + " WHERE company_id=137 AND item_id=20", Map.of(), BigDecimal.class))
                        .isEqualByComparingTo("16");
            }
            for (String table : List.of("item_site_history", "item_warehouse_history", "lot_history")) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service." + table
                        + " WHERE company_id=137", Map.of(), Integer.class)).isEqualTo(3);
            }
            assertThat(jdbc.queryForObject("SELECT available FROM scm_inv_service.lot_master WHERE id=700", Map.of(),
                    BigDecimal.class)).isEqualByComparingTo("77");
            assertResyncWorkspace(jdbc);

            sql.execute("DELETE FROM fixture.item_site WHERE company_id=137 AND item_id=20");
            sql.execute("DELETE FROM fixture.lot_history WHERE company_id=137");
            sql.execute("DELETE FROM fixture.item_warehouse_history WHERE company_id=137");
            resync(jdbc, service, false, () -> {
            });
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master"
                    + " WHERE company_id=137 AND item_id=20", Map.of(), Integer.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE id=500", Map.of(),
                    String.class)).isEqualTo("LOT_ITEM_20261001_00000002");
            assertResyncWorkspace(jdbc);
        });
    }

    @Test
    void resyncPreviewRollsBackSourceDatesStockAccountingAndExistingWorkspace() throws Exception {
        runFixture((sql, jdbc, service) -> {
            resyncSource(sql);
            service.prepareWorkspace();
            seedResyncWorkspace(sql);
            resync(jdbc, service, true, () -> jdbc.update("UPDATE scm_inv_service.inv_header"
                    + " SET trans_date='2026-09-29' WHERE company_id=137 AND id=1", Map.of()));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master"
                    + " WHERE company_id=137", Map.of(), Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=103",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("80");
            assertThat(jdbc.queryForObject("SELECT trans_date::date::text FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), String.class)).isEqualTo("2026-10-01");
            assertResyncWorkspace(jdbc);
        });
    }

    @Test
    void resyncRejectsBackdatedNegativeHistoryAndRollsBackAllTables() throws Exception {
        runFixture((sql, jdbc, service) -> {
            resyncSource(sql);
            service.prepareWorkspace();
            seedResyncWorkspace(sql);
            assertThatThrownBy(() -> resync(jdbc, service, true, () -> jdbc.update(
                    "UPDATE scm_inv_service.inv_header SET trans_date='2026-09-29' WHERE id=3", Map.of())))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure ->
                            assertThat(failure.getReport().toString()).contains("GI-3", "ITEM", "history"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master"
                    + " WHERE company_id=137", Map.of(), Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT trans_date::date::text FROM scm_inv_service.inv_header WHERE id=3",
                    Map.of(), String.class)).isEqualTo("2026-10-03");
            assertResyncWorkspace(jdbc);
        });
    }

    @Test
    void resyncRecreatesAMissingReceiptLotIdAndKeepsItOnRetry() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_transaction SET lot_id=NULL");
            resync(jdbc, service, false, () -> {
            });
            Long lotId = jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), Long.class);
            assertThat(lotId).isPositive();
            resync(jdbc, service, false, () -> {
            });
            assertThat(jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), Long.class)).isEqualTo(lotId);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master WHERE company_id=137",
                    Map.of(), Integer.class)).isEqualTo(1);
        });
    }

    static void resyncSource(Statement sql) throws Exception {
        receipt(sql, 1, 500, 10, 20);
        receipt(sql, 2, 501, 10, 40);
        sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                + " VALUES(3,137,'GI-3','GI','GI','2026-10-03')");
        sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                + "lot_id,unit,quantity,unit_cost,total_amount) VALUES(103,137,3,20,30,40,500,'EA',4,20,80)");
        sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,"
                + "site_id,warehouse_id,lot_id,unit,quantity,unit_cost,unit_cost_at_time)"
                + " VALUES(203,137,3,103,20,30,40,500,'EA',4,20,20)");
        sql.execute(
                "INSERT INTO fixture.inv_accounting(id,company_id,inv_transaction_id,type,amount,accounting,coa_id,sob_id)"
                        + " VALUES(303,137,103,'DEBIT',80,'632',1,1),(304,137,103,'CREDIT',80,'156',1,1)");
        sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_transaction_id,unit_cost)"
                + " VALUES(9998,138,103,999)");
    }

    @Test
    void resyncRejectsReceiptReductionBelowTheQuantityAlreadyIssuedFromThatLot() throws Exception {
        runFixture((sql, jdbc, service) -> {
            resyncSource(sql);
            sql.execute("UPDATE fixture.inv_transaction SET quantity=10,total_amount=200 WHERE id=103");
            sql.execute("UPDATE fixture.lot_transaction SET quantity=10 WHERE id=203");
            sql.execute("UPDATE fixture.inv_accounting SET amount=200 WHERE inv_transaction_id=103");
            assertThatThrownBy(() -> resync(jdbc, service, true, () -> jdbc.update(
                    "UPDATE scm_inv_service.inv_transaction SET quantity=9,total_amount=180 WHERE id=101", Map.of())))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure ->
                            assertThat(failure.getReport().toString()).contains("lot_history", "GI-3", "-1"));
            assertThat(jdbc.queryForObject("SELECT quantity FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("10");
        });
    }

    @Test
    void resyncAllowsIncreasingAnAlreadyFullyIssuedReceiptAndPreviewLeavesTheOriginalQuantity() throws Exception {
        runFixture((sql, jdbc, service) -> {
            resyncSource(sql);
            sql.execute("UPDATE fixture.inv_transaction SET quantity=10,total_amount=200 WHERE id=103");
            sql.execute("UPDATE fixture.lot_transaction SET quantity=10 WHERE id=203");
            sql.execute("UPDATE fixture.inv_accounting SET amount=200 WHERE inv_transaction_id=103");
            Map<String, Object> result = resync(jdbc, service, true, () -> jdbc.update(
                    "UPDATE scm_inv_service.inv_transaction SET quantity=11,total_amount=220 WHERE id=101", Map.of()));
            assertThat(result).containsEntry("replayAllPeriods", true);
            assertThat(jdbc.queryForObject("SELECT quantity FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("10");
        });
    }

    private static void seedResyncWorkspace(Statement sql) throws Exception {
        for (String table : List.of("migrate_item_site", "migrate_item_site_history", "migrate_item_warehouse",
                "migrate_item_warehouse_history", "migrate_lot_master", "migrate_lot_history")) {
            sql.execute("INSERT INTO fixture." + table + "(id,company_id,item_id,available) VALUES(8000,137,777,123)");
        }
    }

    private static void assertResyncWorkspace(NamedParameterJdbcTemplate jdbc) {
        for (String table : List.of("migrate_item_site", "migrate_item_site_history", "migrate_item_warehouse",
                "migrate_item_warehouse_history", "migrate_lot_master", "migrate_lot_history")) {
            assertThat(jdbc.queryForList("SELECT id,available FROM scm_inv_service." + table
                    + " WHERE company_id=137", Map.of())).singleElement().satisfies(row -> {
                assertThat(row.get("id")).isEqualTo(8000L);
                assertThat((BigDecimal) row.get("available")).isEqualByComparingTo("123");
            });
        }
    }

    private static Map<String, Object> resync(NamedParameterJdbcTemplate jdbc, InventoryV2RebuildService service,
                                              boolean checkOnly, Runnable stage) {
        DataSource source = jdbc.getJdbcTemplate().getDataSource();
        WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
        ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", service);
        InventoryResyncReplayService replay = new InventoryResyncReplayService(jdbc, source, service, wac,
                new InventoryV2MergeService(jdbc, service, null, StockCatalogTestFixture.migrationCatalog(jdbc)),
                StockCatalogTestFixture.migrationCatalog(jdbc));
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        return transaction.execute(status -> replay.replay(RequestContext.of(137L, "test"), List.of(20L),
                checkOnly, stage));
    }

    @Test
    void emptyOriginalsRebuildAllFourTablesAndRetryWithoutTouchingSourceOrOtherTenant() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            receipt(sql, 2, 500, 10, 40);
            sql.execute("UPDATE fixture.inv_transaction SET selected_lot_catalog_id=800");
            sql.execute("INSERT INTO fixture.lot_catalog(id,company_id,code) VALUES(800,137,'MANUAL-1')");
            sql.execute("INSERT INTO fixture.lot_binding(id,company_id,lot_catalog_id,item_id,site_id,warehouse_id)"
                    + " VALUES(801,137,800,20,30,40)");
            sql.execute("INSERT INTO fixture.item_warehouse_allocation(id,company_id,item_id,site_id,warehouse_id,"
                    + "type,state,remaining_quantity) VALUES(900,137,20,30,40,'REQ_GI','HOLD',3)");
            Map<String, Object> result = rebuild(service);
            assertThat(result.get("lot")).isEqualTo(Map.of("masters", 1L, "histories", 2L,
                    "restoredMasters", 1L, "restoredHistories", 2L));
            assertThat(value(jdbc, "migrate_lot_master", "id")).isEqualTo(500L);
            assertThat(value(jdbc, "migrate_lot_master", "code")).isEqualTo("MANUAL-1");
            assertDecimal(jdbc, "migrate_lot_master", "available", "20");
            assertDecimal(jdbc, "migrate_lot_master", "unit_cost", "30");
            assertDecimal(jdbc, "migrate_lot_master", "total_amount", "600");
            assertDecimal(jdbc, "migrate_item_warehouse", "on_hand", "20");
            assertDecimal(jdbc, "migrate_item_warehouse", "allocated", "3");
            assertDecimal(jdbc, "migrate_item_warehouse", "available", "17");
            assertThat(jdbc.queryForList("SELECT available FROM scm_inv_service.migrate_lot_history"
                    + " WHERE company_id=137 ORDER BY trans_date", Map.of()))
                    .extracting(row -> row.get("available").toString()).containsExactly("10", "20");
            rebuild(service);
            for (String table : List.of("migrate_lot_history", "migrate_item_warehouse_history")) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service." + table
                        + " WHERE company_id=137", Map.of(), Integer.class)).isEqualTo(2);
            }
            for (String table : List.of("lot_master", "lot_history", "item_warehouse", "item_warehouse_history")) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service." + table,
                        Map.of(), Integer.class)).as(table).isZero();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_" + table
                        + " WHERE company_id=138 AND available=77", Map.of(), Integer.class))
                        .as(table + " tenant khác").isEqualTo(1);
            }
        });
    }

    @Test
    void recoversAutoCodeAndActualIssueCostAndPreservesDates() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_transaction SET manufactured_at='2026-09-01',expired_at='2027-09-02'");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " VALUES(2,137,'GI-2','GI','GI','2026-10-03')");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,"
                    + "item_id,site_id,warehouse_id,lot_id,unit,quantity,unit_cost,unit_cost_at_time)"
                    + " VALUES(202,137,2,102,20,30,40,500,'EA',4,999,20)");
            rebuild(service);
            assertThat(value(jdbc, "migrate_lot_master", "code")).isEqualTo("LOT_ITEM_20261001_00000001");
            assertDecimal(jdbc, "migrate_lot_master", "available", "6");
            assertDecimal(jdbc, "migrate_lot_master", "unit_cost", "20");
            assertDecimal(jdbc, "migrate_lot_master", "total_amount", "120");
            assertDecimal(jdbc, "migrate_item_warehouse", "on_hand", "6");
            assertThat(value(jdbc, "migrate_lot_master", "manufactured_at").toString()).startsWith("2026-09-01");
            assertThat(value(jdbc, "migrate_lot_master", "expired_date").toString()).startsWith("2027-09-02");
        });
    }

    @Test
    void generatedAutoCodeSkipsManualCatalogCodeBeforeTheManualMasterExists() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            receipt(sql, 2, 501, 5, 30);
            sql.execute("UPDATE fixture.inv_transaction SET lot_id=NULL WHERE id=101");
            sql.execute("UPDATE fixture.inv_transaction SET selected_lot_catalog_id=800 WHERE id=102");
            sql.execute(
                    "INSERT INTO fixture.lot_catalog(id,company_id,code) VALUES(800,137,'lot_item_20261001_00000001')");
            sql.execute("INSERT INTO fixture.lot_binding(id,company_id,lot_catalog_id,item_id,site_id,warehouse_id)"
                    + " VALUES(801,137,800,20,30,40)");

            rebuild(service);

            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137 AND type='AUTO'", Map.of(), String.class))
                    .isEqualTo("LOT_ITEM_20261001_00000002");
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137 AND type='MANUAL'", Map.of(), String.class))
                    .isEqualTo("lot_item_20261001_00000001");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master",
                    Map.of(), Integer.class)).isZero();
        });
    }

    @ParameterizedTest
    @CsvSource({"2026-09-30T16:59:59Z,20260930", "2026-09-30T17:00:00Z,20261001",
            "2026-09-30T23:30:00Z,20261001"})
    void newLotUsesVietnamTransactionDateForCodeAndExactInstantForReceiptDate(
            String transactionDate, String codeDate) throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_header SET trans_date='" + transactionDate + "'");
            sql.execute("UPDATE fixture.inv_transaction SET lot_id=NULL");

            rebuild(service);

            assertThat(value(jdbc, "migrate_lot_master", "code"))
                    .isEqualTo("LOT_ITEM_" + codeDate + "_00000001");
            assertThat(((Timestamp) value(jdbc, "migrate_lot_master", "receiver_date")).toInstant())
                    .isEqualTo(Instant.parse(transactionDate));
            assertThat(((Timestamp) value(jdbc, "migrate_lot_master", "create_date")).toInstant())
                    .isEqualTo(Instant.parse(transactionDate));
            assertThat(jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), Long.class)).isNull();
        });
    }

    @Test
    void newLotSequenceIsScopedToTransactionDayAndExistingMetadataRemainsUnchanged() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            receipt(sql, 2, 501, 5, 30);
            receipt(sql, 3, 502, 2, 40);
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,unit,code,"
                    + "receiver_date) VALUES(500,137,20,30,40,'EA','LOT_ITEM_00000019','2026-09-28T17:00:00Z')");
            sql.execute("INSERT INTO fixture.lot_catalog(id,company_id,code)"
                    + " VALUES(800,137,'LOT_ITEM_20261001_99999999'),(801,137,'lot_item_20261002_00000007')");

            rebuild(service);

            assertThat(jdbc.queryForList("SELECT code FROM scm_inv_service.migrate_lot_master"
                            + " WHERE company_id=137 ORDER BY id",
                    Map.of(), String.class)).containsExactly("LOT_ITEM_00000019",
                    "LOT_ITEM_20261002_00000008", "LOT_ITEM_20261003_00000001");
            assertThat(jdbc.queryForObject("SELECT receiver_date FROM scm_inv_service.migrate_lot_master WHERE id=500",
                    Map.of(), Timestamp.class).toInstant()).isEqualTo(Instant.parse("2026-09-28T17:00:00Z"));
        });
    }

    @Test
    void reservingConflictingNewLotCodeKeepsTheTransactionDatePrefix() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            rebuild(service);
            // Mô phỏng mã bị writer khác chiếm sau khi dựng workspace, trước khi khóa/chốt merge.
            sql.execute("INSERT INTO fixture.lot_catalog(id,company_id,code)"
                    + " VALUES(800,137,'LOT_ITEM_20261001_00000001')");
            InventoryResyncReplayService replay = new InventoryResyncReplayService(jdbc,
                    jdbc.getJdbcTemplate().getDataSource(), service, null, null,
                    StockCatalogTestFixture.migrationCatalog(jdbc));
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            transaction.executeWithoutResult(status -> ReflectionTestUtils.invokeMethod(replay,
                    "reserveNewLotCodes", RequestContext.of(137L, "test"), Map.of("companyId", 137L)));
            assertThat(value(jdbc, "migrate_lot_master", "code")).isEqualTo("LOT_ITEM_20261001_00000002");
        });
    }

    @Test
    void autoCodeSequenceChecksOtherItemsAndInactiveCodesButKeepsCompanyScope() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("INSERT INTO fixture.item(id,company_id,code,unit) VALUES(99,137,'OTHER','EA')");
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,code,status) VALUES"
                    + "(700,137,99,'lot_item_20261001_00000007',0),(701,138,20,'LOT_ITEM_20261001_99999999',1)");

            rebuild(service);

            assertThat(value(jdbc, "migrate_lot_master", "code")).isEqualTo("LOT_ITEM_20261001_00000008");
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE id=700",
                    Map.of(), String.class)).isEqualTo("lot_item_20261001_00000007");
        });
    }

    @Test
    void generatedAutoCodesStayUniqueAcrossHeaderPages() throws Exception {
        runFixture((sql, jdbc, service) -> {
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " SELECT n,137,'GR-'||n,'GR','GR','2026-10-01'::timestamptz"
                    + " FROM generate_series(1,201) n");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "unit,quantity,unit_cost,total_amount)"
                    + " SELECT n+1000,137,n,20,30,40,'EA',1,20,20 FROM generate_series(1,201) n");

            rebuild(service);

            assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT UPPER(code)) FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137", Map.of(), Integer.class)).isEqualTo(201);
            assertThat(jdbc.queryForObject("SELECT MAX(code) FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137", Map.of(), String.class)).isEqualTo("LOT_ITEM_20261001_00000201");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inv_transaction"
                    + " WHERE company_id=137 AND lot_id IS NOT NULL", Map.of(), Integer.class)).isZero();
        });
    }

    @Test
    void generatedAutoCodesUseDelimitedItemCodeAndShareSequenceIgnoringCase() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            receipt(sql, 2, 501, 5, 30);
            receipt(sql, 3, 502, 2, 40);
            sql.execute("UPDATE fixture.inv_header SET trans_date='2026-10-01' WHERE id IN (2,3)");
            sql.execute("UPDATE fixture.item SET code='ITEMZIMJI' WHERE id=20");
            sql.execute("INSERT INTO fixture.item(id,company_id,code,unit) VALUES"
                    + "(21,137,'itemzimji','EA'),(22,137,'ITEMZIMJI_1','EA'),(99,137,'OTHER','EA')");
            sql.execute("UPDATE fixture.inv_transaction SET item_id=21,lot_id=NULL WHERE id=102");
            sql.execute("UPDATE fixture.inv_transaction SET item_id=22 WHERE id=103");
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,code,status) VALUES"
                    + "(700,137,99,'lot_itemzimji_20261001_00000007',0)");
            sql.execute("INSERT INTO fixture.lot_catalog(id,company_id,code) VALUES"
                    + "(800,137,'LOT_ITEMZIMJI_1_20261001_00000003')");

            rebuild(service);

            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137 AND item_id=20", Map.of(), String.class))
                    .isEqualTo("LOT_ITEMZIMJI_20261001_00000008");
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137 AND item_id=21", Map.of(), String.class))
                    .isEqualTo("LOT_itemzimji_20261001_00000009");
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137 AND item_id=22", Map.of(), String.class))
                    .isEqualTo("LOT_ITEMZIMJI_1_20261001_00000004");
            assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT UPPER(code))"
                    + " FROM scm_inv_service.migrate_lot_master WHERE company_id=137", Map.of(), Integer.class))
                    .isEqualTo(3);
        });
    }

    @Test
    void existingLegacyLotCodeIsPreservedWhileNewCodesUseDelimiters() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            receipt(sql, 2, 501, 5, 30);
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,unit,code)"
                    + " VALUES(500,137,20,30,40,'EA','LOTITEM00000019')");

            rebuild(service);

            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.migrate_lot_master WHERE id=500",
                    Map.of(), String.class)).isEqualTo("LOTITEM00000019");
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.migrate_lot_master WHERE id=501",
                    Map.of(), String.class)).isEqualTo("LOT_ITEM_20261002_00000001");
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE id=500",
                    Map.of(), String.class)).isEqualTo("LOTITEM00000019");
        });
    }

    @Test
    void autoCodeSequenceOverflowFailsWithoutCommittingPartialWorkspace() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("INSERT INTO fixture.lot_catalog(id,company_id,code)"
                    + " VALUES(800,137,'LOT_ITEM_20261001_99999999')");

            assertThatThrownBy(() -> rebuild(service)).isInstanceOfSatisfying(
                    InventoryWorkspaceValidationException.class,
                    failure -> assertThat(failure.getReport().toString()).contains("vượt 8 chữ số"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137", Map.of(), Integer.class)).isZero();
        });
    }

    @Test
    void missingReceiptLotIdGeneratesMasterAndHistoryWithoutChangingSource() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_transaction SET lot_id=NULL");
            rebuild(service);
            assertThat(jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), Long.class)).isNull();
            assertThat(jdbc.queryForObject("SELECT id FROM scm_inv_service.migrate_lot_master WHERE company_id=137",
                    Map.of(), Long.class)).isPositive();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_item_warehouse"
                            + " WHERE company_id=137",
                    Map.of(), Integer.class)).isEqualTo(1);
        });
    }

    @Test
    void transferRebuildsBothLotsAndWarehouseSidesWithInheritedExpiry() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_transaction SET manufactured_at='2026-09-01',expired_at='2027-09-02'");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " VALUES(2,137,'TRANSFER-2','TRANSFER','TRANSFER','2026-10-02')");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,unit,quantity,unit_cost,unit_cost_at_time,ref_type,ref_code)"
                    + " VALUES(201,137,2,20,30,40,500,'EA',4,999,20,'source','PAIR-1'),"
                    + "(202,137,2,20,30,41,501,'EA',4,999,20,'target','PAIR-1')");
            rebuild(service);
            assertThat(jdbc.queryForList("SELECT id,available FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137 ORDER BY id", Map.of()))
                    .extracting(row -> row.get("available").toString()).containsExactly("6", "4");
            assertThat(jdbc.queryForList("SELECT on_hand FROM scm_inv_service.migrate_item_warehouse"
                    + " WHERE company_id=137 ORDER BY warehouse_id", Map.of()))
                    .extracting(row -> row.get("on_hand").toString()).containsExactly("6", "4");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_lot_master"
                            + " WHERE company_id=137 AND manufactured_at='2026-09-01' AND expired_date='2027-09-02'",
                    Map.of(), Integer.class)).isEqualTo(2);
        });
    }

    @Test
    void cancellationReplaysBackToZeroAndDeactivatesTheRecoveredLot() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            receipt(sql, 2, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_header SET ref_type='DOCUMENT-CANCEL' WHERE id=2");
            rebuild(service);
            assertDecimal(jdbc, "migrate_lot_master", "available", "0");
            assertDecimal(jdbc, "migrate_item_warehouse", "on_hand", "0");
            assertThat(value(jdbc, "migrate_lot_master", "status")).isEqualTo(0);
            assertThat(jdbc.queryForObject("SELECT command FROM scm_inv_service.migrate_lot_history"
                    + " WHERE company_id=137 AND inv_header_id=2", Map.of(), String.class)).isEqualTo("DECREASE");
        });
    }

    @Test
    void receiptComesBeforeIssueInTheSameBusinessDayEvenWhenIssueHasTheEarlierIdAndTime() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 2, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_header SET trans_date='2026-10-02 08:00:00' WHERE id=2");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " VALUES(1,137,'GI-1','GI','GI','2026-10-02 00:00:00')");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,"
                    + "item_id,site_id,warehouse_id,lot_id,unit,quantity,unit_cost_at_time)"
                    + " VALUES(201,137,1,101,20,30,40,500,'EA',4,20)");
            rebuild(service);
            assertDecimal(jdbc, "migrate_lot_master", "available", "6");
            assertDecimal(jdbc, "migrate_item_warehouse", "on_hand", "6");
        });
    }

    @Test
    void checkModeCreatesWorkspaceButDoesNotRebuildData() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            service.rebuild(137L, "test", WacRecalculateRequest.builder().check(true).rebuildFromHeader(true).build(),
                    Set.of("ITEM_WAREHOUSE", "LOT"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137", Map.of(), Integer.class)).isZero();
        });
    }

    @Test
    void sharedLotKeepsItsBalanceAcrossHeaderPages() throws Exception {
        runFixture((sql, jdbc, service) -> {
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " SELECT n,137,'GR-'||n,'GR','GR','2026-10-01' FROM generate_series(1,201) n");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,unit,quantity,unit_cost) SELECT n+1000,137,n,20,30,40,500,'EA',1,"
                    + "CASE WHEN n=201 THEN 40 ELSE 20 END FROM generate_series(1,201) n");
            rebuild(service);
            assertDecimal(jdbc, "migrate_lot_master", "available", "201");
            assertDecimal(jdbc, "migrate_lot_master", "quantity", "201");
            assertThat(new BigDecimal(value(jdbc, "migrate_lot_master", "unit_cost").toString()))
                    .isEqualByComparingTo(new BigDecimal("4040").divide(new BigDecimal("201"),
                            MigrationConstants.DECIMAL_CONTEXT));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_lot_history"
                    + " WHERE company_id=137", Map.of(), Integer.class)).isEqualTo(201);
        });
    }

    @Test
    void orphanHistoriesKeepOriginalMasterAndHistoryIds() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("INSERT INTO fixture.lot_history(id,company_id,lot_id,inv_header_id,inv_transaction_id,"
                    + "item_id,site_id,warehouse_id,unit,command,action,quantity,available,unit_cost,trans_date)"
                    + " VALUES(700,137,500,1,101,20,30,40,'EA','INCREASE','GR',10,10,20,'2026-10-01')");
            sql.execute("INSERT INTO fixture.item_warehouse_history(id,company_id,item_warehouse_id,inv_header_id,"
                    + "inv_transaction_id,item_id,site_id,warehouse_id,unit,command,action,quantity,on_hand,"
                    + "available,allocated,trans_date)"
                    + " VALUES(701,137,600,1,101,20,30,40,'EA','INCREASE','GR',10,10,8,2,'2026-10-01')");
            rebuild(service);
            assertThat(value(jdbc, "migrate_lot_history", "id")).isEqualTo(700L);
            assertThat(value(jdbc, "migrate_item_warehouse_history", "id")).isEqualTo(701L);
            assertThat(value(jdbc, "migrate_item_warehouse", "id")).isEqualTo(600L);
            assertDecimal(jdbc, "migrate_lot_master", "available", "10");
            assertDecimal(jdbc, "migrate_item_warehouse_history", "available", "10");
            assertDecimal(jdbc, "migrate_item_warehouse", "available", "10");
        });
    }

    @Test
    void legacyReceiptWithNoExpirySnapshotDoesNotTakeTodaysCatalogDates() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_transaction SET selected_lot_catalog_id=800");
            sql.execute("INSERT INTO fixture.lot_catalog(id,company_id,code,manufactured_at,expired_at)"
                    + " VALUES(800,137,'MANUAL-1','2026-09-01','2027-09-02')");
            rebuild(service);
            assertThat(value(jdbc, "migrate_lot_master", "manufactured_at")).isNull();
            assertThat(value(jdbc, "migrate_lot_master", "expired_date")).isNull();
        });
    }

    @Test
    void existingMasterWithoutHistoryDoesNotAddItsEndingBalanceToDocumentReceiptsAgain() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,unit,code,"
                    + "quantity,available,unit_cost) VALUES(500,137,20,30,40,'EA','OLD-CODE',99,99,20)");
            sql.execute("INSERT INTO fixture.item_warehouse(id,company_id,item_id,site_id,warehouse_id,unit,"
                    + "on_hand,available) VALUES(600,137,20,30,40,'EA',99,99)");
            rebuild(service);
            assertDecimal(jdbc, "migrate_lot_master", "available", "10");
            assertDecimal(jdbc, "migrate_item_warehouse", "on_hand", "10");
            assertThat(value(jdbc, "migrate_lot_master", "code")).isEqualTo("OLD-CODE");
            assertThat(value(jdbc, "migrate_item_warehouse", "id")).isEqualTo(600L);
        });
    }

    @Test
    void sourceLotIdOwnedByAnotherCompanyRollsBackWarehouseRecovery() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,unit,code)"
                    + " VALUES(500,138,20,30,40,'EA','OTHER-TENANT')");
            assertThatThrownBy(() -> rebuild(service)).hasMessageContaining("another company");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_item_warehouse"
                    + " WHERE company_id=137", Map.of(), Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE id=500",
                    Map.of(), String.class)).isEqualTo("OTHER-TENANT");
        });
    }

    @Test
    void receiptValueSurvivesCostRoundingAcrossThreePages() throws Exception {
        runFixture((sql, jdbc, service) -> {
            sql.execute("ALTER TABLE fixture.migrate_lot_master ALTER COLUMN unit_cost TYPE NUMERIC(38,6),"
                    + " ALTER COLUMN total_amount TYPE NUMERIC(38,6)");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " SELECT n,137,'GR-'||n,'GR','GR','2026-10-01' FROM generate_series(1,401) n");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,unit,quantity,unit_cost) SELECT n+1000,137,n,20,30,40,500,'EA',"
                    + "CASE WHEN n=1 THEN 2 ELSE 1 END,CASE WHEN n IN (200,401) THEN 40 ELSE 20 END"
                    + " FROM generate_series(1,401) n");
            rebuild(service);
            assertDecimal(jdbc, "migrate_lot_master", "available", "402");
            assertDecimal(jdbc, "migrate_lot_master", "total_amount", "8080");
            assertThat(new BigDecimal(value(jdbc, "migrate_lot_master", "unit_cost").toString()))
                    .isEqualByComparingTo(new BigDecimal("8080").divide(new BigDecimal("402"),
                            MigrationConstants.DECIMAL_CONTEXT).setScale(6, RoundingMode.HALF_UP));
        });
    }

    @Test
    void recoversMissingRateFromMatchingSnapshotsWithoutChangingConfiguration() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 2, 60);
            sql.execute("UPDATE fixture.inv_transaction SET unit='BOX',base_unit='EA',base_quantity=6");
            sql.execute("INSERT INTO fixture.lot_history(id,company_id,inv_header_id,inv_transaction_id,lot_id,"
                    + "item_id,site_id,warehouse_id,unit,quantity,available,command,unit_cost,total_amount)"
                    + " VALUES(700,137,1,101,500,20,30,40,'EA',6,6,'INCREASE',20,120)");
            Map<String, Object> result = rebuild(service);
            assertThat((List<?>) result.get("recoveredUnitConversions")).hasSize(1);
            assertDecimal(jdbc, "migrate_lot_master", "available", "6");
            assertDecimal(jdbc, "migrate_item_warehouse", "on_hand", "6");
            assertDecimal(jdbc, "migrate_lot_master", "unit_cost", "20");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.item_exchange",
                    Map.of(), Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT quantity FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("2");
        });
    }

    @Test
    void lateApprovedBackdatedReceiptDoesNotCreateAnArtificialOpeningBalance() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            receipt(sql, 2, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_header SET trans_date='2026-09-01' WHERE id=2");
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,unit,code,"
                    + "inv_header_id,inv_transaction_id,quantity,available,unit_cost,total_amount)"
                    + " VALUES(500,137,20,30,40,'EA','OLD-CODE',1,101,20,20,20,400)");
            sql.execute("INSERT INTO fixture.item_warehouse(id,company_id,item_id,site_id,warehouse_id,unit,"
                    + "on_hand,available,allocated) VALUES(600,137,20,30,40,'EA',20,20,0)");
            sql.execute("INSERT INTO fixture.lot_history(id,company_id,lot_id,inv_header_id,inv_transaction_id,"
                    + "item_id,site_id,warehouse_id,unit,quantity,available,command,unit_cost,total_amount,create_date)"
                    + " VALUES(700,137,500,1,101,20,30,40,'EA',10,10,'INCREASE',20,200,'2026-10-03'),"
                    + "(701,137,500,2,102,20,30,40,'EA',10,20,'INCREASE',20,200,'2026-10-04')");
            sql.execute("INSERT INTO fixture.item_warehouse_history(id,company_id,item_warehouse_id,inv_header_id,"
                    + "inv_transaction_id,item_id,site_id,warehouse_id,unit,quantity,on_hand,available,allocated,"
                    + "command,create_date) VALUES(800,137,600,1,101,20,30,40,'EA',10,10,10,0,'INCREASE','2026-10-03'),"
                    + "(801,137,600,2,102,20,30,40,'EA',10,20,20,0,'INCREASE','2026-10-04')");
            rebuild(service);
            assertDecimal(jdbc, "migrate_lot_master", "available", "20");
            assertDecimal(jdbc, "migrate_item_warehouse", "on_hand", "20");
            assertThat(jdbc.queryForList("SELECT available FROM scm_inv_service.migrate_lot_history"
                    + " WHERE company_id=137 ORDER BY trans_date", Map.of()))
                    .extracting(row -> row.get("available").toString()).containsExactly("10", "20");
        });
    }

    @Test
    void recoversLegacyRateFromLotMovementEvidenceWhenTransactionSnapshotIsAbsent() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 2, 60);
            sql.execute("UPDATE fixture.inv_transaction SET unit='BOX'");
            sql.execute("INSERT INTO fixture.lot_history(id,company_id,inv_header_id,inv_transaction_id,lot_id,"
                    + "item_id,site_id,warehouse_id,unit,quantity,available,command,unit_cost,total_amount)"
                    + " VALUES(700,137,1,101,500,20,30,40,'EA',6,6,'INCREASE',20,120)");
            rebuild(service);
            assertDecimal(jdbc, "migrate_lot_master", "available", "6");
            assertDecimal(jdbc, "migrate_lot_master", "total_amount", "120");
        });
    }

    @Test
    void conflictingOrMissingUnitEvidenceReportsDocumentAndItemAndRollsBack() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 2, 60);
            sql.execute("UPDATE fixture.inv_transaction SET unit='BOX',base_unit='EA',base_quantity=6");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,"
                    + "lot_id,item_id,site_id,warehouse_id,unit,quantity,unit_cost)"
                    + " VALUES(201,137,1,101,500,20,30,40,'EA',8,15)");
            assertThatThrownBy(() -> rebuild(service)).isInstanceOfSatisfying(
                    InventoryWorkspaceValidationException.class, exception -> {
                        assertThat(exception.getReport().get("totalErrors")).isEqualTo(1L);
                        assertThat(exception.getReport().get("issues").toString())
                                .contains("GR-1", "ITEM", "BOX", "EA", "UNIT_CONVERSION");
                    });
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_item_warehouse"
                    + " WHERE company_id=137", Map.of(), Integer.class)).isZero();
        });
    }

    @Test
    void invalidConfiguredZeroRateCannotMaskAnExactRecoveredSnapshot() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 2, 60);
            sql.execute("UPDATE fixture.inv_transaction SET unit='BOX',base_unit='EA',base_quantity=6");
            sql.execute("INSERT INTO fixture.item_exchange(id,company_id,item_id,from_unit,to_unit,rate)"
                    + " VALUES(800,137,20,'BOX','EA',0)");
            rebuild(service);
            assertDecimal(jdbc, "migrate_lot_master", "available", "6");
            assertThat(jdbc.queryForObject("SELECT rate FROM scm_inv_service.item_exchange WHERE id=800",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("0");
        });
    }

    @Test
    void nonTerminatingRecoveredRateIsReportedInsteadOfSilentlyRounding() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 3, 20);
            sql.execute("UPDATE fixture.inv_transaction SET unit='BOX',base_unit='EA',base_quantity=1");
            assertThatThrownBy(() -> rebuild(service)).isInstanceOfSatisfying(
                    InventoryWorkspaceValidationException.class,
                    exception -> assertThat(exception.getReport().toString()).contains("UNIT_CONVERSION", "GR-1"));
        });
    }

    @Test
    void gateReportsBrokenFormulaAndTimelineWithDocumentAndItem() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            receipt(sql, 2, 500, 10, 20);
            rebuild(service);
            sql.execute("UPDATE fixture.migrate_item_warehouse_history SET on_hand=5,allocated=6,available=-1"
                    + " WHERE company_id=137 AND inv_header_id=2");
            Map<String, Object> report = new InventoryWorkspaceValidator(jdbc).inspect(137L,
                    Set.of("ITEM_WAREHOUSE", "LOT"), 1, null,
                    rows -> StockCatalogTestFixture.migrationCatalog(jdbc)
                            .enrichCatalogMaps(RequestContext.of(137L, "tester"), rows));
            assertThat(report.get("readyToMerge")).isEqualTo(false);
            assertThat(report.get("issues").toString()).contains("HISTORY_BALANCE", "HISTORY_SEQUENCE", "GR-2", "ITEM");
            assertThatThrownBy(() -> new InventoryWorkspaceValidator(jdbc).requireValid(report))
                    .isInstanceOf(InventoryWorkspaceValidationException.class);
        });
    }

    @Test
    void obsoleteReceiptMasterIsExcludedFromCleanWorkspaceWithoutChangingSource() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,unit,code,"
                    + "inv_header_id,inv_transaction_id,quantity,available,unit_cost,total_amount)"
                    + " VALUES(501,137,20,30,40,'EA','OLD-DUPLICATE',1,101,10,2,20,40)");
            rebuild(service);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_lot_master WHERE id=501",
                    Map.of(), Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT available FROM scm_inv_service.lot_master WHERE id=501",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("2");
        });
    }

    @Test
    void duplicateMasterWithHeldAllocationIsReportedAndNeverSilentlyRetired() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,unit,code,"
                    + "inv_header_id,inv_transaction_id,quantity,available,unit_cost,total_amount)"
                    + " VALUES(501,137,20,30,40,'EA','OLD-DUPLICATE',1,101,10,2,20,40)");
            sql.execute("INSERT INTO fixture.item_warehouse_allocation(id,company_id,item_id,site_id,warehouse_id,"
                    + "lot_id,type,state,remaining_quantity) VALUES(900,137,20,30,40,501,'REQ_GI','HOLD',1)");
            rebuild(service);
            Map<String, Object> report = new InventoryLotReferenceMerge(jdbc, List.of(),
                    service.loadCatalog(RequestContext.of(137L, "tester"))).inspect(137L, 20);
            assertThat(report.get("readyToMerge")).isEqualTo(false);
            assertThat(report.get("issues").toString()).contains("inventory_migrate_lot_reference_missing", "501");
            assertThat(jdbc.queryForObject("SELECT available FROM scm_inv_service.lot_master WHERE id=501",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("2");
        });
    }

    @Test
    void reportsBothNegativeWarehouseAndLotTimelinesAndRollsBackTogether() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 2, 500, 10, 20);
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " VALUES(1,137,'GI-BEFORE-GR','GI','GI','2026-09-01')");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,"
                    + "item_id,site_id,warehouse_id,lot_id,unit,quantity,unit_cost_at_time)"
                    + " VALUES(201,137,1,101,20,30,40,500,'EA',4,20)");
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,unit,code,"
                    + "quantity,available,unit_cost,total_amount) VALUES(500,137,20,30,40,'EA','SOURCE',10,6,20,120)");
            sql.execute("INSERT INTO fixture.lot_history(id,company_id,lot_id,inv_header_id,inv_transaction_id,"
                    + "item_id,site_id,warehouse_id,unit,quantity,available,command,unit_cost,total_amount,create_date)"
                    + " VALUES(700,137,500,2,102,20,30,40,'EA',10,10,'INCREASE',20,200,'2026-10-03')");
            assertThatThrownBy(() -> rebuild(service)).isInstanceOfSatisfying(
                    InventoryWorkspaceValidationException.class, exception -> {
                        assertThat(exception.getReport().get("totalErrors")).isEqualTo(2L);
                        assertThat((List<?>) exception.getReport().get("issues")).hasSize(2);
                        assertThat(exception.getReport().toString()).contains("migrate_item_warehouse_history",
                                "migrate_lot_history", "GI-BEFORE-GR", "2026-09-01");
                    });
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_lot_history"
                    + " WHERE company_id=137", Map.of(), Integer.class)).isZero();
        });
    }

    @Test
    void generatedReceiptLotIsAppliedToFollowingIssueAdjustmentTransferAndMergeAtomically() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_transaction SET lot_id=NULL WHERE id=101");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date) VALUES"
                    + "(2,137,'GI-2','GI','GI','2026-10-02'),(3,137,'ADJ-3','ADJ-OUT','ADJ-OUT','2026-10-03'),"
                    + "(4,137,'TRANSFER-4','TRANSFER','TRANSFER','2026-10-04')");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,unit,quantity,unit_cost) VALUES(102,137,2,20,30,40,NULL,'EA',2,20),"
                    + "(103,137,3,20,30,40,NULL,'EA',1,20)");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,unit,quantity,unit_cost_at_time,ref_type,ref_code) VALUES"
                    + "(201,137,4,20,30,40,777,'EA',3,20,'source','PAIR'),"
                    + "(202,137,4,20,30,41,NULL,'EA',3,20,'target','PAIR')");
            rebuild(service);
            Long receiptLot = jdbc.queryForObject("SELECT id FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137 AND warehouse_id=40", Map.of(), Long.class);
            assertThat(receiptLot).isPositive().isNotEqualTo(777L);
            assertThat(jdbc.queryForObject("SELECT available FROM scm_inv_service.migrate_lot_master"
                    + " WHERE id=:id", Map.of("id", receiptLot), BigDecimal.class)).isEqualByComparingTo("4");
            InventoryLotReferenceMerge references = new InventoryLotReferenceMerge(jdbc, List.of(),
                    service.loadCatalog(RequestContext.of(137L, "tester")));
            assertThat(references.inspect(137L, 20).get("readyToMerge")).isEqualTo(true);
            sql.execute("INSERT INTO fixture.migrate_item_site"
                    + "(id,company_id,item_id,site_id,unit,available,average_cost)"
                    + " VALUES(6000,137,20,0,'EA',7,20)");
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,unit,code)"
                    + " VALUES(999,137,20,30,40,'EA','OBSOLETE')");
            InventoryV2MergeService merge =
                    new InventoryV2MergeService(jdbc, service, null, StockCatalogTestFixture.migrationCatalog(jdbc));
            assertThat(merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(true).build()).get("readyToMerge")).isEqualTo(true);
            sql.execute("UPDATE fixture.inv_transaction SET quantity=3 WHERE id=102");
            assertThatThrownBy(() -> merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(true).build()))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class,
                            failure -> assertThat(failure.getReport().toString())
                                    .contains("inventory_migrate_lot_source_changed"));
            sql.execute("UPDATE fixture.inv_transaction SET quantity=2 WHERE id=102");
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            transaction.executeWithoutResult(status -> {
                merge.merge(RequestContext.of(137L, "test"), InventoryV2MergeRequest.builder().check(false).build());
                status.setRollbackOnly();
            });
            assertThat(jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), Long.class)).isNull();
            transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(false).build()));
            for (long id : List.of(101L, 102L, 103L)) {
                assertThat(jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=:id",
                        Map.of("id", id), Long.class)).isEqualTo(receiptLot);
            }
            assertThat(jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.lot_transaction WHERE id=201",
                    Map.of(), Long.class)).isEqualTo(receiptLot);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master WHERE id=999",
                    Map.of(), Integer.class)).isZero();
            transaction.executeWithoutResult(status -> merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(false).build()));
            assertThat(jdbc.queryForObject("SELECT version FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), Long.class)).isEqualTo(1L);
        });
    }

    @Test
    void missingIssueLotWithTwoEligibleReceiptsReturnsCandidatesAndRollsBack() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            receipt(sql, 2, 501, 10, 20);
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " VALUES(3,137,'AMBIGUOUS-GI','GI','GI','2026-10-03')");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "unit,quantity,unit_cost) VALUES(103,137,3,20,30,40,'EA',2,20)");
            assertThatThrownBy(() -> rebuild(service)).isInstanceOfSatisfying(
                    InventoryWorkspaceValidationException.class,
                    exception -> assertThat(exception.getReport().toString())
                            .contains("AMBIGUOUS-GI", "inventory_migrate_lot_identity_ambiguous", "500", "501"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137", Map.of(), Integer.class)).isZero();
        });
    }

    @Test
    void fullWacFromHeadersBuildsEveryPairFromZeroAndMergeChecksGeneratedLotLinks() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_transaction SET lot_id=NULL");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " VALUES(2,137,'GI-2','GI','GI','2026-10-02')");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "unit,quantity,unit_cost) VALUES(102,137,2,20,30,40,'EA',4,20)");
            sql.execute(
                    "INSERT INTO fixture.inv_accounting(id,company_id,inv_transaction_id,type,accounting,amount) VALUES"
                            + "(301,137,101,'DEBIT','156',200),(302,137,101,'CREDIT','331',200),"
                            + "(303,137,102,'DEBIT','632',80),(304,137,102,'CREDIT','156',80)");
            String schema = fixtureSchema(jdbc);
            sql.execute(Files.readString(
                            Path.of("src/main/resources/db/migration/V20261030_04__inventory_revaluation_audit.sql"))
                    .replace("scm_inv_service", schema));
            WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
            ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", service);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            Map<String, Object> result = transaction.execute(status -> wac.recalculateAll(
                    RequestContext.of(137L, "test"),
                    WacRecalculateRequest.builder().targetTable("v2").useProd(true).rebuildFromHeader(true)
                            .rebuildPairs(List.of("LOT")).build()));
            assertThat(result.get("rebuildPairs")).isEqualTo(Set.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"));
            assertDecimal(jdbc, "migrate_item_site", "available", "6");
            assertDecimal(jdbc, "migrate_item_site", "average_cost", "20");
            assertDecimal(jdbc, "migrate_item_warehouse", "on_hand", "6");
            assertDecimal(jdbc, "migrate_lot_master", "available", "6");
            InvHeaderWriter writer =
                    new InvHeaderWriter(jdbc.getJdbcTemplate().getDataSource(), mock(EntityManager.class),
                            mock(HistoricalStockValidator.class), mock(InventoryDocumentValidator.class));
            ReflectionTestUtils.setField(writer, "schema", schema);
            InventoryWorkspaceValuation valuation = new InventoryWorkspaceValuation(jdbc, writer,
                    mock(RedisLockService.class));
            Map<String, Object> merge = transaction.execute(
                    status -> new InventoryV2MergeService(jdbc, service, valuation,
                            StockCatalogTestFixture.migrationCatalog(jdbc)).merge(
                            RequestContext.of(137L, "test"),
                            InventoryV2MergeRequest.builder().check(true).build()));
            assertThat(merge.get("readyToMerge")).isEqualTo(true);
            sql.execute("UPDATE fixture.migrate_item_site SET available=7 WHERE company_id=137");
            Map<String, Object> invalid = new InventoryWorkspaceValidator(jdbc)
                    .inspect(137L, Set.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"), 20, null,
                            rows -> StockCatalogTestFixture.migrationCatalog(jdbc)
                                    .enrichCatalogMaps(RequestContext.of(137L, "tester"), rows));
            assertThat(invalid.get("issues").toString()).contains("SITE_WAREHOUSE_BALANCE", "ITEM");
        });
    }

    @Test
    void schemaPreparationSurvivesDataRollbackAndAlwaysLeavesSixEmptyTables() throws Exception {
        runFixture((sql, jdbc, service) -> {
            for (String table : List.of("item_site", "item_site_history", "item_warehouse", "item_warehouse_history",
                    "lot_master", "lot_history")) {
                sql.execute("DROP TABLE IF EXISTS fixture.migrate_" + table);
            }
            receipt(sql, 1, 500, 10, 20);
            sql.execute("UPDATE fixture.inv_transaction SET unit=NULL");
            DataSourceTransactionManager manager = new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource());
            ProxyFactory proxy = new ProxyFactory(
                    new InventoryV2RebuildService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc)));
            proxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
            InventoryV2RebuildService proxied = (InventoryV2RebuildService) proxy.getProxy();
            TransactionTemplate transaction = new TransactionTemplate(manager);
            assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
                proxied.prepareWorkspace();
                rebuild(proxied);
            })).isInstanceOf(InventoryWorkspaceValidationException.class);
            for (String table : List.of("item_site", "item_site_history", "item_warehouse", "item_warehouse_history",
                    "lot_master", "lot_history")) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_" + table,
                        Map.of(), Integer.class)).isZero();
            }
        });
    }

    @Test
    void approvedBaseSnapshotWinsOverLaterConfiguredRateForPhysicalAndSiteRebuild() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 2, 60);
            sql.execute("UPDATE fixture.inv_transaction SET unit='BOX',base_unit='EA',base_quantity=6");
            sql.execute("INSERT INTO fixture.item_exchange(id,company_id,item_id,from_unit,to_unit,rate)"
                    + " VALUES(800,137,20,'BOX','EA',5)");
            sql.execute("INSERT INTO fixture.inv_accounting(id,company_id,inv_transaction_id,type,accounting,amount)"
                    + " VALUES(301,137,101,'DEBIT','156',120),(302,137,101,'CREDIT','331',120)");
            WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
            ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", service);
            TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                    jdbc.getJdbcTemplate().getDataSource()));
            transaction.executeWithoutResult(status -> wac.recalculateAll(RequestContext.of(137L, "test"),
                    WacRecalculateRequest.builder().rebuildFromHeader(true).build()));
            assertDecimal(jdbc, "migrate_lot_master", "available", "6");
            assertDecimal(jdbc, "migrate_item_site", "available", "6");
            assertDecimal(jdbc, "migrate_item_site", "average_cost", "20");
        });
    }

    @Test
    void issueWithObsoleteLotIdFollowsTheUniqueReplacementOfItsReceipt() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,unit,code,"
                    + "inv_header_id,inv_transaction_id,quantity,available,unit_cost,total_amount)"
                    + " VALUES(500,137,20,30,40,'EA','ACTUAL',1,101,10,6,20,120),"
                    + "(501,137,20,30,40,'EA','OBSOLETE',1,101,10,4,20,80)");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " VALUES(2,137,'GI-OLD-LOT','GI','GI','2026-10-02')");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,unit,quantity,unit_cost_at_time) VALUES(201,137,2,20,30,40,501,'EA',4,20)");
            rebuild(service);
            assertDecimal(jdbc, "migrate_lot_master", "available", "6");
            assertThat(value(jdbc, "migrate_lot_master", "id")).isEqualTo(500L);
            assertThat(jdbc.queryForObject("SELECT old_data FROM scm_inv_service.migrate_lot_history"
                    + " WHERE company_id=137 AND inv_header_id=2", Map.of(), String.class))
                    .contains("RECEIPT_REFERENCE", "501");
            assertThat(new InventoryLotReferenceMerge(jdbc, List.of(),
                    service.loadCatalog(RequestContext.of(137L, "tester"))).inspect(137L, 20)
                    .get("readyToMerge")).isEqualTo(true);
        });
    }

    private static Map<String, Object> rebuild(InventoryV2RebuildService service) {
        return service.rebuild(137L, "test", WacRecalculateRequest.builder().check(false).useProd(false)
                .rebuildFromHeader(true).build(), Set.of("ITEM_WAREHOUSE", "LOT"));
    }

    private static String fixtureSchema(NamedParameterJdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT tableoid::regclass::text FROM scm_inv_service.inv_header LIMIT 1",
                Map.of(), String.class).split("\\.")[0];
    }

    private static Object value(NamedParameterJdbcTemplate jdbc, String table, String column) {
        return jdbc.queryForList("SELECT " + column + " FROM scm_inv_service." + table
                + " WHERE company_id=137", Map.of()).getFirst().get(column);
    }

    private static void assertDecimal(NamedParameterJdbcTemplate jdbc, String table, String column, String expected) {
        assertThat(new BigDecimal(value(jdbc, table, column).toString())).isEqualByComparingTo(expected);
    }

    private static void receipt(Statement sql, long header, long lot, int quantity, int cost) throws Exception {
        sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date) VALUES("
                + header + ",137,'GR-" + header + "','GR','GR','2026-10-0" + header + "')");
        sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                + "lot_id,unit,quantity,unit_cost,total_amount) VALUES(" + (header + 100) + ",137," + header
                + ",20,30,40," + lot + ",'EA'," + quantity + "," + cost + "," + quantity * cost + ")");
    }

    static void runFixture(Scenario scenario) throws Exception {
        String url = System.getenv("WAC_TEST_DB_URL");
        assertThat(url).startsWith("jdbc:postgresql://127.0.0.1:").contains("/scm_wac_it");
        DriverManagerDataSource source = new DriverManagerDataSource(url, System.getenv("WAC_TEST_DB_USER"), "");
        String schema = "wac_rebuild_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = source.getConnection(); Statement raw = connection.createStatement()) {
            try (ResultSet check = raw.executeQuery("SELECT current_database(),current_setting('data_directory')")) {
                assertThat(check.next()).isTrue();
                assertThat(check.getString(1)).isEqualTo("scm_wac_it");
                assertThat(Path.of(check.getString(2)).toRealPath())
                        .isEqualTo(Path.of(System.getenv("WAC_TEST_DATA_DIRECTORY")).toRealPath());
            }
            try {
                createTables(raw, schema);
                NamedParameterJdbcTemplate jdbc = fixtureJdbc(source, schema);
                InventoryV2RebuildService service =
                        new InventoryV2RebuildService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
                for (String table : List.of("lot_master", "lot_history", "item_warehouse", "item_warehouse_history")) {
                    service.ensureTable("migrate_" + table);
                    raw.execute("INSERT INTO " + schema + ".migrate_" + table
                            + "(id,company_id,available) VALUES(9999,138,77)");
                }
                TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
                // Dữ liệu fixture commit riêng; chỉ các writer thật của service nằm trong transaction cần kiểm tra.
                InventoryV2RebuildService transactional =
                        new InventoryV2RebuildService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc)) {
                            @Override
                            public Map<String, Object> rebuild(Long companyId, String requester,
                                                               WacRecalculateRequest request,
                                                               Set<String> pairs) {
                                return transaction.execute(
                                        status -> super.rebuild(companyId, requester, request, pairs));
                            }
                        };
                Statement fixture = (Statement) Proxy.newProxyInstance(
                        Statement.class.getClassLoader(), new Class<?>[]{Statement.class}, (proxy, method, args) -> {
                            if (args != null && args.length > 0 && args[0] instanceof String sql) {
                                args[0] = sql.replace("fixture.", schema + ".");
                            }
                            return method.invoke(raw, args);
                        });
                scenario.run(fixture, jdbc, transactional);
            } finally {
                raw.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    private static NamedParameterJdbcTemplate fixtureJdbc(DataSource source, String schema) {
        return new NamedParameterJdbcTemplate(source) {
            @Override
            public void query(String sql, Map<String, ?> params, RowCallbackHandler callback) {
                Map<String, Object> scoped = new HashMap<>(params);
                if ("scm_inv_service".equals(scoped.get("schema"))) {
                    scoped.put("schema", schema);
                }
                super.query(sql.replace("scm_inv_service", schema), scoped, callback);
            }

            @Override
            public <T> T execute(String sql, Map<String, ?> params, PreparedStatementCallback<T> callback) {
                return super.execute(sql.replace("scm_inv_service", schema), params, callback);
            }

            @Override
            public int update(String sql, Map<String, ?> params) {
                return super.update(sql.replace("scm_inv_service", schema), params);
            }

            @Override
            public List<Map<String, Object>> queryForList(String sql, Map<String, ?> params) {
                return super.queryForList(sql.replace("scm_inv_service", schema), params);
            }

            @Override
            public <T> List<T> queryForList(String sql, Map<String, ?> params, Class<T> type) {
                Map<String, Object> scoped = new HashMap<>(params);
                if ("scm_inv_service".equals(scoped.get("schema"))) {
                    scoped.put("schema", schema);
                }
                return super.queryForList(sql.replace("scm_inv_service", schema), scoped, type);
            }

            @Override
            public Map<String, Object> queryForMap(String sql, Map<String, ?> params) {
                return super.queryForMap(sql.replace("scm_inv_service", schema), params);
            }

            @Override
            public <T> T queryForObject(String sql, Map<String, ?> params, Class<T> type) {
                Map<String, Object> scoped = new HashMap<>(params);
                for (String key : List.of("tableName", "runTable", "changeTable")) {
                    if (scoped.get(key) instanceof String table) {
                        scoped.put(key, table.replace("scm_inv_service", schema));
                    }
                }
                return super.queryForObject(sql.replace("scm_inv_service", schema), scoped, type);
            }

            @Override
            public int[] batchUpdate(String sql, SqlParameterSource[] batch) {
                return super.batchUpdate(sql.replace("scm_inv_service", schema), batch);
            }
        };
    }

    private static void createTables(Statement sql, String schema) throws Exception {
        sql.execute("CREATE SCHEMA " + schema);
        // Superset cột fixture của bốn bảng kho và các nguồn chứng từ; PostgreSQL thật kiểm tra CTE/bind/write.
        String columns = "id BIGINT PRIMARY KEY,company_id BIGINT NOT NULL,"
                + "status INT DEFAULT 1,version BIGINT DEFAULT 0,"
                + "create_by VARCHAR,update_by VARCHAR,create_date TIMESTAMPTZ DEFAULT NOW(),modified_date TIMESTAMPTZ,"
                + "item_id BIGINT,site_id BIGINT,warehouse_id BIGINT,location_id BIGINT,"
                + "location_type VARCHAR,unit VARCHAR,base_unit VARCHAR,base_quantity NUMERIC,name VARCHAR,"
                + "parent_id BIGINT,parent_type VARCHAR,old_data TEXT,average_cost NUMERIC,"
                + "last_cost NUMERIC,item_site_id BIGINT,"
                + "config TEXT,pricing_method VARCHAR DEFAULT 'MOVING_AVERAGE',transaction_ids TEXT,data TEXT,"
                + "goods_group_id BIGINT,account_id VARCHAR,expiry_managed BOOLEAN,expiry_calculation_method VARCHAR,"
                + "expiry_days INT,expiry_policy_version BIGINT,use_manual_lot BOOLEAN,application VARCHAR,"
                + "code VARCHAR,type VARCHAR,trans_type VARCHAR,transaction VARCHAR,trans_code VARCHAR,action VARCHAR,"
                + "command VARCHAR,ref_type VARCHAR,ref_code VARCHAR,ref_id BIGINT,inv_header_id BIGINT,"
                + "inv_transaction_id BIGINT,lot_transaction_id BIGINT,lot_id BIGINT,item_warehouse_id BIGINT,"
                + "lot_catalog_id BIGINT,lot_binding_id BIGINT,selected_lot_catalog_id BIGINT,index BIGINT,"
                + "trans_date TIMESTAMPTZ,receiver_date TIMESTAMPTZ,manufactured_at TIMESTAMPTZ,"
                + "expired_date TIMESTAMPTZ,"
                + "expired_at TIMESTAMPTZ,quantity NUMERIC,available NUMERIC,on_hand NUMERIC,allocated NUMERIC,"
                + "allocated_so NUMERIC,allocated_gi NUMERIC,allocated_transfer NUMERIC,"
                + "quantity_po NUMERIC,quantity_pp NUMERIC,unit_cost NUMERIC,unit_cost_at_time NUMERIC,"
                +
                "standard_cost NUMERIC,total_amount NUMERIC,amount NUMERIC,accounting VARCHAR,coa_id BIGINT,sob_id BIGINT,"
                +
                "cost_variance_amount NUMERIC,period VARCHAR,document_date TIMESTAMPTZ,cancelled BOOLEAN,canceled BOOLEAN,"
                + "month_date DATE,opening_qty NUMERIC,import_qty NUMERIC,export_qty NUMERIC,closing_qty NUMERIC,"
                + "opening_amount NUMERIC,import_amount NUMERIC,export_amount NUMERIC,closing_amount NUMERIC,"
                + "closed BOOLEAN,closed_date TIMESTAMPTZ,"
                + "stock BOOLEAN DEFAULT TRUE,"
                + "serial_required BOOLEAN DEFAULT FALSE,"
                + "from_unit VARCHAR,to_unit VARCHAR,rate NUMERIC,state VARCHAR,remaining_quantity NUMERIC";
        for (String table : List.of("lot_master", "lot_history", "item_warehouse", "item_warehouse_history", "item",
                "item_site", "item_site_history", "config", "inv_accounting", "site", "warehouse", "warehouse_location",
                "category",
                "item_exchange", "inv_header", "inv_transaction", "lot_transaction", "lot_catalog", "lot_binding",
                "warehouse_monthly_summary",
                "item_warehouse_allocation")) {
            sql.execute("CREATE TABLE " + schema + "." + table + "(" + columns + ")");
        }
        sql.execute("INSERT INTO " + schema + ".item(id,company_id,code,unit) VALUES(20,137,'ITEM','EA')");
    }

    @FunctionalInterface
    interface Scenario {
        void run(Statement sql, NamedParameterJdbcTemplate jdbc, InventoryV2RebuildService service) throws Exception;
    }
}
