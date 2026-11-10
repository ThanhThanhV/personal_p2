package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ItemSiteMdReadTest {

    private final ConfigService config = mock(ConfigService.class);
    private final ItemSiteRepo repo = mock(ItemSiteRepo.class);
    private final MdInventoryCatalog mdInventoryCatalog = mock(MdInventoryCatalog.class);
    private final ItemSiteService service = new ItemSiteService(config, repo, mdInventoryCatalog);
    private final RequestContext context = RequestContext.of(137L, "md-reader");

    @Test
    void closesStockCursorBeforeMdLookupAndKeepsCompanyPricingBucketZero() {
        when(config.isCompany(context)).thenReturn(true);
        ItemSite stock = ItemSite.builder().id(1L).companyId(137L).itemId(10L).siteId(0L)
                .unit("BOX").averageCost(new BigDecimal("12.345678")).available(new BigDecimal("-2"))
                .version(8L).status(1).build();
        AtomicBoolean closed = new AtomicBoolean();
        when(repo.streamByCatalogIds(137L, true, Set.of(0L), false, Set.of(-1L)))
                .thenReturn(Stream.of(stock).onClose(() -> closed.set(true)));
        when(mdInventoryCatalog.itemsByIds(context, Set.of(10L))).thenAnswer(call -> {
            assertThat(closed).isTrue();
            return Map.of(10L, ItemDTO.builder().id(10L).code("MD10").name("Tên từ MD")
                    .goodsGroupId(20L).goodsTypeId(21L).build());
        });

        List<ItemSiteDTO> result = service.listAll(context);

        assertThat(result).singleElement().satisfies(row -> {
            assertThat(row.getItemCode()).isEqualTo("MD10");
            assertThat(row.getItemName()).isEqualTo("Tên từ MD");
            assertThat(row.getSiteId()).isZero();
            assertThat(row.getSiteCode()).isNull();
            assertThat(row.getUnit()).isEqualTo("BOX");
            assertThat(row.getAverageCost()).isEqualByComparingTo("12.345678");
            assertThat(row.getAvailable()).isEqualByComparingTo("-2");
            assertThat(row.getVersion()).isEqualTo(8L);
        });
        verify(mdInventoryCatalog).sitesByIds(context, Set.of());
    }

    @Test
    void resolvesExactCodesBeforeReadingStockAndEnrichesFromCurrentMd() {
        when(mdInventoryCatalog.itemsByCodes(context, Set.of("ITEM")))
                .thenReturn(Map.of("ITEM", ItemDTO.builder().id(10L).code("ITEM").name("MD name").build()));
        when(mdInventoryCatalog.sitesByCodes(context, Set.of("SITE")))
                .thenReturn(Map.of("SITE", SiteDTO.builder().id(30L).code("SITE").build()));
        when(repo.streamByCatalogIds(137L, true, Set.of(30L), true, Set.of(10L)))
                .thenReturn(Stream.of(ItemSite.builder().id(1L).itemId(10L).siteId(30L).unit("EA").build()));

        assertThat(service.getItemSiteDTOByMap(context, Set.of("SITE"), Set.of("ITEM")).values())
                .singleElement().satisfies(row -> assertThat(row.getSiteCode()).isEqualTo("SITE"));
        verify(repo).streamByCatalogIds(137L, true, Set.of(30L), true, Set.of(10L));
    }

    @Test
    void unmatchedCodeReturnsEmptyWithoutDroppingTheFilter() {
        assertThat(service.getItemSiteDTOByMap(context, Set.of("MISSING"), Set.of("MISSING"))).isEmpty();
        verifyNoInteractions(repo);
    }

    @Test
    void groupAndTypeFiltersUseMdWhileUnfilteredMissingMetadataKeepsStock() {
        ItemSite first = ItemSite.builder().id(1L).itemId(10L).siteId(30L).build();
        ItemSite missing = ItemSite.builder().id(2L).itemId(11L).siteId(30L).build();
        when(repo.streamByCatalogIds(eq(137L), anyBoolean(), anySet(), anyBoolean(), anySet()))
                .thenAnswer(call -> Stream.of(first, missing));
        when(mdInventoryCatalog.itemsByIds(context, Set.of(10L, 11L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).goodsGroupId(50L).goodsTypeId(60L).build()));

        assertThat(service.getItemSiteByContext(context, Map.of("goodsGroupIds", List.of(50L),
                "goodsTypeIds", List.of(60L)))).extracting(ItemSiteDTO::getItemId).containsExactly(10L);
        assertThat(service.getItemSiteByContext(context, Map.of())).extracting(ItemSiteDTO::getItemId)
                .containsExactly(10L, 11L);
    }

    @Test
    void mdFailurePropagatesBeforeReadingStock() {
        IllegalStateException failure = new IllegalStateException("MD unavailable");
        when(mdInventoryCatalog.itemsByCodes(any(), eq(Set.of("ITEM")))).thenThrow(failure);
        assertThatThrownBy(() -> service.getItemSiteDTOByMap(context, Set.of("#"), Set.of("ITEM")))
                .isSameAs(failure);
        verifyNoInteractions(repo);
    }
}
