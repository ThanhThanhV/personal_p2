package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.service.stock.StockCatalogTestFixture;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.controller.InventoryV2MigrationController;
import com.xdp.inv.migrate.dto.inventory.InventoryV2MergeRequest;
import com.xdp.inv.migrate.policy.MigrationKeyPolicy;
import com.xdp.inv.migrate.service.revalue.InventoryWorkspaceValuation;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.LinkedHashMap;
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
    void replayReservesNewAutoLotCodesWithTheRecoveredTransactionDatePrefix() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        MdInventoryCatalog catalog = StockCatalogTestFixture.emptyCatalog();
        when(jdbc.queryForObject(contains("SELECT COUNT(*)"), anyMap(), eq(Long.class))).thenReturn(1L);
        when(jdbc.queryForObject("SELECT current_setting('lock_timeout')", Map.of("companyId", 137L,
                "mdItems", "[]"), String.class)).thenReturn("0");
        InventoryResyncReplayService replay = new InventoryResyncReplayService(jdbc, null, null, null, null, catalog);

        ReflectionTestUtils.invokeMethod(replay, "reserveNewLotCodes", RequestContext.of(137L, "test"),
                Map.of("companyId", 137L));

        verify(jdbc).update(contains("candidates AS"), argThat((Map<String, ?> parameters) ->
                Long.valueOf(137L).equals(parameters.get("companyId"))));
        verify(jdbc).update(argThat((String sql) -> sql.contains("candidates AS")
                && sql.contains("REGEXP_REPLACE(m.code,'[0-9]{8}$','') prefix")
                && sql.contains("PARTITION BY UPPER(c.prefix) ORDER BY c.id")
                && sql.contains("r.next_number<=99999999")
                && !sql.contains("JOIN md_items")
                && !sql.contains("JOIN scm_inv_service.item ")), anyMap());
        verify(jdbc).update(contains("IN SHARE ROW EXCLUSIVE MODE"), anyMap());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void uncoveredSourcesReturnVietnameseCountsAndAnAccurateReportInBothModes(boolean check) {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        InventoryV2RebuildService resolver = mock(InventoryV2RebuildService.class);
        when(resolver.resolvePairs(any())).thenReturn(Set.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"));
        when(jdbc.queryForObject(contains("SELECT EXISTS"), anyMap(), eq(Boolean.class))).thenReturn(true);
        Map<String, Object> uncovered = new LinkedHashMap<>();
        uncovered.put("total_count", 8L);
        uncovered.put("source_line_count", 4L);
        uncovered.put("lot_allocation_count", 4L);
        uncovered.put("source_table", "INV_TRANSACTION");
        uncovered.put("header_code", "GI-OTHER_20260930_00007");
        uncovered.put("item_code", "TPS200432");
        uncovered.put("site_code", "NM01");
        uncovered.put("warehouse_code", "KHO01");
        uncovered.put("quantity", new BigDecimal("15"));
        uncovered.put("unit", "BUONG");
        when(jdbc.queryForList(contains("source_line_count"), anyMap())).thenReturn(List.of(uncovered));
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        when(catalog.enrichCatalogMaps(any(), any())).thenAnswer(call -> call.getArgument(1));
        InventoryV2MigrationController controller = new InventoryV2MigrationController(
                new InventoryV2MergeService(jdbc, resolver, null, catalog));

        ResponseEntity<?> response = controller.merge(10L, "system", MigrationKeyPolicy.allowedKeys().iterator().next(),
                InventoryV2MergeRequest.builder().check(check).allowEmptySource(true).build());

        JsonNode body = new ObjectMapper().valueToTree(response.getBody());
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(body.path("title").asText()).isEqualTo("Dữ liệu tồn kho cần đối soát");
        assertThat(body.path("message").asText()).contains("8 bản ghi giao dịch đã duyệt",
                "4 dòng hàng, 4 phân bổ lô", "Chưa thể merge").doesNotContain("Source transactions");
        assertThat(body.path("data").path("message").asText()).contains("Chưa thể merge")
                .doesNotContain("đã qua kiểm tra");
        JsonNode group = body.path("data").path("issues").get(0);
        assertThat(group.path("rule").asText()).isEqualTo("inventory_migrate_lot_source_changed");
        assertThat(group.path("truncated").asBoolean()).isTrue();
        assertThat(group.path("details").get(0).path("reasonMessage").asText())
                .contains("GI-OTHER_20260930_00007", "TPS200432", "NM01/KHO01", "chạy lại WAC toàn bộ");
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    @ParameterizedTest
    @CsvSource({"true,ACCOUNTING_STRUCTURE", "false,ACCOUNTING_STRUCTURE",
            "true,QUANTITY_INVARIANT", "false,QUANTITY_INVARIANT"})
    void checkAndApplyReturnTheSameHttpErrorForDocumentValuationFailure(boolean check, String rule) {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"));
        when(jdbc.queryForObject(contains("SELECT EXISTS"), anyMap(), eq(Boolean.class))).thenReturn(true);
        InventoryWorkspaceValuation valuation = mock(InventoryWorkspaceValuation.class);
        String table = rule.equals("ACCOUNTING_STRUCTURE") ? "inv_transaction" : "warehouse_monthly_summary";
        Map<String, Object> issue = Map.of("rule", rule, "table", table, "id", 101L);
        Map<String, Object> report = Map.of("readyToApply", false, "totalErrors", 1, "issues", List.of(issue));
        String message = rule.equals("ACCOUNTING_STRUCTURE") ? "GR-1: Nợ=25000, Có=0"
                : "import_qty đang=2, lượng replay=5";
        when(valuation.inspect(any(), any())).thenThrow(new InventoryWorkspaceValidationException(report, message));
        when(valuation.prepareApply(any(), any())).thenThrow(
                new InventoryWorkspaceValidationException(report, message));
        InventoryV2MigrationController controller = new InventoryV2MigrationController(
                new InventoryV2MergeService(jdbc, pairResolver, valuation, StockCatalogTestFixture.emptyCatalog()));

        ResponseEntity<?> response = controller.merge(10L, "test", MigrationKeyPolicy.allowedKeys().iterator().next(),
                InventoryV2MergeRequest.builder().check(check).build());

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        JsonNode body = new ObjectMapper().valueToTree(response.getBody());
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("code").asText()).isEqualTo(InventoryWorkspaceValidationException.CODE);
        assertThat(body.path("message").asText()).isEqualTo(message);
        assertThat(body.path("data")).isEqualTo(new ObjectMapper().valueToTree(report));
        verify(valuation, times(check ? 1 : 0)).inspect(any(), eq(List.of()));
        verify(valuation, times(check ? 0 : 1)).prepareApply(any(), eq(List.of()));
        verify(valuation, never()).apply(any(), any(), any());
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void checkAndApplyBothRejectInvalidWorkspaceBeforeWriting(boolean check) {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("ITEM_SITE"));
        when(jdbc.queryForList(contains("inventory_workspace_checks"), anyMap())).thenReturn(List.of(Map.of(
                "check_index", 0, "detail", "{\"total_count\":1,\"row_id\":100,\"available\":-1}")));
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class),
                mock(ItemSharedService.class), mock(SiteSharedService.class),
                mock(WarehouseSharedService.class), mock(WarehouseLocationSharedService.class));
        InventoryV2MigrationController controller = new InventoryV2MigrationController(
                new InventoryV2MergeService(jdbc, pairResolver, null, catalog));

        ResponseEntity<?> response = controller.merge(10L, "test", MigrationKeyPolicy.allowedKeys().iterator().next(),
                InventoryV2MergeRequest.builder().check(check).build());

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        JsonNode body = new ObjectMapper().valueToTree(response.getBody());
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("data").path("readyToMerge").asBoolean()).isFalse();
        assertThat(body.path("data").path("issues").get(0).path("rule").asText()).isEqualTo("MASTER_BALANCE");
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void lotMergeCannotOverwriteManufactureOrExpiryFromOldV2Snapshot(boolean check) {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("LOT"));
        when(jdbc.queryForObject(contains("v.manufactured_at IS DISTINCT FROM l.manufactured_at"),
                anyMap(), eq(Long.class))).thenReturn(1L);
        InventoryV2MergeService service =
                new InventoryV2MergeService(jdbc, pairResolver, null, StockCatalogTestFixture.emptyCatalog());
        assertThatThrownBy(() -> service.merge(RequestContext.of(10L, "system"),
                InventoryV2MergeRequest.builder().pairs(List.of("LOT")).check(check).build()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Ngày NSX/HSD");
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    @Test
    void checkReportsFullSyncPlanWithoutWritingProduction() {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(List.of("ITEM_SITE"))).thenReturn(Set.of("ITEM_SITE"));
        InventoryV2MergeService service =
                new InventoryV2MergeService(jdbc, pairResolver, null, StockCatalogTestFixture.emptyCatalog());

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
        InventoryV2MergeService service =
                new InventoryV2MergeService(jdbc, pairResolver, null, StockCatalogTestFixture.emptyCatalog());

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

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void mergeRefusesToPublishNegativeV2Inventory(boolean check) {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(1L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("ITEM_SITE"));
        InventoryV2MergeService service =
                new InventoryV2MergeService(jdbc, pairResolver, null, StockCatalogTestFixture.emptyCatalog());

        assertThatThrownBy(() -> service.merge(RequestContext.of(10L, "system"),
                InventoryV2MergeRequest.builder().check(check).build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("negative inventory rows");

        verify(jdbc, never()).update(anyString(), anyMap());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void mergeRefusesToDeleteProductionWhenTheWholeV2PairIsEmpty(boolean check) {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        when(jdbc.queryForMap(startsWith("SELECT\n  COUNT(*) FILTER"), anyMap())).thenReturn(Map.of(
                "to_insert", 0L, "to_update", 0L, "to_delete", 5L, "v2_rows", 0L));
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("LOT"));
        InventoryV2MergeService service =
                new InventoryV2MergeService(jdbc, pairResolver, null, StockCatalogTestFixture.emptyCatalog());

        assertThatThrownBy(() -> service.merge(RequestContext.of(10L, "system"),
                InventoryV2MergeRequest.builder().check(check).build()))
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

        new InventoryV2MergeService(jdbc, pairResolver, null, StockCatalogTestFixture.emptyCatalog()).merge(
                RequestContext.of(10L, "system"),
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

        assertThatThrownBy(() -> new InventoryV2MergeService(jdbc, pairResolver, null,
                StockCatalogTestFixture.emptyCatalog()).merge(
                RequestContext.of(10L, "system"), InventoryV2MergeRequest.builder().check(false).build()))
                .hasMessageContaining("Column mismatch");
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    @Test
    void schemaMetadataIsReloadedForTheNextRequestInsteadOfBeingCachedAcrossDeployments() {
        NamedParameterJdbcTemplate jdbc = preparedJdbc(0L);
        InventoryV2RebuildService pairResolver = mock(InventoryV2RebuildService.class);
        when(pairResolver.resolvePairs(any())).thenReturn(Set.of("ITEM_SITE"));
        InventoryV2MergeService service =
                new InventoryV2MergeService(jdbc, pairResolver, null, StockCatalogTestFixture.emptyCatalog());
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
