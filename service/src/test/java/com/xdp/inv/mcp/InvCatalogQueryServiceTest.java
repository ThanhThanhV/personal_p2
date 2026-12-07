package com.xdp.inv.mcp;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.mcp.dto.InvChatCatalog.ItemMatches;
import com.xdp.inv.mcp.dto.InvChatCatalog.MatchMode;
import com.xdp.inv.mcp.dto.InvChatCatalog.StorageMatches;
import com.xdp.inv.mcp.service.InvCatalogQueryService;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.md.sdk.dto.record.ItemRecords.PageRecord;
import com.xdp.md.sdk.dto.record.StorageRecords;
import com.xdp.md.sdk.dto.request.StorageRequests;
import com.xdp.md.sdk.dto.request.ItemRequests.SearchRequest;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvCatalogQueryServiceTest {
    private final MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
    private final InvQueryScope scopes = new InvQueryScope(catalog);
    private final ItemSharedService items = mock(ItemSharedService.class);
    private final WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
    private final InvCatalogQueryService service = new InvCatalogQueryService(catalog, scopes,
            items, warehouses, mock(WarehouseLocationSharedService.class));
    private final RequestContext context = RequestContext.of(137L, "user");

    @Test
    void locationDiscoveryKeepsSiteWarehouseAndPagingAndRejectsForeignRows() {
        InvQueryScope scope = mock(InvQueryScope.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        when(scope.resolve(context, Set.of("HN"), Set.of("WH"))).thenReturn(new InvQueryScope.Scope(
                Set.of(1L), Set.of(2L), Set.of("HN"), Set.of("WH")));
        when(scope.active(context, 137L, 1)).thenReturn(true);
        WarehouseLocationDTO location = new WarehouseLocationDTO();
        location.setCompanyId(137L);
        location.setStatus(1);
        location.setSiteId(1L);
        location.setWarehouseId(2L);
        location.setCode("BIN-1");
        when(locations.search(eq(137L), eq("user"), any(StorageRequests.SearchRequest.class))).thenAnswer(call -> {
            StorageRequests.SearchRequest request = call.getArgument(2);
            assertThat(request.siteIds()).containsExactly(1L);
            assertThat(request.warehouseIds()).containsExactly(2L);
            assertThat(request.page()).isEqualTo(1);
            assertThat(request.size()).isEqualTo(5);
            return new StorageRecords.PageRecord<>(List.of(location), 12, 1, 5);
        });
        InvCatalogQueryService query = new InvCatalogQueryService(catalog, scope, items, warehouses, locations);
        assertThat(query.findLocations(context, Set.of("HN"), Set.of("WH"), null, 1, 5).totalElements())
                .isEqualTo(12);
        location.setSiteId(999L);
        assertThatThrownBy(() -> query.findLocations(context, Set.of("HN"), Set.of("WH"), null, 1, 5))
                .isInstanceOf(InvToolProblem.class);
        verifyNoInteractions(items, warehouses);
    }

    @Test
    void storageTypoFallbackKeepsSiteScopeAndMarksResultsAsSuggestions() {
        InvQueryScope scope = mock(InvQueryScope.class);
        when(scope.resolve(context, Set.of("HN"), Set.of()))
                .thenReturn(new InvQueryScope.Scope(Set.of(1L), Set.of(), Set.of("HN"), Set.of()));
        when(scope.active(context, 137L, 1)).thenReturn(true);
        WarehouseDTO warehouse = new WarehouseDTO();
        warehouse.setCompanyId(137L);
        warehouse.setStatus(1);
        warehouse.setSiteId(1L);
        warehouse.setCode("WH-HN");
        warehouse.setName("Kho Hà Nội");
        when(warehouses.search(eq(137L), eq("user"), any(StorageRequests.SearchRequest.class)))
                .thenAnswer(call -> {
                    StorageRequests.SearchRequest request = call.getArgument(2);
                    assertThat(request.siteIds()).containsExactly(1L);
                    assertThat(request.size()).isLessThanOrEqualTo(50);
                    return request.keyword() == null
                            ? new StorageRecords.PageRecord<>(List.of(warehouse), 80, 0, 50)
                            : new StorageRecords.PageRecord<>(List.of(), 0, 0, 5);
                });
        InvCatalogQueryService query = new InvCatalogQueryService(catalog, scope, items, warehouses,
                mock(WarehouseLocationSharedService.class));
        StorageMatches result = query.findWarehouses(context, Set.of("HN"), "ha noii", 0, 5);
        assertThat(result.matchMode()).isEqualTo(MatchMode.SUGGESTION);
        assertThat(result.selectionRequired()).isTrue();
        assertThat(result.candidatePoolLimited()).isTrue();
        assertThat(result.candidates().content()).hasSize(1);
    }

    @Test
    void exactItemCodeDoesNotRequirePositiveStockOrKeywordSearch() {
        when(catalog.itemsByCodes(context, Set.of("TPS_01"), true)).thenReturn(Map.of("TPS_01", item("TPS_01")));
        ItemMatches result = service.findItems(context, "TPS_01", 5);
        assertThat(result.matchMode()).isEqualTo(MatchMode.EXACT_CODE);
        assertThat(result.selectionRequired()).isFalse();
        assertThat(result.candidates().content().getFirst().code()).isEqualTo("TPS_01");
        verifyNoInteractions(items);
    }

    @Test
    void typoFallbackIsBoundedAndAlwaysRequiresConfirmation() {
        when(catalog.itemsByCodes(context, Set.of("sua hanh nhanx"), true)).thenReturn(Map.of());
        when(items.searchV2(eq(137L), eq("user"), any(SearchRequest.class))).thenAnswer(call -> {
            SearchRequest input = call.getArgument(2);
            assertThat(input.page()).isZero();
            assertThat(input.size()).isEqualTo(50);
            if (input.keyword().equals("nhan")) {
                return new PageRecord(List.of(item("TPS-01")), 100, 0, 50);
            }
            return new PageRecord(List.of(), 0, 0, 50);
        });
        ItemMatches result = service.findItems(context, "sua hanh nhanx", 5);
        assertThat(result.matchMode()).isEqualTo(MatchMode.SUGGESTION);
        assertThat(result.selectionRequired()).isTrue();
        assertThat(result.candidatePoolLimited()).isTrue();
        assertThat(result.matchedQuery()).isEqualTo("nhan");
        assertThat(result.candidates().content()).hasSize(1);
    }

    @Test
    void ambiguousCaseInsensitiveCodesAreNotAutoSelected() {
        when(catalog.itemsByCodes(context, Set.of("tps"), true))
                .thenReturn(Map.of("TPS", item("TPS"), "tps", item("tps")));
        ItemMatches result = service.findItems(context, "tps", 5);
        assertThat(result.selectionRequired()).isTrue();
        assertThat(result.candidates().content()).hasSize(2);
    }

    @Test
    void emptyCandidatePoolDoesNotBecomeZeroStockOrProofOfMissingItem() {
        when(catalog.itemsByCodes(context, Set.of("unknown"), true)).thenReturn(Map.of());
        when(items.searchV2(eq(137L), eq("user"), any(SearchRequest.class)))
                .thenReturn(new PageRecord(List.of(), 0, 0, 50));
        ItemMatches result = service.findItems(context, "unknown", 5);
        assertThat(result.matchMode()).isEqualTo(MatchMode.NO_CANDIDATE);
        assertThat(result.selectionRequired()).isTrue();
        assertThat(result.candidates().content()).isEmpty();
        assertThat(result.guidance()).isNotEmpty();
    }

    private ItemDTO item(String code) {
        ItemDTO item = new ItemDTO();
        item.setId(1L);
        item.setCode(code);
        item.setName("Sữa hạnh nhân");
        item.setUnit("HOP");
        item.setCompanyId(137L);
        item.setStatus(1);
        return item;
    }
}
