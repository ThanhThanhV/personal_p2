package com.xdp.inv.integration;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.CategoryInfoDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class MdInventoryCatalogAccountingTest {

    @ParameterizedTest
    @ValueSource(strings = {"ID", "CODE", "IGNORE_CASE", "WITH_EXCHANGES_ID", "WITH_EXCHANGES_CODE"})
    void loadsGroupAccountsOnlyWithTheExistingExchangeEnrichment(String lookup) {
        RequestContext context = RequestContext.of(137L, "tester");
        CategorySharedService categories = mock(CategorySharedService.class);
        ItemSharedService items = mock(ItemSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(categories, items, null, null, null);
        ItemDTO item = ItemDTO.builder().id(701867167875584L).code("PP0003").goodsGroupId(698705412324611L)
                .accountId(lookup.startsWith("WITH_EXCHANGES") ? null : "156")
                .revenueAccount("511").cogsAccount("632").build();
        if ("ID".equals(lookup) || "WITH_EXCHANGES_ID".equals(lookup)) {
            when(items.findMapByIds(137L, "tester", Set.of(item.getId()))).thenReturn(Map.of(item.getId(), item));
        } else if ("IGNORE_CASE".equals(lookup)) {
            when(items.findMapByCodes(137L, "tester", Set.of("PP0003"), true)).thenReturn(Map.of("PP0003", item));
        } else {
            when(items.findMapByCodes(137L, "tester", Set.of("PP0003"))).thenReturn(Map.of("PP0003", item));
        }
        if (lookup.startsWith("WITH_EXCHANGES")) {
            when(categories.findMapByIds(137L, "tester", Set.of(698705412324611L)))
                    .thenReturn(Map.of(698705412324611L, CategoryDetailsDTO.builder().id(698705412324611L)
                            .info(CategoryInfoDTO.builder().accountId("156").revenueAccount("511")
                                    .cogsAccount("632").build()).build()));
            when(items.findExchangeMapByItemIds(137L, "tester", Set.of(item.getId())))
                    .thenReturn(Map.of(item.getId(), List.of(ItemExchangeDTO.builder().itemId(item.getId())
                            .fromUnit("PACKAGE").toUnit("HOP").rate(BigDecimal.TEN).build())));
        }

        ItemDTO result = switch (lookup) {
            case "ID" -> catalog.itemsByIds(context, Set.of(item.getId())).get(item.getId());
            case "CODE" -> catalog.itemsByCodes(context, Set.of("PP0003")).get("PP0003");
            case "IGNORE_CASE" -> catalog.itemsByCodes(context, Set.of("PP0003"), true).get("PP0003");
            case "WITH_EXCHANGES_ID" ->
                    catalog.itemsWithExchangesByIds(context, Set.of(item.getId())).get(item.getId());
            default -> catalog.itemsWithExchangesByCodes(context, Set.of("PP0003")).get("PP0003");
        };

        assertThat(result).isSameAs(item);
        assertThat(result.getAccountId()).isEqualTo("156");
        assertThat(result.getRevenueAccount()).isEqualTo("511");
        assertThat(result.getCogsAccount()).isEqualTo("632");
        if (lookup.startsWith("WITH_EXCHANGES")) {
            verify(categories).findMapByIds(137L, "tester", Set.of(698705412324611L));
            verifyNoMoreInteractions(categories);
        } else {
            verifyNoInteractions(categories);
        }
        if ("ID".equals(lookup) || "WITH_EXCHANGES_ID".equals(lookup)) {
            verify(items).findMapByIds(137L, "tester", Set.of(item.getId()));
        } else if ("IGNORE_CASE".equals(lookup)) {
            verify(items).findMapByCodes(137L, "tester", Set.of("PP0003"), true);
        } else {
            verify(items).findMapByCodes(137L, "tester", Set.of("PP0003"));
        }
        if (lookup.startsWith("WITH_EXCHANGES")) {
            assertThat(result.getExchanges()).hasSize(1);
            verify(items).findExchangeMapByItemIds(137L, "tester", Set.of(item.getId()));
        }
        verifyNoMoreInteractions(items);
    }

    @Test
    void sharedGroupAcrossItemChunksIsLoadedOnceAndAssignedWithExchanges() {
        RequestContext context = RequestContext.of(137L, "tester");
        CategorySharedService categories = mock(CategorySharedService.class);
        ItemSharedService items = mock(ItemSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(categories, items, null, null, null);
        Set<Long> ids = LongStream.rangeClosed(1, 501).boxed().collect(Collectors.toSet());
        when(items.findMapByIds(eq(137L), eq("tester"), anySet())).thenAnswer(call -> {
            Set<Long> batch = call.getArgument(2);
            assertThat(batch).hasSizeLessThanOrEqualTo(500);
            return batch.stream().collect(Collectors.toMap(id -> id,
                    id -> ItemDTO.builder().id(id).goodsGroupId(20L).build()));
        });
        when(categories.findMapByIds(137L, "tester", Set.of(20L))).thenReturn(Map.of(20L,
                CategoryDetailsDTO.builder().id(20L).info(CategoryInfoDTO.builder()
                        .accountId("156").revenueAccount("511").cogsAccount("632").build()).build()));

        Map<Long, ItemDTO> result = catalog.itemsWithExchangesByIds(context, ids);

        assertThat(result).hasSize(501);
        assertThat(result.values()).allSatisfy(item -> {
            assertThat(item.getAccountId()).isEqualTo("156");
            assertThat(item.getRevenueAccount()).isEqualTo("511");
            assertThat(item.getCogsAccount()).isEqualTo("632");
        });
        verify(items, times(2)).findMapByIds(eq(137L), eq("tester"), anySet());
        verify(items, times(2)).findExchangeMapByItemIds(eq(137L), eq("tester"), anySet());
        verify(categories).findMapByIds(137L, "tester", Set.of(20L));
        verifyNoMoreInteractions(items, categories);
    }

}
