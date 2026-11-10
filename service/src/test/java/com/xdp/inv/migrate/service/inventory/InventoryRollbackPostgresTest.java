package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.service.stock.StockCatalogTestFixture;
import com.xdp.inv.migrate.service.wac.WacMigrationService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class InventoryRollbackPostgresTest {
    private static final RequestContext CONTEXT = RequestContext.of(137L, "test");

    @ParameterizedTest
    @CsvSource({"true,GR", "false,GR", "true,GR_PO", "false,GR_PO"})
    void juneRollbackRepricesJulyAndAugustAndRebuildsEveryBalance(boolean keepDocument,
                                                                InventoryRollbackService.Kind kind) throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            if (kind == InventoryRollbackService.Kind.GR_PO) {
                sql.execute("UPDATE fixture.inv_header SET trans_type='GR-PO',application='scm-po-service' WHERE id=2");
            }
            InventoryResyncReplayService replay = replay(jdbc, rebuild);
            TransactionTemplate transaction = transaction(jdbc);
            transaction.executeWithoutResult(status -> replay.replay(CONTEXT, List.of(20L), false, () -> { }));
            assertDecimal(jdbc, "SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=104", "60");
            List<Map<String, Object>> result = transaction.execute(status -> service(jdbc, replay).rollback(CONTEXT,
                    List.of("GR-2"), kind, false, keepDocument));
            assertThat(result.getFirst()).containsEntry("replayAllPeriods", true).containsEntry("checkOnly", false);
            assertDecimal(jdbc, "SELECT available FROM scm_inv_service.item_site WHERE company_id=137", "4");
            assertDecimal(jdbc, "SELECT on_hand FROM scm_inv_service.item_warehouse WHERE company_id=137", "4");
            assertDecimal(jdbc, "SELECT available FROM scm_inv_service.lot_master WHERE id=500", "4");
            assertDecimal(jdbc, "SELECT average_cost FROM scm_inv_service.item_site WHERE company_id=137", "20");
            assertDecimal(jdbc, "SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=103", "80");
            assertDecimal(jdbc, "SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=104", "40");
            assertDecimal(jdbc, "SELECT amount FROM scm_inv_service.inv_accounting WHERE id=404", "40");
            for (String table : List.of("item_site_history", "item_warehouse_history", "lot_history")) {
                assertDecimal(jdbc, "SELECT available FROM scm_inv_service." + table
                        + " WHERE company_id=137 AND inv_header_id=4", "4");
                assertDecimal(jdbc, "SELECT CAST(old_data::jsonb->>'available' AS numeric) FROM scm_inv_service."
                        + table + " WHERE company_id=137 AND inv_header_id=4", "6");
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service." + table
                        + " WHERE company_id=137 AND inv_header_id=2", Map.of(), Integer.class)).isZero();
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inv_header WHERE id=2",
                    Map.of(), Integer.class)).isEqualTo(keepDocument ? 1 : 0);
            if (keepDocument) {
                assertThat(jdbc.queryForObject("SELECT status FROM scm_inv_service.inv_header WHERE id=2",
                        Map.of(), Integer.class)).isEqualTo(5);
                assertThat(jdbc.queryForMap("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=102",
                        Map.of())).containsEntry("lot_id", null);
            }
        });
    }

    @Test
    void checkExecutesTheWholePlanButRestoresSourceCostsAndWorkspaceAndSkipsExternalCallback() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            AtomicBoolean external = new AtomicBoolean();
            List<Map<String, Object>> result = transaction(jdbc).execute(status -> service(jdbc, replay(jdbc, rebuild))
                    .rollback(CONTEXT, List.of("GR-2"), InventoryRollbackService.Kind.GR, true, false,
                            () -> external.set(true)));
            assertThat(result.getFirst()).containsEntry("checkOnly", true);
            assertThat(result.getFirst().get("inventoryReplay").toString()).contains("downstreamCosts", "finalMerge");
            assertThat(external).isFalse();
            assertDecimal(jdbc, "SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=104", "40");
            assertThat(jdbc.queryForObject("SELECT status FROM scm_inv_service.inv_header WHERE id=2",
                    Map.of(), Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.item_site WHERE company_id=137",
                    Map.of(), Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.migrate_lot_master WHERE company_id=138",
                    Map.of(), Integer.class)).isEqualTo(1);
        });
    }

    @Test
    void externalReleaseRunsOnceAfterTheTrialWhileTheOriginalReceiptAndItsLinesStillExist() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("UPDATE fixture.inv_header SET trans_type='GR-PO',application='scm-po-service' WHERE id=2");
            AtomicInteger calls = new AtomicInteger();
            transaction(jdbc).executeWithoutResult(status -> service(jdbc, replay(jdbc, rebuild))
                    .rollback(CONTEXT, List.of("GR-2"), InventoryRollbackService.Kind.GR_PO, false, false, () -> {
                        calls.incrementAndGet();
                        assertThat(jdbc.queryForObject("SELECT status FROM scm_inv_service.inv_header WHERE id=2",
                                Map.of(), Integer.class)).isEqualTo(1);
                        assertDecimal(jdbc, "SELECT quantity FROM scm_inv_service.inv_transaction WHERE id=102", "10");
                        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.item_site WHERE company_id=137",
                                Map.of(), Integer.class)).isZero();
                    }));
            assertThat(calls).hasValue(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inv_header WHERE id=2",
                    Map.of(), Integer.class)).isZero();
            assertDecimal(jdbc, "SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=104", "40");
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void removingTheOnlySourceOfALotIsRejectedAtTheLaterJulyIssueBeforeExternalChanges(boolean check) throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            AtomicBoolean external = new AtomicBoolean();
            assertThatThrownBy(() -> transaction(jdbc).execute(status -> service(jdbc, replay(jdbc, rebuild))
                    .rollback(CONTEXT, List.of("GR-1"), InventoryRollbackService.Kind.GR, check, true,
                            () -> external.set(true))))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure -> {
                        assertThat(failure.getReport().toString()).contains("GI-3", "ITEM", "lot");
                        assertThat(failure.getMessage()).doesNotContain("SELECT ", "DELETE ", "jdbc:");
                    });
            assertThat(external).isFalse();
            assertThat(jdbc.queryForObject("SELECT status FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), Long.class)).isEqualTo(500L);
        });
    }

    @Test
    void rollbackOfTheLastReceiptCanRemoveTheEmptyScopedPairsWithoutTouchingAnotherCompany() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("DELETE FROM fixture.inv_accounting");
            sql.execute("DELETE FROM fixture.lot_transaction WHERE company_id=137");
            sql.execute("DELETE FROM fixture.inv_transaction WHERE inv_header_id<>1");
            sql.execute("DELETE FROM fixture.inv_header WHERE id<>1");
            InventoryResyncReplayService replay = replay(jdbc, rebuild);
            transaction(jdbc).executeWithoutResult(status -> replay.replay(CONTEXT, List.of(20L), false, () -> { }));
            transaction(jdbc).executeWithoutResult(status -> service(jdbc, replay).rollback(CONTEXT,
                    List.of("GR-1"), InventoryRollbackService.Kind.GR, false, true));
            for (String table : List.of("item_site", "item_site_history", "item_warehouse", "item_warehouse_history",
                    "lot_master", "lot_history")) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service." + table
                        + " WHERE company_id=137", Map.of(), Integer.class)).isZero();
            }
        });
    }

    @Test
    void mixedBatchDoesNotPassAnIndependentPreviewWhenItsCombinedRemovalWouldMakeStockNegative() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("UPDATE fixture.inv_header SET trans_type='GR-PO',application='scm-po-service' WHERE id=2");
            assertThatThrownBy(() -> transaction(jdbc).execute(status -> service(jdbc, replay(jdbc, rebuild))
                    .rollback(CONTEXT, List.of("GR-1", "GR-2"), InventoryRollbackService.Kind.ANY_GR, true, false)))
                    .isInstanceOf(InventoryWorkspaceValidationException.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inv_header WHERE status=1",
                    Map.of(), Integer.class)).isEqualTo(4);
        });
    }

    @Test
    void trialBoundaryRollsBackActualWritesEvenWhenCallerCommitsTheOuterTransaction() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            transaction(jdbc).executeWithoutResult(status -> {
                Map<String, Object> result = new InventoryRollbackTrialService(jdbc.getJdbcTemplate().getDataSource())
                        .run(CONTEXT, true, () -> {
                            jdbc.update("UPDATE scm_inv_service.inv_header SET status=5 WHERE id=1", Map.of());
                            return Map.of("status", "success", "checkOnly", false);
                        });
                assertThat(result).containsEntry("checkOnly", true);
            });
            assertThat(jdbc.queryForObject("SELECT status FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), Integer.class)).isEqualTo(1);
        });
    }

    private static void source(Statement sql) throws Exception {
        sql.execute("ALTER TABLE fixture.inv_transaction ADD COLUMN ref_header_code varchar");
        sql.execute("ALTER TABLE fixture.item_warehouse_history DROP COLUMN unit_cost");
        sql.execute("ALTER TABLE fixture.migrate_item_warehouse_history DROP COLUMN unit_cost");
        InventoryDocumentPostgresTest.resyncSource(sql);
        sql.execute("UPDATE fixture.inv_header SET trans_date=CASE id WHEN 1 THEN '2026-06-01'::timestamptz"
                + " WHEN 2 THEN '2026-06-02'::timestamptz ELSE '2026-07-03'::timestamptz END");
        sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                + " VALUES(4,137,'GI-AUG','GI','GI','2026-08-03')");
        sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                + "lot_id,unit,quantity,unit_cost,total_amount) VALUES(104,137,4,20,30,40,500,'EA',2,20,40)");
        sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,"
                + "site_id,warehouse_id,lot_id,unit,quantity,unit_cost,unit_cost_at_time)"
                + " VALUES(204,137,4,104,20,30,40,500,'EA',2,20,20)");
        sql.execute("INSERT INTO fixture.inv_accounting(id,company_id,inv_transaction_id,type,amount,accounting,coa_id,sob_id)"
                + " VALUES(403,137,104,'DEBIT',40,'632',1,1),(404,137,104,'CREDIT',40,'156',1,1)");
    }

    private static InventoryRollbackService service(NamedParameterJdbcTemplate jdbc, InventoryResyncReplayService replay) {
        return new InventoryRollbackService(jdbc, mock(RedisLockService.class),
                mock(InventoryResyncLockService.class), replay, StockCatalogTestFixture.migrationCatalog(jdbc));
    }

    private static InventoryResyncReplayService replay(NamedParameterJdbcTemplate jdbc, InventoryV2RebuildService rebuild) {
        WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
        ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", rebuild);
        return new InventoryResyncReplayService(jdbc, jdbc.getJdbcTemplate().getDataSource(), rebuild, wac,
                new InventoryV2MergeService(jdbc, rebuild, null, StockCatalogTestFixture.migrationCatalog(jdbc)), StockCatalogTestFixture.migrationCatalog(jdbc));
    }

    private static TransactionTemplate transaction(NamedParameterJdbcTemplate jdbc) {
        return new TransactionTemplate(new DataSourceTransactionManager(jdbc.getJdbcTemplate().getDataSource()));
    }

    private static void assertDecimal(NamedParameterJdbcTemplate jdbc, String sql, String expected) {
        assertThat(jdbc.queryForObject(sql, Map.of(), BigDecimal.class)).isEqualByComparingTo(expected);
    }
}
