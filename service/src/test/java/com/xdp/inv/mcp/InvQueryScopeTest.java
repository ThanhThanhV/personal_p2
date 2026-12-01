package com.xdp.inv.mcp;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InvQueryScopeTest {
    private final MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
    private final InvQueryScope scopes = new InvQueryScope(catalog);
    private final RequestContext context = RequestContext.of(137L, "user");

    @Test
    void emptySiteCannotBecomeAnUnrestrictedQuery() {
        assertThatThrownBy(() -> scopes.resolve(context, Set.of(), Set.of()))
                .isInstanceOf(InvToolProblem.class);
        verify(catalog, never()).sitesByCodes(any(), any());
    }

    @Test
    void readOnlyOwnerPermissionCannotGrantAggregateStock() {
        when(catalog.sitesByCodes(context, Set.of("HN"))).thenReturn(Map.of("HN", site(137L)));
        when(catalog.readAllSiteIds(context, Set.of(1L))).thenReturn(Set.of(-2L));
        assertThatThrownBy(() -> scopes.resolve(context, Set.of("HN"), Set.of()))
                .isInstanceOf(InvToolProblem.class);
        verify(catalog, never()).warehousesByCodes(any(), any());
    }

    @Test
    void foreignCompanySiteIsDeniedBeforeReadingRoles() {
        when(catalog.sitesByCodes(context, Set.of("HN"))).thenReturn(Map.of("HN", site(999L)));
        assertThatThrownBy(() -> scopes.resolve(context, Set.of("HN"), Set.of()))
                .isInstanceOf(InvToolProblem.class);
        verify(catalog, never()).readAllSiteIds(any(), ArgumentMatchers.<Set<Long>>any());
    }

    @Test
    void warehouseMustBelongToTheSelectedSite() {
        permitSite();
        WarehouseDTO warehouse = new WarehouseDTO();
        warehouse.setId(2L);
        warehouse.setCompanyId(137L);
        warehouse.setStatus(1);
        warehouse.setSiteId(99L);
        when(catalog.warehousesByCodes(context, Set.of("WH"))).thenReturn(Map.of("WH", warehouse));
        assertThatThrownBy(() -> scopes.resolve(context, Set.of("HN"), Set.of("WH")))
                .isInstanceOf(InvToolProblem.class);
    }

    @Test
    void missingOneRequestedSiteMustNotProducePartialResults() {
        when(catalog.sitesByCodes(context, Set.of("HN", "MISSING"))).thenReturn(Map.of("HN", site(137L)));
        assertThatThrownBy(() -> scopes.resolve(context, Set.of("HN", "MISSING"), Set.of()))
                .isInstanceOf(InvToolProblem.class);
    }

    @Test
    void oneUnknownItemDoesNotDisappearFromAMultiItemQuery() {
        ItemDTO item = new ItemDTO();
        item.setId(3L);
        item.setCompanyId(137L);
        item.setStatus(1);
        when(catalog.itemsByCodes(context, Set.of("A", "B"))).thenReturn(Map.of("A", item));
        assertThatThrownBy(() -> scopes.items(context, Set.of("A", "B")))
                .isInstanceOf(InvToolProblem.class);
    }

    @Test
    void permittedScopeContainsOnlyResolvedIds() {
        permitSite();
        when(catalog.warehousesByCodes(context, Set.of())).thenReturn(Map.of());
        InvQueryScope.Scope scope = scopes.resolve(context, Set.of("HN"), Set.of());
        assertThat(scope.siteIds()).containsExactly(1L);
        assertThat(scope.warehouseIds()).isEmpty();
    }

    private void permitSite() {
        when(catalog.sitesByCodes(context, Set.of("HN"))).thenReturn(Map.of("HN", site(137L)));
        when(catalog.readAllSiteIds(context, Set.of(1L))).thenReturn(Set.of(1L));
    }

    private SiteDTO site(Long companyId) {
        SiteDTO site = new SiteDTO();
        site.setId(1L);
        site.setCode("HN");
        site.setCompanyId(companyId);
        site.setStatus(1);
        return site;
    }
}
