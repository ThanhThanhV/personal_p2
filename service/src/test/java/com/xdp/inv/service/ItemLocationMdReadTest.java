package com.xdp.inv.service;

import com.xdp.inv.dto.response.ItemLocationViewDTO;
import com.xdp.inv.dto.search.ItemLocationSearch;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.ItemLocationHistoryRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.lib.dto.RequestContext;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ItemLocationMdReadTest {

    @Test
    void resolvesSkuAndLocationPathBeforeSqlPagingAndReusesMdReferencesForThePage() {
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items,
                sites, warehouses, locations);
        ItemLocationRepo stock = mock(ItemLocationRepo.class);
        ItemLocationService service = new ItemLocationService(catalog, stock, mock(ItemLocationHistoryRepo.class));
        RequestContext context = RequestContext.of(137L, "tester");
        when(stock.findCatalogDimensions(eq(137L), anySet(), anySet(), anySet(), anySet(), anySet(), anySet()))
                .thenReturn(List.<Object[]>of(new Object[]{40L, 10L, 20L, 30L}));
        when(items.findMapByIds(137L, "tester", Set.of(40L))).thenReturn(Map.of(40L,
                ItemDTO.builder().id(40L).code("ITEM").sku("SKU-ABC").name("MD item").build()));
        when(sites.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L,
                SiteDTO.builder().id(10L).code("SITE").name("MD site").build()));
        when(warehouses.findMapByIds(137L, "tester", Set.of(20L))).thenReturn(Map.of(20L,
                WarehouseDTO.builder().id(20L).code("WH").name("MD warehouse").build()));
        when(locations.findMapByIds(137L, "tester", Set.of(30L))).thenReturn(Map.of(30L,
                WarehouseLocationDTO.builder().id(30L).code("BIN").name("MD bin").type("BIN")
                        .pathCode("WH/ZONE/BIN").build()));
        PageRequest pageable = PageRequest.of(2, 1);
        ItemLocationViewDTO raw = ItemLocationViewDTO.builder().id(99L).itemId(40L).siteId(10L)
                .warehouseId(20L).locationId(30L).available(BigDecimal.TEN).unit("BOX").build();
        when(stock.searchView(eq(137L), eq("sku-abc"), anySet(), anySet(), anySet(), anySet(),
                anySet(), anySet(), anySet(), anySet(), anySet(), anySet(), anySet(), anySet(),
                anySet(), anySet(), anySet(), eq(true), eq(false), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(raw), pageable, 7));

        Page<ItemLocationViewDTO> page = service.search(context, ItemLocationSearch.builder()
                .keyword("sku-abc").locationCodes(Set.of("WH/ZONE/BIN")).locationTypes(Set.of("BIN")).build(), pageable);

        assertThat(page.getTotalElements()).isEqualTo(7);
        assertThat(page.getNumber()).isEqualTo(2);
        assertThat(page.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getItemSku()).isEqualTo("SKU-ABC");
            assertThat(row.getItemName()).isEqualTo("MD item");
            assertThat(row.getLocationPathCode()).isEqualTo("WH/ZONE/BIN");
            assertThat(row.getAvailable()).isEqualByComparingTo("10");
            assertThat(row.getUnit()).isEqualTo("BOX");
        });
        verify(stock).searchView(137L, "sku-abc", Set.of(40L), Set.of(-2L), Set.of(-2L), Set.of(-2L),
                Set.of(-1L), Set.of(-1L), Set.of(-1L), Set.of(30L), Set.of(-1L), Set.of(-1L),
                Set.of("#"), Set.of("BIN"), Set.of(30L), Set.of("#"), Set.of(-1), true, false, pageable);
        verify(items).findMapByIds(137L, "tester", Set.of(40L));
        verify(sites).findMapByIds(137L, "tester", Set.of(10L));
        verify(warehouses).findMapByIds(137L, "tester", Set.of(20L));
        verify(locations).findMapByIds(137L, "tester", Set.of(30L));
        verifyNoMoreInteractions(items, sites, warehouses, locations);
    }
}
