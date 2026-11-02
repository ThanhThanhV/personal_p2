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

        service.ensureTable("migrate_lot_history");

        verify(jdbc).update(eq("CREATE TABLE IF NOT EXISTS scm_inv_service.migrate_lot_history "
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
            service.ensureTable("migrate_" + original);
            verify(jdbc).update(eq("CREATE TABLE IF NOT EXISTS scm_inv_service.migrate_" + original
                    + " (LIKE scm_inv_service." + original + " INCLUDING ALL)"), anyMap());
            assertThatThrownBy(() -> service.ensureTable(original)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.ensureTable(original + "_migrate"))
                    .isInstanceOf(IllegalArgumentException.class);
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
    void headerRebuildIgnoresStaleOriginalBalancesAndCopiesNoOriginalRows() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        Map<String, Object> result = service.rebuild(10L, "tester",
                WacRecalculateRequest.builder().rebuildFromHeader(true).build(), Set.of("LOT"));
        assertThat(result.get("headerBasedClean")).isEqualTo(true);
        assertThat((Set<?>) result.get("createdTables")).hasSize(6);
        verify(jdbc, never()).queryForList(contains("SELECT m.* FROM scm_inv_service.item_warehouse m"), anyMap());
        verify(jdbc, never()).queryForList(contains("SELECT h.* FROM scm_inv_service.lot_history h"), anyMap());
        for (String table : List.of("lot_master", "lot_history", "item_warehouse", "item_warehouse_history",
                "item_site", "item_site_history")) {
            verify(jdbc).update(eq("DELETE FROM scm_inv_service.migrate_" + table + " WHERE company_id=:companyId"),
                    eq(Map.of("companyId", 10L)));
        }
    }
    @Test
    void headerMovementProjectionUsesActualAdjustmentCostAndTransferSnapshot() {
        String sql = InventoryDocumentMovements.rows("");
        assertThat(sql).contains("COALESCE(NULLIF(lt.unit_cost,0),lt.unit_cost_at_time)",
                "COALESCE(lt.unit_cost_at_time,lt.unit_cost,it.unit_cost)", "ih.ref_type header_ref_type");
        assertThat(sql).doesNotContain("standard_cost");
    }
    @Test
    void rejectsTransferWhenSourceAndTargetDoNotBalance() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(startsWith("SELECT 1 FROM"), anyMap())).thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForObject(contains("SELECT COUNT(*) FROM scm_inv_service.migrate_item_warehouse_history"),
                anyMap(), eq(Long.class))).thenReturn(1L);
        when(jdbc.queryForObject(argThat(sql -> sql != null && sql.contains("invalid command impossible marker")),
                anyMap(), eq(Integer.class))).thenReturn(0);
        when(jdbc.queryForList(argThat(sql -> sql != null && sql.contains("transfer_pairs AS")), anyMap()))
                .thenReturn(List.of(Map.of("total_count", 1L, "header_code", "TRANSFER-1",
                        "item_codes", "ITEM", "source_quantity", 2, "target_quantity", 1)));

        assertThatThrownBy(() -> service.rebuild(10L, "tester",
                WacRecalculateRequest.builder().rebuildFromHeader(false).build(),
                Set.of(InventoryV2RebuildService.ITEM_WAREHOUSE)))
                .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class,
                        error -> assertThat(error.getReport().toString())
                                .contains("TRANSFER_SOURCE_TARGET", "TRANSFER-1", "ITEM", "source_quantity=2"));
    }

    @Test
    void headerRebuildRejectsPartialScopeBeforeDeletingWorkspace() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        assertThatThrownBy(() -> service.rebuild(10L, "tester", WacRecalculateRequest.builder()
                .rebuildFromHeader(true).months(List.of("2026-10")).build(), Set.of("LOT")))
                .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class,
                        error -> assertThat(error.getReport().toString())
                                .contains("inventory_migrate_header_full_scope_required"));
        verify(jdbc, never()).update(startsWith("DELETE FROM"), anyMap());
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

        verify(jdbc).update(argThat(sql -> sql.startsWith("DELETE FROM scm_inv_service.migrate_item_warehouse_history")
                && sql.contains("TO_CHAR") && sql.contains("IN (:months)")),
                argThat((Map<String, ?> params) -> Objects.equals(params.get("months"), List.of("2026-07", "2026-08"))));
        verify(jdbc, never()).update(startsWith("DELETE FROM scm_inv_service.migrate_item_warehouse "), anyMap());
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
                        "DELETE FROM scm_inv_service.migrate_item_site_history h")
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
    void cleanHeaderReplayStartsAtZeroAndKeepsBusinessDateOrdering() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        service.rebuild(10L, "tester", WacRecalculateRequest.builder().rebuildFromHeader(true).build(), Set.of("LOT"));
        verify(jdbc).update(argThat(sql -> sql.contains("UPDATE scm_inv_service.migrate_item_warehouse_history h")
                && sql.contains("0::numeric balance") && sql.contains("CAST(COALESCE(ih.trans_date,h.trans_date,h.create_date)")
                && !sql.contains("source_lot_rows AS")), anyMap());
        verify(jdbc).update(argThat(sql -> sql.contains("UPDATE scm_inv_service.migrate_lot_history h")
                && sql.contains("0::numeric balance")), anyMap());
    }
    @Test
    void historyReplayUsesHistoryTimelineAndDoesNotRefreshFromDocuments() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(startsWith("SELECT 1 FROM"), anyMap())).thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM scm_inv_service.migrate_item_warehouse_history"),
                anyMap(), eq(Long.class))).thenReturn(1L);
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(0);

        service.rebuild(10L, "tester", WacRecalculateRequest.builder()
                        .rebuildFromHeader(false).build(),
                Set.of(InventoryV2RebuildService.ITEM_WAREHOUSE));

        verify(jdbc, atLeastOnce()).update(argThat(sql -> sql.contains("PARTITION BY h.item_warehouse_id")
                        && sql.contains("ELSE COALESCE(ih.trans_date,h.trans_date,h.create_date) END")
                        && !sql.contains("CAST(CASE WHEN")),
                anyMap());
        verify(jdbc, never()).queryForList(contains("inventory_document_rebuild_movements"), anyMap());
    }

    @Test
    void existingWorkspaceDoesNotRepeatSchemaDdlOrTakeTheGlobalSchemaLock() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForObject(contains("to_regclass"), anyMap(), eq(Long.class))).thenReturn(6L);

        new InventoryV2RebuildService(jdbc).prepareWorkspace();

        verify(jdbc, never()).update(anyString(), anyMap());
        verify(jdbc, never()).queryForList(contains("pg_advisory_xact_lock"), anyMap());
    }

    @Test
    void schemaPreparationCreatesEveryPairEvenBeforeBusinessValidation() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        service.prepareWorkspace();
        verify(jdbc, times(6)).update(startsWith("CREATE TABLE IF NOT EXISTS"), anyMap());
        verify(jdbc, never()).update(startsWith("DELETE FROM"), anyMap());
    }
    @Test
    void rejectsTransactionUnitThatIsNotConvertibleToItemBaseUnit() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryV2RebuildService service = new InventoryV2RebuildService(jdbc);
        when(jdbc.queryForList(contains("inventory_transaction_unit_validation"), anyMap()))
                .thenReturn(List.of(Map.of(
                        "total_count", 1L, "transaction_table", "lot_transaction", "transaction_id", 99L,
                        "inv_header_id", 88L, "item_id", 20L,
                        "transaction_unit", "PALLET", "item_unit", "EA")));

        assertThatThrownBy(() -> service.rebuild(10L, "tester",
                WacRecalculateRequest.builder().build(),
                Set.of(InventoryV2RebuildService.LOT)))
                .isInstanceOfSatisfying(InventoryWorkspaceValidationException.class,
                        exception -> assertThat(exception.getReport().toString())
                                .contains("lot_transaction", "PALLET", "EA"));
    }
}
