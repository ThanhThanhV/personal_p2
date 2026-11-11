package com.xdp.inv.migrate.service.wac;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.inv.migrate.service.inventory.InventoryV2RebuildService;
import com.xdp.inv.migrate.service.wac.WacMigrationService;

import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;

import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WacMigrationServiceTest {

    private NamedParameterJdbcTemplate jdbcTemplate;
    private WacMigrationService wacMigrationService;
    private ItemSharedService itemSharedService;
    private SiteSharedService siteSharedService;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        itemSharedService = mock(ItemSharedService.class);
        siteSharedService = mock(SiteSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), itemSharedService,
                siteSharedService, mock(WarehouseSharedService.class), mock(WarehouseLocationSharedService.class));
        wacMigrationService = new WacMigrationService(jdbcTemplate, catalog);
        when(jdbcTemplate.queryForObject(
                eq("SELECT to_regclass(:tableName) IS NOT NULL"), anyMap(), eq(Boolean.class)))
                .thenReturn(true);
        when(jdbcTemplate.queryForObject(
                contains("SELECT COUNT(*) FROM scm_inv_service.migrate_item_site_history"),
                anyMap(), eq(Long.class))).thenReturn(1L);
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.config")
                        && sql.contains("type = 'item_site'")), anyMap()))
                .thenReturn(List.of(Map.of("pricing_scope", "SITE")));
    }

    @Test
    @DisplayName("Recalculate WAC cho tất cả loại GR/GI, xử lý phiếu hủy DOCUMENT-CANCEL và đồng bộ giá vốn, total_amount")
    void recalculateAll_recalculatesAverageCost_and_syncsGiExport() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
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
        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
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

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.migrate_item_site_history ish")), anyMap()))
                .thenReturn(List.of(histRow));

        // 4. Mock site cost & GI% transactions cho Step 2
        Map<String, Object> siteCostRow = Map.of(
                "id", 20L,
                "site_id", 20L,
                "item_id", 30L,
                "average_cost", new BigDecimal("10000.0")
        );
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.migrate_item_site WHERE company_id")), anyMap()))
                .thenReturn(List.of(siteCostRow));

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SELECT inv_header_id, site_id, item_id, average_cost")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "inv_header_id", 200L,
                        "site_id", 20L,
                        "item_id", 30L,
                        "average_cost", new BigDecimal("10000.0")
                )));

        Map<String, Object> giTxRow = Map.ofEntries(
                Map.entry("id", 9002L), Map.entry("inv_header_id", 200L),
                Map.entry("site_id", 20L), Map.entry("item_id", 30L),
                Map.entry("quantity", new BigDecimal("5.0")),
                Map.entry("transaction_quantity", new BigDecimal("5.0")),
                Map.entry("unit_cost", BigDecimal.ZERO), Map.entry("header_status", 1L),
                Map.entry("pricing_method", "MOVING_AVERAGE"),
                Map.entry("lot_quantity", new BigDecimal("5.0")),
                Map.entry("lot_amount", BigDecimal.ZERO), Map.entry("lot_count", 1L),
                Map.entry("null_lot_cost_count", 0L));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("ih.transaction LIKE 'GI%'")
                        && sql.contains("'INV-GI','SI'")
                        && sql.contains("<> 'GI-RET'")
                        && sql.contains("it.unit_cost")), anyMap()))
                .thenReturn(List.of(giTxRow));

        Map<String, Object> result = wacMigrationService.recalculateAll(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("checkOnly")).isEqualTo(false);
        assertThat(result.get("totalSitesProcessed")).isEqualTo(1);
        assertThat(result.get("totalHistoryRowsProcessed")).isEqualTo(1);
        assertThat(result.get("totalValidationErrors")).isEqualTo(1);
        assertThat((List<?>) result.get("validationErrors")).hasSize(1);
        // useProd=false: GI source tables are not written, but dry-run still validates and reports plans.
        assertThat(result.get("updatedGiTransactions")).isEqualTo(1);
        assertThat(result.get("updatedGiHeaders")).isEqualTo(1);

        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.migrate_item_site"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, atLeastOnce()).batchUpdate(contains("UPDATE scm_inv_service.migrate_item_site_history"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, never()).batchUpdate(contains("UPDATE scm_inv_service.inv_transaction"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, never()).batchUpdate(contains("UPDATE scm_inv_service.lot_transaction"), any(SqlParameterSource[].class));
        verify(jdbcTemplate, never()).batchUpdate(contains("UPDATE scm_inv_service.inv_header"), any(SqlParameterSource[].class));
        verify(jdbcTemplate).batchUpdate(contains("UPDATE scm_inv_service.migrate_item_site_history"),
                argThat((SqlParameterSource[] params) -> "system".equals(params[0].getValue("createBy"))
                        && headerCreateDate.equals(params[0].getValue("createDate"))
                        && "system".equals(params[0].getValue("updateBy"))));
    }

    @Test
    @DisplayName("Kiểm tra API recalculateGr chạy độc lập tính lại WAC cho GR")
    void recalculateGr_standalone() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .key("vip.hieuboy")
                .check(true)
                .build();

        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id")), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.item_site_history ish")), anyMap()))
                .thenReturn(Collections.emptyList());

        Map<String, Object> result = wacMigrationService.recalculateHistory(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("checkOnly")).isEqualTo(true);
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    @Test
    @DisplayName("API check WAC trả item/site và phiếu history đầu tiên gây lệch mà không ghi DB")
    void checkDifferences_returnsHistoryAndDocumentDetails() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(false)
                .differenceTolerance(new BigDecimal("0.000001"))
                .build();
        when(itemSharedService.findMapByIds(10L, "test-user", Set.of(30L))).thenReturn(Map.of(30L,
                ItemDTO.builder().id(30L).code("ITEM-30").name("Item test").build()));
        when(siteSharedService.findMapByIds(10L, "test-user", Set.of(40L))).thenReturn(Map.of(40L,
                SiteDTO.builder().id(40L).code("SITE-40").name("Site test").build()));

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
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
        history.put("site_id", 40L);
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
                        && sql.contains("FROM scm_inv_service.migrate_item_site_history ish")), anyMap()))
                .thenReturn(List.of(history));

        Map<String, Object> result = wacMigrationService.checkDifferences(context, request);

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
        verify(jdbcTemplate, never()).update(anyString(),
                org.mockito.ArgumentMatchers.<String, Object>anyMap());
    }

    @Test
    @DisplayName("Kiểm tra API recalculateGiCost chạy độc lập đồng bộ giá vốn GI")
    void recalculateGiCost_standalone() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .key("vip.hieuboy")
                .check(true)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("FROM scm_inv_service.item_site WHERE company_id")), anyMap()))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("ih.transaction LIKE 'GI%'")), anyMap()))
                .thenReturn(Collections.emptyList());

        Map<String, Object> result = wacMigrationService.recalculateGiCost(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("checkOnly")).isEqualTo(true);
        assertThat(result.get("productionWritesEnabled")).isEqualTo(false);
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    @Test
    @DisplayName("Replay xếp nhập trước xuất khi chứng từ có cùng ngày nghiệp vụ")
    void recalculateAll_ordersIncreasesBeforeDecreasesOnSameBusinessDate() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .key("vip.hieuboy").check(true).build();

        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(Collections.emptyList());

        wacMigrationService.recalculateAll(context, request);

        verify(jdbcTemplate).queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.migrate_item_site_history ish")
                        && sql.contains("CASE WHEN ih.ref_type = 'DOCUMENT-CANCEL' THEN 1 ELSE 0 END")
                        && sql.contains("WHEN UPPER(COALESCE(ish.command,'')) = 'INCREASE' THEN 0 ELSE 1 END ASC")),
                anyMap());
    }

    @Test
    @DisplayName("TRANSFER cùng pricing bucket giữ nguyên số lượng và WAC khi replay")
    void recalculateAll_replaysSameBucketTransferAsValueNeutralMovement() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(true).differenceTolerance(new BigDecimal("0.000001")).build();
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
                .thenReturn(List.of(txCost(1L, "100", "25000")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT lt.inv_header_id, lt.inv_transaction_id")
                        && sql.contains("COALESCE(lt.unit_cost_at_time,lt.unit_cost)")), anyMap()))
                .thenReturn(List.of(transferCost(2L, 12L, 20L, "50", "5000")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id")), anyMap()))
                .thenReturn(List.of(txQuantity(11L, 1L, "100"), txQuantity(12L, 2L, "50")));

        Map<String, Object> receipt = wacHistory(
                101L, 1L, "GR", null, "INCREASE", "100", "250");
        receipt.put("recorded_available", new BigDecimal("100"));
        Map<String, Object> target = wacHistory(
                102L, 2L, "TRANSFER", "TRANSFER", "INCREASE", "50", "250");
        target.put("recorded_available", new BigDecimal("150"));
        Map<String, Object> source = wacHistory(
                103L, 2L, "TRANSFER", "TRANSFER", "DECREASE", "50", "250");
        source.put("recorded_available", new BigDecimal("100"));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.migrate_item_site_history ish")), anyMap()))
                .thenReturn(List.of(receipt, target, source));

        Map<String, Object> result = wacMigrationService.recalculateHistory(context, request);

        @SuppressWarnings("unchecked")
        Map<String, Object> preview = ((List<Map<String, Object>>) result.get("previews")).getFirst();
        assertThat(preview.get("onHandAfterReplay")).isEqualTo(new BigDecimal("100"));
        assertThat((BigDecimal) preview.get("averageCostAfter")).isEqualByComparingTo("250");
        assertThat(preview.get("historyDifferenceCount")).isEqualTo(0);
    }

    @Test
    @DisplayName("TRANSFER khác pricing bucket giữ WAC nguồn và tính lại WAC đích theo giá nhiều lô")
    void recalculateAll_replaysCrossBucketTransferAsOutboundAndWeightedReceipt() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(true).differenceTolerance(new BigDecimal("0.000001")).build();
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
                .thenReturn(List.of(
                        Map.of("inv_header_id", 1L, "item_site_id", 20L,
                                "total_qty", new BigDecimal("50"),
                                "total_amount", new BigDecimal("12500")),
                        Map.of("inv_header_id", 3L, "item_site_id", 21L,
                                "total_qty", new BigDecimal("20"),
                                "total_amount", new BigDecimal("8000"))));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT lt.inv_header_id, lt.inv_transaction_id")
                        && sql.contains("COALESCE(lt.unit_cost_at_time,lt.unit_cost)")), anyMap()))
                .thenReturn(List.of(transferCost(2L, 12L, 21L, "50", "11500")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id")), anyMap()))
                .thenReturn(List.of(
                        txQuantity(11L, 1L, "50"), txQuantity(12L, 2L, "50"),
                        Map.of("id", 13L, "inv_header_id", 3L, "item_site_id", 21L,
                                "converted_quantity", new BigDecimal("20"))));

        Map<String, Object> sourceReceipt = wacHistory(
                101L, 1L, "GR", null, "INCREASE", "50", "250");
        Map<String, Object> sourceTransfer = wacHistory(
                102L, 2L, "TRANSFER", "TRANSFER", "DECREASE", "50", "250");
        Map<String, Object> targetReceipt = wacHistory(
                103L, 3L, "GR", null, "INCREASE", "20", "400");
        targetReceipt.put("item_site_id", 21L);
        targetReceipt.put("site_id", 41L);
        Map<String, Object> targetTransfer = wacHistory(
                104L, 2L, "TRANSFER", "TRANSFER", "INCREASE", "50",
                "278.5714285714285714285714285714286");
        targetTransfer.put("item_site_id", 21L);
        targetTransfer.put("site_id", 41L);
        targetTransfer.put("ish_transaction_ids", "[12]");
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.migrate_item_site_history ish")), anyMap()))
                .thenReturn(List.of(sourceReceipt, sourceTransfer, targetReceipt, targetTransfer));

        Map<String, Object> result = wacMigrationService.recalculateHistory(context, request);

        @SuppressWarnings("unchecked")
        Map<Long, Map<String, Object>> previews = ((List<Map<String, Object>>) result.get("previews"))
                .stream().collect(java.util.stream.Collectors.toMap(
                        preview -> ((Number) preview.get("itemSiteId")).longValue(),
                        preview -> preview));
        assertThat((BigDecimal) previews.get(20L).get("averageCostAfter"))
                .isEqualByComparingTo("250");
        assertThat(previews.get(20L).get("onHandAfterReplay"))
                .isEqualTo(BigDecimal.ZERO);
        assertThat((BigDecimal) previews.get(21L).get("averageCostAfter"))
                .isEqualByComparingTo("278.5714285714285714285714285714286");
        assertThat(previews.get(21L).get("onHandAfterReplay"))
                .isEqualTo(new BigDecimal("70"));
    }

    @Test
    @DisplayName("TRANSFER nhiều transaction cùng phiếu dùng đúng giá từng transaction ở từng history")
    void recalculateAll_usesExactTransferCostPerTransaction() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(true).differenceTolerance(new BigDecimal("0.000001")).build();
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
                .thenReturn(List.of(Map.of(
                        "inv_header_id", 1L, "item_site_id", 21L,
                        "total_qty", new BigDecimal("10"),
                        "total_amount", new BigDecimal("2000"))));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT lt.inv_header_id, lt.inv_transaction_id")
                        && sql.contains("COALESCE(lt.unit_cost_at_time,lt.unit_cost)")), anyMap()))
                .thenReturn(List.of(
                        transferCost(2L, 12L, 21L, "1", "100"),
                        transferCost(2L, 13L, 21L, "1", "300")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id")), anyMap()))
                .thenReturn(List.of(
                        Map.of("id", 11L, "inv_header_id", 1L, "item_site_id", 21L,
                                "converted_quantity", new BigDecimal("10")),
                        Map.of("id", 12L, "inv_header_id", 2L, "item_site_id", 20L,
                                "converted_quantity", BigDecimal.ONE),
                        Map.of("id", 13L, "inv_header_id", 2L, "item_site_id", 20L,
                                "converted_quantity", BigDecimal.ONE)));

        Map<String, Object> opening = wacHistory(101L, 1L, "GR", null,
                "INCREASE", "10", "200");
        opening.put("item_site_id", 21L);
        Map<String, Object> firstTarget = wacHistory(102L, 2L, "TRANSFER", null,
                "INCREASE", "1", "190.9090909090909090909090909090909");
        firstTarget.put("item_site_id", 21L);
        firstTarget.put("ish_transaction_ids", "[12]");
        Map<String, Object> secondTarget = wacHistory(103L, 2L, "TRANSFER", null,
                "INCREASE", "1", "200");
        secondTarget.put("item_site_id", 21L);
        secondTarget.put("ish_transaction_ids", "[13]");
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.migrate_item_site_history ish")), anyMap()))
                .thenReturn(List.of(opening, firstTarget, secondTarget));

        Map<String, Object> result = wacMigrationService.recalculateHistory(context, request);

        @SuppressWarnings("unchecked")
        Map<String, Object> preview = ((List<Map<String, Object>>) result.get("previews")).getFirst();
        assertThat(preview.get("onHandAfterReplay")).isEqualTo(new BigDecimal("12"));
        assertThat((BigDecimal) preview.get("inventoryAmountAfterReplay")).isEqualByComparingTo("2400");
        assertThat((BigDecimal) preview.get("averageCostAfter")).isEqualByComparingTo("200");
        assertThat(preview.get("historyDifferenceCount")).isEqualTo(0);
    }

    @Test
    @DisplayName("WAC chặn TRANSFER thiếu snapshot giá vốn")
    void recalculateAll_rejectsTransferWithoutInventoryCostSnapshot() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(true).build();
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT lt.inv_header_id, lt.inv_transaction_id")
                        && sql.contains("COALESCE(lt.unit_cost_at_time,lt.unit_cost)")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "inv_header_id", 2L, "inv_transaction_id", 12L, "item_site_id", 21L,
                        "total_qty", BigDecimal.ONE, "total_amount", BigDecimal.ZERO,
                        "missing_cost_count", 1L, "negative_cost_count", 0L)));

        assertThatThrownBy(() -> wacMigrationService.recalculateHistory(context, request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Missing inventory cost snapshot for TRANSFER");
    }

    @Test
    @DisplayName("WAC chặn TRANSFER có snapshot giá vốn âm")
    void recalculateAll_rejectsNegativeTransferInventoryCostSnapshot() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(true).build();
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT lt.inv_header_id, lt.inv_transaction_id")
                        && sql.contains("COALESCE(lt.unit_cost_at_time,lt.unit_cost)")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "inv_header_id", 2L, "inv_transaction_id", 12L, "item_site_id", 21L,
                        "total_qty", BigDecimal.ONE, "total_amount", BigDecimal.ONE.negate(),
                        "missing_cost_count", 0L, "negative_cost_count", 1L)));

        assertThatThrownBy(() -> wacMigrationService.recalculateHistory(context, request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Negative inventory cost snapshot for TRANSFER");
    }

    @Test
    @DisplayName("Replay V2 sửa available âm của GR DOCUMENT-CANCEL dù canceled phiếu gốc bị null")
    void recalculateAll_repairsNegativeGrCancelAvailableOnlyInV2() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .key("vip.hieuboy").check(false).useProd(false).targetTable("v2").build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
                .thenReturn(List.of(txCost(1L, "0.5", "50"), txCost(2L, "0.5", "50")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id")), anyMap()))
                .thenReturn(List.of(txQuantity(11L, 1L, "0.5"), txQuantity(12L, 2L, "0.5")));

        Map<String, Object> original = wacHistory(101L, 1L, "GR", "GR-DR", "INCREASE", "0.5", "100");
        original.put("recorded_available", new BigDecimal("0.5"));
        original.put("header_code", "GR-ORIGINAL");
        original.put("header_canceled", null);

        Map<String, Object> cancellation = wacHistory(102L, 2L, "GR", "GR-DR", "DECREASE", "0.5", "0");
        cancellation.put("recorded_available", new BigDecimal("-0.5"));
        cancellation.put("header_code", "REV-GR-ORIGINAL");
        cancellation.put("header_ref_type", "DOCUMENT-CANCEL");
        cancellation.put("header_ref_code", "GR-ORIGINAL");

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.migrate_item_site_history ish")), anyMap()))
                .thenReturn(List.of(original, cancellation));

        Map<String, Object> result = wacMigrationService.recalculateHistory(context, request);

        assertThat(result.get("totalAvailabilityRepairs")).isEqualTo(1);
        assertThat(result.get("totalValidationErrors")).isEqualTo(1);
        verify(jdbcTemplate).batchUpdate(argThat(sql -> sql != null
                        && sql.contains("UPDATE scm_inv_service.migrate_item_site_history")
                        && sql.contains("available = CASE WHEN :writeAvailable")),
                argThat((SqlParameterSource[] params) -> params.length == 2
                        && Boolean.FALSE.equals(params[0].getValue("writeAvailable"))
                        && Boolean.TRUE.equals(params[1].getValue("writeAvailable"))
                        && new BigDecimal("0.0").compareTo((BigDecimal) params[1].getValue("available")) == 0));
    }

    @Test
    @DisplayName("Replay V2 sửa mọi available âm đã lưu khi timeline tính lại không âm")
    void recalculateAll_repairsNegativeStoredGiAvailableInV2() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(false).useProd(false).targetTable("v2").build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
                .thenReturn(List.of(txCost(1L, "10", "1000")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id")), anyMap()))
                .thenReturn(List.of(txQuantity(11L, 1L, "10"), txQuantity(12L, 2L, "10")));

        Map<String, Object> receipt = wacHistory(101L, 1L, "GR-PO", null,
                "INCREASE", "10", "100");
        receipt.put("recorded_available", new BigDecimal("10"));
        Map<String, Object> issue = wacHistory(102L, 2L, "GI", "GI-OTHER",
                "DECREASE", "10", "100");
        issue.put("recorded_available", new BigDecimal("-2"));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.migrate_item_site_history ish")), anyMap()))
                .thenReturn(List.of(receipt, issue));

        Map<String, Object> result = wacMigrationService.recalculateHistory(context, request);

        assertThat(result.get("totalAvailabilityRepairs")).isEqualTo(1);
        verify(jdbcTemplate).batchUpdate(argThat(sql -> sql != null
                        && sql.contains("UPDATE scm_inv_service.migrate_item_site_history")),
                argThat((SqlParameterSource[] params) -> params.length == 2
                        && Boolean.TRUE.equals(params[1].getValue("writeAvailable"))
                        && BigDecimal.ZERO.compareTo((BigDecimal) params[1].getValue("available")) == 0));
    }

    @Test
    @DisplayName("Header rebuild kế thừa ID history gốc khi mapping là duy nhất")
    void recalculateAll_headerRebuildReusesUniqueSourceHistoryId() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(false).useProd(false).rebuildFromHeader(true).build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForObject(contains("migrate_item_site_history WHERE company_id"),
                anyMap(), eq(Long.class))).thenReturn(10L);
        when(jdbcTemplate.queryForObject(contains("item_site_history WHERE company_id"),
                anyMap(), eq(Long.class))).thenReturn(10L);
        when(jdbcTemplate.queryForObject(contains("direct_exchange.rate IS NULL"),
                anyMap(), eq(Long.class))).thenReturn(0L);
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("CASE WHEN source_history.source_count = 1")
                        && sql.contains("FROM scm_inv_service.inv_transaction it")), anyMap()))
                .thenReturn(List.of(Map.ofEntries(
                        Map.entry("source_id", 7001L), Map.entry("company_id", 10L),
                        Map.entry("item_site_id", 20L), Map.entry("site_id", 40L),
                        Map.entry("item_id", 30L), Map.entry("inv_header_id", 100L),
                        Map.entry("quantity", new BigDecimal("10")), Map.entry("command", "INCREASE"),
                        Map.entry("action", "GR"), Map.entry("create_by", "system"),
                        Map.entry("create_date", new Date()), Map.entry("update_by", "system"),
                        Map.entry("transaction_ids", "[9001]"))));

        wacMigrationService.recalculateHistory(context, request);

        verify(jdbcTemplate).batchUpdate(contains("INSERT INTO scm_inv_service.migrate_item_site_history"),
                argThat((SqlParameterSource[] params) -> params.length == 1
                        && Objects.equals(params[0].getValue("id"), 7001L)));
    }

    @Test
    @DisplayName("rebuildFromHeader=true dựng V2 từ header, không copy history production")
    void recalculateAll_rebuildFromHeaderDoesNotCopyProductionHistory() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(false).useProd(false).rebuildFromHeader(true).build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForObject(contains("SELECT COUNT(*) FROM scm_inv_service.migrate_item_site_history"),
                anyMap(), eq(Long.class))).thenReturn(4907L);
        when(jdbcTemplate.queryForObject(contains("SELECT COUNT(*) FROM scm_inv_service.item_site_history WHERE"),
                anyMap(), eq(Long.class))).thenReturn(4907L);
        when(jdbcTemplate.queryForObject(argThat(sql -> sql != null
                        && sql.contains("direct_exchange.rate IS NULL")), anyMap(), eq(Long.class)))
                .thenReturn(0L);

        wacMigrationService.recalculateHistory(context, request);

        verify(jdbcTemplate, never()).update(
                contains("INSERT INTO scm_inv_service.migrate_item_site_history SELECT * FROM scm_inv_service.item_site_history"),
                anyMap());
        verify(jdbcTemplate).queryForList(argThat(sql -> sql != null
                && sql.contains("FROM scm_inv_service.inv_transaction it")
                && sql.contains("GROUP BY it.company_id, s.id")), anyMap());
    }

    @Test
    @DisplayName("Header rebuild dựng đủ SOURCE/TARGET TRANSFER từ lot_transaction")
    void recalculateAll_rebuildFromHeaderUsesTransferLotPairsForBothMovements() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(false).useProd(false).rebuildFromHeader(true).build();
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForObject(contains("direct_exchange.rate IS NULL"),
                anyMap(), eq(Long.class))).thenReturn(0L);

        wacMigrationService.recalculateHistory(context, request);

        verify(jdbcTemplate).queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.inv_transaction it")
                        && sql.contains("ih.transaction NOT LIKE 'TRANSFER%'")
                        && sql.contains("'INV-GR', 'SR', 'ADJ-IN'")
                        && sql.contains("'INV-GI', 'SI', 'ADJ-OUT'")
                        && sql.contains("ih.trans_type")), anyMap());
        verify(jdbcTemplate).queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.lot_transaction lt")
                        && sql.contains("LOWER(COALESCE(lt.ref_type,'')) IN ('source','target')")
                        && sql.contains("WHEN ih.transaction LIKE 'TRANSFER%' THEN lt.quantity")
                        && sql.contains("ih.transaction NOT LIKE 'TRANSFER%'")
                        && sql.contains("THEN 'DECREASE' ELSE 'INCREASE'")
                        && sql.contains("JSONB_AGG(DISTINCT lt.inv_transaction_id)")
                        && sql.contains("lt.inv_transaction_id,")
                        && sql.contains("LOWER(lt.ref_type)")), anyMap());
    }

    @Test
    @DisplayName("Ma trận loại giao dịch chuẩn hóa đúng chiều và đảo chiều phiếu hủy")
    void transactionDirectionMatrix_coversAllWacMovementTypes() {
        assertThat(List.of("GR", "GR-PO", "INV-GR", "SR", "ADJ-IN"))
                .allMatch(type -> WacMigrationService.isInboundTransaction(type, null));
        assertThat(List.of("GI", "GI-SO", "INV-GI", "SI", "ADJ-OUT"))
                .allMatch(type -> WacMigrationService.isOutboundTransaction(type, null));
        assertThat(WacMigrationService.isOutboundTransaction("GI", "GI-RET")).isTrue();
        assertThat(WacMigrationService.isInboundTransaction("GI", "GI-RET")).isFalse();
        assertThat(WacMigrationService.isAdjustmentTransaction("ADJ", "ADJ-OUT")).isTrue();

        assertThat(WacMigrationService.resolveMovementCommand(null, "SR", null, false))
                .isEqualTo("INCREASE");
        assertThat(WacMigrationService.resolveMovementCommand(null, "SI", null, false))
                .isEqualTo("DECREASE");
        assertThat(WacMigrationService.resolveMovementCommand(null, "INV-GR", null, true))
                .isEqualTo("DECREASE");
        assertThat(WacMigrationService.resolveMovementCommand(null, "INV-GI", null, true))
                .isEqualTo("INCREASE");
        assertThat(WacMigrationService.resolveMovementCommand("DECREASE", "SR", null, false))
                .isEqualTo("DECREASE");
    }

    @Test
    @DisplayName("GI-RET và ADJ-OUT đích danh dừng migrate nếu thiếu snapshot giá gốc lô")
    void recalculateAll_failsClosedWhenOriginalLotCostIsMissing() {
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
                .thenReturn(List.of(Map.of(
                        "inv_header_id", 9L,
                        "item_site_id", 20L,
                        "total_qty", new BigDecimal("2"),
                        "total_amount", BigDecimal.ZERO,
                        "missing_conversion_count", 0L,
                        "missing_inventory_cost_count", 1L)));

        assertThatThrownBy(() -> wacMigrationService.recalculateHistory(
                RequestContext.of(10L, "test-user"),
                WacRecalculateRequest.builder().check(true).build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Missing original lot cost")
                .hasMessageContaining("9/20");
    }

    @Test
    @DisplayName("Replay hỗn hợp GR SR GI ADJ giữ đúng số lượng, giá trị tồn, WAC và dấu vết history")
    void recalculateAll_replaysMixedTransactionTypesWithCorrectQuantityAmountAndHistory() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(true).differenceTolerance(new BigDecimal("0.000001")).build();
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
                .thenReturn(List.of(
                        txCost(1L, "10", "1000"),
                        txCost(2L, "5", "1000"),
                        txCost(4L, "2", "400"),
                        txCost(5L, "4", "600")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id")), anyMap()))
                .thenReturn(List.of(
                        txQuantity(11L, 1L, "10"), txQuantity(12L, 2L, "5"),
                        txQuantity(13L, 3L, "3"), txQuantity(14L, 4L, "2"),
                        txQuantity(15L, 5L, "4")));

        List<Map<String, Object>> histories = new ArrayList<>();
        histories.add(wacHistory(101L, 1L, "GR", null, "", "10", "100"));
        histories.add(wacHistory(102L, 2L, "SR", null, "", "5",
                "133.3333333333333333333333333333333"));
        histories.add(wacHistory(103L, 3L, "SI", null, "", "3",
                "133.3333333333333333333333333333333"));
        histories.add(wacHistory(104L, 4L, "ADJ", "ADJ-IN", "", "2",
                "142.8571428571428571428571428571429"));
        // Cố ý để recorded WAC sai nhằm kiểm tra detail có command và transaction_ids.
        histories.add(wacHistory(105L, 5L, "ADJ", "ADJ-OUT", "", "4", "0"));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.migrate_item_site_history ish")), anyMap()))
                .thenReturn(histories);

        Map<String, Object> result = wacMigrationService.recalculateHistory(context, request);

        @SuppressWarnings("unchecked")
        Map<String, Object> preview = ((List<Map<String, Object>>) result.get("previews")).getFirst();
        assertThat((BigDecimal) preview.get("onHandAfterReplay")).isEqualByComparingTo("10");
        assertThat((BigDecimal) preview.get("inventoryAmountAfterReplay"))
                .isCloseTo(new BigDecimal("1400"), within(new BigDecimal("0.000001")));
        assertThat((BigDecimal) preview.get("averageCostAfter"))
                .isCloseTo(new BigDecimal("140"), within(new BigDecimal("0.000001")));
        assertThat(preview.get("historyDifferenceCount")).isEqualTo(1);
        @SuppressWarnings("unchecked")
        Map<String, Object> lastDifference = ((List<Map<String, Object>>) preview
                .get("historyDifferences")).getFirst();
        assertThat(lastDifference).containsEntry("headerTransType", "ADJ-OUT")
                .containsEntry("command", "DECREASE")
                .containsEntry("transactionIds", "[15]");
        assertThat((BigDecimal) lastDifference.get("averageCostReplayed"))
                .isCloseTo(new BigDecimal("140"), within(new BigDecimal("0.000001")));
    }

    @Test
    @DisplayName("GI_RET trừ giá gốc lô và tính lại WAC, không bị coi như GI xuất theo giá bình quân")
    void checkDifferences_replaysGiReturnAtOriginalLotCost() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .differenceTolerance(new BigDecimal("0.000001")).build();
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
                .thenReturn(List.of(
                        txCost(1L, "10", "1000"),
                        txCost(2L, "10", "2000"),
                        txCost(3L, "5", "1000")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id")), anyMap()))
                .thenReturn(List.of(txQuantity(11L, 1L, "10"), txQuantity(12L, 2L, "10"),
                        txQuantity(13L, 3L, "5")));

        List<Map<String, Object>> histories = new ArrayList<>();
        histories.add(wacHistory(101L, 1L, "GR-PO", null, "INCREASE", "10", "100"));
        histories.add(wacHistory(102L, 2L, "GR-PO", null, "INCREASE", "10", "150"));
        histories.add(wacHistory(103L, 3L, "GI", "GI-RET", "DECREASE", "5", "0"));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.migrate_item_site_history ish")), anyMap()))
                .thenReturn(histories);

        Map<String, Object> result = wacMigrationService.checkDifferences(context, request);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> differences = (List<Map<String, Object>>) result.get("differences");
        assertThat((BigDecimal) differences.getFirst().get("averageCostAfter"))
                .isEqualByComparingTo("133.3333333333333333333333333333333");
        @SuppressWarnings("unchecked")
        Map<String, Object> giReturnDifference = ((List<Map<String, Object>>) differences.getFirst()
                .get("historyDifferences")).getLast();
        assertThat(giReturnDifference).containsEntry("headerTransType", "GI-RET")
                .containsEntry("averageCostBeforeMovement", new BigDecimal("150"));
        assertThat((BigDecimal) giReturnDifference.get("averageCostReplayed"))
                .isEqualByComparingTo("133.3333333333333333333333333333333");
    }

    @ParameterizedTest
    @CsvSource({
            "ADJ-IN, true, 2, 3, 15, 1800, 120",
            "ADJ-OUT, true, 2, 3, 5, 200, 40",
            "ADJ-IN, false, 2, 3, 15, 1800, 120",
            "ADJ-OUT, false, 2, 3, 5, 200, 40",
            "ADJ-IN, true, 0, 0, 10, 1800, 180",
            "ADJ-OUT, true, 0, 0, 10, 200, 20",
            "ADJ-IN, false, 0, 0, 10, 1800, 180",
            "ADJ-OUT, false, 0, 0, 10, 200, 20"
    })
    void adjustmentReplaysOnlyTransactionsBelongingToEachHistory(
            String direction, boolean split, String firstQty, String secondQty,
            String finalQty, String finalAmount, String finalCost) {
        when(jdbcTemplate.queryForList(argThat(WacMigrationServiceTest::isReplayCostQuery), anyMap()))
                .thenReturn(List.of(txCost(1L, "10", "1000"),
                        adjustmentTxCost(2L, 21L, firstQty, "200"),
                        adjustmentTxCost(2L, 22L, secondQty, "600")));
        when(jdbcTemplate.queryForList(contains("SELECT it.id, it.inv_header_id, item_site.id AS item_site_id"), anyMap()))
                .thenReturn(List.of(txQuantity(11L, 1L, "10"),
                        txQuantity(21L, 2L, firstQty), txQuantity(22L, 2L, secondQty)));
        String command = "ADJ-IN".equals(direction) ? "INCREASE" : "DECREASE";
        Map<String, Object> first = wacHistory(102L, 2L, direction, null, command, firstQty, "100");
        first.put("ish_transaction_ids", split ? "[21,21]" : "[21,22,21]");
        Map<String, Object> second = wacHistory(103L, 2L, direction, null, command, secondQty, "120");
        second.put("ish_transaction_ids", "[22]");
        List<Map<String, Object>> histories = new ArrayList<>();
        histories.add(wacHistory(101L, 1L, "GR", null, "INCREASE", "10", "100"));
        histories.add(first);
        if (split) histories.add(second);
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.migrate_item_site_history ish"), anyMap()))
                .thenReturn(histories);

        Map<String, Object> result = wacMigrationService.recalculateHistory(
                RequestContext.of(10L, "tester"), WacRecalculateRequest.builder().check(true).build());

        @SuppressWarnings("unchecked")
        Map<String, Object> preview = ((List<Map<String, Object>>) result.get("previews")).getFirst();
        assertThat((BigDecimal) preview.get("onHandAfterReplay")).isEqualByComparingTo(finalQty);
        assertThat((BigDecimal) preview.get("inventoryAmountAfterReplay")).isEqualByComparingTo(finalAmount);
        assertThat((BigDecimal) preview.get("averageCostAfter")).isEqualByComparingTo(finalCost);
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    private Map<String, Object> adjustmentTxCost(Long headerId, Long transactionId, String quantity, String amount) {
        Map<String, Object> row = new HashMap<>(txCost(headerId, quantity, amount));
        row.put("inv_transaction_id", transactionId);
        return row;
    }

    private Map<String, Object> txCost(Long headerId, String quantity, String amount) {
        return Map.of("inv_header_id", headerId, "item_site_id", 20L,
                "total_qty", new BigDecimal(quantity), "total_amount", new BigDecimal(amount));
    }

    private Map<String, Object> transferCost(Long headerId, Long transactionId,
                                             Long itemSiteId, String quantity, String amount) {
        return Map.of(
                "inv_header_id", headerId,
                "inv_transaction_id", transactionId,
                "item_site_id", itemSiteId,
                "total_qty", new BigDecimal(quantity),
                "total_amount", new BigDecimal(amount),
                "missing_cost_count", 0L,
                "negative_cost_count", 0L);
    }

    private static boolean isReplayCostQuery(String sql) {
        return sql != null
                && sql.contains("AS total_amount")
                && sql.contains("missing_inventory_cost_count")
                && sql.contains("unit_cost_at_time");
    }

    private Map<String, Object> txQuantity(Long id, Long headerId, String quantity) {
        return Map.of("id", id, "inv_header_id", headerId, "item_site_id", 20L,
                "converted_quantity", new BigDecimal(quantity));
    }

    private Map<String, Object> wacHistory(Long id, Long headerId, String transaction,
                                           String transType, String command, String quantity,
                                           String recordedAverageCost) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", id); row.put("item_site_id", 20L); row.put("item_id", 30L);
        row.put("site_id", 40L); row.put("inv_header_id", headerId);
        row.put("quantity", new BigDecimal(quantity)); row.put("recorded_available", BigDecimal.ZERO);
        row.put("recorded_average_cost", new BigDecimal(recordedAverageCost)); row.put("command", command);
        row.put("header_code", "DOC-" + headerId); row.put("header_transaction", transaction);
        row.put("header_trans_type", transType); row.put("header_status", 1L);
        row.put("header_canceled", false); row.put("header_create_date", new Date(headerId));
        return row;
    }

    @Test
    @DisplayName("Bảng production bị thiếu phải ném lỗi để rollback cả các bước đã chạy")
    void recalculateAllThrowsToRollbackWhenProductionTableNotFound() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .key("vip.hieuboy")
                .check(false)
                .useProd(true)
                .build();

        when(jdbcTemplate.queryForObject(
                eq("SELECT to_regclass(:tableName) IS NOT NULL"), anyMap(), eq(Boolean.class)))
                .thenReturn(false);

        assertThatThrownBy(() -> wacMigrationService.recalculateAll(context, request))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("TABLE_NOT_FOUND");
    }

    @Test
    @DisplayName("Kiểm tra API calculateGrAverageCost tính đơn giá nhập GR")
    void calculateGrAverageCost_standalone() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .key("vip.hieuboy")
                .check(true)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null && sql.contains("SUM(COALESCE(it.total_amount, 0)) AS total_amount")), anyMap()))
                .thenReturn(Collections.emptyList());

        Map<String, Object> result = wacMigrationService.calculateGrAverageCost(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("step")).isEqualTo("1_CALCULATE_GR_AVG_COST_AND_REBUILD_INVENTORY_V2");
    }

    @Test
    void calculateGrAverageCostRebuildsAllRequestedV2Pairs() throws Exception {
        InventoryV2RebuildService inventoryService = mock(InventoryV2RebuildService.class);
        java.lang.reflect.Field field = WacMigrationService.class.getDeclaredField("inventoryV2RebuildService");
        field.setAccessible(true);
        field.set(wacMigrationService, inventoryService);
        Set<String> pairs = new LinkedHashSet<>(List.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"));
        when(inventoryService.resolvePairs(any())).thenReturn(pairs);
        when(inventoryService.rebuild(anyLong(), anyString(), any(), eq(pairs)))
                .thenReturn(Map.of(
                        "itemSite", Map.of("histories", 2L),
                        "itemWarehouse", Map.of("histories", 2L),
                        "lot", Map.of("histories", 2L)));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));

        Map<String, Object> result = wacMigrationService.calculateGrAverageCost(
                RequestContext.of(10L, "api-user"),
                WacRecalculateRequest.builder().check(true).build());

        assertThat(result.get("rebuildPairs")).isEqualTo(pairs);
        verify(inventoryService).rebuild(eq(10L), eq("api-user"), any(), eq(pairs));
    }

    @Test
    void calculateGrAverageCostLeavesHeaderBasedItemSiteRebuildToWacService() throws Exception {
        InventoryV2RebuildService inventoryService = mock(InventoryV2RebuildService.class);
        java.lang.reflect.Field field = WacMigrationService.class.getDeclaredField("inventoryV2RebuildService");
        field.setAccessible(true);
        field.set(wacMigrationService, inventoryService);
        Set<String> pairs = new LinkedHashSet<>(List.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"));
        Set<String> expectedPhysicalPairs = new LinkedHashSet<>(List.of("ITEM_WAREHOUSE", "LOT"));
        when(inventoryService.resolvePairs(any())).thenReturn(pairs);
        when(inventoryService.rebuild(anyLong(), anyString(), any(), eq(expectedPhysicalPairs)))
                .thenReturn(Map.of());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));

        wacMigrationService.calculateGrAverageCost(
                RequestContext.of(10L, "api-user"),
                WacRecalculateRequest.builder()
                        .check(false).useProd(false).rebuildFromHeader(true).build());

        verify(inventoryService).rebuild(eq(10L), eq("api-user"), any(),
                eq(expectedPhysicalPairs));
        verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.migrate_item_site_history"), anyMap());
        verify(jdbcTemplate, never()).update(
                contains("INSERT INTO scm_inv_service.migrate_item_site_history SELECT * FROM scm_inv_service.item_site_history"),
                anyMap());
    }

    @Test
    void recalculateAllLeavesHeaderBasedItemSiteRebuildToWacService() throws Exception {
        InventoryV2RebuildService inventoryService = mock(InventoryV2RebuildService.class);
        java.lang.reflect.Field field = WacMigrationService.class.getDeclaredField("inventoryV2RebuildService");
        field.setAccessible(true);
        field.set(wacMigrationService, inventoryService);
        Set<String> pairs = new LinkedHashSet<>(List.of("ITEM_SITE", "ITEM_WAREHOUSE", "LOT"));
        Set<String> expectedPhysicalPairs = new LinkedHashSet<>(List.of("ITEM_WAREHOUSE", "LOT"));
        when(inventoryService.resolvePairs(any())).thenReturn(pairs);
        when(inventoryService.rebuild(anyLong(), anyString(), any(), eq(expectedPhysicalPairs)))
                .thenReturn(Map.of());
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));

        Map<String, Object> result = wacMigrationService.recalculateAll(
                RequestContext.of(10L, "api-user"),
                WacRecalculateRequest.builder()
                        .check(false).useProd(false).rebuildFromHeader(true).build());

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("productionWritesEnabled")).isEqualTo(false);
        verify(inventoryService).rebuild(eq(10L), eq("api-user"), any(),
                eq(expectedPhysicalPairs));
        verify(jdbcTemplate, never()).batchUpdate(contains("UPDATE scm_inv_service.inv_transaction"),
                any(SqlParameterSource[].class));
        verify(jdbcTemplate, never()).batchUpdate(contains("UPDATE scm_inv_service.lot_transaction"),
                any(SqlParameterSource[].class));
    }

    @Test
    @DisplayName("Dry run chỉ kiểm tra bootstrap và không force rebuild V2")
    void recalculateHistory_dryRunDoesNotForceRebuildV2Tables() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(true)
                .rebuildFromHeader(true)
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.startsWith("SELECT 1 FROM ") && sql.contains("LIMIT 1")), anyMap()))
                .thenReturn(List.of(Map.of("1", 1)));

        Map<String, Object> result = wacMigrationService.recalculateHistory(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        assertThat(result.get("checkOnly")).isEqualTo(true);
        verify(jdbcTemplate, never()).update(
                argThat(sql -> sql != null && !sql.startsWith("CREATE TABLE IF NOT EXISTS")),
                org.mockito.ArgumentMatchers.<String, Object>anyMap());
        verify(jdbcTemplate).queryForObject(
                contains("SELECT COUNT(*) FROM scm_inv_service.migrate_item_site_history"),
                anyMap(), eq(Long.class));
    }

    @Test
    @DisplayName("Config COMPANY gom WAC về item_site có site_id bằng 0")
    void calculateGrAverageCost_companyPricingUsesSiteZero() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(true)
                .siteIds(List.of(99L))
                .build();

        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.config")), anyMap()))
                .thenReturn(List.of(Map.of("pricing_scope", "COMPANY")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SUM(COALESCE(it.total_amount, 0)) AS total_amount")), anyMap()))
                .thenReturn(Collections.emptyList());

        wacMigrationService.calculateGrAverageCost(context, request);

        verify(jdbcTemplate).queryForList(argThat(sql -> sql.contains("SELECT it.inv_header_id, CAST(0 AS bigint) AS site_id")
                        && !sql.contains("it.site_id IN (:siteIds)")), anyMap());
    }

    @Test
    void targetTableProdCannotSelectProductionWithoutUseProdTrue() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(true).targetTable("prod").useProd(false).build();
        wacMigrationService.recalculateHistory(context, request);

        verify(jdbcTemplate).queryForObject(eq("SELECT to_regclass(:tableName) IS NOT NULL"),
                eq(Map.of("tableName", "scm_inv_service.migrate_item_site")), eq(Boolean.class));
        verify(jdbcTemplate, never()).queryForObject(eq("SELECT to_regclass(:tableName) IS NOT NULL"),
                eq(Map.of("tableName", "scm_inv_service.item_site")), eq(Boolean.class));
    }

    @Test
    void checkOnlyCreatesMissingV2Tables() {
        RequestContext context = RequestContext.of(10L, "test-user");
        WacRecalculateRequest request = WacRecalculateRequest.builder()
                .check(true).useProd(false).build();
        when(jdbcTemplate.queryForObject(
                eq("SELECT to_regclass(:tableName) IS NOT NULL"), anyMap(), eq(Boolean.class)))
                .thenReturn(false);

        Map<String, Object> result = wacMigrationService.recalculateHistory(context, request);

        assertThat(result.get("status")).isEqualTo("success");
        verify(jdbcTemplate).update(contains("CREATE TABLE IF NOT EXISTS scm_inv_service.migrate_item_site "),
                eq(Collections.emptyMap()));
        verify(jdbcTemplate).update(contains("CREATE TABLE IF NOT EXISTS scm_inv_service.migrate_item_site_history"),
                eq(Collections.emptyMap()));
    }
}
