package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.migrate.constant.MigrationConstants;
import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;
import com.xdp.inv.migrate.dto.inventory.InventoryV2MergeRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.migrate.service.wac.WacMigrationService;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SQL thật trên cluster test riêng, schema ngẫu nhiên; không khởi động ứng dụng/Flyway. */
@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class InventoryDocumentPostgresTest {

    @Test
    void resyncRecreatesSixTablesRepricesLaterIssuesAndPreservesOtherItemsAndWorkspace() throws Exception {
        runFixture((sql, jdbc, service) -> {
            resyncSource(sql);
            service.prepareWorkspace();
            sql.execute("INSERT INTO fixture.item(id,company_id,code,unit) VALUES(21,137,'OTHER','EA')");
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,code,quantity,available,unit_cost,total_amount)"
                    + " VALUES(700,137,21,'lotitem00000001',77,77,1,77)");
            sql.execute("INSERT INTO fixture.item_site(id,company_id,item_id,site_id,available) VALUES(701,137,21,0,77)");
            sql.execute("INSERT INTO fixture.item_warehouse(id,company_id,item_id,on_hand,available)"
                    + " VALUES(702,137,21,77,77)");
            seedResyncWorkspace(sql);

            resync(jdbc, service, false, () -> { });

            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE id=500", Map.of(),
                    String.class)).isEqualTo("LOTITEM00000002");
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE id=501", Map.of(),
                    String.class)).isEqualTo("LOTITEM00000003");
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
            resync(jdbc, service, false, () -> { });
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master"
                    + " WHERE company_id=137 AND item_id=20", Map.of(), Integer.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE id=500", Map.of(),
                    String.class)).isEqualTo("LOTITEM00000002");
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
            resync(jdbc, service, false, () -> { });
            Long lotId = jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=101",
                    Map.of(), Long.class);
            assertThat(lotId).isPositive();
            resync(jdbc, service, false, () -> { });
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
        sql.execute("INSERT INTO fixture.inv_accounting(id,company_id,inv_transaction_id,type,amount,accounting,coa_id,sob_id)"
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
        WacMigrationService wac = new WacMigrationService(jdbc);
        ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", service);
        InventoryResyncReplayService replay = new InventoryResyncReplayService(jdbc, source, service, wac,
                new InventoryV2MergeService(jdbc, service));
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
            assertThat(value(jdbc, "migrate_lot_master", "code")).isEqualTo("LOTITEM00000001");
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
            sql.execute("INSERT INTO fixture.lot_catalog(id,company_id,code) VALUES(800,137,'lotitem00000001')");
            sql.execute("INSERT INTO fixture.lot_binding(id,company_id,lot_catalog_id,item_id,site_id,warehouse_id)"
                    + " VALUES(801,137,800,20,30,40)");

            rebuild(service);

            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137 AND type='AUTO'", Map.of(), String.class))
                    .isEqualTo("LOTITEM00000002");
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.migrate_lot_master"
                    + " WHERE company_id=137 AND type='MANUAL'", Map.of(), String.class))
                    .isEqualTo("lotitem00000001");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master",
                    Map.of(), Integer.class)).isZero();
        });
    }

    @Test
    void autoCodeSequenceChecksOtherItemsAndInactiveCodesButKeepsCompanyScope() throws Exception {
        runFixture((sql, jdbc, service) -> {
            receipt(sql, 1, 500, 10, 20);
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,code,status) VALUES"
                    + "(700,137,99,'lotitem00000007',0),(701,138,20,'LOTITEM99999999',1)");

            rebuild(service);

            assertThat(value(jdbc, "migrate_lot_master", "code")).isEqualTo("LOTITEM00000008");
            assertThat(jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE id=700",
                    Map.of(), String.class)).isEqualTo("lotitem00000007");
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
                    + " WHERE company_id=137", Map.of(), String.class)).isEqualTo("LOTITEM00000201");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.inv_transaction"
                    + " WHERE company_id=137 AND lot_id IS NOT NULL", Map.of(), Integer.class)).isZero();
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
                    Set.of("ITEM_WAREHOUSE", "LOT"), 1, null);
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
            Map<String, Object> report = new InventoryLotReferenceMerge(jdbc).inspect(137L, 20);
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
            InventoryLotReferenceMerge references = new InventoryLotReferenceMerge(jdbc);
            assertThat(references.inspect(137L, 20).get("readyToMerge")).isEqualTo(true);
            sql.execute("INSERT INTO fixture.migrate_item_site"
                    + "(id,company_id,item_id,site_id,unit,available,average_cost)"
                    + " VALUES(6000,137,20,0,'EA',7,20)");
            sql.execute("INSERT INTO fixture.lot_master(id,company_id,item_id,site_id,warehouse_id,unit,code)"
                    + " VALUES(999,137,20,30,40,'EA','OBSOLETE')");
            InventoryV2MergeService merge = new InventoryV2MergeService(jdbc, service);
            assertThat(merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(true).build()).get("readyToMerge")).isEqualTo(true);
            sql.execute("UPDATE fixture.inv_transaction SET quantity=3 WHERE id=102");
            assertThat(merge.merge(RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(true).build()).get("readyToMerge")).isEqualTo(false);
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
            WacMigrationService wac = new WacMigrationService(jdbc);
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
            Map<String, Object> merge = new InventoryV2MergeService(jdbc, service).merge(
                    RequestContext.of(137L, "test"),
                    InventoryV2MergeRequest.builder().check(true).build());
            assertThat(merge.get("readyToMerge")).isEqualTo(true);
            sql.execute("UPDATE fixture.migrate_item_site SET available=7 WHERE company_id=137");
            Map<String, Object> invalid = new InventoryWorkspaceValidator(jdbc)
                    .inspect(137L, Set.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"), 20, null);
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
            ProxyFactory proxy = new ProxyFactory(new InventoryV2RebuildService(jdbc));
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
            WacMigrationService wac = new WacMigrationService(jdbc);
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
            assertThat(new InventoryLotReferenceMerge(jdbc).inspect(137L, 20).get("readyToMerge")).isEqualTo(true);
        });
    }

    private static Map<String, Object> rebuild(InventoryV2RebuildService service) {
        return service.rebuild(137L, "test", WacRecalculateRequest.builder().check(false).useProd(false)
                .rebuildFromHeader(true).build(), Set.of("ITEM_WAREHOUSE", "LOT"));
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
                InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
                for (String table : List.of("lot_master", "lot_history", "item_warehouse", "item_warehouse_history")) {
                    service.ensureTable("migrate_" + table);
                    raw.execute("INSERT INTO " + schema + ".migrate_" + table
                            + "(id,company_id,available) VALUES(9999,138,77)");
                }
                TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
                // Dữ liệu fixture commit riêng; chỉ các writer thật của service nằm trong transaction cần kiểm tra.
                InventoryV2RebuildService transactional = new InventoryV2RebuildService(jdbc) {
                    @Override
                    public Map<String, Object> rebuild(Long companyId, String requester, WacRecalculateRequest request,
                                                       Set<String> pairs) {
                        return transaction.execute(status -> super.rebuild(companyId, requester, request, pairs));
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
                if (scoped.get("tableName") instanceof String table) {
                    scoped.put("tableName", table.replace("scm_inv_service", schema));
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
                + "standard_cost NUMERIC,total_amount NUMERIC,amount NUMERIC,accounting VARCHAR,coa_id BIGINT,sob_id BIGINT,"
                + "cost_variance_amount NUMERIC,period VARCHAR,document_date TIMESTAMPTZ,cancelled BOOLEAN,canceled BOOLEAN,"
                + "stock BOOLEAN DEFAULT TRUE,"
                + "serial_required BOOLEAN DEFAULT FALSE,"
                + "from_unit VARCHAR,to_unit VARCHAR,rate NUMERIC,state VARCHAR,remaining_quantity NUMERIC";
        for (String table : List.of("lot_master", "lot_history", "item_warehouse", "item_warehouse_history", "item",
                "item_site", "item_site_history", "config", "inv_accounting", "site", "warehouse", "warehouse_location", "category",
                "item_exchange", "inv_header", "inv_transaction", "lot_transaction", "lot_catalog", "lot_binding",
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
