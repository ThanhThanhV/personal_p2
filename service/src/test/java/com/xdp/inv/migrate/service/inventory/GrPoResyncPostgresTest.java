package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.service.stock.StockCatalogTestFixture;
import com.xdp.inv.service.stock.StockCatalogTestFixture;
import com.xdp.inv.service.stock.StockCatalogTestFixture;

import com.xdp.inv.migrate.dto.grpo.GrPoResyncRequest;
import com.xdp.inv.migrate.service.grpo.GrPoMigrationReferenceSupport;
import com.xdp.inv.migrate.service.grpo.GrPoMigrationService;
import com.xdp.inv.migrate.service.wac.WacMigrationService;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class GrPoResyncPostgresTest {
    private static final RequestContext CONTEXT = RequestContext.of(137L, "test");

    @Test
    void realResyncServiceStagesPoQuantityDateAndAllocationsThenRebuildsAllLaterBalances() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            InventoryDocumentPostgresTest.resyncSource(sql);
            sql.execute("INSERT INTO fixture.inv_accounting(id,company_id,inv_transaction_id,type,amount,accounting,coa_id,sob_id)"
                    + " VALUES(501,137,101,'DEBIT',200,'156',1,1),(502,137,101,'CREDIT',200,'331',1,1)");
            GrPoMigrationReferenceSupport reference = mock(GrPoMigrationReferenceSupport.class);
            Map<String, Object> row = comparison(jdbc);
            when(reference.compare(eq(CONTEXT), anyList())).thenReturn(
                    new GrPoMigrationReferenceSupport.Comparison(List.of(row), List.of(), List.of()));
            InventoryResyncReplayService replay = replay(jdbc, rebuild, jdbc);
            GrPoMigrationService service = new GrPoMigrationService(jdbc, mock(ExecuteErpMdService.class),
                    mock(PoReceivingBalanceService.class), mock(RedisLockService.class), mock(AccountUsageValidator.class),
                    mock(LogSyncDataService.class), reference, replay, mock(InventoryResyncLockService.class), null, StockCatalogTestFixture.migrationCatalog(jdbc));
            TransactionTemplate transaction = transaction(jdbc);
            Map<String, Object> preview = transaction.execute(status -> service.resync(CONTEXT,
                    GrPoResyncRequest.builder().codes(List.of("GR-1")).build()));
            assertThat(preview).containsEntry("checkOnly", true).containsEntry("changedTransactions", 1);
            assertThat(jdbc.queryForObject("SELECT quantity FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("10");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_transaction"
                    + " WHERE inv_transaction_id=101", Map.of(), Integer.class)).isZero();
            verify(reference, never()).refreshUsage(any(), any());

            Map<String, Object> result = transaction.execute(status -> service.resync(CONTEXT,
                    GrPoResyncRequest.builder().codes(List.of("GR-1")).check(false).build()));
            assertThat(result).containsEntry("status", "success");
            assertThat(jdbc.queryForObject("SELECT trans_date::date::text FROM scm_inv_service.inv_header WHERE id=1",
                    Map.of(), String.class)).isEqualTo("2026-09-30");
            assertThat(jdbc.queryForObject("SELECT quantity FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("12");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_transaction"
                    + " WHERE inv_transaction_id=101 AND lot_id=500 AND quantity=12", Map.of(), Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT on_hand FROM scm_inv_service.item_warehouse WHERE company_id=137",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("18");
            assertThat(jdbc.queryForObject("SELECT available FROM scm_inv_service.item_site WHERE company_id=137",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("18");
            assertThat(jdbc.queryForObject("SELECT amount FROM scm_inv_service.inv_accounting WHERE id=501",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("240");
            verify(reference).refreshUsage(CONTEXT, Set.of(1L));
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void codeCreatedAfterTheSequenceReadIsSkippedUnderTheFinalWriterLock(boolean catalog) throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            sql.execute("INSERT INTO fixture.item(id,company_id,code,unit) VALUES(21,137,'OTHER','EA')");
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " VALUES(1,137,'GR-1','GR','GR','2026-10-01')");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,unit,quantity,unit_cost,total_amount) VALUES(101,137,1,20,30,40,500,'EA',10,20,200)");
            AtomicBoolean occupied = new AtomicBoolean();
            NamedParameterJdbcTemplate duringMerge = new NamedParameterJdbcTemplate(jdbc.getJdbcTemplate()) {
                @Override
                public int update(String statement, Map<String, ?> params) {
                    if (statement.startsWith("LOCK TABLE scm_inv_service.lot_master")
                            && occupied.compareAndSet(false, true)) {
                        String code = jdbc.queryForObject("SELECT code FROM scm_inv_service.migrate_lot_master"
                                + " WHERE company_id=137 AND id=500", Map.of(), String.class);
                        if (catalog) {
                            jdbc.update("INSERT INTO scm_inv_service.lot_catalog(id,company_id,code)"
                                    + " VALUES(700,137,:code)", Map.of("code", code));
                        } else {
                            jdbc.update("INSERT INTO scm_inv_service.lot_master(id,company_id,item_id,code,quantity,"
                                    + "available,unit_cost,total_amount) VALUES(700,137,21,:code,7,7,1,7)", Map.of("code", code));
                        }
                    }
                    return jdbc.update(statement, params);
                }

                @Override
                public List<Map<String, Object>> queryForList(String statement, Map<String, ?> params) {
                    return jdbc.queryForList(statement, params);
                }

                @Override
                public <T> T queryForObject(String statement, Map<String, ?> params, Class<T> type) {
                    return jdbc.queryForObject(statement, params, type);
                }
            };
            transaction(jdbc).executeWithoutResult(status -> replay(jdbc, rebuild, duringMerge)
                    .replay(CONTEXT, List.of(20L), false, () -> { }));
            assertThat(occupied).isTrue();
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE id=500",
                    Map.of(), String.class)).isEqualTo("LOT_ITEM_00000002");
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service."
                    + (catalog ? "lot_catalog" : "lot_master") + " WHERE id=700",
                    Map.of(), String.class)).isEqualTo("LOT_ITEM_00000001");
        });
    }

    @Test
    void laterTransferWithoutAnInventoryLineRebuildsBothWarehousesAndKeepsExplicitTargetLotId() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            InventoryDocumentPostgresTest.resyncSource(sql);
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date)"
                    + " VALUES(4,137,'TRN-4','TRANSFER','TRANSFER','2026-10-04')");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,unit,quantity,unit_cost,unit_cost_at_time,ref_type,ref_code)"
                    + " VALUES(401,137,4,20,30,40,500,'EA',2,20,20,'source','PAIR'),"
                    + "(402,137,4,20,31,41,502,'EA',2,20,20,'target','PAIR')");
            transaction(jdbc).executeWithoutResult(status -> replay(jdbc, rebuild, jdbc)
                    .replay(CONTEXT, List.of(20L), false, () -> { }));
            assertThat(jdbc.queryForObject("SELECT available FROM scm_inv_service.lot_master WHERE id=502",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("2");
            assertThat(jdbc.queryForObject("SELECT on_hand FROM scm_inv_service.item_warehouse WHERE warehouse_id=40",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("14");
            assertThat(jdbc.queryForObject("SELECT on_hand FROM scm_inv_service.item_warehouse WHERE warehouse_id=41",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("2");
        });
    }

    @Test
    void lockScopeUsesTransactionsEvenWhenNoInventoryMasterExists() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            InventoryDocumentPostgresTest.resyncSource(sql);
            RedisLockService locks = mock(RedisLockService.class);
            String schema = jdbc.queryForObject("SELECT relnamespace::regnamespace::text FROM pg_class"
                    + " WHERE oid='scm_inv_service.inv_header'::regclass", Map.of(), String.class);
            new InventoryResyncLockService(jdbc, locks, StockCatalogTestFixture.catalog(jdbc, schema))
                    .acquire(CONTEXT, Map.of(20L, "ITEM"));
            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
            verify(locks).acquireItemLocksUntilTransactionCompletion(keys.capture());
            assertThat(keys.getValue()).contains(
                    RedisLockService.LockKeyBuilder.itemSite(137L, 20L, 0L),
                    RedisLockService.LockKeyBuilder.itemSite(137L, 20L, 30L),
                    RedisLockService.LockKeyBuilder.itemWarehouse(137L, 20L, 30L, 40L, null),
                    RedisLockService.LockKeyBuilder.lot(137L, 500L),
                    RedisLockService.LockKeyBuilder.lot(137L, 501L)).doesNotHaveDuplicates();
        });
    }

    @Test
    void previewRejectsUnbalancedDownstreamAccountingBeforeAnyChangeIsKept() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            InventoryDocumentPostgresTest.resyncSource(sql);
            sql.execute("DELETE FROM fixture.inv_accounting WHERE id=304");
            assertThatThrownBy(() -> transaction(jdbc).executeWithoutResult(status -> replay(jdbc, rebuild, jdbc)
                    .replay(CONTEXT, List.of(20L), true, () -> { })))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure ->
                            assertThat(failure.getReport().toString()).contains("inv_accounting", "GI-3", "ITEM"));
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master WHERE company_id=137",
                    Map.of(), Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=103",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("80");
        });
    }

    @Test
    void pendingIssuesAreNotRepricedByApprovedReceiptRecovery() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            InventoryDocumentPostgresTest.resyncSource(sql);
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,status,trans_date)"
                    + " VALUES(5,137,'GI-PENDING','GI','GI',2,'2026-10-05')");
            sql.execute("INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,unit,quantity,unit_cost,total_amount,status) VALUES(105,137,5,20,30,40,500,'EA',1,999,999,2)");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,"
                    + "site_id,warehouse_id,lot_id,unit,quantity,unit_cost,unit_cost_at_time,status)"
                    + " VALUES(205,137,5,105,20,30,40,500,'EA',1,999,999,2)");
            transaction(jdbc).executeWithoutResult(status -> replay(jdbc, rebuild, jdbc)
                    .replay(CONTEXT, List.of(20L), false, () -> { }));
            assertThat(jdbc.queryForObject("SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=105",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("999");
            assertThat(jdbc.queryForObject("SELECT unit_cost FROM scm_inv_service.lot_transaction WHERE id=205",
                    Map.of(), BigDecimal.class)).isEqualByComparingTo("999");
        });
    }

    private static InventoryResyncReplayService replay(NamedParameterJdbcTemplate jdbc,
                                                       InventoryV2RebuildService rebuild,
                                                       NamedParameterJdbcTemplate writer) {
        WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.migrationCatalog(jdbc));
        ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", rebuild);
        return new InventoryResyncReplayService(writer, jdbc.getJdbcTemplate().getDataSource(), rebuild, wac,
                new InventoryV2MergeService(jdbc, rebuild, null, StockCatalogTestFixture.migrationCatalog(jdbc)), StockCatalogTestFixture.migrationCatalog(writer));
    }

    private static TransactionTemplate transaction(NamedParameterJdbcTemplate jdbc) {
        DataSource source = jdbc.getJdbcTemplate().getDataSource();
        return new TransactionTemplate(new DataSourceTransactionManager(source));
    }

    private static Map<String, Object> comparison(NamedParameterJdbcTemplate jdbc) {
        Map<String, Object> current = jdbc.queryForMap("SELECT t.*,h.trans_date header_date,h.version header_version"
                + " FROM scm_inv_service.inv_transaction t JOIN scm_inv_service.inv_header h ON h.id=t.inv_header_id"
                + " WHERE t.id=101", Map.of());
        Map<String, Object> row = new HashMap<>();
        for (String key : List.of("item_id", "site_id", "warehouse_id", "quantity", "unit", "unit_cost", "total_amount")) {
            row.put("inv_" + key, current.get(key));
            row.put("source_" + key, current.get(key));
        }
        row.put("source_quantity", new BigDecimal("12"));
        row.put("source_total_amount", new BigDecimal("240"));
        row.put("gr_code", "GR-1");
        row.put("gr_transaction_id", 11L);
        row.put("inv_transaction_id", 101L);
        row.put("inv_header_id", 1L);
        row.put("inventory_header_id", 1L);
        row.put("source_header_total", new BigDecimal("240"));
        row.put("inventory_header_total", new BigDecimal("200"));
        row.put("source_receipt_date", Date.from(Instant.parse("2026-09-30T01:00:00Z")));
        row.put("inventory_trans_date", current.get("header_date"));
        row.put("inv_version", current.get("version"));
        row.put("inventory_header_version", current.get("header_version"));
        row.put("lot_id", 500L);
        row.put("lot_transaction_needs_repair", true);
        return row;
    }
}
