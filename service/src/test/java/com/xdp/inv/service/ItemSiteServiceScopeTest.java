package com.xdp.inv.service;

import com.xdp.inv.model.ItemSite;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ItemSiteServiceScopeTest {

    private final ConfigService config = mock(ConfigService.class);
    private final ItemSiteRepo repo = mock(ItemSiteRepo.class);
    private final MdInventoryCatalog mdInventoryCatalog = mock(MdInventoryCatalog.class);
    private final ItemSiteService service = new ItemSiteService(config, repo, mdInventoryCatalog);

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void allocationReadsTheConfiguredPricingSiteInsteadOfAlwaysUsingTheWarehouseSite(boolean company) {
        Set<Long> expectedSites = company ? Set.of(0L) : Set.of(30L);
        ItemSite stock = ItemSite.builder().itemId(20L).siteId(company ? 0L : 30L).build();
        when(repo.findByCompanyIdAndItemIdInAndSiteIdIn(137L, Set.of(20L), expectedSites))
                .thenReturn(Stream.of(stock));
        assertThat(service.loadItemSiteMapByIds(137L, Set.of(20L), Set.of(30L), company))
                .containsValue(stock);
        verify(repo).findByCompanyIdAndItemIdInAndSiteIdIn(137L, Set.of(20L), expectedSites);
    }

    @Test
    void readingFailureMustNotBecomeAnEmptyMapWhichAllowsCreatingReplacementStock() {
        RequestContext context = RequestContext.of(137L, "test");
        BusinessException failure = new BusinessException(ValidationCode.inv_header_validate_datasource_unavailable);
        when(mdInventoryCatalog.itemsByCodes(context, Set.of("ITEM")))
                .thenReturn(Map.of("ITEM", ItemDTO.builder().id(20L).build()));
        when(mdInventoryCatalog.sitesByCodes(context, Set.of("SITE")))
                .thenReturn(Map.of("SITE", SiteDTO.builder().id(30L).build()));
        when(repo.streamByCatalogIds(137L, true, Set.of(30L), true, Set.of(20L)))
                .thenThrow(failure);
        assertThatThrownBy(() -> service.getItemSiteDTOByMap(context, Set.of("SITE"), Set.of("ITEM")))
                .isSameAs(failure);
    }
}
