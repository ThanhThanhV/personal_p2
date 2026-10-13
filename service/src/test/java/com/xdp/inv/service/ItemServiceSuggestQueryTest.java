package com.xdp.inv.service;

import com.xdp.inv.repository.CommonSyncErrorLogRepo;
import com.xdp.inv.repository.ItemAttributeRepo;
import com.xdp.inv.repository.ItemExchangeRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemStandardCostHistoryRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.custom.ItemCustomRepo;
import com.xdp.inv.repository.custom.ItemSiteCustomRepo;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.Set;
import java.util.stream.Stream;

import static org.mockito.Mockito.*;

class ItemServiceSuggestQueryTest {

    private final ItemRepo itemRepo = mock(ItemRepo.class);
    private final EntityReferenceResolver referenceResolver = mock(EntityReferenceResolver.class);
    private final ItemService service = new ItemService(
            itemRepo,
            mock(ItemStandardCostHistoryRepo.class),
            mock(CommonSyncErrorLogRepo.class),
            mock(ItemExchangeRepo.class),
            mock(CategoryService.class),
            mock(com.xdp.inv.repository.CategoryRepo.class),
            mock(CategoryInfoService.class),
            mock(CodeGeneratorService.class),
            mock(ItemAttributeService.class),
            mock(ItemExchangeRepo.class),
            mock(ItemWarehouseRepo.class),
            mock(ItemExchangeService.class),
            mock(SupportService.class),
            referenceResolver,
            mock(UnitSharedService.class),
            mock(ItemClient.class),
            mock(ItemCustomRepo.class),
            mock(ItemSiteCustomRepo.class),
            mock(RedisLockService.class),
            mock(ItemAttributeRepo.class),
            mock(ApplicationEventPublisher.class),
            mock(ItemMutationPolicy.class)
            , mock(ItemExpiryPolicyService.class));

    private final RequestContext context = RequestContext.of(137L, "query-test");

    @BeforeEach
    void resetMocks() {
        reset(itemRepo, referenceResolver);
    }

    @Test
    void suggestAndSuggestAllNeverPassNullFiltersToNativeQuery() {
        BasicSearch search = new BasicSearch();
        search.setKeyword(null);
        search.setIds(null);
        search.setItemIds(null);
        search.setItemTypes(null);
        search.setIgnoreItemTypes(null);
        Pageable pageable = PageRequest.of(2, 20);
        when(itemRepo.getSuggest(anyLong(), anyString(), anySet(), anySet(), anySet(), any()))
                .thenReturn(Page.empty());

        service.getSuggest(context, search, pageable);
        service.getSuggestAll(context, search, pageable);

        verify(itemRepo).getSuggest(
                137L, "#", Set.of("#"), Set.of("#"), Set.of(-1L), pageable);
        verify(itemRepo).getSuggest(
                137L, "#", Set.of("#"), Set.of("#"), Set.of(-1L),
                PageRequest.of(0, Integer.MAX_VALUE));
    }

    @Test
    void itemListSearchNeverPassesNullCollectionsToRepository() {
        ItemSearch search = new ItemSearch();
        search.setKeyword(null);
        search.setStatus(null);
        search.setGoodsTypeIds(null);
        search.setGoodsGroupIds(null);
        search.setGoodsOriginIds(null);
        search.setGoodsPropertyIds(null);
        search.setPricingMethods(null);
        search.setUnits(null);
        search.setAccountIds(null);
        Pageable pageable = PageRequest.of(0, 20);
        when(itemRepo.findSearch(anyLong(), anyString(), anySet(), anySet(), anySet(),
                anySet(), anySet(), anySet(), anySet(), anyInt(), any()))
                .thenReturn(Page.empty());

        service.findSearch(context, search, pageable);

        verify(itemRepo).findSearch(
                137L, "#", Set.of(-1L), Set.of(-1L), Set.of(-1L), Set.of(-1L),
                Set.of("#"), Set.of("#"), Set.of("#"), -1, pageable);
    }

    @Test
    void warehouseSuggestEndpointsNeverPassNullFiltersToNativeQueries() {
        BasicSearch search = new BasicSearch();
        search.setKeyword(null);
        search.setSiteId(null);
        search.setWarehouseId(null);
        search.setLocationId(null);
        search.setIds(null);
        search.setItemIds(null);
        Pageable pageable = PageRequest.of(0, 20);
        when(itemRepo.getItemSiteSuggest(anyLong(), anyLong(), anyLong(), anyLong(),
                anySet(), anyString(), anyString(), any())).thenReturn(Page.empty());
        when(itemRepo.getByWarehouseSuggest(anyLong(), anyLong(), anyLong(),
                anySet(), anyString(), any())).thenReturn(Page.empty());

        service.getSiteSuggest(context, search, pageable);
        service.getByWarehouseSuggest(context, search, pageable);

        verify(referenceResolver, times(2)).resolve(context, search);
        verify(itemRepo).getItemSiteSuggest(
                137L, -1L, -1L, -1L, Set.of(-1L), "#", "#", pageable);
        verify(itemRepo).getByWarehouseSuggest(
                137L, -1L, -1L, Set.of(-1L), "#", pageable);
    }

    @Test
    void warehouseSuggestPassesItemCodeToRepositoryFilter() {
        BasicSearch search = new BasicSearch();
        search.setItemCode("ITEM-01");
        Pageable pageable = PageRequest.of(0, 20);
        when(itemRepo.getItemSiteSuggest(anyLong(), anyLong(), anyLong(), anyLong(),
                anySet(), anyString(), anyString(), any())).thenReturn(Page.empty());

        service.getSiteSuggest(context, search, pageable);

        verify(itemRepo).getItemSiteSuggest(
                137L, -1L, -1L, -1L, Set.of(-1L), "ITEM-01", "#", pageable);
    }

    @Test
    void streamSuggestEndpointsUseNormalizedFilters() {
        BasicSearch basic = new BasicSearch();
        basic.setKeyword(null);
        ItemSearch item = new ItemSearch();
        item.setItemIds(null);
        item.setItemCodes(null);
        item.setSiteIds(null);
        item.setSiteCodes(null);
        item.setWarehouseIds(null);
        item.setWarehouseCodes(null);
        when(itemRepo.getAll(137L, "#")).thenReturn(Stream.empty());
        when(itemRepo.getItemWithInfoExchanges(137L, Set.of(-1L))).thenReturn(Stream.empty());
        when(itemRepo.getItemSiteSuggestByCodes(
                137L, Set.of("#"), Set.of("#"), Set.of("#"))).thenReturn(Stream.empty());
        when(itemRepo.getItemSiteSuggestByIds(
                137L, Set.of(-1L), Set.of(-1L), Set.of(-1L))).thenReturn(Stream.empty());

        service.getAll(context, basic);
        service.getItemWithInfoExchanges(context, item);
        service.getItemSiteSuggestByCodes(context, item);
        service.getItemSiteSuggestByIds(context, item);

        verify(itemRepo).getAll(137L, "#");
        verify(itemRepo).getItemWithInfoExchanges(137L, Set.of(-1L));
        verify(itemRepo).getItemSiteSuggestByCodes(
                137L, Set.of("#"), Set.of("#"), Set.of("#"));
        verify(itemRepo).getItemSiteSuggestByIds(
                137L, Set.of(-1L), Set.of(-1L), Set.of(-1L));
    }
}
