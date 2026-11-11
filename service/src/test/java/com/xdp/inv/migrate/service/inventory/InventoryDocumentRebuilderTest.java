package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.contains;

class InventoryDocumentRebuilderTest {

    @Test
    void cleanPairsReadOneSourcePageAndNormalizeIndependentCopies() {
        Map<String, Object> source = movement(1, "GR", "2", "120");
        source.put("unit", "BOX");
        source.put("unit_factor", new BigDecimal("12"));
        Fixture fixture = new Fixture(List.of(source));
        InventoryDocumentRebuilder clean = new InventoryDocumentRebuilder(fixture.jdbc, fixture::write, true);

        Map<Boolean, Map<String, Object>> result = clean.restoreBoth(137L, "test",
                WacRecalculateRequest.builder().build(), "", Map.of());

        assertThat(result.get(true)).containsEntry("restoredMasters", 1L).containsEntry("restoredHistories", 1L);
        assertThat(result.get(false)).containsEntry("restoredMasters", 1L).containsEntry("restoredHistories", 1L);
        verify(fixture.jdbc, times(1)).queryForList(contains("inventory_document_rebuild_movements"), anyMap());
        assertNumber(fixture.only("migrate_item_warehouse_history"), "quantity", "24");
        assertNumber(fixture.only("migrate_lot_history"), "quantity", "24");
        assertNumber(fixture.only("migrate_lot_master"), "total_amount", "240");
        assertThat(source.get("unit")).isEqualTo("BOX");
        assertNumber(source, "quantity", "2");
    }

    @Test
    void restoresLostLotIdAndGeneratesPaddedEightDigitCodeAfterExistingMaximum() {
        Fixture fixture = new Fixture(List.of(movement(1, "GR", "10", "20")));
        fixture.codes = List.of(Map.of("prefix", "LOT_ITEM_20261002_", "max_sequence", 17L));

        assertThat(fixture.restore(false)).containsEntry("restoredMasters", 1L).containsEntry("restoredHistories", 1L);

        Map<String, Object> lot = fixture.only("migrate_lot_master");
        assertThat(lot).containsEntry("id", 500L).containsEntry("code", "LOT_ITEM_20261002_00000018")
                .containsEntry("type", "AUTO").containsEntry("unit", "EA");
        assertNumber(lot, "available", "10");
        assertNumber(lot, "total_amount", "200");
        assertThat(lot.get("expired_date")).isNull();
    }

    @Test
    void sharedManualLotReconstructsWeightedCostAcrossReceiptsAndIssue() {
        List<Map<String, Object>> movements = List.of(movement(1, "GR", "10", "20"),
                movement(2, "GR", "10", "40"), movement(3, "GI", "5", "30"));
        movements.forEach(row -> {
            row.put("lot_code", "MANUAL-1");
            row.put("lot_catalog_id", 800L);
            row.put("lot_binding_id", 801L);
        });
        Fixture fixture = new Fixture(movements);
        fixture.restore(false);

        Map<String, Object> lot = fixture.only("migrate_lot_master");
        assertThat(lot).containsEntry("code", "MANUAL-1").containsEntry("lot_binding_id", 801L);
        assertNumber(lot, "quantity", "20");
        assertNumber(lot, "available", "15");
        assertNumber(lot, "unit_cost", "30");
        assertNumber(lot, "total_amount", "450");
        assertThat(fixture.saved.get("migrate_lot_history")).hasSize(3);
    }

    @Test
    void cancellationRemovesReceiptValueAndKeepsTheTrace() {
        Map<String, Object> cancel = movement(3, "GR", "10", "40");
        cancel.put("header_ref_type", "DOCUMENT-CANCEL");
        Fixture fixture = new Fixture(List.of(movement(1, "GR", "10", "20"),
                movement(2, "GR", "10", "40"), cancel));
        fixture.restore(false);
        assertNumber(fixture.only("migrate_lot_master"), "available", "10");
        assertNumber(fixture.only("migrate_lot_master"), "unit_cost", "20");
        assertThat(fixture.saved.get("migrate_lot_history").getLast()).containsEntry("command", "DECREASE");
    }

    @Test
    void warehouseReceiptsAggregateAllocationsButIssueHistoriesKeepLotTransactionIds() {
        Map<String, Object> first = movement(1, "GR", "5", "10");
        Map<String, Object> second = new LinkedHashMap<>(first);
        second.put("lot_transaction_id", 202L);
        second.put("lot_id", 501L);
        Fixture fixture = new Fixture(List.of(first, second, movement(2, "GI", "2", "10")));
        fixture.restore(true);
        List<Map<String, Object>> histories = fixture.saved.get("migrate_item_warehouse_history");
        assertThat(histories).hasSize(2);
        assertNumber(histories.getFirst(), "quantity", "10");
        assertThat(histories.getFirst().get("lot_transaction_id")).isNull();
        assertThat(histories.getLast().get("lot_transaction_id")).isEqualTo(202L);
    }

    @Test
    void convertsToBaseUnitWithoutChangingMovementValue() {
        Map<String, Object> row = movement(1, "GR", "2", "120");
        row.put("unit", "BOX");
        row.put("unit_factor", new BigDecimal("12"));
        Fixture fixture = new Fixture(List.of(row));
        fixture.restore(false);
        Map<String, Object> lot = fixture.only("migrate_lot_master");
        assertNumber(lot, "available", "24");
        assertNumber(lot, "unit_cost", "10");
        assertNumber(lot, "total_amount", "240");
    }

    @Test
    void idempotentRecoveryReusesExistingRows() {
        Fixture fixture = new Fixture(List.of(movement(1, "GR", "10", "20")));
        fixture.restore(false);
        assertThat(fixture.restore(false)).containsEntry("restoredMasters", 0L).containsEntry("restoredHistories", 0L);
        assertThat(fixture.saved.get("migrate_lot_history")).hasSize(1);
    }

    @Test
    void orphanHistoryRecoversOriginalIdsAndOpeningBalance() {
        Fixture fixture = new Fixture(List.of(movement(1, "GI", "2", "20")));
        Map<String, Object> orphan = new LinkedHashMap<>(movement(1, "GI", "2", "20"));
        orphan.putAll(Map.of("id", 700L, "item_warehouse_id", 600L, "command", "DECREASE",
                "available", new BigDecimal("8"), "action", "GI"));
        fixture.original = List.of(orphan);
        fixture.restore(false);
        assertNumber(fixture.only("migrate_lot_master"), "available", "8");
        assertThat(fixture.only("migrate_lot_history")).containsEntry("id", 700L);
        fixture.restore(true);
        assertThat(fixture.only("migrate_item_warehouse")).containsEntry("id", 600L);
    }

    @Test
    void insufficientSourceFailsWithDocumentAndItemDetails() {
        Fixture fixture = new Fixture(List.of(movement(1, "GI", "2", "20")));
        assertThatThrownBy(() -> fixture.restore(false)).isInstanceOfSatisfying(
                InventoryWorkspaceValidationException.class, error -> assertThat(error.getReport().toString())
                        .contains("PHIEU-1", "ITEM", "lot_id=500", "balance_after=-2", "balance_before=0"));
    }

    @Test
    void missingLotIdAndSequenceOverflowAreRejected() {
        Map<String, Object> missing = movement(1, "GR", "10", "20");
        missing.remove("lot_id");
        Fixture fixture = new Fixture(List.of(missing));
        assertThatThrownBy(() -> fixture.restore(false)).hasMessageContaining("thiếu lotId");
        Fixture overflow = new Fixture(List.of(movement(1, "GR", "10", "20")));
        overflow.codes = List.of(Map.of("prefix", "LOT_ITEM_20261002_", "max_sequence", 99_999_999L));
        assertThatThrownBy(() -> overflow.restore(false)).hasMessageContaining("vượt 8 chữ số");
    }

    @Test
    void aLostMasterCannotBeRebuiltFromOnlyOneMonth() {
        Fixture fixture = new Fixture(List.of(movement(1, "GR", "10", "20")));
        WacRecalculateRequest request = WacRecalculateRequest.builder().months(List.of("2026-10")).build();
        assertThatThrownBy(() -> fixture.rebuilder.restore(137L, "test", request, false, "", Map.of()))
                .hasMessageContaining("rebuild toàn kỳ");
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR-PO", "INV-GR", "SR"})
    void receiptAliasesAlsoRestoreOriginalReceivedQuantity(String type) {
        Fixture fixture = new Fixture(List.of(movement(1, type, "10", "20")));
        fixture.restore(false);
        assertNumber(fixture.only("migrate_lot_master"), "quantity", "10");
    }

    private static void assertNumber(Map<String, Object> row, String column, String expected) {
        assertThat((BigDecimal) row.get(column)).as(column).isEqualByComparingTo(expected);
    }

    private static Map<String, Object> movement(long header, String type, String quantity, String cost) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.putAll(Map.of("inv_header_id", header, "inv_transaction_id", header + 100,
                "lot_transaction_id", header + 200, "lot_id", 500L, "item_id", 20L,
                "site_id", 30L, "warehouse_id", 40L, "item_code", "ITEM", "base_unit", "EA", "unit", "EA"));
        row.putAll(Map.of("header_code", "PHIEU-" + header, "header_transaction", type, "header_trans_type", type,
                "quantity", new BigDecimal(quantity), "unit_cost", new BigDecimal(cost), "unit_factor", BigDecimal.ONE,
                "trans_date", Timestamp.from(Instant.parse("2026-10-01T00:00:00Z").plusSeconds(header * 86400))));
        return row;
    }

    private static final class Fixture {
        private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        private final Map<String, List<Map<String, Object>>> saved = new HashMap<>();
        private final InventoryDocumentRebuilder rebuilder = new InventoryDocumentRebuilder(jdbc, this::write);
        private List<Map<String, Object>> codes = List.of();
        private List<Map<String, Object>> original = List.of();

        private Fixture(List<Map<String, Object>> rows) {
            when(jdbc.batchUpdate(anyString(), any(SqlParameterSource[].class))).thenAnswer(call -> {
                SqlParameterSource[] batch = call.getArgument(1);
                for (SqlParameterSource source : batch) {
                    Map<String, Object> lot = saved.get("migrate_lot_master").stream()
                            .filter(row -> row.get("id").equals(source.getValue("id"))).findFirst().orElseThrow();
                    for (String column : List.of("quantity", "available", "total_amount", "unit_cost", "status")) {
                        lot.put(column, source.getValue(column));
                    }
                }
                return new int[batch.length];
            });
            when(jdbc.queryForList(anyString(), anyMap())).thenAnswer(call -> {
                String sql = call.getArgument(0);
                Map<String, Object> params = call.getArgument(1);
                if (sql.contains("inventory_document_rebuild_headers")) {
                    return ((Timestamp) params.get("afterDate"))
                            .before(Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")))
                            ? List.of(Map.of("id", 1L, "trans_date", rows.getLast().get("trans_date"),
                            "movement_order", 0)) : List.of();
                }
                if (sql.contains("inventory_document_rebuild_movements")) {
                    return rows.stream().map(row -> (Map<String, Object>) new LinkedHashMap<>(row)).toList();
                }
                if (sql.contains("max_sequence")) {
                    assertThat(sql).contains("FROM md_items", "SELECT DISTINCT UPPER('LOT_'||code||'_')",
                            "^(.*_[0-9]{8}_)([0-9]{1,8})$", "SELECT s.prefix,s.max_sequence",
                            "SUBSTRING(s.prefix FROM LENGTH(p.prefix)+1) ~ '^[0-9]{8}_$'")
                            .doesNotContain("FROM scm_inv_service.item ");
                    return codes;
                }
                if (sql.startsWith("SELECT m.*,(s.id IS NULL) restored_from_documents")) {
                    return saved.getOrDefault("migrate_lot_master", List.of()).stream().map(row -> {
                        Map<String, Object> parent = new LinkedHashMap<>(row);
                        parent.put("restored_from_documents", true);
                        return parent;
                    }).toList();
                }
                for (String table : List.of("migrate_lot_master", "migrate_lot_history",
                        "migrate_item_warehouse", "migrate_item_warehouse_history")) {
                    if (sql.startsWith("SELECT * FROM scm_inv_service." + table + " ")) {
                        return saved.getOrDefault(table, List.of());
                    }
                }
                if (sql.startsWith("SELECT * FROM scm_inv_service.lot_history ")
                        || sql.startsWith("SELECT * FROM scm_inv_service.item_warehouse_history ")) {
                    return original;
                }
                return List.of();
            });
        }

        private Map<String, Object> restore(boolean warehouse) {
            return rebuilder.restore(137L, "test", WacRecalculateRequest.builder().build(), warehouse, "", Map.of());
        }

        private void write(String table, List<Map<String, Object>> rows) {
            List<Map<String, Object>> current = saved.computeIfAbsent(table, ignored -> new ArrayList<>());
            for (Map<String, Object> row : rows) {
                current.removeIf(previous -> previous.get("id").equals(row.get("id")));
                current.add(new LinkedHashMap<>(row));
            }
        }

        private Map<String, Object> only(String table) {
            assertThat(saved.get(table)).hasSize(1);
            return saved.get(table).getFirst();
        }
    }
}
