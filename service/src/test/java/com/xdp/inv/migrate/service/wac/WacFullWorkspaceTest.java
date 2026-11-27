package com.xdp.inv.migrate.service.wac;

import com.xdp.inv.service.stock.StockCatalogTestFixture;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;
import com.xdp.inv.migrate.service.inventory.InventoryV2RebuildService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WacFullWorkspaceTest {

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void recalculateAllBootstrapsAllSixMigrateTablesWhenPairsAreOmitted(boolean check, boolean fromHeader) {
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(check).rebuildFromHeader(fromHeader).build();
        assertAllMigrateTablesCreated(request);
    }

    @Test
    void exactReportedPayloadCreatesAllSixMigrateTables() throws Exception {
        WacRecalculateRequest request = new ObjectMapper().readValue("""
                {
                  "rebuildPairs": ["ITEM_SITE", "ITEM_WAREHOUSE", "LOT"],
                  "check": false,
                  "useProd": false,
                  "targetTable": "migrate",
                  "rebuildFromHeader": true
                }
                """, WacRecalculateRequest.class);
        assertAllMigrateTablesCreated(request);
    }

    @Test
    void emptySourcesAndNoApprovedDocumentsProduceEmptyTablesWithExplicitRecoveryCounts() {
        when(jdbc.queryForList(contains("SELECT m.* FROM scm_inv_service.lot_master m"), anyMap()))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("SELECT h.* FROM scm_inv_service.lot_history h"), anyMap()))
                .thenReturn(List.of());
        Map<String, Object> result = assertAllMigrateTablesCreated(WacRecalculateRequest.builder()
                .check(false).useProd(false).rebuildFromHeader(true)
                .rebuildPairs(List.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT")).build());

        Map<?, ?> physical = (Map<?, ?>) result.get("physicalInventoryV2");
        assertThat(physical.get("lot")).isEqualTo(Map.of("masters", 0L, "histories", 0L,
                "restoredMasters", 0L, "restoredHistories", 0L));
        verify(jdbc, never()).queryForList(contains("SELECT m.* FROM scm_inv_service.lot_master m"), anyMap());
        verify(jdbc, never()).queryForList(contains("SELECT h.* FROM scm_inv_service.lot_history h"), anyMap());
    }

    @ParameterizedTest
    @CsvSource({"v2,true", "migrate,true", "V2,false", "MIGRATE,false"})
    void uiTargetAliasOverridesStaleProductionFlagAndRebuildsOnlyMigrate(String target, boolean useProd) {
        WacRecalculateRequest request = WacRecalculateRequest.builder().targetTable(target).useProd(useProd)
                .check(false).rebuildFromHeader(true).build();
        assertAllMigrateTablesCreated(request);
        assertThat(request.getTargetTable()).isEqualTo("migrate");
        assertThat(request.getUseProd()).isFalse();
    }

    @Test
    void reportedRecalculateAllFlowRestoresPhysicalPairsFromApprovedDocumentsWithoutOriginalMasters() {
        Timestamp date = Timestamp.from(Instant.parse("2026-09-30T17:00:00Z"));
        when(jdbc.queryForList(contains("inventory_document_rebuild_headers"), anyMap())).thenAnswer(call -> {
            Map<String, Object> params = call.getArgument(1);
            return ((Timestamp) params.get("afterDate")).before(date)
                    ? List.of(Map.of("id", 1L, "trans_date", date, "movement_order", 0)) : List.of();
        });
        when(jdbc.queryForList(contains("inventory_document_rebuild_movements"), anyMap())).thenAnswer(call -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.putAll(Map.of("inv_header_id", 1L, "inv_transaction_id", 101L, "lot_id", 500L,
                    "item_id", 20L, "site_id", 30L, "warehouse_id", 40L, "item_code", "ITEM",
                    "unit", "EA", "base_unit", "EA", "unit_factor", BigDecimal.ONE));
            row.putAll(Map.of("header_code", "GR-1", "header_transaction", "GR", "header_trans_type", "GR",
                    "quantity", BigDecimal.TEN, "unit_cost", new BigDecimal("20"), "trans_date", date));
            return List.of(row);
        });
        Map<String, Object> result = assertAllMigrateTablesCreated(WacRecalculateRequest.builder().check(false)
                .useProd(false).rebuildFromHeader(true).rebuildPairs(List.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"))
                .build());
        Map<?, ?> physical = (Map<?, ?>) result.get("physicalInventoryV2");
        for (String pair : List.of("lot", "itemWarehouse")) {
            assertThat(physical.get(pair)).isEqualTo(Map.of("masters", 1L, "histories", 1L,
                    "restoredMasters", 1L, "restoredHistories", 1L));
        }
        verify(jdbc, atLeastOnce()).update(contains("INSERT INTO scm_inv_service.migrate_lot_master"),
                argThat((Map<String, ?> params) -> matchesRestoredLot(params.get("rows"))));
    }

    private boolean matchesRestoredLot(Object payload) {
        try {
            if (payload == null) {
                return false;
            }
            JsonNode rows = new ObjectMapper().readTree(payload.toString());
            return rows.size() == 1 && rows.get(0).path("id").asLong() == 500L
                    && "LOT_ITEM_20261001_00000001".equals(rows.get(0).path("code").asText());
        } catch (JsonProcessingException failure) {
            throw new AssertionError(failure);
        }
    }

    private Map<String, Object> assertAllMigrateTablesCreated(WacRecalculateRequest request) {
        Boolean fromHeader = request.getRebuildFromHeader();
        if (Boolean.TRUE.equals(fromHeader) && Boolean.TRUE.equals(request.getCheck())) {
            DataSource dataSource = mock(DataSource.class);
            Connection connection = mock(Connection.class);
            Savepoint savepoint = mock(Savepoint.class);
            when(jdbc.getJdbcTemplate()).thenReturn(new JdbcTemplate(dataSource));
            try {
                when(dataSource.getConnection()).thenReturn(connection);
                when(connection.setSavepoint()).thenReturn(savepoint);
            } catch (SQLException failure) {
                throw new AssertionError(failure);
            }
        }
        InventoryV2RebuildService physical = new InventoryV2RebuildService(jdbc, StockCatalogTestFixture.emptyCatalog());
        WacMigrationService wac = new WacMigrationService(jdbc, StockCatalogTestFixture.emptyCatalog());
        ReflectionTestUtils.setField(wac, "inventoryV2RebuildService", physical);
        Set<String> created = new HashSet<>();
        when(jdbc.update(startsWith("CREATE TABLE IF NOT EXISTS"), anyMap())).thenAnswer(call -> {
            String sql = call.getArgument(0);
            created.add(sql.split(" ")[5]);
            return 0;
        });
        when(jdbc.queryForObject(startsWith("SELECT to_regclass"), anyMap(), eq(Boolean.class)))
                .thenAnswer(call -> {
                    Map<String, ?> parameters = call.getArgument(1);
                    return created.contains(parameters.get("tableName"));
                });
        Map<String, Object> result = wac.recalculateAll(RequestContext.of(137L, "tester"), request);

        assertThat(result).containsEntry("status", "success").containsEntry("productionWritesEnabled", false);
        assertThat(result.get("rebuildPairs")).isEqualTo(Set.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"));
        for (String table : List.of("item_site", "item_site_history", "item_warehouse",
                "item_warehouse_history", "lot_master", "lot_history")) {
            verify(jdbc, atLeastOnce()).update(eq("CREATE TABLE IF NOT EXISTS scm_inv_service.migrate_"
                    + table + " (LIKE scm_inv_service." + table + " INCLUDING ALL)"), anyMap());
        }
        verify(jdbc, never()).update(startsWith("DELETE FROM scm_inv_service.item_warehouse WHERE"), anyMap());
        verify(jdbc, never()).update(startsWith("DELETE FROM scm_inv_service.lot_master WHERE"), anyMap());
        assertThat(request.getRebuildFromHeader()).isEqualTo(fromHeader);
        return result;
    }
}
