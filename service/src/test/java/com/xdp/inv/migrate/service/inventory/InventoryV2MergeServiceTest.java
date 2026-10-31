package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.migrate.dto.inventory.InventoryV2MergeRequest;

import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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

    @Test
    void allPairsReadMetadataOnceBeforeBulkWritesAndReuseItForVerification() {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"));

        new InventoryV2MergeService(jdbc, pairResolver).merge(RequestContext.of(10L, "system"),
                InventoryV2MergeRequest.builder().check(false).build());

        verify(jdbc, times(1)).query(contains("inventory_merge_columns_batch"),
                argThat((Map<String, ?> params) -> ((List<?>) params.get("tables")).size() == 12
                        && "scm_inv_service".equals(params.get("schema"))), any(RowCallbackHandler.class));
        verify(jdbc, never()).queryForList(contains("information_schema.columns"), anyMap(), eq(String.class));
        verify(jdbc, times(6)).update(startsWith("INSERT INTO scm_inv_service."), anyMap());
        verify(jdbc, times(6)).update(startsWith("DELETE FROM scm_inv_service."), anyMap());
    }

    @Test
    void missingColumnInSourceStillBlocksAllWritesWithBatchedMetadata() {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        metadata(jdbc, "migrate_item_site");
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("ITEM_SITE"));

        assertThatThrownBy(() -> new InventoryV2MergeService(jdbc, pairResolver).merge(
                RequestContext.of(10L, "system"), InventoryV2MergeRequest.builder().check(false).build()))
                .hasMessageContaining("Column mismatch");
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    @Test
    void schemaMetadataIsReloadedForTheNextRequestInsteadOfBeingCachedAcrossDeployments() {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("ITEM_SITE"));
        InventoryV2MergeService service = new InventoryV2MergeService(jdbc, pairResolver);
        service.merge(RequestContext.of(10L, "system"), InventoryV2MergeRequest.builder().check(true).build());

        metadata(jdbc, "migrate_item_site");
        assertThatThrownBy(() -> service.merge(RequestContext.of(10L, "system"),
                InventoryV2MergeRequest.builder().check(false).build())).hasMessageContaining("Column mismatch");
        verify(jdbc, times(2)).query(contains("inventory_merge_columns_batch"),
                anyMap(), any(RowCallbackHandler.class));
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    private void metadata(NamedParameterJdbcTemplate jdbc, String incompleteTable) {
        doAnswer(invocation -> {
            Map<?, ?> params = invocation.getArgument(1);
            RowCallbackHandler callback = invocation.getArgument(2);
            ResultSet result = mock(ResultSet.class);
            for (Object table : (List<?>) params.get("tables")) {
                when(result.getString("table_name")).thenReturn(table.toString());
                for (String column : List.of("id", "company_id", "on_hand", "available")) {
                    if (table.equals(incompleteTable) && "available".equals(column)) {
                        continue;
                    }
                    when(result.getString("column_name")).thenReturn(column);
                    callback.processRow(result);
                }
            }
            return null;
        }).when(jdbc).query(contains("inventory_merge_columns_batch"), anyMap(), any(RowCallbackHandler.class));
    }
    private NamedParameterJdbcTemplate preparedJdbc(long negativeRows) {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        metadata(jdbc, null);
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
