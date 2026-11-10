package com.xdp.inv.service;

import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvHeaderMdSearchTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void resolvesItemCodesAndSitePermissionBeforeRepositoryPagination(boolean filterItem) {
        AtomicReference<Object[]> arguments = new AtomicReference<>();
        InvHeaderRepo repository = mock(InvHeaderRepo.class, call -> {
            if (call.getMethod().getName().equals("findReadSiteIds")) {
                return Set.of(20L, 21L, 22L);
            }
            if (call.getMethod().getName().equals("searchAll")) {
                arguments.set(call.getArguments());
                return Page.empty((Pageable) call.getArgument(17));
            }
            throw new AssertionError("Unexpected repository call: " + call.getMethod());
        });
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items, sites,
                mock(WarehouseSharedService.class), mock(WarehouseLocationSharedService.class));
        when(sites.findMapByIds(137L, "tester", Set.of(20L, 21L, 22L))).thenReturn(Map.of(
                20L, SiteDTO.builder().id(20L).permission("READ_GROUP").build(),
                21L, SiteDTO.builder().id(21L).permission("READ_ONLY").build()));
        when(sites.checkRoles(eq(137L), eq("tester"), any())).thenReturn(Map.of(20L, "member", 21L, "member"));
        InvHeaderService service = mock(InvHeaderService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "repo", repository);
        ReflectionTestUtils.setField(service, "mdCatalog", catalog);
        InvHeaderSearch search = new InvHeaderSearch();
        if (filterItem) {
            search.setItemCodes(Set.of("MISSING"));
            search.setItemCodeIds(Set.of(100L));
        }
        PageRequest pageable = PageRequest.of(2, 10);

        assertThat(service.search(RequestContext.of(137L, "tester"), search, pageable).isEmpty()).isTrue();

        assertThat(arguments.get()[14]).isEqualTo(filterItem ? Set.of(100L) : Set.of(-1L));
        assertThat(arguments.get()[15]).isEqualTo(filterItem ? Set.of(-2L) : Set.of(-1L));
        assertThat(arguments.get()[16]).isEqualTo(Set.of(20L));
        assertThat(arguments.get()[17]).isEqualTo(pageable);
        verify(sites).findMapByIds(137L, "tester", Set.of(20L, 21L, 22L));
        verify(sites).checkRoles(eq(137L), eq("tester"), any());
        if (filterItem) {
            verify(items).findMapByCodes(137L, "tester", Set.of("MISSING"));
        } else {
            verifyNoInteractions(items);
        }
    }
}
