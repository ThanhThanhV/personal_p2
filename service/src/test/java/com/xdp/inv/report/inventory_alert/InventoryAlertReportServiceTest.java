package com.xdp.inv.report.inventory_alert;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportResponse;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRow;
import com.xdp.inv.report.inventory_alert.repository.InventoryAlertReportRepository;
import com.xdp.inv.report.inventory_alert.service.InventoryAlertReportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class InventoryAlertReportServiceTest {

    @Test
    void alertUsesOneItemAndExchangeBatchAndMdFiltersBeforeDatabasePage() throws Exception {
        InventoryAlertReportRepository repository = mock(InventoryAlertReportRepository.class);
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        CategorySharedService categories = mock(CategorySharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(categories, items, sites, warehouses,
                mock(WarehouseLocationSharedService.class));
        InventoryAlertReportService service = new InventoryAlertReportService(repository, scalePolicy(), catalog, new ObjectMapper());
        InventoryAlertReportRequest request = request(LocalDate.of(2026, 8, 21));
        request.setSiteCodes(List.of("s2"));
        request.setWarehouseCodes(List.of("wh3"));
        request.setGoodsGroupCodes(List.of("group-30"));
        LocalDate checkpoint = LocalDate.of(2026, 7, 1);
        when(repository.latestClosedCheckpoint(10L, LocalDate.of(2026, 8, 1), false)).thenReturn(checkpoint);
        when(repository.findDimensions(eq(10L), eq(checkpoint), any(), any(), eq(request)))
                .thenReturn(List.<Object[]>of(new Object[]{1L, 2L, 3L, null}));
        when(items.findMapByIds(10L, "tester", Set.of(1L))).thenReturn(Map.of(1L,
                ItemDTO.builder().id(1L).code("MD-ITEM").name("Hàng MD").unit("EA").status(1)
                        .goodsGroupId(30L).pricingMethod("MOVING_AVERAGE").minOnHand(10).maxOnHand(50)
                        .lastCost(new BigDecimal("1.123456789012")).build()));
        when(items.findExchangeMapByItemIds(10L, "tester", Set.of(1L))).thenReturn(Map.of(1L, List.of(
                ItemExchangeDTO.builder().id(100L).itemId(1L).fromUnit("BOX").toUnit("EA")
                        .rate(new BigDecimal("12.123456789012")).status(1).build())));
        when(sites.findMapByIds(10L, "tester", Set.of(2L)))
                .thenReturn(Map.of(2L, SiteDTO.builder().id(2L).code("S2").build()));
        when(warehouses.findMapByIds(10L, "tester", Set.of(3L)))
                .thenReturn(Map.of(3L, WarehouseDTO.builder().id(3L).code("WH3").siteId(2L).build()));
        when(categories.findMapByIds(10L, "tester", Set.of(30L)))
                .thenReturn(Map.of(30L, CategoryDetailsDTO.builder().id(30L).type("goods-group").code("GROUP-30").build()));
        when(repository.search(eq(10L), eq(checkpoint), any(), any(), eq(request), eq(1), eq(20), anyString(), anyString()))
                .thenAnswer(call -> {
                    ObjectMapper mapper = new ObjectMapper();
                    JsonNode item = mapper.readTree((String) call.getArgument(7)).get(0);
                    assertThat(item.path("min_on_hand").intValue()).isEqualTo(10);
                    assertThat(item.path("max_on_hand").intValue()).isEqualTo(50);
                    assertThat(item.path("last_cost").decimalValue()).isEqualByComparingTo("1.123456789012");
                    assertThat(item.path("exchanges").get(0).path("rate").decimalValue())
                            .isEqualByComparingTo("12.123456789012");
                    assertThat(item.path("goods_group_code").asText()).isEqualTo("GROUP-30");
                    JsonNode selected = mapper.readTree((String) call.getArgument(8));
                    assertThat(selected).hasSize(1);
                    assertThat(selected.get(0).path("id").longValue()).isEqualTo(3L);
                    assertThat(selected.get(0).path("site_id").longValue()).isEqualTo(2L);
                    return new InventoryAlertReportRepository.AlertPage(List.of(new InventoryAlertReportRow(21, 1L, "EA",
                            new BigDecimal("7.123"), BigDecimal.TEN, new BigDecimal("50"), new BigDecimal("70.129"))),
                            41, new BigDecimal("7.123"), new BigDecimal("70.129"));
                });

        InventoryAlertReportResponse result = service.search(RequestContext.of(10L, "tester"), request, 1, 20);

        assertThat(result.totalElements()).isEqualTo(41);
        assertThat(result.content().getFirst().itemCode()).isEqualTo("MD-ITEM");
        assertThat(result.content().getFirst().itemName()).isEqualTo("Hàng MD");
        assertThat(result.content().getFirst().quantity()).isEqualByComparingTo("7.12");
        verify(items).findMapByIds(10L, "tester", Set.of(1L));
        verify(items).findExchangeMapByItemIds(10L, "tester", Set.of(1L));
        verifyNoMoreInteractions(items);
    }

    @Test
    void usesClosedCheckpointAndKeepsDatabasePagingMetadata() {
        InventoryAlertReportRepository repository = mock(InventoryAlertReportRepository.class);
        ReportScalePolicy scalePolicy = scalePolicy();
        InventoryAlertReportService service = service(repository, scalePolicy);
        InventoryAlertReportRequest request = request(LocalDate.of(2026, 8, 21));
        LocalDate checkpoint = LocalDate.of(2026, 7, 1);
        when(repository.latestClosedCheckpoint(10L, LocalDate.of(2026, 8, 1), false))
                .thenReturn(checkpoint);
        when(repository.search(eq(10L), eq(checkpoint), any(), any(), eq(request), eq(1), eq(20), anyString(), anyString()))
                .thenReturn(new InventoryAlertReportRepository.AlertPage(List.of(row()), 41,
                        new BigDecimal("7.123"), new BigDecimal("70.129")));

        InventoryAlertReportResponse result = service.search(RequestContext.of(10L, "tester"), request, 1, 20);

        assertThat(result.content()).singleElement().satisfies(value -> {
            assertThat(value.no()).isEqualTo(21);
            assertThat(value.quantity()).isEqualByComparingTo("7.12");
            assertThat(value.amount()).isEqualByComparingTo("70.13");
        });
        assertThat(result.totalElements()).isEqualTo(41);
        assertThat(result.totalPages()).isEqualTo(3);
        verify(repository).search(eq(10L), eq(checkpoint), any(), any(), eq(request), eq(1), eq(20), anyString(), anyString());
    }

    @Test
    void allowsCurrentMonthCheckpointOnlyForItsLastDay() {
        InventoryAlertReportRepository repository = mock(InventoryAlertReportRepository.class);
        InventoryAlertReportService service = service(repository, scalePolicy());
        InventoryAlertReportRequest request = request(LocalDate.of(2026, 8, 31));
        when(repository.latestClosedCheckpoint(10L, LocalDate.of(2026, 8, 1), true))
                .thenReturn(LocalDate.of(2026, 8, 1));
        when(repository.search(eq(10L), eq(LocalDate.of(2026, 8, 1)), any(), any(), eq(request), eq(0), eq(50), anyString(), anyString()))
                .thenReturn(new InventoryAlertReportRepository.AlertPage(List.of(), 0,
                        BigDecimal.ZERO, BigDecimal.ZERO));

        var result = service.search(RequestContext.of(10L, "tester"), request, 0, 50);

        assertThat(result.content()).isEmpty();
        verify(repository).latestClosedCheckpoint(10L, LocalDate.of(2026, 8, 1), true);
    }

    @Test
    void rejectsMissingDateOrMissingCheckpoint() {
        InventoryAlertReportRepository repository = mock(InventoryAlertReportRepository.class);
        InventoryAlertReportService service = service(repository, scalePolicy());

        assertThatThrownBy(() -> service.search(RequestContext.of(10L, "tester"),
                new InventoryAlertReportRequest(), 0, 50)).isInstanceOf(RuntimeException.class);

        InventoryAlertReportRequest request = request(LocalDate.of(2026, 8, 21));
        when(repository.latestClosedCheckpoint(10L, LocalDate.of(2026, 8, 1), false)).thenReturn(null);
        assertThatThrownBy(() -> service.search(RequestContext.of(10L, "tester"), request, 0, 50))
                .isInstanceOf(RuntimeException.class);
    }

    private InventoryAlertReportService service(InventoryAlertReportRepository repository, ReportScalePolicy policy) {
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        when(catalog.references(any(), anyCollection())).thenReturn(
                new MdInventoryCatalog.CatalogReferences(Map.of(), Map.of(), Map.of(), Map.of()));
        return new InventoryAlertReportService(repository, policy, catalog, new ObjectMapper());
    }

    private ReportScalePolicy scalePolicy() {
        ReportScalePolicy policy = mock(ReportScalePolicy.class);
        when(policy.resolve(any())).thenReturn(new ReportScalePolicy.Scale(2, 2));
        return policy;
    }

    private InventoryAlertReportRequest request(LocalDate toDate) {
        InventoryAlertReportRequest request = new InventoryAlertReportRequest();
        request.setToDate(toDate);
        return request;
    }

    private InventoryAlertReportRow row() {
        return new InventoryAlertReportRow(21, 1L, "VT01", "Vật tư 1", "KG", "KG",
                new BigDecimal("7.123"), BigDecimal.TEN, new BigDecimal("20"),
                new BigDecimal("70.129"));
    }
}
