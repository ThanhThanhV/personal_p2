package com.xdp.inv.mobile.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.record.ItemRecords;
import com.xdp.md.sdk.dto.request.ItemRequests;
import com.xdp.md.sdk.dto.request.StorageRequests;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
import com.xdp.scm_inv.sdk.dto.search.LotSearch;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CommonMobileServiceMdTest {
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
    private final LotMasterRepo lots = mock(LotMasterRepo.class);
    private final ItemWarehouseService stocks = mock(ItemWarehouseService.class);
    private final LotService lotService = mock(LotService.class);
    private final WarehouseSharedService warehouseSharedService = mock(WarehouseSharedService.class);
    private final SiteSharedService siteSharedService = mock(SiteSharedService.class);
    private final ItemSharedService itemSharedService = mock(ItemSharedService.class);
    private final CommonMobileService service = new CommonMobileService(catalog, lots, stocks, lotService,
            warehouseSharedService, siteSharedService, itemSharedService);

    @Test
    void itemSearchPreservesAllLegacyFiltersAndMdTotal() {
        ItemSearch search = new ItemSearch();
        search.setKeyword("ITEM");
        search.setStatus(1);
        search.setGoodsTypeIds(Set.of(11L));
        search.setGoodsGroupIds(Set.of(12L));
        search.setGoodsOriginIds(Set.of(13L));
        search.setGoodsPropertyIds(Set.of(14L));
        search.setPricingMethods(Set.of("FIFO"));
        search.setAccountIds(Set.of("156"));
        search.setUnits(Set.of("EA"));
        ItemDTO item = ItemDTO.builder().id(1L).code("ITEM").build();
        when(itemSharedService.searchV2(eq(137L), eq("tester"), any()))
                .thenReturn(new ItemRecords.PageRecord(List.of(item), 42, 1, 10));

        Page<ItemDTO> result = service.findSearch(context, search, PageRequest.of(1, 10));

        assertThat(result.getContent()).containsExactly(item);
        assertThat(result.getTotalElements()).isEqualTo(42);
        ArgumentCaptor<ItemRequests.SearchRequest> input = ArgumentCaptor.forClass(ItemRequests.SearchRequest.class);
        verify(itemSharedService).searchV2(eq(137L), eq("tester"), input.capture());
        assertThat(input.getValue()).isEqualTo(new ItemRequests.SearchRequest("item", 1, Set.of(11L), Set.of(12L),
                Set.of("EA"), 1, 10, Set.of(13L), Set.of(14L), Set.of("FIFO"), Set.of("156")));
        verifyNoInteractions(catalog, lots, stocks, warehouseSharedService, siteSharedService);
    }

    @Test
    void legacyWildcardMeansUnfilteredSelectorsAtMd() {
        when(itemSharedService.searchV2(eq(137L), eq("tester"), any()))
                .thenReturn(new ItemRecords.PageRecord(List.of(), 0, 0, 20));
        service.findSearch(context, new ItemSearch(), PageRequest.of(0, 20));
        ArgumentCaptor<ItemRequests.SearchRequest> input = ArgumentCaptor.forClass(ItemRequests.SearchRequest.class);
        verify(itemSharedService).searchV2(eq(137L), eq("tester"), input.capture());
        assertThat(input.getValue().keyword()).isNull();
        assertThat(input.getValue().goodsTypeIds()).isEmpty();
        assertThat(input.getValue().goodsOriginIds()).isEmpty();
        assertThat(input.getValue().accountIds()).isEmpty();
    }

    @Test
    void warehousesUseMdPermissionForTheActualRequester() {
        when(warehouseSharedService.list(eq(137L), eq("tester"), any())).thenReturn(List.of());
        List<WarehouseDTO> result = service.getWarehouseByUser(context);
        assertThat(result).isEmpty();
        ArgumentCaptor<StorageRequests.SearchRequest> input = ArgumentCaptor.forClass(StorageRequests.SearchRequest.class);
        verify(warehouseSharedService).list(eq(137L), eq("tester"), input.capture());
        assertThat(input.getValue().permission()).isTrue();
        assertThat(input.getValue().status()).isEqualTo(1);
        verifyNoInteractions(catalog, lots, stocks, siteSharedService, itemSharedService);
    }

    @Test
    void itemLotResponseUsesMdItemAndInventoryLots() {
        ItemDTO item = ItemDTO.builder().id(1L).code("ITEM").build();
        when(catalog.itemsByCodes(context, Set.of("ITEM"))).thenReturn(Map.of("ITEM", item));
        when(lotService.search(eq(context), any(LotSearch.class), any())).thenReturn(Page.empty());
        assertThat(service.getItemLot(context, "ITEM", PageRequest.of(0, 20)).getItem()).isSameAs(item);
        verify(lotService).search(eq(context), any(LotSearch.class), eq(PageRequest.of(0, 20)));
        verifyNoInteractions(lots, stocks, itemSharedService);
    }
}
