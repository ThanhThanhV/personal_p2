package com.xdp.inv.report.shift_handover;

import com.xdp.inv.dto.report.request.ShiftHandoverReportRequest;
import com.xdp.inv.dto.report.request.ShiftHandoverReportRowRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.filter.InvHeaderFilter;
import com.xdp.inv.dto.report.request.TransactionRequest;
import com.xdp.inv.dto.report.response.InvHeaderResponse;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.service.report.InventoryReportService;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.dto.report.response.ShiftHandoverReportResponse;
import com.xdp.inv.service.ConfigService;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import com.xdp.inv.service.report.ShiftHandoverReportService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.sql.Timestamp;
import java.time.Instant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.never;

class LegacyShiftHandoverWarehouseTest {
    @Test
    void warehouseMovementWithoutLocationIsRetained() {
        ShiftHandoverReportService service = new ShiftHandoverReportService(null, null, null, null, null);
        ShiftHandoverReportRequest transaction = new ShiftHandoverReportRequest();
        transaction.setSiteCode("S1");
        transaction.setWarehouseCode("W1");
        transaction.setItemCode("I1");
        transaction.setCreateBy("system");
        transaction.setQuantity(new BigDecimal("5"));
        transaction.setAmount(new BigDecimal("70"));
        ItemDTO item = new ItemDTO();
        item.setCode("I1");
        item.setName("Vật tư 1");
        item.setUnit("KG");
        ShiftHandoverReportRowRequest row = ReflectionTestUtils.invokeMethod(service, "buildReportRow",
                transaction, Map.of(), Map.of("I1", item), Map.of("KG", "Kilogram"),
                Map.of("S1", "Nhà máy 1"), Map.of(), Map.of("W1", "Kho 1"));
        assertThat(row).isNotNull();
        assertThat(row.getWarehouse()).isEqualTo("Kho 1");
        assertThat(row.getZone()).isNull();
        assertThat(row.getQuantity()).isEqualByComparingTo("5");
        assertThat(row.getAmount()).isEqualByComparingTo("70");
    }

    @Test
    void legacyShiftMapsIdsThroughOneMdBatchAndKeepsExactMoneyAndWarehouseRows() {
        InvHeaderRepo repository = mock(InvHeaderRepo.class);
        MdInventoryCatalog catalog = catalog();
        when(repository.findReportItemIds(any())).thenReturn(Set.of(1L));
        BigDecimal amount = new BigDecimal("9007199254740993.123456789012345");
        Object[] raw = {1L, "DOC-1", "NUMBER-1", Timestamp.from(Instant.parse("2026-11-01T01:00:00Z")), "LOT-1",
                10L, 20L, null, "Description", "system", new BigDecimal("2.123456789012"), BigDecimal.ZERO, amount,
                "Nhập hàng", false, null, null};
        when(repository.Inbound(eq(100L))).thenReturn(List.<Object[]>of(raw));
        UnitSharedService units = mock(UnitSharedService.class);
        UnitInfo unit = mock(UnitInfo.class);
        when(unit.getCode()).thenReturn("KG");
        when(unit.getName()).thenReturn("Kilogram");
        when(units.getAllUnitInfoByCompany(100L, "all", 1)).thenReturn(List.of(unit));
        ConfigService config = mock(ConfigService.class);
        when(config.getScale(100L)).thenReturn(15);
        when(config.getExScale(100L)).thenReturn(12);
        ShiftHandoverReportService service = new ShiftHandoverReportService(repository, catalog, units, null, config);

        List<ShiftHandoverReportResponse> result = service.generateReport(100L, new InventoryReportFilter(), "tester");

        assertThat(result).singleElement().satisfies(row -> {
            assertThat(row.getItemCode()).isEqualTo("MD-ITEM");
            assertThat(row.getItemName()).isEqualTo("Hàng MD");
            assertThat(row.getSiteName()).isEqualTo("Nhà máy MD");
            assertThat(row.getWarehouse()).isEqualTo("Kho MD");
            assertThat(row.getTotalAmount()).isEqualByComparingTo(amount);
            assertThat(row.getTotalQuantity()).isEqualByComparingTo("2.123456789012");
        });
        verify(catalog).itemsByIds(any(), eq(Set.of(1L)));
        verify(catalog).references(any(), any(), eq(true));
        verify(catalog).locationNames(any());
        verify(catalog).averageCostItemIds(any());
        verify(catalog).otherCostItemIds(any());
        verifyNoMoreInteractions(catalog);
    }

    @Test
    void legacyInventoryReusesTheSameMdConfigurationForEightSourceQueriesAndDoesNotMutateFilter() {
        InvHeaderRepo repository = mock(InvHeaderRepo.class);
        MdInventoryCatalog catalog = catalog();
        when(repository.findReportItemIds(any())).thenReturn(Set.of(1L));
        Object[] raw = {1L, "DOC-1", "NUMBER-1", Timestamp.from(Instant.parse("2026-11-01T01:00:00Z")), 21L,
                10L, 20L, new BigDecimal("2.123456789012"), BigDecimal.ZERO, new BigDecimal("123.123456789012345"),
                "Nhập hàng", false, "REF", "AUDIT"};
        when(repository.loadInboundKByFilter(any())).thenReturn(List.<Object[]>of(raw));
        InvHeaderResponse transfer = mock(InvHeaderResponse.class);
        when(transfer.getItemId()).thenReturn(1L);
        when(transfer.getTransactionCode()).thenReturn("TRANSFER-2");
        when(transfer.getSiteId()).thenReturn(10L);
        when(transfer.getWarehouseId()).thenReturn(20L);
        when(transfer.getQuantity()).thenReturn(BigDecimal.TEN);
        when(transfer.getTotalAmount()).thenReturn(new BigDecimal("400.123456789012345"));
        when(repository.loadTransferByFilter(any())).thenReturn(List.of(transfer));
        InventoryReportService service = new InventoryReportService(catalog, repository, null, null, null, null);
        InvHeaderFilter filter = InvHeaderFilter.builder().companyId(100L).itemNameList(List.of("Hàng MD"))
                .itemIdList(List.of(1L)).siteIdList(List.of(10L)).build();

        List<TransactionRequest> result = service.loadAllTransactionsByFilter(filter);

        assertThat(result).hasSize(2).anySatisfy(row -> {
            assertThat(row.getTransactionCode()).isEqualTo("DOC-1");
            assertThat(row.getQuantity()).isEqualByComparingTo("2.123456789012");
            assertThat(row.getAmount()).isEqualByComparingTo("123.123456789012345");
        });
        assertThat(filter.getItemNameList()).containsExactly("Hàng MD");
        verify(repository).loadInboundKByFilter(eq(filter));
        verify(repository).loadOutboundAlertKByFilter(eq(filter), eq(Set.of(1L)));
        verify(repository).loadOtherOutboundKByFilter(eq(filter), eq(Set.of(0L)));
        verify(repository).loadAdjustmentByFilter(eq(filter));
        verify(repository).loadStockTakeAdjustmentByFilter(eq(filter));
        verify(repository).loadTransferByFilter(eq(filter));
        verify(repository).loadLotSplitByFilter(eq(filter));
        verify(repository).loadTransferMergeByFilter(eq(filter));
        verify(catalog).itemsByIds(any(), eq(Set.of(1L)));
        verify(catalog).averageCostItemIds(any());
        verify(catalog).otherCostItemIds(any());
        verifyNoMoreInteractions(catalog);
    }

    @Test
    void missingItemConfigurationFailsBeforeLegacyMovementQueries() {
        InvHeaderRepo repository = mock(InvHeaderRepo.class);
        when(repository.findReportItemIds(any())).thenReturn(Set.of(99L));
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        InventoryReportService service = new InventoryReportService(catalog, repository, null, null, null, null);
        assertThatThrownBy(() -> service.loadAllTransactionsByFilter(InvHeaderFilter.builder().companyId(100L).build()))
                .isInstanceOf(BusinessException.class);
        verify(repository, never()).loadInboundKByFilter(any());
    }

    private MdInventoryCatalog catalog() {
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        when(catalog.itemsByIds(any(), any())).thenReturn(Map.of(1L,
                ItemDTO.builder().id(1L).code("MD-ITEM").name("Hàng MD").pricingMethod("MOVING_AVERAGE").unit("KG").build()));
        when(catalog.averageCostItemIds(any())).thenCallRealMethod();
        when(catalog.otherCostItemIds(any())).thenCallRealMethod();
        when(catalog.locationNames(any())).thenCallRealMethod();
        when(catalog.references(any(), any(), eq(true))).thenReturn(new MdInventoryCatalog.CatalogReferences(
                Map.of(), Map.of(10L, SiteDTO.builder().id(10L).code("MD-SITE").name("Nhà máy MD").build()),
                Map.of(20L, WarehouseDTO.builder().id(20L).code("MD-WH").name("Kho MD").build()), Map.of()));
        return catalog;
    }

    @Test
    void allSixteenLegacySqlQueriesUseOnlyPersistedIdsAndBoundPricingIdSets() throws Exception {
        List<String> names = List.of("Inbound", "loadOutboundAverage", "loadOutboundOther", "Adjustment", "StockTakeAdjustment",
                "Transfer", "LotSplit", "TransferMerge", "loadInboundKByFilter", "loadOutboundAlertKByFilter", "loadOtherOutboundKByFilter",
                "loadAdjustmentByFilter", "loadStockTakeAdjustmentByFilter", "loadTransferByFilter", "loadLotSplitByFilter", "loadTransferMergeByFilter");
        for (String name : names) {
            Class<?> firstParameter = name.endsWith("ByFilter") ? InvHeaderFilter.class : Long.class;
            boolean pricingFilter = Set.of("loadOutboundAverage", "loadOutboundOther", "loadOutboundAlertKByFilter",
                    "loadOtherOutboundKByFilter").contains(name);
            String sql = (pricingFilter ? InvHeaderRepo.class.getMethod(name, firstParameter, Set.class)
                    : InvHeaderRepo.class.getMethod(name, firstParameter)).getAnnotation(Query.class).value()
                    .replaceAll("/\\*[\\s\\S]*?\\*/", "");
            assertThat(sql).as(name)
                    .containsPattern("(?:it|lt|lh)\\.item_id")
                    .doesNotContain("jsonb_to_recordset", "md_items", ":catalog")
                    .doesNotContainPattern("scm_inv_service\\.(item|site|warehouse|warehouse_location)\\b")
                    .doesNotContain("it.item_id = it.item_id", "lt.item_id = lt.item_id", "lh.item_id = lh.item_id")
                    .contains("ih.status = 1");
            String bindable = sql.replaceAll(":#\\{[^}]+}", ":filter");
            NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(bindable),
                    new MapSqlParameterSource().addValue("averageItemIds", Set.of(1L))
                            .addValue("otherItemIds", Set.of(2L)).addValue("filter", 100L).addValue("companyId", 100L),
                    null);
        }
        String outbound = InvHeaderRepo.class.getMethod("loadOutboundAlertKByFilter", InvHeaderFilter.class, Set.class)
                .getAnnotation(Query.class).value().replaceAll("/\\*[\\s\\S]*?\\*/", "");
        assertThat(outbound).contains("COALESCE(lt.unit_cost, lh.average_cost)", "it.site_id IN (:#{#filter.siteIdList})",
                "it.warehouse_id IN (:#{#filter.warehouseIdList})", "it.item_id IN (:averageItemIds)");
        String adjustment = InvHeaderRepo.class.getMethod("loadStockTakeAdjustmentByFilter", InvHeaderFilter.class)
                .getAnnotation(Query.class).value();
        assertThat(adjustment).contains("THEN -lt.quantity", "-(lt.quantity * lt.unit_cost)");
        String transfer = InvHeaderRepo.class.getMethod("loadTransferByFilter", InvHeaderFilter.class)
                .getAnnotation(Query.class).value();
        assertThat(transfer).contains("lt.inv_header_id = ih.id", "lt.company_id = ih.company_id", "lt.status <> 0",
                "(it.id IS NULL OR it.status <> 0)", "'Điều chuyển từ'", "'Điều chuyển đến'");
    }
}
