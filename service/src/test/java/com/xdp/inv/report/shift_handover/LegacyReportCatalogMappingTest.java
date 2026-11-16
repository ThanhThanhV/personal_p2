package com.xdp.inv.report.shift_handover;

import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.dto.filter.InvHeaderFilter;
import com.xdp.inv.dto.report.response.SlowMovingResponse;
import com.xdp.inv.dto.report.response.InvHeaderResponse;
import com.xdp.inv.dto.report.response.ItemHistoryReportServiceResponse;
import com.xdp.inv.dto.report.response.WarehouseTypeReportResponse;
import com.xdp.inv.dto.report.response.InventoryByAccountResponse;
import com.xdp.inv.dto.report.response.InventoryAgeReportResponse;
import com.xdp.inv.dto.report.response.AverageCostByFactoryResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.ItemSiteHistoryRepo;
import com.xdp.inv.repository.ItemWarehouseHistoryRepo;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.report.InventoryClosingStockService;
import com.xdp.inv.service.report.ItemHistoryReportService;
import com.xdp.inv.service.report.InventoryReportService;
import com.xdp.inv.service.report.InventoryLedgerService;
import com.xdp.inv.service.report.InventoryAgeReportService;
import com.xdp.inv.service.report.AverageCostByFactoryService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.inv.service.report.InventoryWarehouseTypeReportService;
import com.xdp.inv.service.report.SlowMovingReportService;
import com.xdp.inv.service.report.WarehouseInventoryService;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.shared.UnitSharedService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.sql.Timestamp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.atMostOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LegacyReportCatalogMappingTest {

    private final InvHeaderRepo repository = mock(InvHeaderRepo.class);

    private final MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);

    private final UnitSharedService units = mock(UnitSharedService.class);

    private final ConfigService configuration = mock(ConfigService.class);

    @Test
    void warehouseReportKeepsOpeningInOutAndClosingWithOneMdSnapshot() {
        snapshot();
        when(repository.getGRTransactions(eq(100L))).thenReturn(List.of(
                movement("2026-10-20T08:00:00", "5", "Nhập hàng"),
                movement("2026-11-02T08:00:00", "10", "Nhập hàng")));
        when(repository.getGIAverageTransactions(eq(100L), anySet())).thenReturn(
                List.<Object[]>of(movement("2026-11-03T08:00:00", "-3", "Xuất hàng")));
        InventoryReportFilter filter = new InventoryReportFilter();
        filter.setStartDate(Instant.parse("2026-11-01T00:00:00Z"));
        filter.setEndDate(Instant.parse("2026-11-30T23:59:59Z"));
        InventoryWarehouseTypeReportService service = new InventoryWarehouseTypeReportService(
                catalog, repository, units, configuration);

        List<WarehouseTypeReportResponse> result = service.generateReport(100L, filter);

        assertThat(result).singleElement().satisfies(row -> {
            assertThat(row.getItemCode()).isEqualTo("ITEM_MD");
            assertThat(row.getItemName()).isEqualTo("Hàng MD");
            assertThat(row.getSiteName()).isEqualTo("Nhà máy MD");
            assertThat(row.getWarehouse()).isEqualTo("Kho MD");
            assertThat(row.getZone()).isEqualTo("Khu MD");
            assertThat(row.getOpeningQuantity()).isEqualByComparingTo("5");
            assertThat(row.getPeriodInQuantity()).isEqualByComparingTo("10");
            assertThat(row.getPeriodOutQuantity()).isEqualByComparingTo("3");
            assertThat(row.getClosingQuantity()).isEqualByComparingTo("12");
        });
        verifySnapshotOnly();
    }

    @Test
    void slowMovingMapsPersistedIdsAndPreservesDecimalsAndReferences() {
        snapshot();
        BigDecimal quantity = new BigDecimal("2.123456789012345");
        BigDecimal amount = new BigDecimal("9007199254740993.123456789012345");
        Object[] raw = {1L, "GR1", "DOC1", LocalDateTime.parse("2026-11-02T08:00:00"), "LOT1",
                10L, 20L, 30L, "Mô tả", "system", quantity, new BigDecimal("3.123456789012345"), amount,
                "Nhập hàng", false, "PO1", "PO"};
        when(repository.Inbound(eq(100L))).thenReturn(List.<Object[]>of(raw));
        LotMasterRepo lots = mock(LotMasterRepo.class);
        LotMaster lot = new LotMaster();
        lot.setCode("LOT1");
        lot.setAvailable(quantity);
        lot.setTotalAmount(amount);
        when(lots.findByCompanyId(100L)).thenReturn(List.of(lot));
        SlowMovingReportService service = new SlowMovingReportService(
                catalog, repository, units, lots, null, configuration);

        List<SlowMovingResponse> result = service.generateReport(100L, new InventoryReportFilter(), "tester");

        assertThat(result).singleElement().satisfies(row -> {
            assertThat(row.getItemCode()).isEqualTo("ITEM_MD");
            assertThat(row.getItemName()).isEqualTo("Hàng MD");
            assertThat(row.getWarehouse()).isEqualTo("Kho MD");
            assertThat(row.getZone()).isEqualTo("Khu MD");
            assertThat(row.getQuantity()).isEqualByComparingTo(quantity);
            assertThat(row.getAvailable()).isEqualByComparingTo(quantity);
            assertThat(row.getAmount()).isEqualByComparingTo(amount);
            assertThat(row.getRefCode()).isEqualTo("PO1");
            assertThat(row.getRefType()).isEqualTo("PO");
        });
        verifySnapshotOnly();
    }

    @Test
    void historyReportReusesQuerySnapshotForLabelsAndKeepsExactAmounts() {
        snapshot();
        InvHeaderResponse movement = mock(InvHeaderResponse.class);
        when(movement.getItemId()).thenReturn(1L);
        when(movement.getSiteId()).thenReturn(10L);
        when(movement.getWarehouseId()).thenReturn(20L);
        when(movement.getQuantity()).thenReturn(new BigDecimal("2.123456789012345"));
        when(movement.getTotalAmount()).thenReturn(new BigDecimal("9007199254740993.123456789012345"));
        when(repository.loadInbound(eq(100L))).thenReturn(List.of(movement));
        ItemHistoryReportService service = new ItemHistoryReportService(
                catalog, repository, mock(LotMasterRepo.class), configuration);

        List<ItemHistoryReportServiceResponse> result = service.getInventoryReport(100L);

        assertThat(result).singleElement().satisfies(row -> {
            assertThat(row.getItemName()).isEqualTo("Hàng MD");
            assertThat(row.getSiteName()).isEqualTo("Nhà máy MD");
            assertThat(row.getWarehouseName()).isEqualTo("Kho MD");
            assertThat(row.getQuantity()).isEqualByComparingTo("2.123456789012345");
            assertThat(row.getAmount()).isEqualByComparingTo("9007199254740993.123456789012345");
        });
        verify(catalog).references(any(), any());
        verify(catalog).averageCostItemIds(any());
        verify(catalog).otherCostItemIds(any());
        verifyNoMoreInteractions(catalog);
    }

    @Test
    void mdFailureStopsHistoryReportInsteadOfProducingEmptyLabels() {
        IllegalStateException failure = new IllegalStateException("MD unavailable");
        when(catalog.references(any(), any())).thenThrow(failure);
        ItemHistoryReportService service = new ItemHistoryReportService(
                catalog, repository, mock(LotMasterRepo.class), configuration);

        assertThatThrownBy(() -> service.getInventoryReport(100L)).isSameAs(failure);
        verify(repository).findLegacyReportDimensions(100L);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void unknownCatalogCodesDoNotExpandClosingAndWarehouseReportsToAllData() {
        ItemWarehouseHistoryRepo warehouseHistory = mock(ItemWarehouseHistoryRepo.class);
        ItemSiteHistoryRepo siteHistory = mock(ItemSiteHistoryRepo.class);
        InventoryReportService inventory = mock(InventoryReportService.class);
        InventoryClosingStockService closing = new InventoryClosingStockService(
                catalog, warehouseHistory, siteHistory, inventory);
        WarehouseInventoryService warehouse = new WarehouseInventoryService(
                catalog, repository, units, configuration, inventory);
        InventoryReportFilter itemFilter = new InventoryReportFilter();
        itemFilter.setItemCodes(List.of("MISSING_ITEM"));
        itemFilter.setStartDate(Instant.parse("2026-11-01T00:00:00Z"));
        InventoryReportFilter warehouseFilter = new InventoryReportFilter();
        warehouseFilter.setWarehouseCodes(List.of("MISSING_WAREHOUSE"));
        warehouseFilter.setStartDate(itemFilter.getStartDate());

        assertThat(closing.report(100L, itemFilter)).isEmpty();
        assertThat(closing.report(100L, warehouseFilter)).isEmpty();
        assertThat(warehouse.reportV2(100L, itemFilter)).isEmpty();
        assertThat(warehouse.reportV2(100L, warehouseFilter)).isEmpty();
        assertThat(warehouse.reportByAccount(100L, itemFilter)).isEmpty();
        verifyNoInteractions(repository, warehouseHistory, siteHistory, inventory);
    }

    @Test
    void warehouseGiProjectionUsesCodesRequiredByItsExistingDto() throws Exception {
        String sql = InvHeaderRepo.class.getMethod("getGIAverageTransactions", Long.class, Set.class)
                .getAnnotation(Query.class).value().replaceAll("/\\*[\\s\\S]*?\\*/", "");
        String projection = sql.substring(sql.lastIndexOf("SELECT"));
        assertThat(sql).containsOnlyOnce("AS item_id").containsOnlyOnce("AS site_id")
                .containsOnlyOnce("AS warehouse_id").containsOnlyOnce("AS location_id");
        assertThat(projection).contains("item_id,", "lot_code,", "site_id,", "warehouse_id,", "location_id,")
                .doesNotContain("item_code,", "site_code,", "warehouse_code,", "location_code,");
    }

    @Test
    void unmatchedMdItemNameReturnsEmptyWithoutRunningMovementQueries() {
        InvHeaderFilter filter = InvHeaderFilter.builder().companyId(100L)
                .itemNameList(List.of("Không có trong MD")).build();
        when(repository.findReportItemIds(filter)).thenReturn(Set.of(1L));
        when(catalog.itemsByIds(any(), eq(Set.of(1L)))).thenReturn(Map.of(
                1L, ItemDTO.builder().id(1L).name("Hàng MD").build()));
        InventoryReportService service = new InventoryReportService(
                catalog, repository, units, configuration, null, null);

        assertThat(service.loadAllTransactionsByFilter(filter)).isEmpty();

        verify(repository).findReportItemIds(filter);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void mdNameFilterRestrictsIdsAndPreservesOriginalRequest() {
        InvHeaderFilter filter = InvHeaderFilter.builder().companyId(100L).itemIdList(List.of(1L, 2L))
                .itemNameList(List.of("Hàng MD"))
                .siteIdList(List.of(10L)).warehouseIdList(List.of(20L))
                .startDate(Instant.parse("2026-11-01T00:00:00Z"))
                .endDate(Instant.parse("2026-12-01T00:00:00Z")).build();
        when(repository.findReportItemIds(filter)).thenReturn(Set.of(1L, 2L));
        when(catalog.itemsByIds(any(), eq(Set.of(1L, 2L)))).thenReturn(Map.of(
                1L, ItemDTO.builder().id(1L).name("Hàng MD").build(),
                2L, ItemDTO.builder().id(2L).name("Hàng khác").build()));
        when(catalog.averageCostItemIds(any())).thenCallRealMethod();
        when(catalog.otherCostItemIds(any())).thenCallRealMethod();
        InventoryReportService service = new InventoryReportService(
                catalog, repository, units, configuration, null, null);

        assertThat(service.loadAllTransactionsByFilter(filter)).isEmpty();

        ArgumentCaptor<InvHeaderFilter> captor = ArgumentCaptor.forClass(InvHeaderFilter.class);
        verify(repository).loadInboundKByFilter(captor.capture());
        InvHeaderFilter resolved = captor.getValue();
        assertThat(resolved).isNotSameAs(filter);
        assertThat(resolved.getItemIdList()).containsExactly(1L);
        assertThat(resolved.getCompanyId()).isEqualTo(filter.getCompanyId());
        assertThat(resolved.getSiteIdList()).isEqualTo(filter.getSiteIdList());
        assertThat(resolved.getWarehouseIdList()).isEqualTo(filter.getWarehouseIdList());
        assertThat(resolved.getStartDate()).isEqualTo(filter.getStartDate());
        assertThat(resolved.getEndDate()).isEqualTo(filter.getEndDate());
        assertThat(filter.getItemIdList()).containsExactly(1L, 2L);
        verify(repository).loadOutboundAlertKByFilter(eq(resolved), eq(Set.of(0L)));
        verify(repository).loadOtherOutboundKByFilter(eq(resolved), eq(Set.of(0L)));
    }

    @Test
    void priceBranchesPreserveNullSemanticsAndNeverDisableAnEmptyFilter() {
        MdInventoryCatalog service = new MdInventoryCatalog(null, null, null, null, null);
        List<ItemDTO> items = List.of(
                ItemDTO.builder().id(1L).pricingMethod("MOVING_AVERAGE").build(),
                ItemDTO.builder().id(2L).pricingMethod("STANDARD_COST").build(),
                ItemDTO.builder().id(3L).build());

        assertThat(service.averageCostItemIds(items)).containsExactly(1L);
        assertThat(service.otherCostItemIds(items)).containsExactly(2L);
        assertThat(service.averageCostItemIds(List.of())).containsExactly(0L);
        assertThat(service.otherCostItemIds(List.of())).containsExactly(0L);
    }

    @Test
    void ledgerReusesIdSnapshotForCodesAndNamesWithoutCallingMdAgain() {
        snapshot();
        LotMasterRepo lots = mock(LotMasterRepo.class);
        when(lots.findByCompanyIdAndCodeIn(eq(100L), anySet())).thenReturn(Stream.empty());
        Object[] raw = {1L, "GR1", "DOC1", Timestamp.from(Instant.parse("2026-11-02T08:00:00Z")),
                "LOT1", 10L, 20L, new BigDecimal("2.123456789012345"), BigDecimal.TEN,
                new BigDecimal("9007199254740993.123456789012345"), "Nhập hàng", null, null, false, "PO1", "PO"};
        when(repository.inbound(100L)).thenReturn(List.<Object[]>of(raw));
        InventoryLedgerService service = new InventoryLedgerService(catalog, repository, lots,
                mock(ExecuteErpMdService.class), units, configuration);

        List<InventoryByAccountResponse> result = service.getReport(100L, "tester");

        assertThat(result).singleElement().satisfies(row -> {
            assertThat(row.getItemCode()).isEqualTo("ITEM_MD");
            assertThat(row.getItemName()).isEqualTo("Hàng MD");
            assertThat(row.getSiteName()).isEqualTo("Nhà máy MD");
            assertThat(row.getWarehouseName()).isEqualTo("Kho MD");
            assertThat(row.getQuantity()).isEqualByComparingTo("2.123456789012345");
            assertThat(row.getAmount()).isEqualByComparingTo("9007199254740993.123456789012345");
        });
        verify(catalog).references(any(), any());
        verify(catalog).averageCostItemIds(any());
        verify(catalog).otherCostItemIds(any());
        verifyNoMoreInteractions(catalog);
    }

    @Test
    void ageAndAverageCostMapTheirIdOnlyProjectionsIntoExistingResponses() {
        snapshot();
        LotMasterRepo lots = mock(LotMasterRepo.class);
        when(lots.findInventoryByAgeGroup(100L)).thenReturn(List.<Object[]>of(
                new Object[]{10L, 20L, 1L, "Tồn 1 – 30", new BigDecimal("7.25")}));
        InventoryAgeReportService age = new InventoryAgeReportService(catalog, repository, lots, configuration);

        List<InventoryAgeReportResponse> ageRows = age.getInventoryAgeReport(100L);

        assertThat(ageRows).hasSize(4);
        assertThat(ageRows.getFirst()).satisfies(row -> {
            assertThat(row.getSiteName()).isEqualTo("Nhà máy MD");
            assertThat(row.getWarehouseName()).isEqualTo("Kho MD");
            assertThat(row.getItemCode()).isEqualTo("ITEM_MD");
            assertThat(row.getTotalAvailable()).isEqualTo(7.25);
        });
        ItemSiteHistoryRepo history = mock(ItemSiteHistoryRepo.class);
        Instant created = Instant.parse("2026-11-02T08:00:00Z");
        when(history.getItemSiteHistory(100L)).thenReturn(List.<Object[]>of(
                new Object[]{10L, 20L, 1L, new BigDecimal("12.75"), Timestamp.from(created), "GR1", "PO1", "PO"}));
        AverageCostByFactoryService average =
                new AverageCostByFactoryService(catalog, repository, history, configuration);

        List<AverageCostByFactoryResponse> averageRows = average.generateReport(100L);

        assertThat(averageRows).singleElement().satisfies(row -> {
            assertThat(row.getSiteName()).isEqualTo("Nhà máy MD");
            assertThat(row.getWarehouseName()).isEqualTo("Kho MD");
            assertThat(row.getItemCode()).isEqualTo("ITEM_MD");
            assertThat(row.getItemName()).isEqualTo("Hàng MD");
            assertThat(row.getAverageCost()).isEqualTo(12.75);
            assertThat(row.getCreatedDate()).isEqualTo(created);
            assertThat(row.getRefCode()).isEqualTo("PO1");
        });
    }

    private void snapshot() {
        MdInventoryCatalog.CatalogReferences references = new MdInventoryCatalog.CatalogReferences(
                Map.of(1L, ItemDTO.builder().id(1L).code("ITEM_MD").name("Hàng MD").unit("KG").build()),
                Map.of(10L, SiteDTO.builder().id(10L).code("SITE_MD").name("Nhà máy MD").build()),
                Map.of(20L, WarehouseDTO.builder().id(20L).code("WH_MD").name("Kho MD").build()),
                Map.of(30L, WarehouseLocationDTO.builder().id(30L).code("ZONE_MD").name("Khu MD")
                        .type("zone").warehouseId(20L).build()));
        when(catalog.references(any(), any(), eq(true))).thenReturn(references);
        when(catalog.references(any(), any())).thenReturn(references);
        when(catalog.averageCostItemIds(any())).thenCallRealMethod();
        when(catalog.otherCostItemIds(any())).thenCallRealMethod();
        when(catalog.locationNames(any())).thenCallRealMethod();
        UnitInfo unit = mock(UnitInfo.class);
        when(unit.getCode()).thenReturn("KG");
        when(unit.getName()).thenReturn("Kilogram");
        when(units.getAllUnitInfoByCompany(100L, "all", 1)).thenReturn(List.of(unit));
        when(configuration.getScale(100L)).thenReturn(15);
        when(configuration.getExScale(100L)).thenReturn(15);
    }

    private void verifySnapshotOnly() {
        verify(catalog).references(any(), any(), eq(true));

        verify(catalog).locationNames(any());
        verify(catalog).averageCostItemIds(any());
        verify(catalog, atMostOnce()).otherCostItemIds(any());
        verifyNoMoreInteractions(catalog);
    }

    private Object[] movement(String date, String quantity, String type) {
        return new Object[]{1L, "DOC1", "NUMBER1", LocalDateTime.parse(date), "LOT1", 10L, 20L,
                30L, new BigDecimal(quantity), BigDecimal.TEN, BigDecimal.TEN, type};
    }
}
