package com.xdp.inv.migrate.service.gi;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.dto.RequestContext;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GiRollbackDependencyValidatorTest {

    @Test
    void allowsRollbackWhenNoLaterMovementReferenceOrAllocationExists() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(Collections.emptyList());

        GiRollbackDependencyValidator.ValidationSummary result =
                validator(jdbc).validate(RequestContext.of(10L, "tester"), 100L, "GI-001");

        assertThat(result.downstreamHistoryCounts().values()).containsOnly(0);
        assertThat(result.downstreamLotReferences()).isZero();
        assertThat(result.downstreamAllocations()).isZero();
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, atLeastOnce()).queryForList(sql.capture(), anyMap());
        for (String query : sql.getAllValues()) {
            assertThat(query).doesNotContain("JOIN scm_inv_service.item ", "JOIN scm_inv_service.site ",
                    "JOIN scm_inv_service.warehouse ", "JOIN scm_inv_service.warehouse_location ");
        }
    }

    @Test
    void blocksDraftOrApprovedDocumentThatReferencesGi() {
        NamedParameterJdbcTemplate jdbc = emptyJdbc();
        when(jdbc.queryForList(argThat(sql -> sql != null
                && sql.contains("dependent.ref_code=:code")
                && sql.contains("tx.ref_header_code=:code")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "inv_header_id", 205L, "header_code", "DOC-REF-GI",
                        "header_transaction", "GI", "header_status", 5)));

        assertThatThrownBy(() -> validator(jdbc)
                .validate(RequestContext.of(10L, "tester"), 100L, "GI-001"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ref_code/ref_header_code")
                .hasMessageContaining("DOC-REF-GI");
    }

    @Test
    void th1BlocksLaterAdjustmentOnSameWarehouseOrLocation() {
        NamedParameterJdbcTemplate jdbc = emptyJdbc();
        when(jdbc.queryForList(argThat(sql -> sql != null
                && sql.contains("FROM scm_inv_service.item_warehouse_history h")
                && sql.contains("total_dependencies")), anyMap()))
                .thenReturn(List.of(historyDependency("ADJ", "ADJ-IN", "WH-01", "ZONE-A")));

        assertThatThrownBy(() -> validator(jdbc)
                .validate(RequestContext.of(10L, "tester"), 100L, "GI-001"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Không thể rollback/điều chỉnh phiếu GI GI-001")
                .hasMessageContaining("ADJ/ADJ-IN")
                .hasMessageContaining("WH-01")
                .hasMessageContaining("ZONE-A");
    }

    @Test
    void th2BlocksLaterTransferThatUsesIssuedLot() {
        NamedParameterJdbcTemplate jdbc = emptyJdbc();
        when(jdbc.queryForList(argThat(sql -> sql != null
                && sql.contains("FROM scm_inv_service.lot_transaction tx")
                && sql.contains("total_dependencies")), anyMap()))
                .thenReturn(List.of(Map.ofEntries(
                        Map.entry("lot_transaction_id", 501L), Map.entry("inv_header_id", 201L),
                        Map.entry("header_code", "TF-002"), Map.entry("header_transaction", "TRANSFER"),
                        Map.entry("header_status", 1), Map.entry("lot_id", 301L),
                        Map.entry("lot_code", "LOT-A"), Map.entry("quantity", BigDecimal.ONE),
                        Map.entry("item_code", "ITEM-A"), Map.entry("site_code", "SITE-A"),
                        Map.entry("warehouse_code", "WH-A"), Map.entry("location_code", "ZONE-A"),
                        Map.entry("total_dependencies", 1L))));

        assertThatThrownBy(() -> validator(jdbc)
                .validate(RequestContext.of(10L, "tester"), 100L, "GI-001"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("lô đã được phiếu phía sau chọn hoặc sử dụng")
                .hasMessageContaining("TF-002")
                .hasMessageContaining("LOT-A");
    }

    @Test
    void th3BlocksLaterReceiptOnSameLot() {
        NamedParameterJdbcTemplate jdbc = emptyJdbc();
        when(jdbc.queryForList(argThat(sql -> sql != null
                && sql.contains("FROM scm_inv_service.lot_history h")
                && sql.contains("total_dependencies")), anyMap()))
                .thenReturn(List.of(historyDependency("GR", null, "WH-01", "ZONE-A")));

        assertThatThrownBy(() -> validator(jdbc)
                .validate(RequestContext.of(10L, "tester"), 100L, "GI-001"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("GR/-")
                .hasMessageContaining("lot_history");
    }

    @Test
    void dependencyTimelineUsesImmutableCreateDateAndIdInsteadOfModifiedDate() {
        NamedParameterJdbcTemplate jdbc = emptyJdbc();

        validator(jdbc).validate(RequestContext.of(10L, "tester"), 100L, "GI-001");

        verify(jdbc, atLeastOnce()).queryForList(argThat(sql -> sql != null
                && sql.contains("FROM scm_inv_service.item_warehouse_history h")
                && sql.contains("h.create_date>boundary.movement_time")
                && sql.contains("h.id>boundary.id")
                && !sql.contains("GREATEST(h.create_date")), anyMap());
    }

    @Test
    void blocksLaterHoldEvenBeforeInventoryHistoryIsCreated() {
        NamedParameterJdbcTemplate jdbc = emptyJdbc();
        when(jdbc.queryForList(argThat(sql -> sql != null
                && sql.contains("FROM scm_inv_service.item_warehouse_allocation allocation")), anyMap()))
                .thenReturn(List.of(Map.ofEntries(
                        Map.entry("allocation_id", 601L), Map.entry("header_id", 202L),
                        Map.entry("header_code", "GI-HOLD"), Map.entry("header_transaction", "GI"),
                        Map.entry("header_status", 2), Map.entry("state", "HOLD"),
                        Map.entry("remaining_quantity", BigDecimal.TEN),
                        Map.entry("item_code", "ITEM-A"), Map.entry("site_code", "SITE-A"),
                        Map.entry("warehouse_code", "WH-A"), Map.entry("location_code", "ZONE-A"),
                        Map.entry("total_dependencies", 1L))));

        assertThatThrownBy(() -> validator(jdbc)
                .validate(RequestContext.of(10L, "tester"), 100L, "GI-001"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("đang được phiếu phía sau giữ chỗ")
                .hasMessageContaining("GI-HOLD");
    }

    @Test
    void blocksDirectMasterDriftThatHasNoLaterHistory() {
        NamedParameterJdbcTemplate jdbc = emptyJdbc();
        when(jdbc.queryForList(argThat(sql -> sql != null
                && sql.contains("FROM scm_inv_service.lot_master master")
                && sql.contains("current_available")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "master_id", 301L,
                        "current_available", new BigDecimal("9"),
                        "expected_available", new BigDecimal("10"),
                        "latest_header_id", 100L,
                        "latest_history_id", 401L,
                        "total_dependencies", 1L)));

        assertThatThrownBy(() -> validator(jdbc)
                .validate(RequestContext.of(10L, "tester"), 100L, "GI-001"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("master lot_master không khớp history mới nhất")
                .hasMessageContaining("Không được ghi đè dữ liệu");
    }

    private GiRollbackDependencyValidator validator(NamedParameterJdbcTemplate jdbc) {
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        when(catalog.enrichCatalogMaps(any(), anyList())).thenAnswer(call -> call.getArgument(1));
        return new GiRollbackDependencyValidator(jdbc, catalog);
    }

    private NamedParameterJdbcTemplate emptyJdbc() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(Collections.emptyList());
        return jdbc;
    }

    private Map<String, Object> historyDependency(
            String transaction, String transType, String warehouse, String location) {
        java.util.HashMap<String, Object> row = new java.util.HashMap<>();
        row.put("history_id", 401L); row.put("inv_header_id", 200L);
        row.put("header_code", "DOC-002"); row.put("header_transaction", transaction);
        row.put("header_trans_type", transType); row.put("header_status", 1);
        row.put("command", "INCREASE"); row.put("quantity", BigDecimal.ONE);
        row.put("item_code", "ITEM-A"); row.put("site_code", "SITE-A");
        row.put("warehouse_code", warehouse); row.put("location_code", location);
        row.put("lot_code", "LOT-A"); row.put("total_dependencies", 1L);
        return row;
    }
}
