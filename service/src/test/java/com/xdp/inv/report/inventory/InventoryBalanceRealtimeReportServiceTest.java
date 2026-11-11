package com.xdp.inv.report.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportResponse;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;
import com.xdp.inv.report.inventory.dto.InventoryBalanceScope;
import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import com.xdp.inv.report.inventory.service.InventoryBalanceRealtimeReportService;
import com.xdp.inv.report.inventory.service.InventoryBalanceUnitEnricher;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class InventoryBalanceRealtimeReportServiceTest {

    @Test
    void missingCheckpointUsesZeroOpeningAndStillReturnsMovements() {
        InventoryBalanceReportCustomRepo reportRepo = mock(InventoryBalanceReportCustomRepo.class);
        InventoryBalanceUnitEnricher unitEnricher = mock(InventoryBalanceUnitEnricher.class);

        InventoryBalanceReportRow dimensions = new InventoryBalanceReportRow(
                10L, "S1", "Site", 20L, "W1", "Warehouse", null,
                null, null, null, null, 30L, "I1", "Item", null, null, null,
                null, null, null, "MOVING_AVERAGE", "EA", null,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO);
        var raw = new InventoryBalanceReportCustomRepo.ReportDataRow(
                LocalDate.of(2026, 8, 1), dimensions, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("5"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("50"), BigDecimal.ZERO, null, null, false);
        when(reportRepo.searchReportDataset(anyLong(), any(), any(), any(), any(), anyString()))
                .thenReturn(new InventoryBalanceReportCustomRepo.ReportDataset(List.of(raw), null, null));
        when(unitEnricher.enrich(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

        InventoryBalanceRealtimeReportService service = new InventoryBalanceRealtimeReportService(
                reportRepo, unitEnricher, scalePolicy(), catalog(), new ObjectMapper());
        var response = service.search(com.xdp.lib.dto.RequestContext.of(1L, "tester"), LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 1),
                Instant.parse("2026-08-15T00:00:00Z"), new InventoryBalanceReportRequest());

        assertThat(response.content()).singleElement().satisfies(row -> {
            assertThat(row.openingQty()).isZero();
            assertThat(row.openingAmount()).isZero();
            assertThat(row.importQty()).isEqualByComparingTo("5");
            assertThat(row.importAmount()).isEqualByComparingTo("50");
            assertThat(row.closingQty()).isEqualByComparingTo("5");
            assertThat(row.closingAmount()).isEqualByComparingTo("50");
        });
        verify(reportRepo, times(1)).searchReportDataset(anyLong(), any(), any(), any(), any(), anyString());
    }

    @Test
    void roundsRowsAndTotalsWithCompanyReportScale() {
        InventoryBalanceReportCustomRepo reportRepo = mock(InventoryBalanceReportCustomRepo.class);
        InventoryBalanceUnitEnricher unitEnricher = mock(InventoryBalanceUnitEnricher.class);
        InventoryBalanceReportRow dimensions = new InventoryBalanceReportRow(
                10L, "S1", "Site", 20L, "W1", "Warehouse", null,
                null, null, null, null, 30L, "I1", "Item", null, null, null,
                null, null, null, "MOVING_AVERAGE", "EA", null,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO);
        var raw = new InventoryBalanceReportCustomRepo.ReportDataRow(
                LocalDate.of(2026, 8, 1), dimensions, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("1.23456"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("12.6"), BigDecimal.ZERO, null, null, false);
        when(reportRepo.searchReportDataset(anyLong(), any(), any(), any(), any(), anyString()))
                .thenReturn(new InventoryBalanceReportCustomRepo.ReportDataset(List.of(raw), null, null));
        when(unitEnricher.enrich(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        ReportScalePolicy policy = mock(ReportScalePolicy.class);
        when(policy.resolve(any())).thenReturn(new ReportScalePolicy.Scale(0, 3));
        InventoryBalanceRealtimeReportService service = new InventoryBalanceRealtimeReportService(
                reportRepo, unitEnricher, policy, catalog(), new ObjectMapper());

        var response = service.search(com.xdp.lib.dto.RequestContext.of(1L, "tester"), LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 1),
                Instant.parse("2026-08-15T00:00:00Z"), new InventoryBalanceReportRequest());

        assertThat(response.content()).singleElement().satisfies(row -> {
            assertThat(row.importQty()).isEqualByComparingTo("1.235");
            assertThat(row.importAmount()).isEqualByComparingTo("13");
            assertThat(row.closingAverageCost()).isEqualByComparingTo("10");
        });
        assertThat(response.total().importQty()).isEqualByComparingTo("1.235");
        assertThat(response.total().importAmount()).isEqualByComparingTo("13");
    }

    private ReportScalePolicy scalePolicy() {
        ReportScalePolicy policy = mock(ReportScalePolicy.class);
        when(policy.resolve(any())).thenReturn(new ReportScalePolicy.Scale(0, 3));
        return policy;
    }

    @Test
    void valuesEachMonthBeforeMdFilteringAndPagingWithOneBatchPerDimension() throws Exception {
        InventoryBalanceReportCustomRepo repository = mock(InventoryBalanceReportCustomRepo.class);
        InventoryBalanceUnitEnricher units = mock(InventoryBalanceUnitEnricher.class);
        when(units.enrich(any(), any())).thenAnswer(call -> call.getArgument(1));
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        CategorySharedService categories = mock(CategorySharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(categories, items, sites, warehouses, locations);
        when(repository.findItemIds(anyLong(), any(), any(), any(), any())).thenReturn(Set.of(30L, 31L));
        when(items.findMapByIds(1L, "tester", Set.of(30L, 31L))).thenReturn(Map.of(
                30L, ItemDTO.builder().id(30L).code("MD-30").name("Hàng MD").stock(true)
                        .goodsTypeId(40L).goodsGroupId(41L).pricingMethod("MOVING_AVERAGE")
                        .standardCost(new BigDecimal("123.123456789012345")).unit("EA").build(),
                31L, ItemDTO.builder().id(31L).code("MD-31").name("Hàng khác").stock(false).build()));
        when(sites.findMapByIds(1L, "tester", Set.of(10L)))
                .thenReturn(Map.of(10L, SiteDTO.builder().id(10L).code("S-MD").name("Nhà máy MD").build()));
        when(warehouses.findMapByIds(1L, "tester", Set.of(20L)))
                .thenReturn(Map.of(20L, WarehouseDTO.builder().id(20L).code("WH-MD").name("Kho MD").type("NORMAL").build()));
        when(locations.findMapByIds(1L, "tester", Set.of(21L, 22L)))
                .thenReturn(Map.of(21L, WarehouseLocationDTO.builder().id(21L).code("L1").name("A").build(),
                        22L, WarehouseLocationDTO.builder().id(22L).code("L2").name("B").build()));
        when(categories.findMapByIds(1L, "tester", Set.of(40L, 41L)))
                .thenReturn(Map.of(40L, CategoryDetailsDTO.builder().id(40L).type("goods-type").code("TYPE-MD").build(),
                        41L, CategoryDetailsDTO.builder().id(41L).type("goods-group").code("GROUP-MD").build()));
        LocalDate august = LocalDate.of(2026, 8, 1);
        Instant closedAt = Instant.parse("2026-08-01T00:00:00Z");
        InventoryBalanceReportRow first = new InventoryBalanceReportRow(10L, 20L, "location", 21L, 30L, "EA");
        InventoryBalanceReportRow second = new InventoryBalanceReportRow(10L, 20L, "location", 22L, 30L, "EA");
        InventoryBalanceReportRow nonStock = new InventoryBalanceReportRow(10L, 20L, "location", 22L, 31L, "EA");
        when(repository.searchReportDataset(eq(1L), eq(august), eq(august.plusMonths(1)), any(), any(), anyString()))
                .thenAnswer(call -> {
                    assertThat(new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                            .readTree((String) call.getArgument(5)).findValues("standard_cost"))
                            .anySatisfy(value -> assertThat(value.decimalValue()).isEqualByComparingTo("123.123456789012345"));
                    return new InventoryBalanceReportCustomRepo.ReportDataset(List.of(
                            movement(august, first, "10", "100", "10", "200", "5", "0", "0"),
                            movement(august.plusMonths(1), first, "10", "100", "5", "100", "4", "2", "40"),
                            movement(august, second, "1", "10", "0", "0", "0", "0", "0"),
                            movement(august, nonStock, "99", "990", "0", "0", "0", "0", "0")), closedAt, closedAt);
                });
        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();
        request.setScope(InventoryBalanceScope.LOCATION);
        request.setStockOnly(true);
        request.setSiteCodes(List.of("s-md"));
        request.setWarehouseTypes(List.of("normal"));
        request.setGoodsTypeCodes(List.of("type-md"));
        request.setGoodsGroupCodes(List.of("group-md"));
        request.setKeyword("Hàng MD");
        request.setSize(1);
        request.setPage(1);
        InventoryBalanceRealtimeReportService service = new InventoryBalanceRealtimeReportService(
                repository, units, scalePolicy(), catalog, new ObjectMapper());

        InventoryBalanceReportResponse response = service.search(RequestContext.of(1L, "tester"),
                august, august.plusMonths(1), Instant.parse("2026-10-01T00:00:00Z"), request);

        assertThat(response.content()).singleElement().satisfies(row -> {
            assertThat(row.locationCode()).isEqualTo("L2");
            assertThat(row.itemCode()).isEqualTo("MD-30");
        });
        assertThat(response.totalElements()).isEqualTo(2);
        assertThat(response.total().closingQty()).isEqualByComparingTo("15");
        assertThat(response.total().exportAmount()).isEqualByComparingTo("180");
        assertThat(response.total().closingAmount()).isEqualByComparingTo("230");
        assertThat(response.dataClosedAt()).isEqualTo(closedAt);
        verify(items).findMapByIds(1L, "tester", Set.of(30L, 31L));
        verify(sites).findMapByIds(1L, "tester", Set.of(10L));
        verify(warehouses).findMapByIds(1L, "tester", Set.of(20L));
        verify(locations).findMapByIds(1L, "tester", Set.of(21L, 22L));
        verify(categories).findMapByIds(1L, "tester", Set.of(40L, 41L));
        verifyNoMoreInteractions(items, sites, warehouses, locations, categories);
    }

    @Test
    void missingMdConfigurationFailsBeforeRunningValuation() {
        InventoryBalanceReportCustomRepo repository = mock(InventoryBalanceReportCustomRepo.class);
        when(repository.findItemIds(anyLong(), any(), any(), any(), any())).thenReturn(Set.of(999L));
        InventoryBalanceUnitEnricher units = mock(InventoryBalanceUnitEnricher.class);
        InventoryBalanceRealtimeReportService service = new InventoryBalanceRealtimeReportService(
                repository, units, scalePolicy(), catalog(), new ObjectMapper());

        assertThatThrownBy(() -> service.search(RequestContext.of(1L, "tester"), LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 8, 1), Instant.parse("2026-09-01T00:00:00Z"), new InventoryBalanceReportRequest()))
                .isInstanceOf(BusinessException.class);
        verify(repository, never()).searchReportDataset(anyLong(), any(), any(), any(), any(), anyString());
        verifyNoInteractions(units);
    }

    private InventoryBalanceReportCustomRepo.ReportDataRow movement(LocalDate month, InventoryBalanceReportRow row,
            String openingQty, String openingAmount, String importQty, String importAmount,
            String wacQty, String fixedQty, String fixedAmount) {
        return new InventoryBalanceReportCustomRepo.ReportDataRow(month, row, new BigDecimal(openingQty),
                new BigDecimal(openingAmount), new BigDecimal(importQty), new BigDecimal(wacQty),
                new BigDecimal(fixedQty), new BigDecimal(importAmount), new BigDecimal(fixedAmount), null, null, true);
    }

    private MdInventoryCatalog catalog() {
        ItemSharedService items = mock(ItemSharedService.class);
        when(items.findMapByIds(anyLong(), anyString(), any())).thenReturn(Map.of(30L,
                ItemDTO.builder().id(30L).code("I1").name("Item").stock(true).pricingMethod("MOVING_AVERAGE").build()));
        return new MdInventoryCatalog(mock(CategorySharedService.class), items, mock(SiteSharedService.class),
                mock(WarehouseSharedService.class), mock(WarehouseLocationSharedService.class));
    }

}
