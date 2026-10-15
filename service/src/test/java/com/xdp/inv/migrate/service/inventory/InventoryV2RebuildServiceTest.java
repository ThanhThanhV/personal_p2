package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.migrate.service.inventory.InventoryV2RebuildService;

import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InventoryV2RebuildServiceTest {

    @Test
    void automaticallyClonesMissingV2TableFromProductionSchema() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);

        service.ensureTable("lot_history_migrate");

        verify(jdbc).update(eq("CREATE TABLE IF NOT EXISTS scm_inv_service.lot_history_migrate "
                + "(LIKE scm_inv_service.lot_history INCLUDING ALL)"), anyMap());
        assertThatThrownBy(() -> service.ensureTable("unsafe_table_migrate"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ensureTableOnlyAcceptsSixMigrateTablesAndNeverCreatesTheOriginals() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        for (String original : List.of("item_site", "item_site_history", "item_warehouse",
                "item_warehouse_history", "lot_master", "lot_history")) {
            service.ensureTable(original + "_migrate");
            verify(jdbc).update(eq("CREATE TABLE IF NOT EXISTS scm_inv_service." + original
                    + "_migrate (LIKE scm_inv_service." + original + " INCLUDING ALL)"), anyMap());
            assertThatThrownBy(() -> service.ensureTable(original)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.ensureTable(original + "_v2")).isInstanceOf(IllegalArgumentException.class);
        }
        verify(jdbc, times(6)).update(anyString(), anyMap());
    }

    @Test
    void resolvePairsDefaultsToAllAndRejectsUnknownPair() {
        InventoryV2RebuildService service = new InventoryV2RebuildService(mock(NamedParameterJdbcTemplate.class));

        assertThat(service.resolvePairs(null)).containsExactlyInAnyOrder("ITEM_SITE", "ITEM_WAREHOUSE", "LOT");
        assertThat(service.resolvePairs(List.of("lot", "item_warehouse")))
                .containsExactly("LOT", "ITEM_WAREHOUSE");
        assertThatThrownBy(() -> service.resolvePairs(List.of("UNKNOWN")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rebuildWarehousePreservesSourceIdsForComparison() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(startsWith("SELECT 1 FROM"), anyMap())).thenReturn(List.of(Map.of("1", 1)));

        Map<String, Object> master = new LinkedHashMap<>();
        master.put("id", 100L); master.put("company_id", 10L); master.put("item_id", 20L);
        master.put("site_id", 30L); master.put("warehouse_id", 40L); master.put("available", BigDecimal.ZERO);
        master.put("unit", "BOX");
        when(jdbc.queryForList(contains("SELECT m.* FROM scm_inv_service.item_warehouse m"), anyMap()))
                .thenReturn(List.of(master), Collections.emptyList());

        Map<String, Object> history = new LinkedHashMap<>();
        history.put("id", 200L); history.put("company_id", 10L); history.put("item_warehouse_id", 100L);
        history.put("inv_header_id", 300L);
        history.put("item_id", 20L); history.put("site_id", 30L); history.put("warehouse_id", 40L);
        history.put("unit", "BOX"); history.put("quantity", new BigDecimal("2"));
        when(jdbc.queryForList(contains("SELECT h.* FROM scm_inv_service.item_warehouse_history h"), anyMap()))
                .thenReturn(List.of(history), Collections.emptyList());
        when(jdbc.queryForList(contains("FROM scm_inv_service.lot_transaction lt"), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbc.queryForList(contains("SELECT item.id item_id,item.unit base_unit"), anyMap()))
                .thenReturn(List.of(new LinkedHashMap<>(Map.of(
                        "item_id", 20L, "base_unit", "EA", "from_unit", "BOX",
                        "to_unit", "EA", "rate", new BigDecimal("10")))));
        java.sql.Timestamp transDate = java.sql.Timestamp.valueOf("2026-08-01 09:30:00");
        when(jdbc.queryForList(contains("SELECT id,trans_date FROM scm_inv_service.inv_header"), anyMap()))
                .thenReturn(List.of(Map.of("id", 300L, "trans_date", transDate, "create_by", "header-user")));
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(0);

        service.rebuild(10L, "tester", WacRecalculateRequest.builder()
                        .rebuildFromHeader(true).build(),
                Set.of(InventoryV2RebuildService.ITEM_WAREHOUSE));

        verify(jdbc).batchUpdate(argThat(sql -> sql.contains("INSERT INTO scm_inv_service.item_warehouse_migrate")
                        && sql.contains("ON CONFLICT (id) DO UPDATE")),
                argThat((SqlParameterSource[] batch) -> batch.length == 1
                        && Objects.equals(batch[0].getValue("id"), 100L)));
        verify(jdbc).batchUpdate(argThat(sql -> sql.contains("INSERT INTO scm_inv_service.item_warehouse_history_migrate")
                        && sql.contains("ON CONFLICT (id) DO UPDATE")),
                argThat((SqlParameterSource[] batch) -> batch.length == 1
                        && Objects.equals(batch[0].getValue("id"), 200L)
                        && Objects.equals(batch[0].getValue("item_warehouse_id"), 100L)
                        && Objects.equals(batch[0].getValue("unit"), "EA")
                        && new BigDecimal("20").compareTo((BigDecimal) batch[0].getValue("quantity")) == 0
                        && Objects.equals(batch[0].getValue("create_date"), transDate)
                        && Objects.equals(batch[0].getValue("create_by"), "tester")
                        && Objects.equals(batch[0].getValue("update_by"), "tester")));
        verify(jdbc).queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.inv_transaction it")
                        && sql.contains("'INV-GR','SR'")
                        && sql.contains("ih.trans_type")), anyMap());
        verify(jdbc).queryForList(argThat(sql -> sql != null
                        && sql.contains("WITH normalized AS")
                        && sql.contains("UPPER(COALESCE(lt.action,''))='TRANSFER'")
                        && sql.contains("COALESCE(lt.unit_cost_at_time,lt.unit_cost)")
                        && sql.contains("missing_cost_count")
                        && sql.contains("negative_cost_count")
                        && sql.contains("'INV-GI','SI','GI-RET'")
                        && sql.contains("ih.trans_type='ADJ-IN'")
                        && sql.contains("ih.trans_type='ADJ-OUT'")), anyMap());
    }

    @Test
    void rebuildAdjustmentUsesNewReceiptCostAndKeepsOriginalLotQuantity() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        Map<String, Object> master = new LinkedHashMap<>(Map.of(
                "id", 100L, "company_id", 10L, "item_id", 20L, "site_id", 30L,
                "warehouse_id", 40L, "unit", "EA"));
        Map<String, Object> history = new LinkedHashMap<>(Map.of(
                "id", 200L, "company_id", 10L, "item_warehouse_id", 100L,
                "inv_header_id", 300L, "item_id", 20L, "site_id", 30L,
                "warehouse_id", 40L, "unit", "EA"));
        when(jdbc.queryForList(contains("SELECT m.* FROM scm_inv_service.item_warehouse m"), anyMap()))
                .thenReturn(List.of(master), List.of());
        when(jdbc.queryForList(contains("SELECT h.* FROM scm_inv_service.item_warehouse_history h"), anyMap()))
                .thenReturn(List.of(history), List.of());
        when(jdbc.queryForList(contains("SELECT item.id item_id,item.unit base_unit"), anyMap()))
                .thenReturn(List.of(Map.of("item_id", 20L, "base_unit", "EA")));

        service.rebuild(10L, "tester", WacRecalculateRequest.builder().rebuildFromHeader(true).build(),
                Set.of(InventoryV2RebuildService.ITEM_WAREHOUSE));

        org.mockito.ArgumentCaptor<String> queries = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc, atLeastOnce()).queryForList(queries.capture(), anyMap());
        String movementSql = queries.getAllValues().stream()
                .filter(sql -> sql.contains("WITH normalized AS")).findFirst().orElseThrow();
        assertThat(movementSql).contains("THEN COALESCE(NULLIF(lt.unit_cost,0),lt.unit_cost_at_time,0)")
                .contains("THEN CASE WHEN ih.ref_type='DOCUMENT-CANCEL' THEN 'DECREASE' ELSE 'INCREASE' END")
                .contains("THEN CASE WHEN ih.ref_type='DOCUMENT-CANCEL' THEN 'INCREASE' ELSE 'DECREASE' END");
        org.mockito.ArgumentCaptor<String> updates = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc, atLeastOnce()).update(updates.capture(), anyMap());
        String receiptsSql = updates.getAllValues().stream()
                .filter(sql -> sql.contains("WITH receipts AS")).findFirst().orElseThrow();
        assertThat(receiptsSql).doesNotContain("ADJ-IN").contains("'INV-GR','SR'");
    }

    @Test
    void rejectsTransferWhenSourceAndTargetDoNotBalance() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(startsWith("SELECT 1 FROM"), anyMap())).thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM scm_inv_service.item_warehouse_history_migrate"),
                anyMap(), eq(Long.class))).thenReturn(1L);
        when(jdbc.queryForObject(argThat(sql -> sql != null && sql.contains("invalid command impossible marker")),
                anyMap(), eq(Integer.class))).thenReturn(0);
        when(jdbc.queryForObject(argThat(sql -> sql != null && sql.contains("transfer_pair")),
                anyMap(), eq(Integer.class))).thenReturn(1);

        assertThatThrownBy(() -> service.rebuild(10L, "tester",
                WacRecalculateRequest.builder().rebuildFromHeader(false).build(),
                Set.of(InventoryV2RebuildService.ITEM_WAREHOUSE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SOURCE/TARGET");
    }

    @Test
    void rebuildFromHeaderRejectsTransferWithoutImmutableOrLegacyCost() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(startsWith("SELECT 1 FROM"), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));

        Map<String, Object> master = new LinkedHashMap<>();
        master.put("id", 100L); master.put("company_id", 10L); master.put("item_id", 20L);
        master.put("site_id", 30L); master.put("warehouse_id", 40L);
        master.put("available", BigDecimal.ONE); master.put("unit", "EA");
        when(jdbc.queryForList(contains("SELECT m.* FROM scm_inv_service.item_warehouse m"), anyMap()))
                .thenReturn(List.of(master), Collections.emptyList());

        Map<String, Object> history = new LinkedHashMap<>();
        history.put("id", 200L); history.put("company_id", 10L);
        history.put("item_warehouse_id", 100L); history.put("inv_header_id", 300L);
        history.put("inv_transaction_id", 400L); history.put("item_id", 20L);
        history.put("site_id", 30L); history.put("warehouse_id", 40L);
        history.put("location_id", null); history.put("unit", "EA");
        history.put("quantity", BigDecimal.ONE);
        when(jdbc.queryForList(contains("SELECT h.* FROM scm_inv_service.item_warehouse_history h"), anyMap()))
                .thenReturn(List.of(history), Collections.emptyList());
        when(jdbc.queryForList(contains("SELECT item.id item_id,item.unit base_unit"), anyMap()))
                .thenReturn(List.of(Map.of("item_id", 20L, "base_unit", "EA")));
        when(jdbc.queryForList(argThat(sql -> sql != null && sql.contains("WITH normalized AS")), anyMap()))
                .thenReturn(List.of(Map.ofEntries(
                        Map.entry("inv_header_id", 300L), Map.entry("inv_transaction_id", 400L),
                        Map.entry("item_id", 20L), Map.entry("site_id", 30L),
                        Map.entry("warehouse_id", 40L), Map.entry("lot_transaction_id", 500L),
                        Map.entry("movement_quantity", BigDecimal.ONE),
                        Map.entry("movement_command", "INCREASE"),
                        Map.entry("missing_cost_count", 1L), Map.entry("negative_cost_count", 0L),
                        Map.entry("transfer_movement", true))));

        assertThatThrownBy(() -> service.rebuild(10L, "tester",
                WacRecalculateRequest.builder().rebuildFromHeader(true).build(),
                Set.of(InventoryV2RebuildService.ITEM_WAREHOUSE)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("missing inventory-cost snapshot");
    }

    @Test
    void validatesMonthFormat() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForList(startsWith("SELECT 1 FROM"), anyMap())).thenReturn(List.of(Map.of("1", 1)));
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .months(List.of("08/2026")).build();

        assertThatThrownBy(() -> service.rebuild(10L, "tester", request,
                Set.of(InventoryV2RebuildService.ITEM_WAREHOUSE)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("yyyy-MM");
    }

    @Test
    void monthlyRunReplacesOnlySelectedHistoryMonths() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(startsWith("SELECT 1 FROM"), anyMap())).thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForList(startsWith("SELECT m.* FROM"), anyMap())).thenReturn(Collections.emptyList());
        when(jdbc.queryForList(startsWith("SELECT h.* FROM"), anyMap())).thenReturn(Collections.emptyList());
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(0);

        service.rebuild(10L, "tester", WacRecalculateRequest.builder()
                        .months(List.of("2026-07", "2026-08")).build(),
                Set.of(InventoryV2RebuildService.ITEM_WAREHOUSE));

        verify(jdbc).update(argThat(sql -> sql.startsWith("DELETE FROM scm_inv_service.item_warehouse_history_migrate")
                && sql.contains("TO_CHAR") && sql.contains("IN (:months)")),
                argThat((Map<String, ?> params) -> Objects.equals(params.get("months"), List.of("2026-07", "2026-08"))));
        verify(jdbc, never()).update(startsWith("DELETE FROM scm_inv_service.item_warehouse_migrate"), anyMap());
    }

    @Test
    void monthlyItemSiteRunUsesCreateDateBecauseHistoryHasNoTransDateColumn() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(startsWith("SELECT 1 FROM"), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForList(contains("FROM scm_inv_service.config"), anyMap()))
                .thenReturn(List.of(Map.of("pricing_scope", "SITE")));
        when(jdbc.queryForList(startsWith("SELECT m.* FROM"), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbc.queryForList(startsWith("SELECT h.* FROM"), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(0);

        service.rebuild(10L, "tester", WacRecalculateRequest.builder()
                        .months(List.of("2026-08")).rebuildFromHeader(false).build(),
                Set.of(InventoryV2RebuildService.ITEM_SITE));

        verify(jdbc).update(argThat(sql -> sql.startsWith(
                        "DELETE FROM scm_inv_service.item_site_history_migrate h")
                        && sql.contains("TO_CHAR(h.create_date,'YYYY-MM')")
                        && !sql.contains("h.trans_date")), anyMap());
        verify(jdbc, atLeastOnce()).queryForList(argThat(sql -> sql.startsWith(
                        "SELECT m.* FROM scm_inv_service.item_site m")
                        && !sql.contains("item_site_history sh")
                        && !sql.contains("sh.trans_date")), anyMap());
        verify(jdbc, atLeastOnce()).queryForList(argThat(sql -> sql.startsWith(
                        "SELECT h.* FROM scm_inv_service.item_site_history h")
                        && sql.contains("TO_CHAR(h.create_date,'YYYY-MM')")
                        && !sql.contains("h.trans_date")), anyMap());
    }

    @Test
    void warehouseReplayUsesLotOpeningAndBusinessTimelineForCancellation() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(startsWith("SELECT 1 FROM"), anyMap())).thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForList(startsWith("SELECT m.* FROM"), anyMap())).thenReturn(Collections.emptyList());
        when(jdbc.queryForList(startsWith("SELECT h.* FROM"), anyMap())).thenReturn(Collections.emptyList());
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(0);

        service.rebuild(10L, "tester", WacRecalculateRequest.builder()
                        .rebuildFromHeader(true).build(),
                Set.of(InventoryV2RebuildService.ITEM_WAREHOUSE));

        verify(jdbc, atLeastOnce()).update(argThat(sql -> sql.contains("source_lot_opening")
                        && sql.contains("FIRST_VALUE(COALESCE(h.available,0)")
                        && sql.contains("COALESCE(ih.trans_date,h.trans_date,h.create_date)")
                        && sql.contains("WHEN h.command='INCREASE' THEN 0 ELSE 1 END")
                        && sql.contains(":replayAllMonths OR")),
                argThat((Map<String, ?> params) -> Boolean.TRUE.equals(params.get("replayAllMonths"))
                        && "".equals(params.get("replayFromMonth"))));
    }

    @Test
    void historyReplayUsesHistoryTimelineAndDoesNotRefreshFromDocuments() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(startsWith("SELECT 1 FROM"), anyMap())).thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM scm_inv_service.item_warehouse_history_migrate"),
                anyMap(), eq(Long.class))).thenReturn(1L);
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(0);

        service.rebuild(10L, "tester", WacRecalculateRequest.builder()
                        .rebuildFromHeader(false).build(),
                Set.of(InventoryV2RebuildService.ITEM_WAREHOUSE));

        verify(jdbc, atLeastOnce()).update(argThat(sql -> sql.contains("COALESCE(h.trans_date,h.create_date)")
                        && !sql.contains("SELECT h.id,COALESCE(ih.trans_date,h.trans_date,h.create_date)")),
                anyMap());
        verify(jdbc, never()).queryForList(contains("FROM scm_inv_service.lot_transaction lt"), anyMap());
    }

    @Test
    void rejectsChangedGrQuantityWhenMultipleLotsHaveNoExplicitNewAllocation() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(startsWith("SELECT 1 FROM"), anyMap())).thenReturn(List.of(Map.of("1", 1)));
        Map<String, Object> master1 = new LinkedHashMap<>(Map.of(
                "id", 100L, "company_id", 10L, "item_id", 20L, "site_id", 30L,
                "warehouse_id", 40L, "unit", "EA"));
        Map<String, Object> master2 = new LinkedHashMap<>(Map.of(
                "id", 101L, "company_id", 10L, "item_id", 20L, "site_id", 30L,
                "warehouse_id", 40L, "unit", "EA"));
        when(jdbc.queryForList(contains("SELECT m.* FROM scm_inv_service.lot_master m"), anyMap()))
                .thenReturn(List.of(master1, master2), Collections.emptyList());
        Map<String, Object> history = new LinkedHashMap<>(Map.of(
                "id", 200L, "company_id", 10L, "lot_id", 100L, "inv_header_id", 300L,
                "inv_transaction_id", 400L, "item_id", 20L, "site_id", 30L,
                "warehouse_id", 40L, "unit", "EA"));
        when(jdbc.queryForList(contains("SELECT h.* FROM scm_inv_service.lot_history h"), anyMap()))
                .thenReturn(List.of(history), Collections.emptyList());
        when(jdbc.queryForList(contains("FROM scm_inv_service.lot_master lm"), anyMap()))
                .thenReturn(List.of(new LinkedHashMap<>(Map.of(
                        "inv_header_id", 300L, "inv_transaction_id", 400L, "lot_id", 100L,
                        "item_id", 20L, "site_id", 30L, "warehouse_id", 40L,
                        "lot_quantity", new BigDecimal("3"), "transaction_quantity", new BigDecimal("10"),
                        "lot_count", 2L, "allocated_quantity", new BigDecimal("9")))));
        when(jdbc.queryForList(contains("SELECT item.id item_id,item.unit base_unit"), anyMap()))
                .thenReturn(List.of(Map.of("item_id", 20L, "base_unit", "EA")));
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(0);

        assertThatThrownBy(() -> service.rebuild(10L, "tester",
                WacRecalculateRequest.builder().rebuildFromHeader(true).build(),
                Set.of(InventoryV2RebuildService.LOT)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Explicit per-lot quantities are required");
        verify(jdbc).queryForList(argThat(sql -> sql.contains("FROM scm_inv_service.lot_master lm")
                        && sql.contains("EXISTS (")
                        && sql.contains("source_history.lot_id=lm.id")
                        && sql.contains("source_history.status=1")),
                anyMap());
    }

    @Test
    void rejectsTransactionUnitThatIsNotConvertibleToItemBaseUnit() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(contains("SELECT transaction_table,transaction_id"), anyMap()))
                .thenReturn(List.of(Map.of(
                        "transaction_table", "lot_transaction", "transaction_id", 99L,
                        "inv_header_id", 88L, "item_id", 20L,
                        "transaction_unit", "PALLET", "item_unit", "EA")));

        assertThatThrownBy(() -> service.rebuild(10L, "tester",
                WacRecalculateRequest.builder().build(),
                Set.of(InventoryV2RebuildService.LOT)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("lot_transaction")
                .hasMessageContaining("PALLET");
    }
}
