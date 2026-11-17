package com.xdp.inv.migrate.service.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.dto.gr.GrReplaceItemsRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.gr.GrItemReplacementGuard;
import com.xdp.inv.migrate.service.gr.GrItemReplacementService;
import com.xdp.inv.migrate.service.grpo.GrPoMigrationReferenceSupport;
import com.xdp.inv.migrate.service.wac.WacMigrationService;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.stock.HistoricalStockValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@EnabledIfEnvironmentVariable(named = "WAC_POSTGRES_TEST", matches = "true")
class GrItemReplacementPostgresTest {
    private static final RequestContext CONTEXT = RequestContext.of(137L, "test");
    private static final List<String> TABLES = List.of("inv_header", "inv_transaction", "lot_transaction",
            "inv_accounting", "item_site", "item_site_history", "item_warehouse", "item_warehouse_history",
            "lot_master", "lot_history", "migrate_item_site", "migrate_item_site_history",
            "migrate_item_warehouse", "migrate_item_warehouse_history", "migrate_lot_master", "migrate_lot_history");

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void replacementReplaysBothItemsAcrossMonthsWithoutMovingAnExistingIssueToTheNewItem(boolean check) throws
            Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("ALTER TABLE fixture.inv_header ADD COLUMN bill_id varchar");
            sql.execute("UPDATE fixture.inv_header SET invoice_no='PKT-TEST',bill_id='BILL-TEST' WHERE id=2");
            InventoryResyncReplayService replay = replay(jdbc, rebuild);
            transaction(jdbc).executeWithoutResult(status -> replay.replay(CONTEXT, List.of(20L, 21L), false, () -> {
            }));
            assertDecimal(jdbc,
                    "SELECT average_cost FROM scm_inv_service.item_site WHERE company_id=137 AND item_id=20", "30");
            assertDecimal(jdbc, "SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=103", "120");
            Map<String, String> before = fingerprint(jdbc);
            GrPoMigrationReferenceSupport po = mock(GrPoMigrationReferenceSupport.class);
            GrItemReplacementService service = service(jdbc, replay, po);
            Map<String, Object> result = transaction(jdbc).execute(status -> service.replace(CONTEXT, request(check)));
            assertThat(result).containsEntry("checkOnly", check).containsEntry("replayAllPeriods", true);
            assertThat(
                    jdbc.queryForMap("SELECT invoice_no,bill_id FROM scm_inv_service.inv_header WHERE id=2", Map.of()))
                    .containsEntry("invoice_no", "PKT-TEST").containsEntry("bill_id", "BILL-TEST");
            if (check) {
                assertThat(fingerprint(jdbc)).isEqualTo(before);
                assertThat(result.get("changedTransactions").toString()).contains("OLD", "NEW", "baseQuantity");
                verify(po, never()).refreshUsage(any(), any());
            } else {
                assertDecimal(jdbc,
                        "SELECT available FROM scm_inv_service.item_site WHERE company_id=137 AND item_id=20", "6");
                assertDecimal(jdbc,
                        "SELECT available FROM scm_inv_service.item_site WHERE company_id=137 AND item_id=21", "18");
                assertDecimal(jdbc,
                        "SELECT average_cost FROM scm_inv_service.item_site WHERE company_id=137 AND item_id=20", "20");
                assertDecimal(jdbc,
                        "SELECT average_cost FROM scm_inv_service.item_site WHERE company_id=137 AND item_id=21", "50");
                assertDecimal(jdbc,
                        "SELECT on_hand FROM scm_inv_service.item_warehouse WHERE company_id=137 AND item_id=20", "6");
                assertDecimal(jdbc,
                        "SELECT on_hand FROM scm_inv_service.item_warehouse WHERE company_id=137 AND item_id=21", "18");
                assertDecimal(jdbc, "SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=103", "80");
                assertDecimal(jdbc, "SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=105", "100");
                assertDecimal(jdbc, "SELECT amount FROM scm_inv_service.inv_accounting WHERE id=505", "100");
                assertThat(jdbc.queryForObject("SELECT item_id FROM scm_inv_service.inv_transaction WHERE id=103",
                        Map.of(), Long.class)).isEqualTo(20L);
                assertThat(jdbc.queryForObject("SELECT lot_id FROM scm_inv_service.inv_transaction WHERE id=103",
                        Map.of(), Long.class)).isEqualTo(500L);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service.lot_master WHERE id=501",
                        Map.of(), Integer.class)).isZero();
                assertThat(jdbc.queryForObject("SELECT accounting FROM scm_inv_service.inv_accounting WHERE id=302",
                        Map.of(), String.class)).isEqualTo("1562");
                assertThat(
                        jdbc.queryForObject("SELECT code FROM scm_inv_service.lot_master WHERE inv_transaction_id=102",
                                Map.of(), String.class)).isEqualTo("LOT_NEW_20260602_00000001");
                assertThat(jdbc.queryForObject("SELECT data FROM scm_inv_service.inv_transaction WHERE id=102",
                        Map.of(), String.class)).contains("migrationItemReplacements", "OLD", "NEW", "expiryPolicy",
                        "serialPolicy");
                assertThat(jdbc.queryForObject("SELECT item_id FROM scm_inv_service.inv_transaction WHERE id=102",
                        Map.of(), Long.class)).isEqualTo(21L);
                for (String table : List.of("item_site_history", "item_warehouse_history", "lot_history")) {
                    assertDecimal(jdbc, "SELECT available FROM scm_inv_service." + table
                            + " WHERE company_id=137 AND inv_header_id=5", table.equals("lot_history") ? "8" : "18");
                    assertDecimal(jdbc, "SELECT CAST(old_data::jsonb->>'available' AS numeric) FROM scm_inv_service."
                                    + table + " WHERE company_id=137 AND inv_header_id=5",
                            table.equals("lot_history") ? "10" : "20");
                }
                assertThatThrownBy(() -> transaction(jdbc).execute(status -> service.replace(CONTEXT, request(false))))
                        .isInstanceOf(InventoryWorkspaceValidationException.class);
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"GI", "TRANSFER", "ADJ-OUT", "DRAFT"})
    void anyLiveDocumentThatStillSelectsTheOldLotBlocksReplacementBeforeChangingStock(String type) throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,status,trans_date)"
                    + " VALUES(8,137,'DEPENDENT','" + (type.equals("DRAFT") ? "GI" : type) + "','GI',"
                    + (type.equals("DRAFT") ? 5 : 1) + ",'2026-07-10')");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,quantity,unit) VALUES(208,137,8,20,30,40,501,1,'EA')");
            Map<String, String> before = fingerprint(jdbc);
            assertThatThrownBy(() -> transaction(jdbc).execute(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, request(true))))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure -> {
                        assertThat(failure.getReport().toString()).contains("DEPENDENT", "OLD", "lot_transaction");
                        assertThat(failure.getMessage()).doesNotContain("SELECT ", "jdbc:");
                    });
            assertThat(fingerprint(jdbc)).isEqualTo(before);
        });
    }

    @Test
    void cancelledIssueAndItsInactiveRowsDoNotBlockReplacingTheReceipt() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,status,trans_date)"
                    + " VALUES(8,137,'GI-CANCELLED','GI',4,'2026-07-10')");
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,"
                    + "lot_id,quantity,unit,status) VALUES(208,137,8,20,30,40,501,1,'EA',0)");
            transaction(jdbc).executeWithoutResult(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, request(false)));
            assertThat(jdbc.queryForObject("SELECT item_id FROM scm_inv_service.inv_transaction WHERE id=102",
                    Map.of(), Long.class)).isEqualTo(21L);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"HOLD", "CONFIRMED"})
    void activeReservationsInTheSameBucketAlsoBlockWithoutAnExplicitLot(String state) throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("INSERT INTO fixture.item_warehouse_allocation(id,company_id,item_id,site_id,warehouse_id,"
                    + "remaining_quantity,state) VALUES(900,137,20,30,40,1,'" + state + "')");
            assertThatThrownBy(() -> transaction(jdbc).execute(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, request(true))))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure ->
                            assertThat(failure.getReport().toString()).contains("item_warehouse_allocation", "900"));
        });
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"manual", "serial", "inactive", "stock", "account", "version", "old_code", "expiry", "whole",
                    "unit"})
    void invalidTargetsPoliciesAndStaleInputsFailWithoutAnyKeptWrite(String scenario) throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            GrReplaceItemsRequest input = request(false);
            switch (scenario) {
                case "manual" -> sql.execute("UPDATE fixture.item SET use_manual_lot=true WHERE id=21");
                case "serial" -> sql.execute("UPDATE fixture.item SET serial_required=true WHERE id=21");
                case "inactive" -> sql.execute("UPDATE fixture.item SET status=0 WHERE id=21");
                case "stock" -> sql.execute("UPDATE fixture.item SET stock=false WHERE id=21");
                case "account" -> sql.execute("UPDATE fixture.category SET account_id=NULL WHERE id=11");
                case "version" -> input.setExpectedVersion(99L);
                case "old_code" ->
                        input.setItems(List.of(new GrReplaceItemsRequest.Row(102L, "WRONG", "NEW", 0L, null, null)));
                case "expiry" -> sql.execute(
                        "UPDATE fixture.item SET expiry_managed=true,expiry_calculation_method='MANUAL' WHERE id=21");
                case "whole" -> {
                    sql.execute("UPDATE fixture.inv_transaction SET quantity=1.5,total_amount=60 WHERE id=102");
                    sql.execute("UPDATE fixture.inv_accounting SET amount=60 WHERE inv_transaction_id=102");
                    sql.execute("UPDATE fixture.item_exchange SET whole_quantity_only=true WHERE item_id=21");
                }
                case "unit" -> sql.execute("UPDATE fixture.item SET unit='KG' WHERE id=21");
                default -> throw new IllegalStateException(scenario);
            }
            Map<String, String> before = fingerprint(jdbc);
            assertThatThrownBy(() -> transaction(jdbc).execute(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, input)))
                    .isInstanceOf(InventoryWorkspaceValidationException.class);
            assertThat(fingerprint(jdbc)).isEqualTo(before);
        });
    }

    @Test
    void poReplacementRequiresCorrectedSourceAndRefreshesUsageOnlyOnAnActualSuccessfulWrite() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("UPDATE fixture.inv_header SET trans_type='GR-PO',application='scm-po-service' WHERE id=2");
            GrPoMigrationReferenceSupport po = mock(GrPoMigrationReferenceSupport.class);
            when(po.compare(eq(CONTEXT), anyList())).thenReturn(new GrPoMigrationReferenceSupport.Comparison(List.of(
                    poRow(20L)), List.of(), List.of()));
            GrItemReplacementService service = service(jdbc, replay(jdbc, rebuild), po);
            assertThatThrownBy(() -> transaction(jdbc).execute(status -> service.replace(CONTEXT, request(true))))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class, failure ->
                            assertThat(failure.getReport().toString()).contains("PO gr_transaction"));
            when(po.compare(eq(CONTEXT), anyList())).thenReturn(new GrPoMigrationReferenceSupport.Comparison(List.of(
                    poRow(21L)), List.of(), List.of()));
            Map<String, String> before = fingerprint(jdbc);
            transaction(jdbc).executeWithoutResult(status -> service.replace(CONTEXT, request(true)));
            assertThat(fingerprint(jdbc)).isEqualTo(before);
            verify(po, never()).refreshUsage(any(), any());
            transaction(jdbc).executeWithoutResult(status -> service.replace(CONTEXT, request(false)));
            verify(po).refreshUsage(CONTEXT, Set.of(2L));
            verify(po).reportAfterCommit(CONTEXT, List.of("GR-2"), true);
        });
    }

    @Test
    void failureDuringPoUsageUpdateRollsBackBothItemsAndTheirCosts() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("UPDATE fixture.inv_header SET trans_type='GR-PO',application='scm-po-service' WHERE id=2");
            GrPoMigrationReferenceSupport po = mock(GrPoMigrationReferenceSupport.class);
            when(po.compare(eq(CONTEXT), anyList())).thenReturn(new GrPoMigrationReferenceSupport.Comparison(List.of(
                    poRow(21L)), List.of(), List.of()));
            doThrow(new IllegalStateException("PO unavailable")).when(po).refreshUsage(any(), any());
            Map<String, String> before = fingerprint(jdbc);
            assertThatThrownBy(() -> transaction(jdbc).execute(status -> service(jdbc, replay(jdbc, rebuild), po)
                    .replace(CONTEXT, request(false)))).isInstanceOfSatisfying(
                    InventoryWorkspaceValidationException.class,
                    failure -> assertThat(failure.getReport().toString()).contains("po_unavailable"));
            assertThat(fingerprint(jdbc)).isEqualTo(before);
        });
    }

    private static GrReplaceItemsRequest request(boolean check) {
        return GrReplaceItemsRequest.builder().key(MigrationKeyPolicy.allowedKeys().iterator().next()).code("GR-2")
                .check(check).expectedVersion(0L).reason("Sửa hàng nhập nhầm")
                .items(List.of(new GrReplaceItemsRequest.Row(102L, "OLD", "NEW", 0L, null, null))).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"serial_inventory", "serial_transaction", "item_location", "item_location_history",
            "wms_task_line"})
    void physicalLinksBlockEvenIfCurrentItemConfigurationHasSerialDisabled(String table) throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("CREATE TABLE fixture." + table + "(id bigint,company_id bigint,item_id bigint,lot_id bigint,"
                    + "status int DEFAULT 1,quantity numeric DEFAULT 1,state varchar DEFAULT 'ACTIVE',"
                    +
                    "transaction_id bigint,ref_id bigint,ref_header_code varchar,to_lot_id bigint,on_hand numeric DEFAULT 1,allocated numeric DEFAULT 0)");
            sql.execute("INSERT INTO fixture." + table + "(id,company_id,item_id,lot_id) VALUES(901,137,20,501)");
            Map<String, String> before = fingerprint(jdbc);
            assertThatThrownBy(() -> transaction(jdbc).execute(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, request(true))))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class,
                            failure -> assertThat(failure.getReport().toString()).contains(table,
                                    "physical_dependency"));
            assertThat(fingerprint(jdbc)).isEqualTo(before);
        });
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"production", "header_ref", "line_version", "no_header_version", "no_line_version", "no_lot",
                    "tenant", "conflicting_lot"})
    void linkedSourcesAndStaleOrAmbiguousRowsNeverChangeData(String scenario) throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            GrReplaceItemsRequest input = request(false);
            RequestContext context = CONTEXT;
            switch (scenario) {
                case "production" -> sql.execute("UPDATE fixture.inv_header SET trans_type='GR-PROD' WHERE id=2");
                case "header_ref" -> sql.execute("UPDATE fixture.inv_header SET ref_code='REQ-TEST' WHERE id=2");
                case "line_version" -> sql.execute("UPDATE fixture.inv_transaction SET version=3 WHERE id=102");
                case "no_header_version" -> input.setExpectedVersion(null);
                case "no_line_version" ->
                        input.setItems(List.of(new GrReplaceItemsRequest.Row(102L, "OLD", "NEW", null, null, null)));
                case "no_lot" -> sql.execute("UPDATE fixture.inv_transaction SET lot_id=NULL WHERE id=102");
                case "conflicting_lot" -> sql.execute(
                        "INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,"
                                +
                                "item_id,site_id,warehouse_id,lot_id,quantity,unit) VALUES(202,137,2,102,20,30,40,999,10,'EA')");
                case "tenant" -> context = RequestContext.of(999L, "test");
                default -> throw new IllegalStateException(scenario);
            }
            RequestContext actual = context;
            Map<String, String> before = fingerprint(jdbc);
            assertThatThrownBy(() -> transaction(jdbc).execute(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(actual, input)))
                    .isInstanceOf(InventoryWorkspaceValidationException.class);
            assertThat(fingerprint(jdbc)).isEqualTo(before);
        });
    }

    @Test
    void fractionalQuantityAndNewBaseUnitPreserveInputQuantityUnitAndMoneyAndUnselectedLines() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("DELETE FROM fixture.lot_transaction WHERE inv_transaction_id=105");
            sql.execute("DELETE FROM fixture.inv_accounting WHERE inv_transaction_id=105");
            sql.execute("DELETE FROM fixture.inv_transaction WHERE id IN(104,105)");
            sql.execute("DELETE FROM fixture.inv_header WHERE id IN(4,5)");
            sql.execute("UPDATE fixture.item SET unit='KG' WHERE id=21");
            sql.execute("UPDATE fixture.item_exchange SET to_unit='KG',rate=2 WHERE item_id=21");
            sql.execute("UPDATE fixture.inv_transaction SET quantity=1.5,total_amount=60 WHERE id=102");
            sql.execute("UPDATE fixture.inv_accounting SET amount=60 WHERE inv_transaction_id=102");
            sql.execute(
                    "INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,lot_id,quantity,unit,unit_cost,total_amount)"
                            + " VALUES(106,137,2,20,30,40,502,1,'EA',20,20)");
            transaction(jdbc).executeWithoutResult(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, request(false)));
            Map<String, Object> line =
                    jdbc.queryForMap("SELECT * FROM scm_inv_service.inv_transaction WHERE id=102", Map.of());
            assertThat(line).containsEntry("unit", "EA").containsEntry("base_unit", "KG");
            assertThat((BigDecimal) line.get("quantity")).isEqualByComparingTo("1.5");
            assertThat((BigDecimal) line.get("base_quantity")).isEqualByComparingTo("3");
            assertThat((BigDecimal) line.get("total_amount")).isEqualByComparingTo("60");
            assertDecimal(jdbc, "SELECT quantity FROM scm_inv_service.lot_master WHERE inv_transaction_id=102", "3");
            assertDecimal(jdbc, "SELECT unit_cost FROM scm_inv_service.lot_master WHERE inv_transaction_id=102", "20");
            assertThat(
                    jdbc.queryForMap("SELECT item_id,lot_id,version FROM scm_inv_service.inv_transaction WHERE id=106",
                            Map.of()))
                    .containsEntry("item_id", 20L).containsEntry("lot_id", 502L).containsEntry("version", 0L);
        });
    }

    @Test
    void replacementFreezesNewExpiryPolicyUsingTheUnchangedReceiptTransDate() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("UPDATE fixture.item SET expiry_managed=true,expiry_calculation_method='TRANSACTION_DATE',"
                    + "expiry_days=365,expiry_policy_version=7 WHERE id=21");
            transaction(jdbc).executeWithoutResult(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, request(false)));
            Instant transDate = jdbc.queryForObject("SELECT trans_date FROM scm_inv_service.inv_header WHERE id=2",
                    Map.of(), Timestamp.class).toInstant();
            assertThat(jdbc.queryForObject("SELECT expired_at FROM scm_inv_service.inv_transaction WHERE id=102",
                    Map.of(), Timestamp.class).toInstant()).isEqualTo(ExpiryDates.calculate(transDate, 365));
            assertThat(jdbc.queryForObject("SELECT data FROM scm_inv_service.inv_transaction WHERE id=102", Map.of(),
                    String.class))
                    .contains("TRANSACTION_DATE", "\"frozen\":true", "\"expiryDays\":365");
        });
    }

    @Test
    void preflightDoesNotUseAnAfternoonReceiptToCoverAMorningIssueOfTheNewItem() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("UPDATE fixture.inv_header SET trans_date='2026-06-02 16:00:00+07' WHERE id=4");
            sql.execute("UPDATE fixture.inv_header SET trans_date='2026-06-02 09:00:00+07' WHERE id=5");
            Map<String, String> before = fingerprint(jdbc);
            assertThatThrownBy(() -> transaction(jdbc).execute(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, request(false))))
                    .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class,
                            failure -> assertThat(failure.getReport().toString()).contains("historical_stock",
                                    "GI-NEW"));
            assertThat(fingerprint(jdbc)).isEqualTo(before);
        });
    }

    @Test
    void unrelatedItemOnASharedIssueIsOutsideTheReplacementReplayAndHistoricalGuard() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("INSERT INTO fixture.item(id,company_id,code,unit) VALUES(22,137,'UNRELATED','EA')");
            sql.execute(
                    "INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,lot_id,quantity,unit,unit_cost,total_amount)"
                            + " VALUES(106,137,3,22,30,40,700,99,'EA',20,1980)");
            transaction(jdbc).executeWithoutResult(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, request(false)));
            assertThat(jdbc.queryForObject("SELECT item_id FROM scm_inv_service.inv_transaction WHERE id=102", Map.of(),
                    Long.class))
                    .isEqualTo(21L);
            assertDecimal(jdbc, "SELECT quantity FROM scm_inv_service.inv_transaction WHERE id=106", "99");
        });
    }

    private static Map<String, Object> poRow(Long itemId) {
        return Map.of("inv_transaction_id", 102L, "source_item_id", itemId, "source_quantity", BigDecimal.TEN,
                "source_total_amount", new BigDecimal("400"), "source_unit", "EA", "source_unit_cost",
                new BigDecimal("40"),
                "source_receipt_date", Timestamp.valueOf("2026-06-02 00:00:00"),
                "source_site_id", 30L, "source_warehouse_id", 40L);
    }

    @Test
    void accountingKeepsItsSegmentAndRepointsTheLotLinkAndHashToTheReplacement() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,"
                    +
                    "site_id,warehouse_id,lot_id,quantity,unit,unit_cost) VALUES(202,137,2,102,20,30,40,501,10,'EA',40)");
            sql.execute(
                    "UPDATE fixture.inv_accounting SET lot_transaction_id=202,segment_id='SEG',hash='OLD-HASH' WHERE inv_transaction_id=102");
            transaction(jdbc).executeWithoutResult(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, request(false)));
            Long lotTransactionId =
                    jdbc.queryForObject("SELECT id FROM scm_inv_service.lot_transaction WHERE inv_transaction_id=102",
                            Map.of(), Long.class);
            assertThat(lotTransactionId).isNotEqualTo(202L);
            List<Map<String, Object>> rows =
                    jdbc.queryForList("SELECT * FROM scm_inv_service.inv_accounting WHERE inv_transaction_id=102",
                            Map.of());
            for (Map<String, Object> row : rows) {
                assertThat(row).containsEntry("lot_transaction_id", lotTransactionId)
                        .containsEntry("segment_id", "SEG");
                String account = row.get("type").equals("DEBIT") ? "1562" : "331";
                assertThat(row).containsEntry("accounting", account)
                        .containsEntry("hash", InvAccounting.createHash(CONTEXT,
                                InvAccountingDTO.builder().invTransactionId(102L).lotTransactionId(lotTransactionId)
                                        .type(row.get("type").toString()).accounting(account).segmentId("SEG")
                                        .build()));
            }
        });
    }

    @Test
    void replacingTheLastReceiptOfTheOldItemRemovesItsStockAndHistoryInsteadOfKeepingGhostBalances() throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("DELETE FROM fixture.lot_transaction WHERE inv_transaction_id=103");
            sql.execute("DELETE FROM fixture.inv_accounting WHERE inv_transaction_id=103");
            sql.execute("DELETE FROM fixture.inv_transaction WHERE id IN(101,103)");
            sql.execute("DELETE FROM fixture.inv_header WHERE id IN(1,3)");
            InventoryResyncReplayService replay = replay(jdbc, rebuild);
            transaction(jdbc).executeWithoutResult(status -> replay.replay(CONTEXT, List.of(20L, 21L), false, () -> {
            }));
            assertDecimal(jdbc, "SELECT available FROM scm_inv_service.item_site WHERE item_id=20", "10");
            transaction(jdbc).executeWithoutResult(status -> service(jdbc, replay,
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, request(false)));
            for (String table : List.of("item_site", "item_site_history", "item_warehouse", "item_warehouse_history",
                    "lot_master", "lot_history")) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service." + table
                        + " WHERE company_id=137 AND item_id=20", Map.of(), Integer.class)).as(table).isZero();
            }
            assertDecimal(jdbc, "SELECT available FROM scm_inv_service.item_site WHERE item_id=21", "18");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"AVERAGE_PERIOD", "STANDARD_COST", "LOT", "FIFO", "LIFO", "FEFO", "MANUAL_SPECIFIC_COST",
            "NO_COST"})
    void replacementUsesTheNewItemsPricingMethodWithoutChangingTheReceiptAmount(String method) throws Exception {
        InventoryDocumentPostgresTest.runFixture((sql, jdbc, rebuild) -> {
            source(sql);
            sql.execute("DELETE FROM fixture.lot_transaction WHERE inv_transaction_id=105");
            sql.execute("DELETE FROM fixture.inv_accounting WHERE inv_transaction_id=105");
            sql.execute("DELETE FROM fixture.inv_transaction WHERE id IN(104,105)");
            sql.execute("DELETE FROM fixture.inv_header WHERE id IN(4,5)");
            sql.execute("UPDATE fixture.item SET pricing_method='" + method + "',standard_cost=45 WHERE id=21");
            transaction(jdbc).executeWithoutResult(status -> service(jdbc, replay(jdbc, rebuild),
                    mock(GrPoMigrationReferenceSupport.class)).replace(CONTEXT, request(false)));
            assertThat(jdbc.queryForObject("SELECT pricing_method FROM scm_inv_service.inv_transaction WHERE id=102",
                    Map.of(), String.class))
                    .isEqualTo(method);
            assertDecimal(jdbc, "SELECT total_amount FROM scm_inv_service.inv_transaction WHERE id=102", "400");
            assertDecimal(jdbc, "SELECT available FROM scm_inv_service.item_site WHERE item_id=21", "10");
            assertDecimal(jdbc, "SELECT on_hand FROM scm_inv_service.item_warehouse WHERE item_id=21", "10");
            assertDecimal(jdbc, "SELECT quantity FROM scm_inv_service.lot_master WHERE inv_transaction_id=102", "10");
            if (method.equals("STANDARD_COST")) {
                assertDecimal(jdbc, "SELECT standard_cost FROM scm_inv_service.inv_transaction WHERE id=102", "45");
            }
        });
    }

    private static void source(Statement sql) throws Exception {
        sql.execute("CREATE TABLE IF NOT EXISTS fixture.migrate_item_site (LIKE fixture.item_site INCLUDING ALL)");
        sql.execute(
                "CREATE TABLE IF NOT EXISTS fixture.migrate_item_site_history (LIKE fixture.item_site_history INCLUDING ALL)");
        sql.execute("ALTER TABLE fixture.inv_header ADD COLUMN invoice_no varchar");
        sql.execute(
                "ALTER TABLE fixture.inv_transaction ADD COLUMN ref_header_code varchar,ADD COLUMN prd_ord_id bigint,"
                        + "ADD COLUMN debit varchar,ADD COLUMN credit varchar,ADD COLUMN item_packaging_id bigint,"
                        +
                        "ADD COLUMN packaging_code varchar,ADD COLUMN packaging_barcode varchar,ADD COLUMN packaging_selection_source varchar");
        sql.execute("ALTER TABLE fixture.inv_accounting ADD COLUMN hash varchar,ADD COLUMN segment_id varchar");
        sql.execute("ALTER TABLE fixture.item ADD COLUMN serial_supplier_required boolean DEFAULT false");
        sql.execute("ALTER TABLE fixture.item_exchange ADD COLUMN whole_quantity_only boolean DEFAULT false");
        sql.execute("ALTER TABLE fixture.item_warehouse_allocation ADD COLUMN header_id bigint");
        sql.execute(
                "UPDATE fixture.item SET code='OLD',name='Hàng cũ',goods_group_id=10,expiry_managed=false,use_manual_lot=false WHERE id=20");
        sql.execute(
                "INSERT INTO fixture.item(id,company_id,code,name,unit,goods_group_id,expiry_managed,use_manual_lot)"
                        + " VALUES(21,137,'NEW','Hàng mới','EA',11,false,false)");
        sql.execute("INSERT INTO fixture.category(id,company_id,type,account_id) VALUES"
                + "(10,137,'goods-group','1561'),(11,137,'goods-group','1562')");
        sql.execute("INSERT INTO fixture.item_exchange(id,company_id,item_id,from_unit,to_unit,rate)"
                + " VALUES(701,137,20,'EA','EA',1),(702,137,21,'EA','EA',1)");
        sql.execute("INSERT INTO fixture.inv_header(id,company_id,code,transaction,trans_type,trans_date) VALUES"
                + "(1,137,'GR-1','GR','GR','2026-06-01'),(2,137,'GR-2','GR','GR','2026-06-02'),"
                + "(3,137,'GI-3','GI','GI','2026-07-03'),(4,137,'GR-NEW','GR','GR','2026-06-01'),"
                + "(5,137,'GI-NEW','GI','GI','2026-08-03')");
        sql.execute(
                "INSERT INTO fixture.inv_transaction(id,company_id,inv_header_id,item_id,site_id,warehouse_id,lot_id,"
                        + "quantity,unit,unit_cost,total_amount,debit,credit,coa_id,sob_id) VALUES"
                        + "(101,137,1,20,30,40,500,10,'EA',20,200,'1561','331',1,1),"
                        + "(102,137,2,20,30,40,501,10,'EA',40,400,'1561','331',1,1),"
                        + "(103,137,3,20,30,40,500,4,'EA',20,80,'632','1561',1,1),"
                        + "(104,137,4,21,30,40,600,10,'EA',60,600,'1562','331',1,1),"
                        + "(105,137,5,21,30,40,600,2,'EA',60,120,'632','1562',1,1)");
        sql.execute(
                "INSERT INTO fixture.lot_transaction(id,company_id,inv_header_id,inv_transaction_id,item_id,site_id,"
                        + "warehouse_id,lot_id,quantity,unit,unit_cost,unit_cost_at_time) VALUES"
                        + "(203,137,3,103,20,30,40,500,4,'EA',20,20),(205,137,5,105,21,30,40,600,2,'EA',60,60)");
        sql.execute(
                "INSERT INTO fixture.inv_accounting(id,company_id,inv_transaction_id,type,accounting,amount,coa_id,sob_id) VALUES"
                        + "(302,137,102,'DEBIT','1561',400,1,1),(303,137,102,'CREDIT','331',400,1,1),"
                        + "(403,137,103,'DEBIT','632',80,1,1),(404,137,103,'CREDIT','1561',80,1,1),"
                        + "(505,137,105,'DEBIT','632',120,1,1),(506,137,105,'CREDIT','1562',120,1,1)");
    }

    private static GrItemReplacementService service(NamedParameterJdbcTemplate jdbc,
                                                    InventoryResyncReplayService replay,
                                                    GrPoMigrationReferenceSupport po) {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        HistoricalStockValidator historical =
                new HistoricalStockValidator(jdbc.getJdbcTemplate().getDataSource(), mapper);
        String schema = jdbc.queryForObject("SELECT relnamespace::regnamespace::text FROM pg_class"
                + " WHERE oid='scm_inv_service.inv_header'::regclass", Map.of(), String.class);
        ReflectionTestUtils.setField(historical, "schema", schema);
        return new GrItemReplacementService(jdbc, new ObjectMapper(), mock(RedisLockService.class),
                mock(InventoryResyncLockService.class), replay, new GrItemReplacementGuard(jdbc), po,
                mock(AccountUsageValidator.class), historical);
    }

    private static InventoryResyncReplayService replay(NamedParameterJdbcTemplate jdbc,
                                                       InventoryV2RebuildService rebuild) {
        WacMigrationService wac = new WacMigrationService(jdbc);
        ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", rebuild);
        return new InventoryResyncReplayService(jdbc, jdbc.getJdbcTemplate().getDataSource(), rebuild, wac,
                new InventoryV2MergeService(jdbc, rebuild));
    }

    private static TransactionTemplate transaction(NamedParameterJdbcTemplate jdbc) {
        return new TransactionTemplate(new DataSourceTransactionManager(jdbc.getJdbcTemplate().getDataSource()));
    }

    private static void assertDecimal(NamedParameterJdbcTemplate jdbc, String sql, String expected) {
        assertThat(jdbc.queryForObject(sql, Map.of(), BigDecimal.class)).isEqualByComparingTo(expected);
    }

    private static Map<String, String> fingerprint(NamedParameterJdbcTemplate jdbc) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String table : TABLES) {
            result.put(table,
                    jdbc.queryForObject("SELECT md5(COALESCE(string_agg(to_jsonb(t)::text,',' ORDER BY id),''))"
                            + " FROM scm_inv_service." + table + " t WHERE company_id=137", Map.of(), String.class));
        }
        return result;
    }
}
