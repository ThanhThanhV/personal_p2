package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.migrate.service.inventory.InventoryV2MergeService;
import com.xdp.inv.migrate.service.inventory.InventoryV2RebuildService;

import com.xdp.inv.migrate.dto.inventory.InventoryV2MergeRequest;

import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InventoryV2MergeServiceTest {

    @Test
    void lotMergeCannotOverwriteManufactureOrExpiryFromOldV2Snapshot() {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("LOT"));
        when(jdbc.queryForObject(contains("v.manufactured_at IS DISTINCT FROM l.manufactured_at"),
                anyMap(), eq(Long.class))).thenReturn(1L);
        InventoryV2MergeService service = new InventoryV2MergeService(jdbc, pairResolver);
        assertThatThrownBy(() -> service.merge(RequestContext.of(10L, "system"),
                InventoryV2MergeRequest.builder().pairs(List.of("LOT")).check(false).build()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Ngày NSX/HSD");
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    @Test
    void checkReportsFullSyncPlanWithoutWritingProduction() {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(List.of("ITEM_SITE"))).thenReturn(Set.of("ITEM_SITE"));
        InventoryV2MergeService service = new InventoryV2MergeService(jdbc, pairResolver);

        Map<String, Object> result = service.merge(RequestContext.of(10L, "system"),
                InventoryV2MergeRequest.builder()
                        .pairs(List.of("ITEM_SITE")).check(true).build());

        assertThat(result.get("checkOnly")).isEqualTo(true);
        assertThat(result.get("totalInserted")).isEqualTo(2L);
        assertThat(result.get("totalUpdated")).isEqualTo(4L);
        assertThat(result.get("totalDeleted")).isEqualTo(6L);
        verify(jdbc, never()).update(anyString(), anyMap());
        verify(jdbc, never()).queryForList(contains("pg_advisory_xact_lock"), anyMap());
    }

    @Test
    void mergeUpsertsV2ThenDeletesRowsMissingFromV2() {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("ITEM_SITE"));
        InventoryV2MergeService service = new InventoryV2MergeService(jdbc, pairResolver);

        Map<String, Object> result = service.merge(RequestContext.of(10L, "system"),
                InventoryV2MergeRequest.builder()
                        .pairs(List.of("ITEM_SITE")).check(false).build());

        assertThat(result.get("checkOnly")).isEqualTo(false);
        verify(jdbc).queryForList(contains("pg_advisory_xact_lock"), eq(Map.of("companyId", 10L)));
        verify(jdbc).update(argThat(sql -> sql.startsWith("INSERT INTO scm_inv_service.item_site ")
                && sql.contains("FROM scm_inv_service.migrate_item_site")
                && sql.contains("ON CONFLICT (id) DO UPDATE")), anyMap());
        verify(jdbc).update(argThat(sql -> sql.startsWith("INSERT INTO scm_inv_service.item_site_history ")
                && sql.contains("FROM scm_inv_service.migrate_item_site_history")), anyMap());
        verify(jdbc).update(argThat(sql -> sql.startsWith("DELETE FROM scm_inv_service.item_site_history ")
                && sql.contains("migrate_item_site_history")), anyMap());
        verify(jdbc).update(argThat(sql -> sql.startsWith("DELETE FROM scm_inv_service.item_site ")
                && sql.contains("migrate_item_site")), anyMap());
    }

    @Test
    void mergeRefusesToPublishNegativeV2Inventory() {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(1L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("ITEM_SITE"));
        InventoryV2MergeService service = new InventoryV2MergeService(jdbc, pairResolver);

        assertThatThrownBy(() -> service.merge(RequestContext.of(10L, "system"),
                InventoryV2MergeRequest.builder().check(false).build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("negative inventory rows");

        verify(jdbc, never()).update(anyString(), anyMap());
    }

    @Test
    void mergeRefusesToDeleteProductionWhenTheWholeV2PairIsEmpty() {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        when(jdbc.queryForMap(startsWith("SELECT\n  COUNT(*) FILTER"), anyMap())).thenReturn(Map.of(
                "to_insert", 0L, "to_update", 0L, "to_delete", 5L, "v2_rows", 0L));
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("LOT"));
        InventoryV2MergeService service = new InventoryV2MergeService(jdbc, pairResolver);

        assertThatThrownBy(() -> service.merge(RequestContext.of(10L, "system"),
                InventoryV2MergeRequest.builder().check(false).build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("empty migrate pair")
                .hasMessageContaining("allowEmptySource=true");

        verify(jdbc, never()).update(anyString(), anyMap());
    }

    private NamedParameterJdbcTemplate preparedJdbc(long negativeRows) {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForList(contains("information_schema.columns"), anyMap(), eq(String.class)))
                .thenReturn(List.of("id", "company_id", "on_hand", "available"));
        when(jdbc.queryForMap(startsWith("SELECT\n  COUNT(*) FILTER"), anyMap())).thenReturn(Map.of(
                "to_insert", 1L, "to_update", 2L, "to_delete", 3L, "v2_rows", 3L));
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Long.class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            return sql.startsWith("SELECT (SELECT COUNT(*)") ? negativeRows : 0L;
        });
        when(jdbc.queryForList(contains("pg_advisory_xact_lock"), anyMap())).thenReturn(List.of());
        return jdbc;
    }
}
