package com.xdp.inv.migrate;

import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WacMigrationServiceTest {

    private NamedParameterJdbcTemplate jdbcTemplate;
    private WacMigrationService wacMigrationService;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        wacMigrationService = new WacMigrationService(jdbcTemplate);
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.config")
                        && sql.contains("type = 'item_site'")), anyMap()))
                .thenReturn(List.of(Map.of("pricing_scope", "SITE")));
    }

    @Test
    @DisplayName("Recalculate WAC cho tất cả loại GR/GI, xử lý phiếu hủy DOCUMENT-CANCEL và đồng bộ giá vốn, total_amount")
    void recalculateWac_recalculatesAverageCost_and_syncsGiExport() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .key("vip.hieuboy")
                .check(false)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));

        // 1. Mock cost từ inv_transaction (GR%)
        Map<String, Object> txCostMap = Map.of(
                "inv_header_id", 100L,
                "item_site_id", 20L,
                "total_qty", new BigDecimal("10.0"),
                "total_amount", new BigDecimal("100000.0")
        );
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SUM(COALESCE(it.total_amount, 0)) AS total_amount")), anyMap()))
                .thenReturn(List.of(txCostMap));

        // 2. Mock tx list cho transaction_ids
        Map<String, Object> txListRow = Map.of(
                "id", 9001L,
                "inv_header_id", 100L,
                "item_site_id", 20L,
                "converted_quantity", new BigDecimal("10.0")
        );
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id")), anyMap()))
                .thenReturn(List.of(txListRow));

        // 3. Mock history rows cho item_site
        Date headerCreateDate = new Date(1_700_000_000_000L);
        Map<String, Object> histRow = new HashMap<>();
        histRow.put("id", 5001L);
        histRow.put("item_site_id", 20L);
        histRow.put("inv_header_id", 100L);
        histRow.put("quantity", new BigDecimal("10.0"));
        histRow.put("command", "INCREASE");
        histRow.put("ish_transaction_ids", null);
        histRow.put("ish_create_by", "user-creator");
        histRow.put("ish_create_date", new Date());
        histRow.put("ish_update_by", "user-updater");
        histRow.put("ish_modified_date", new Date());
        histRow.put("header_transaction", "GR-PO");
        histRow.put("header_status", 1L);
        histRow.put("header_canceled", false);
        histRow.put("header_ref_type", null);
        histRow.put("header_create_by", "header-creator");
        histRow.put("header_create_date", headerCreateDate);
        histRow.put("header_update_by", "header-updater");

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.item_site_history_v2 ish")), anyMap()))
                .thenReturn(List.of(histRow));

        // 4. Mock site cost & GI% transactions cho Step 2
        Map<String, Object> siteCostRow = Map.of(
                "id", 20L,
                "site_id", 20L,
                "item_id", 30L,
                "average_cost", new BigDecimal("10000.0")
        );
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.item_site_v2 WHERE company_id")), anyMap()))
                .thenReturn(List.of(siteCostRow));

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SELECT inv_header_id, site_id, item_id, average_cost")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "inv_header_id", 200L,
                        "site_id", 20L,
                        "item_id", 30L,
                        "average_cost", new BigDecimal("10000.0")
                )));

        Map<String, Object> giTxRow = Map.of(
                "id", 9002L,
                "inv_header_id", 200L,
                "site_id", 20L,
                "item_id", 30L,
                "quantity", new BigDecimal("5.0"),
                "unit_cost", BigDecimal.ZERO,
                "header_status", 1L
        );
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("ih.transaction LIKE 'GI%'")), anyMap()))
                .thenReturn(List.of(giTxRow));

        Map<String, Object> result = wacMigrationService.recalculateWac(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("checkOnly")).isEqualTo(false);
        assertThat(result.get("totalSitesProcessed")).isEqualTo(1);
        assertThat(result.get("totalHistoryRowsProcessed")).isEqualTo(1);
        assertThat(result.get("totalValidationErrors")).isEqualTo(1);
        assertThat((List<?>) result.get("validationErrors")).hasSize(1);
        assertThat(result.get("updatedGiTransactions")).isEqualTo(0);
        assertThat(result.get("updatedGiHeaders")).isEqualTo(0);

        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.item_site_v2"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.item_site_history_v2"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, never()).batchUpdate(contains("UPDATE scm_inv_service.inv_transaction"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, never()).batchUpdate(contains("UPDATE scm_inv_service.lot_transaction"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, never()).batchUpdate(contains("UPDATE scm_inv_service.inv_header"), any(SqlParameterSource[].class));
        verify(jdbcTemplate).batchUpdate(contains("UPDATE scm_inv_service.item_site_history_v2"),
                argThat((SqlParameterSource[] params) -> "header-creator".equals(params[0].getValue("createBy"))
                        && headerCreateDate.equals(params[0].getValue("createDate"))
                        && "test-user".equals(params[0].getValue("updateBy"))));
    }

    @Test
    @DisplayName("Kiểm tra API recalculateGrWac chạy độc lập tính lại WAC cho GR")
    void recalculateGrWac_standalone() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .key("vip.hieuboy")
                .check(true)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SUM(COALESCE(it.total_amount, 0)) AS total_amount")), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id")), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.item_site_history ish")), anyMap()))
                .thenReturn(Collections.emptyList());

        Map<String, Object> result = wacMigrationService.recalculateWacHistory(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("checkOnly")).isEqualTo(true);
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    @Test
    @DisplayName("API check WAC trả item/site và phiếu history đầu tiên gây lệch mà không ghi DB")
    void checkWacDifferences_returnsHistoryAndDocumentDetails() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .check(false)
                .differenceTolerance(new BigDecimal("0.000001"))
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SUM(COALESCE(it.total_amount, 0)) AS total_amount")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "inv_header_id", 100L,
                        "item_site_id", 20L,
                        "total_qty", new BigDecimal("10"),
                        "total_amount", new BigDecimal("1000"))));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 9001L,
                        "inv_header_id", 100L,
                        "item_site_id", 20L,
                        "converted_quantity", new BigDecimal("10"))));

        Map<String, Object> history = new HashMap<>();
        history.put("id", 5001L);
        history.put("item_site_id", 20L);
        history.put("item_id", 30L);
        history.put("item_code", "ITEM-30");
        history.put("item_name", "Item test");
        history.put("site_id", 40L);
        history.put("site_code", "SITE-40");
        history.put("site_name", "Site test");
        history.put("inv_header_id", 100L);
        history.put("quantity", new BigDecimal("10"));
        history.put("recorded_available", new BigDecimal("10"));
        history.put("recorded_average_cost", new BigDecimal("90"));
        history.put("command", "INCREASE");
        history.put("header_code", "GR-TEST-001");
        history.put("header_transaction", "GR-PO");
        history.put("header_status", 1L);
        history.put("header_canceled", false);
        history.put("header_create_date", new Date());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.item_site_history_v2 ish")), anyMap()))
                .thenReturn(List.of(history));

        Map<String, Object> result = wacMigrationService.checkWacDifferences(context, request);

        assertThat(result.get("checkOnly")).isEqualTo(true);
        assertThat(result.get("totalItemSitesWithDifference")).isEqualTo(1);
        assertThat(result.get("totalHistoryRowsWithDifference")).isEqualTo(1);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> differences = (List<Map<String, Object>>) result.get("differences");
        assertThat(differences).hasSize(1);
        assertThat(differences.get(0)).containsEntry("itemCode", "ITEM-30")
                .containsEntry("siteName", "Site test")
                .containsEntry("averageCostBefore", new BigDecimal("90"))
                .containsEntry("averageCostAfter", new BigDecimal("100"));
        @SuppressWarnings("unchecked")
        Map<String, Object> firstDifference = (Map<String, Object>) differences.get(0).get("firstDifference");
        assertThat(firstDifference).containsEntry("historyId", 5001L)
                .containsEntry("invHeaderId", 100L)
                .containsEntry("headerCode", "GR-TEST-001")
                .containsEntry("averageCostRecorded", new BigDecimal("90"))
                .containsEntry("averageCostReplayed", new BigDecimal("100"));
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
        verify(jdbcTemplate, never()).update(
                argThat(sql -> sql != null && !sql.startsWith("CREATE TABLE IF NOT EXISTS")),
                org.mockito.ArgumentMatchers.<String, Object>anyMap());
    }

    @Test
    @DisplayName("Kiểm tra API syncGiExportCost chạy độc lập đồng bộ giá vốn GI")
    void syncGiExportCost_standalone() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .key("vip.hieuboy")
                .check(true)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.item_site WHERE company_id")), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("ih.transaction LIKE 'GI%'")), anyMap()))
                .thenReturn(Collections.emptyList());

        Map<String, Object> result = wacMigrationService.syncGiExportCost(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("checkOnly")).isEqualTo(true);
        assertThat(result.get("productionWritesEnabled")).isEqualTo(false);
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    @Test
    @DisplayName("Kiểm tra khi chưa tạo bảng v2 thì API trả ra thông báo lỗi kèm câu lệnh SQL khởi tạo")
    void recalculateWac_returnsError_whenTableNotFound() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .key("vip.hieuboy")
                .check(false)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenThrow(new RuntimeException("Relation scm_inv_service.item_site_v2 does not exist"));

        Map<String, Object> result = wacMigrationService.recalculateWac(context, request);

        assertThat(result.get("status")).isEqualTo("error");
        assertThat(result.get("errorCode")).isEqualTo("TABLE_NOT_FOUND");
        assertThat(result.get("sqlInstructions")).isNotNull();
    }

    @Test
    @DisplayName("Kiểm tra API calculateGrAvgCost tính đơn giá nhập GR")
    void calculateGrAvgCost_standalone() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .key("vip.hieuboy")
                .check(true)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SUM(COALESCE(it.total_amount, 0)) AS total_amount")), anyMap()))
                .thenReturn(Collections.emptyList());

        Map<String, Object> result = wacMigrationService.calculateGrAvgCost(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("step")).isEqualTo("1_CALCULATE_GR_AVG_COST_AND_REBUILD_INVENTORY_V2");
    }

    @Test
    void calculateGrAvgCostRebuildsAllRequestedV2Pairs() throws Exception {
        InventoryV2RebuildService inventoryService = mock(InventoryV2RebuildService.class);
        java.lang.reflect.Field field = WacMigrationService.class.getDeclaredField("inventoryV2RebuildService");
        field.setAccessible(true);
        field.set(wacMigrationService, inventoryService);
        Set<String> pairs = new LinkedHashSet<>(List.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"));
        when(inventoryService.resolvePairs(any())).thenReturn(pairs);
        when(inventoryService.rebuildPhysicalPairs(anyLong(), anyString(), any(), eq(pairs)))
                .thenReturn(Map.of(
                        "itemSite", Map.of("histories", 2L),
                        "itemWarehouse", Map.of("histories", 2L),
                        "lot", Map.of("histories", 2L)));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));

        Map<String, Object> result = wacMigrationService.calculateGrAvgCost(
                RequestContext.of(10L, "api-user"),
                MigrateRequest.RecalculateWacRequest.builder().check(true).build());

        assertThat(result.get("rebuildPairs")).isEqualTo(pairs);
        verify(inventoryService).rebuildPhysicalPairs(eq(10L), eq("api-user"), any(), eq(pairs));
    }

    @Test
    @DisplayName("Dry run không seed hoặc rebuild bảng V2 kể cả khi rebuildFromHeader=true")
    void recalculateWacHistory_dryRunNeverMutatesV2Tables() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .check(true)
                .rebuildFromHeader(true)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));

        Map<String, Object> result = wacMigrationService.recalculateWacHistory(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("checkOnly")).isEqualTo(true);
        verify(jdbcTemplate, never()).update(
                argThat(sql -> sql != null && !sql.startsWith("CREATE TABLE IF NOT EXISTS")),
                org.mockito.ArgumentMatchers.<String, Object>anyMap());
        verify(jdbcTemplate, never()).queryForObject(anyString(), anyMap(), eq(Long.class));
    }

    @Test
    @DisplayName("Config COMPANY gom WAC về item_site có site_id bằng 0")
    void calculateGrAvgCost_companyPricingUsesSiteZero() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .check(true)
                .siteIds(List.of(99L))
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.config")), anyMap()))
                .thenReturn(List.of(Map.of("pricing_scope", "COMPANY")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SUM(COALESCE(it.total_amount, 0)) AS total_amount")), anyMap()))
                .thenReturn(Collections.emptyList());

        wacMigrationService.calculateGrAvgCost(context, request);

        verify(jdbcTemplate).queryForList(argThat(sql -> sql.contains("SELECT it.inv_header_id, 0 AS site_id")
                        && !sql.contains("it.site_id IN (:siteIds)")), anyMap());
    }

    @Test
    void targetTableProdCannotSelectProductionWithoutUseProdTrue() {
        RequestContext context = RequestContext.of(10L, "test-user");
        MigrateRequest.RecalculateWacRequest request = MigrateRequest.RecalculateWacRequest.builder()
                .check(true).targetTable("prod").useProd(false).build();
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));

        wacMigrationService.recalculateWacHistory(context, request);

        verify(jdbcTemplate).queryForList(startsWith("SELECT 1 FROM scm_inv_service.item_site_v2"), anyMap());
        verify(jdbcTemplate, never()).queryForList(startsWith("SELECT 1 FROM scm_inv_service.item_site "), anyMap());
    }
}
