package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.dto.search.ItemWarehouseSearch;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ItemWarehouseMdReadTest {

    @Test
    void stockUnitsReuseResolvedItemMetadataAndLoadExchangesOnceAfterAggregatingLocations() {
        ItemWarehouseRepo repository = mock(ItemWarehouseRepo.class);
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items, sites, warehouses, locations);
        ItemWarehouseService service = new ItemWarehouseService(repository, catalog);
        RequestContext context = RequestContext.of(137L, "tester");
        SpelAwareProxyProjectionFactory projections = new SpelAwareProxyProjectionFactory();
        ItemWarehouseRepo.RawStockView first = projections.createProjection(ItemWarehouseRepo.RawStockView.class,
                Map.of("id", 1L, "itemId", 10L, "siteId", 20L, "warehouseId", 30L, "locationId", 40L,
                        "unit", "EA", "available", new BigDecimal("7.123456"), "allocated", BigDecimal.ONE,
                        "onHand", new BigDecimal("8.123456")));
        ItemWarehouseRepo.RawStockView second = projections.createProjection(ItemWarehouseRepo.RawStockView.class,
                Map.of("id", 2L, "itemId", 10L, "siteId", 20L, "warehouseId", 30L, "locationId", 41L,
                        "unit", "EA", "available", new BigDecimal("2.876544"), "allocated", BigDecimal.ONE,
                        "onHand", new BigDecimal("3.876544")));
        when(repository.streamRawStock(eq(137L), anySet(), anySet(), anySet(), anySet(), anySet(), anySet(), anyInt()))
                .thenAnswer(call -> Stream.of(first, second));
        when(items.findMapByCodes(137L, "tester", Set.of("MD-ITEM"))).thenReturn(Map.of("MD-ITEM",
                ItemDTO.builder().id(10L).code("MD-ITEM").name("Hàng MD").unit("EA").build()));
        when(items.findExchangeMapByItemIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L, List.of(
                ItemExchangeDTO.builder().id(100L).itemId(10L).fromUnit("BOX").toUnit("EA")
                        .rate(new BigDecimal("5")).status(1).build(),
                ItemExchangeDTO.builder().id(101L).itemId(10L).fromUnit("EA").toUnit("BOX")
                        .rate(new BigDecimal("0.2")).status(1).build())));
        when(sites.findMapByIds(137L, "tester", Set.of(20L)))
                .thenReturn(Map.of(20L, SiteDTO.builder().id(20L).code("MD-SITE").build()));
        when(warehouses.findMapByIds(137L, "tester", Set.of(30L)))
                .thenReturn(Map.of(30L, WarehouseDTO.builder().id(30L).code("MD-WH").build()));
        ItemWarehouseSearch search = new ItemWarehouseSearch();
        search.setItemCodes(Set.of("MD-ITEM"));

        List<ItemWarehouseDTO> result = service.getWarehouseAndStockUnits(context, search);

        assertThat(result).singleElement().satisfies(row -> {
            assertThat(row.getItemCode()).isEqualTo("MD-ITEM");
            assertThat(row.getItemName()).isEqualTo("Hàng MD");
            assertThat(row.getLocationId()).isNull();
            assertThat(row.getAvailable()).isEqualByComparingTo("10");
            assertThat(row.getOnHand()).isEqualByComparingTo("12");
            assertThat(row.getAllocated()).isEqualByComparingTo("2");
            assertThat(row.getStockUnits()).anySatisfy(unit -> {
                assertThat(unit.get("unit")).isEqualTo("BOX");
                assertThat((BigDecimal) unit.get("available")).isEqualByComparingTo("2");
                assertThat((BigDecimal) unit.get("rate")).isEqualByComparingTo("5");
            });
        });
        verify(items).findMapByCodes(137L, "tester", Set.of("MD-ITEM"));
        verify(items).findExchangeMapByItemIds(137L, "tester", Set.of(10L));
        verifyNoMoreInteractions(items);
        verifyNoInteractions(locations);
    }

    @Test
    void existingStockDtoAndLegacyProjectionKeepBalancesAuditAndJsonContract() throws Exception {
        ItemWarehouseRepo repository = mock(ItemWarehouseRepo.class);
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items, sites, warehouses, locations);
        ItemWarehouseService service = new ItemWarehouseService(repository, catalog);
        RequestContext context = RequestContext.of(137L, "tester");
        Instant created = Instant.parse("2026-10-01T00:00:00Z");
        ItemWarehouseRepo.RawStockView raw = new SpelAwareProxyProjectionFactory().createProjection(
                ItemWarehouseRepo.RawStockView.class, Map.ofEntries(
                        Map.entry("id", 1L), Map.entry("itemId", 10L), Map.entry("siteId", 20L),
                        Map.entry("warehouseId", 30L), Map.entry("locationId", 40L), Map.entry("unit", "BOX"),
                        Map.entry("available", new BigDecimal("7.123456789012")),
                        Map.entry("onHand", new BigDecimal("9.123456789012")), Map.entry("allocated", new BigDecimal("2")),
                        Map.entry("unitCost", new BigDecimal("12.123456789012")), Map.entry("companyId", 137L),
                        Map.entry("createBy", "creator"), Map.entry("createDate", created), Map.entry("version", 4L),
                        Map.entry("status", 1)));
        AtomicBoolean closed = new AtomicBoolean();
        when(repository.streamRawStock(eq(137L), anySet(), anySet(), anySet(), anySet(), anySet(), anySet(), anyInt()))
                .thenAnswer(call -> Stream.of(raw).onClose(() -> closed.set(true)));
        when(items.findMapByIds(137L, "tester", Set.of(10L))).thenAnswer(call -> {
            assertThat(closed).isTrue();
            return Map.of(10L, ItemDTO.builder().id(10L).code("MD-ITEM").name("MD item")
                    .unit("EA").goodsGroupId(50L).goodsTypeId(60L).pricingMethod("FIFO").build());
        });
        when(sites.findMapByIds(137L, "tester", Set.of(20L))).thenReturn(Map.of(20L,
                SiteDTO.builder().id(20L).code("MD-SITE").build()));
        when(warehouses.findMapByIds(137L, "tester", Set.of(30L))).thenReturn(Map.of(30L,
                WarehouseDTO.builder().id(30L).code("MD-WH").build()));
        when(locations.findMapByIds(137L, "tester", Set.of(40L))).thenReturn(Map.of(40L,
                WarehouseLocationDTO.builder().id(40L).code("MD-LOC").build()));

        List<ItemWarehouseDTO> stock = service.listAll(context);

        ItemWarehouseDTO dto = stock.getFirst();
        assertThat(dto.getItemCode()).isEqualTo("MD-ITEM");
        assertThat(dto.getItemName()).isEqualTo("MD item");
        assertThat(dto.getUnit()).isEqualTo("BOX");
        assertThat(dto.getAvailable()).isEqualByComparingTo("7.123456789012");
        assertThat(dto.getUnitCost()).isEqualByComparingTo("12.123456789012");
        assertThat(dto.getGoodsGroupId()).isEqualTo(50L);
        assertThat(dto.getCreateDate()).isEqualTo(created);
        assertThat(dto.getCreateBy()).isEqualTo("creator");
        assertThat(dto.getVersion()).isEqualTo(4L);
        verify(items).findMapByIds(137L, "tester", Set.of(10L));

        Page<ItemWarehouseResponse> page = service.search(context, new ItemWarehouseSearch(), PageRequest.of(0, 10));

        ItemWarehouseResponse response = page.getContent().getFirst();
        assertThat(response.getItemCode()).isEqualTo("MD-ITEM");
        assertThat(response.getSiteCode()).isEqualTo("MD-SITE");
        assertThat(response.getWarehouseCode()).isEqualTo("MD-WH");
        assertThat(response.getLocationCode()).isEqualTo("MD-LOC");
        assertThat(response.getStockUnits()).isNull();
        Map<String, Object> json = new ObjectMapper().convertValue(response, Map.class);
        assertThat(json).containsEntry("unit", "BOX").containsEntry("itemName", "MD item")
                .doesNotContainKeys("goodsGroupId", "goodsTypeId", "companyId", "version", "createDate");
    }
}
