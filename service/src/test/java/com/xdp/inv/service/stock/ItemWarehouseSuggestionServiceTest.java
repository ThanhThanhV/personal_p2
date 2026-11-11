package com.xdp.inv.service.stock;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.ItemWarehouseService.SuggestionStock;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemExportDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.record.ItemRecords.SuggestionsRecord;
import com.xdp.md.sdk.dto.request.ItemSuggestionRequest;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseSuggestionDTO;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.mockito.Mockito.times;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Collections;
import java.util.Set;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ItemWarehouseSuggestionServiceTest {

    private final ItemSharedService itemSharedService = mock(ItemSharedService.class);

    private final MdInventoryCatalog mdCatalog = mock(MdInventoryCatalog.class);

    private final ItemWarehouseService itemWarehouseService = mock(ItemWarehouseService.class);

    private final ItemWarehouseSuggestionService service = new ItemWarehouseSuggestionService(itemSharedService, mdCatalog, itemWarehouseService);

    private final RequestContext context = RequestContext.of(137L, "user01");

    @BeforeEach
    void start() {
        when(mdCatalog.allWarehouses(context)).thenReturn(List.of(WarehouseDTO.builder()
                .id(201L).siteId(301L).code("WH01").status(1).build()));
        when(itemWarehouseService.findSuggestionStock(eq(137L), anyList(), anySet(), anySet(), anySet(), any(), anyBoolean()))
                .thenReturn(new SuggestionStock(List.of(), 0, List.of()));
    }

    @Test
    void searchesAllMdPagesBeforePagingStockSoLaterMatchesAreNotLost() {
        List<ItemExportDTO> first = LongStream.rangeClosed(1, 200).mapToObj(this::item).toList();
        ItemExportDTO later = item(201L);
        when(itemSharedService.suggest(eq(137L), eq("user01"), any())).thenAnswer(call -> {
            ItemSuggestionRequest input = call.getArgument(2);
            return new SuggestionsRecord(input.getPage() == 0 ? first : List.of(later), 201, input.getPage(), 200);
        });
        when(itemWarehouseService.findSuggestionStock(eq(137L), anyList(), anySet(), anySet(), anySet(), eq(PageRequest.of(0, 10)), eq(false)))
                .thenReturn(new SuggestionStock(List.of(201L), 1, List.of(bucket(201L, 301L, 201L, 401L, "10", "2", "8"))));
        when(mdCatalog.sitesByIds(context, Set.of(301L))).thenReturn(Map.of(301L, SiteDTO.builder().id(301L).code("SITE01").name("Nhà máy").build()));
        Page<ItemWarehouseSuggestionDTO> result = service.suggest(context, new BasicSearch(), PageRequest.of(0, 10), false);
        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getId()).isEqualTo(201L);
            assertThat(row.getName()).isEqualTo("Hàng 201");
            assertThat(row.getExchanges()).containsExactly("EA", "BOX");
            assertThat(row.getAvailable()).isEqualByComparingTo("8");
        });
        ArgumentCaptor<List<Long>> candidates = ArgumentCaptor.captor();
        verify(itemWarehouseService).findSuggestionStock(eq(137L), candidates.capture(), anySet(), eq(Set.of(201L)), anySet(), eq(PageRequest.of(0, 10)), eq(false));
        assertThat(candidates.getValue()).hasSize(201).contains(201L);
        inOrder(itemSharedService, itemWarehouseService).verify(itemSharedService, times(2)).suggest(eq(137L), eq("user01"), any());
    }

    @Test
    void aggregatesNegativeAndPositiveBucketsWithinScopeWithoutClamping() {
        when(itemSharedService.suggest(eq(137L), eq("user01"), any())).thenReturn(new SuggestionsRecord(List.of(item(1L)), 1, 0, 200));
        when(itemWarehouseService.findSuggestionStock(eq(137L), anyList(), eq(Set.of(301L)), eq(Set.of(201L)), anySet(), eq(PageRequest.of(0, 10)), eq(false)))
                .thenReturn(new SuggestionStock(List.of(1L), 1, List.of(
                        bucket(1L, 301L, 201L, 401L, "10", "2", "8"),
                        bucket(1L, 301L, 201L, 402L, "1", "3", "-2"))));
        when(mdCatalog.sitesByIds(context, Set.of(301L))).thenReturn(Map.of(301L, SiteDTO.builder().id(301L).code("S").name("Site MD").build()));
        BasicSearch search = new BasicSearch();
        search.setSiteId(301L);
        ItemWarehouseSuggestionDTO row = service.suggest(context, search, PageRequest.of(0, 10), false).getContent().getFirst();
        assertThat(row.getOnHand()).isEqualByComparingTo("11");
        assertThat(row.getAllocated()).isEqualByComparingTo("5");
        assertThat(row.getAvailable()).isEqualByComparingTo("6");
        assertThat(row.getLocations().get(402L)).isEqualByComparingTo("-2");
        assertThat(row.getSite()).containsEntry("name", "Site MD");
    }

    @Test
    void emptyMdResultNeverQueriesAllStock() {
        when(itemSharedService.suggest(eq(137L), eq("user01"), any())).thenReturn(new SuggestionsRecord(List.of(), 0, 0, 200));
        assertThat(service.suggest(context, new BasicSearch(), PageRequest.of(0, 10), false)).isEmpty();
        verifyNoInteractions(itemWarehouseService);
    }

    @Test
    void unknownItemCodeNeverTurnsIntoAnUnfilteredStockQuery() {
        BasicSearch search = new BasicSearch();
        search.setItemCode("MISSING");
        assertThat(service.suggest(context, search, PageRequest.of(0, 10), false)).isEmpty();
        verifyNoInteractions(itemWarehouseService, itemSharedService);
    }

    @Test
    void physicalEndpointUsesASeparateStockSource() {
        when(itemSharedService.suggest(eq(137L), eq("user01"), any())).thenReturn(new SuggestionsRecord(List.of(item(1L)), 1, 0, 200));
        service.suggest(context, new BasicSearch(), PageRequest.of(2, 10), true);
        verify(itemWarehouseService).findSuggestionStock(eq(137L), eq(List.of(1L)), anySet(), eq(Set.of(201L)), anySet(), eq(PageRequest.of(2, 10)), eq(true));
    }

    @Test
    void mdFailureIsPropagatedAndDoesNotReturnEmptyStock() {
        when(itemSharedService.suggest(eq(137L), eq("user01"), any())).thenThrow(new IllegalStateException("MD unavailable"));
        assertThatThrownBy(() -> service.suggest(context, new BasicSearch(), PageRequest.of(0, 10), false))
                .isInstanceOf(IllegalStateException.class).hasMessage("MD unavailable");
        verifyNoInteractions(itemWarehouseService);
    }

    @Test
    void nativeStockReadKeepsTotalForAnEmptyPageAndDoesNotLoadBuckets() {
        ItemWarehouseRepo itemWarehouseRepo = mock(ItemWarehouseRepo.class);
        ItemWarehouseService stock = new ItemWarehouseService(itemWarehouseRepo, mdCatalog);
        PageRequest page = PageRequest.of(2, 10);
        when(itemWarehouseRepo.findSuggestionItemIds(137L, "{3,1}", Set.of(-1L),
                Set.of(201L), Set.of(-1L), false, page)).thenReturn(new PageImpl<>(List.of(), page, 2));

        SuggestionStock result = stock.findSuggestionStock(137L, List.of(3L, 1L), Set.of(),
                Set.of(201L), Set.of(), page, false);

        assertThat(result.itemIds()).isEmpty();
        assertThat(result.total()).isEqualTo(2);
        assertThat(result.buckets()).isEmpty();
        verify(itemWarehouseRepo, times(0)).findSuggestionBuckets(any(), anySet(), anySet(), anySet(), anySet(), anyBoolean());
        verifyNoInteractions(mdCatalog);
    }

    @Test
    void nativeStockReadUsesOnlySelectedItemsAndRejectsTruncatedBuckets() {
        ItemWarehouseRepo itemWarehouseRepo = mock(ItemWarehouseRepo.class);
        ItemWarehouseService stock = new ItemWarehouseService(itemWarehouseRepo, mdCatalog);
        PageRequest page = PageRequest.of(0, 10);
        when(itemWarehouseRepo.findSuggestionItemIds(137L, "{3,1}", Set.of(301L),
                Set.of(201L), Set.of(401L), true, page)).thenReturn(new PageImpl<>(List.of(1L), page, 1));
        List<ItemWarehouseResponse> buckets = Collections.nCopies(20001,
                bucket(1L, 301L, 201L, 401L, "10", "2", "8"));
        when(itemWarehouseRepo.findSuggestionBuckets(137L, Set.of(1L), Set.of(301L), Set.of(201L), Set.of(401L), true))
                .thenReturn(buckets);

        assertThatThrownBy(() -> stock.findSuggestionStock(137L, List.of(3L, 1L), Set.of(301L),
                Set.of(201L), Set.of(401L), page, true)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(mdCatalog);
    }

    private ItemExportDTO item(long id) {
        ItemExportDTO item = new ItemExportDTO();
        item.setId(id);
        item.setCode("ITEM" + String.format("%04d", id));
        item.setName("Hàng " + id);
        item.setUnit("EA");
        item.setExchanges(List.of("EA", "BOX"));
        return item;
    }

    private static ItemWarehouseResponse bucket(Long itemId, Long siteId, Long warehouseId, Long locationId,
                                                      String onHand, String allocated, String available) {
        Map<String, Object> row = new HashMap<>();
        row.put("itemId", itemId);
        row.put("siteId", siteId);
        row.put("warehouseId", warehouseId);
        row.put("locationId", locationId);
        row.put("onHand", new BigDecimal(onHand));
        row.put("allocated", new BigDecimal(allocated));
        row.put("available", new BigDecimal(available));
        return new SpelAwareProxyProjectionFactory().createProjection(ItemWarehouseResponse.class, row);
    }
}
