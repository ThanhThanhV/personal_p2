package com.xdp.inv.mcp;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.mcp.dto.InvChatStock;
import com.xdp.inv.mcp.service.InvStockQueryService;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvQueryScope.Scope;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.inv.service.stock.ItemWarehouseAvailabilityService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.request.ItemWarehouseAvailabilityRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvStockQueryServiceTest {
    private final InvQueryScope scopes = mock(InvQueryScope.class);
    private final MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
    private final ItemWarehouseAvailabilityService stock = mock(ItemWarehouseAvailabilityService.class);
    private final InvStockQueryService service = new InvStockQueryService(scopes, catalog, stock);
    private final RequestContext context = RequestContext.of(137L, "user");

    @Test
    void historicalOnHandKeepsCurrentAllocationTimestampAndExactQuantities() {
        prepare();
        ItemWarehouseAvailabilityRow row = new ItemWarehouseAvailabilityRow();
        row.setItemCode("A");
        row.setUnit("KG");
        row.setOnHand(new BigDecimal("12.123456789"));
        row.setAllocated(new BigDecimal("15.000000001"));
        row.setAvailable(new BigDecimal("-2.876543212"));
        ItemWarehouseAvailabilityResponse response = new ItemWarehouseAvailabilityResponse();
        response.setContent(List.of(row));
        response.setTotalElements(55L);
        response.setPage(1);
        response.setSize(20);
        when(stock.search(eq(context), any())).thenReturn(response);
        InvChatStock result = service.search(context, Set.of("HN"), Set.of(), Set.of("A"), Set.of(),
                "2026-12-01T00:00:00+07:00", 1, 20);
        assertThat(result.allocationsAsOf()).isEqualTo(context.getRequestTime());
        assertThat(result.stockBeforeExclusive()).isEqualTo(Instant.parse("2026-11-30T17:00:00Z"));
        assertThat(result.rows().hasMore()).isTrue();
        assertThat(result.rows().content().getFirst().available()).isEqualByComparingTo("-2.876543212");
        ArgumentCaptor<ItemWarehouseAvailabilityRequest> filter =
                ArgumentCaptor.forClass(ItemWarehouseAvailabilityRequest.class);
        verify(stock).search(eq(context), filter.capture());
        assertThat(filter.getValue().getSiteIds()).containsExactly(1L);
        assertThat(filter.getValue().getItemIds()).containsExactly(3L);
        assertThat(filter.getValue().getToDate()).isEqualTo(result.stockBeforeExclusive());
    }

    @Test
    void foreignLocationCannotReachStockService() {
        prepare();
        WarehouseLocationDTO location = new WarehouseLocationDTO();
        location.setId(9L);
        location.setSiteId(999L);
        when(catalog.physicalLocationsByCodes(context, Set.of("RACK"))).thenReturn(Map.of("RACK", location));
        assertThatThrownBy(() -> service.search(context, Set.of("HN"), Set.of(), Set.of("A"), Set.of("RACK"),
                null, 0, 20)).isInstanceOf(InvToolProblem.class);
        verifyNoInteractions(stock);
    }

    @Test
    void permissionFailureOccursBeforeAnyStockRead() {
        when(scopes.resolve(context, Set.of("HN"), Set.of())).thenThrow(InvToolProblem.denied());
        assertThatThrownBy(() -> service.search(context, Set.of("HN"), Set.of(), Set.of("A"), Set.of(),
                null, 0, 20)).isInstanceOf(InvToolProblem.class);
        verifyNoInteractions(stock);
    }

    private void prepare() {
        when(scopes.resolve(context, Set.of("HN"), Set.of()))
                .thenReturn(new Scope(Set.of(1L), Set.of(), Set.of("HN"), Set.of()));
        ItemDTO item = new ItemDTO();
        item.setId(3L);
        when(scopes.items(context, Set.of("A"))).thenReturn(Map.of("A", item));
        when(catalog.physicalLocationsByCodes(context, Set.of())).thenReturn(Map.of());
    }
}
