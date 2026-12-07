package com.xdp.inv.mcp;

import com.xdp.inv.dto.search.InvHeaderSearch;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.mcp.dto.InvChatDocument.WorkScope;
import com.xdp.inv.mcp.service.InvDocumentQueryService;
import com.xdp.inv.mcp.service.InvDocumentReader;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.inv.mcp.support.InvMfeLinkBuilder;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Cùng bộ lọc header status, kỳ và scope; không nhầm task pending thành mọi phiếu chờ duyệt.
 */
class InvDocumentQueryTest {
    private final InvQueryScope scopes = mock(InvQueryScope.class);
    private final InvHeaderService headers = mock(InvHeaderService.class);
    private final RequestContext context = RequestContext.of(137L, "verified-user");
    private final InvMfeLinkBuilder links = mock(InvMfeLinkBuilder.class);
    private final InvDocumentQueryService service = new InvDocumentQueryService(scopes, headers,
            mock(InvDocumentReader.class), mock(MdInventoryCatalog.class), links);

    @Test
    void searchLinksTheAuthorizedResultWithoutAdditionalLookup() {
        when(scopes.resolve(context, Set.of("SITE"), Set.of())).thenReturn(new InvQueryScope.Scope(
                Set.of(10L), Set.of(), Set.of("SITE"), Set.of()));
        InvHeaderDTO row = new InvHeaderDTO();
        row.setId(7L);
        row.setTransaction("GR");
        row.setCode("GR-7");
        when(headers.search(eq(context), any(), any())).thenReturn(new PageImpl<>(List.of(row)));
        when(links.build("GR", 7L, "GR-7")).thenReturn("mfe://open?registryKey=receipt&id=7");
        assertThat(service.search(context, Set.of("SITE"), Set.of(), "GR-7", null, Set.of(),
                null, null, false, WorkScope.VISIBLE, 0, 5).content().getFirst().mfeLink())
                .isEqualTo("mfe://open?registryKey=receipt&id=7");
    }

    @ParameterizedTest
    @EnumSource(WorkScope.class)
    void approvalStatusRemainsIndependentFromEveryWorkScope(WorkScope scope) {
        when(scopes.resolve(context, Set.of("SITE"), Set.of("WH"))).thenReturn(new InvQueryScope.Scope(
                Set.of(10L), Set.of(20L), Set.of("SITE"), Set.of("WH")));
        when(headers.search(eq(context), any(), any())).thenAnswer(call -> {
            InvHeaderSearch filter = call.getArgument(1);
            assertThat(filter.getStatuses()).containsExactly(2);
            assertThat(filter.getSiteIds()).containsExactly(10L);
            assertThat(filter.getWareHouseIds()).containsExactly(20L);
            int expected = switch (scope) {
                case VISIBLE -> -1;
                case MY_REQUESTS -> 0;
                case MY_PENDING -> 1;
                case MY_PROCESSED -> 2;
            };
            assertThat(filter.getStatusWork()).isEqualTo(expected);
            assertThat(filter.getCheckFromDate()).isTrue();
            assertThat(filter.getCheckToDate()).isTrue();
            return Page.empty();
        });
        service.search(context, Set.of("SITE"), Set.of("WH"), null, "GR", Set.of(2),
                "2026-11-01T00:00:00+07:00", "2026-12-01T00:00:00+07:00", false, scope, 0, 5);
    }

    @Test
    void conflictingCreatorAndPendingScopeAndUnboundedPeriodFailBeforeSearch() {
        assertThatThrownBy(() -> service.search(context, Set.of("SITE"), Set.of(), "INV-1", null, Set.of(),
                null, null, true, WorkScope.MY_PENDING, 0, 5)).isInstanceOf(InvToolProblem.class);
        assertThatThrownBy(() -> service.search(context, Set.of("SITE"), Set.of(), null, null, Set.of(),
                null, null, false, WorkScope.VISIBLE, 0, 5)).isInstanceOf(InvToolProblem.class);
        verifyNoInteractions(headers);
    }
}
