package com.xdp.inv.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.request.StorageRequests;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.search.LotSearch;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LotServiceMdReadTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "tester");
    private final LotMasterRepo repository = mock(LotMasterRepo.class);
    private final ItemSharedService items = mock(ItemSharedService.class);
    private final SiteSharedService sites = mock(SiteSharedService.class);
    private final WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
    private final WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
    private final MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items,
            sites, warehouses, locations);
    private final LotService service = new LotService(null, repository, null, null, null, null, catalog,
            null, null, null);

    @Test
    void rawLotCursorIsClosedBeforeMdLookupAndKeepsLedgerFields() {
        AtomicBoolean closed = new AtomicBoolean();
        LotMasterDTO raw = LotMasterDTO.builder().id(1L).itemId(10L).siteId(20L).warehouseId(30L)
                .locationId(40L).available(new BigDecimal("7.125")).unit("BOX").unitCost(BigDecimal.TEN).build();
        when(repository.getLotMasterDTOsByIds(137L, Set.of(1L), 1))
                .thenReturn(Stream.of(raw).onClose(() -> closed.set(true)));
        when(items.findMapByIds(137L, "tester", Set.of(10L))).thenAnswer(call -> {
            assertThat(closed).isTrue();
            return Map.of(10L, ItemDTO.builder().id(10L).code("MD-ITEM").unit("EA").build());
        });

        LotMasterDTO result = service.getLotMasterDTOByIds(CONTEXT, Set.of(1L)).get(1L);

        assertThat(result.getItemCode()).isEqualTo("MD-ITEM");
        assertThat(result.getWarehouseId()).isEqualTo(30L);
        assertThat(result.getAvailable()).isEqualByComparingTo("7.125");
        assertThat(result.getUnit()).isEqualTo("BOX");
        assertThat(result.getUnitCost()).isEqualByComparingTo("10");
        verify(items).findMapByIds(137L, "tester", Set.of(10L));
    }

    @Test
    void mdFailurePropagatesInsteadOfReturningAMissingLot() {
        when(repository.findById(137L, 1L)).thenReturn(Optional.of(LotMasterDTO.builder().id(1L).itemId(10L).build()));
        when(items.findMapByIds(137L, "tester", Set.of(10L))).thenThrow(new IllegalStateException("MD unavailable"));

        assertThatThrownBy(() -> service.findById(CONTEXT, 1L)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void searchResolvesOwnerScopeBeforeQueryAndFiltersConcatenationBeforePageAndCount() {
        SiteDTO site = SiteDTO.builder().id(20L).code("SITE").name("Plant").permission("READ_ONLY").build();
        when(sites.list(eq(137L), eq("tester"), any(StorageRequests.SearchRequest.class))).thenReturn(List.of(site));
        when(sites.checkRoles(eq(137L), eq("tester"), any(StorageRequests.LookupRequest.class)))
                .thenReturn(Map.of(20L, "member"));
        when(sites.findMapByIds(137L, "tester", Set.of(20L))).thenReturn(Map.of(20L, site));
        when(items.findMapByIds(137L, "tester", Set.of(10L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).code("ITEM").name("Item name").build()));
        when(warehouses.findMapByIds(137L, "tester", Set.of(30L))).thenReturn(Map.of(30L,
                WarehouseDTO.builder().id(30L).siteId(20L).code("WH").name("Warehouse").build()));
        when(locations.findMapByIds(137L, "tester", Set.of(40L))).thenReturn(Map.of(40L,
                WarehouseLocationDTO.builder().id(40L).warehouseId(30L).code("LOC").name("Position")
                        .pathName("Warehouse||Position").build()));
        when(repository.streamSearchCandidates(eq(137L), eq("tester"), anySet(), anySet(), anySet(), anySet(),
                anySet(), eq("#"), any(), any(), any(), any(), eq(-1), eq(Set.of(-2L)), eq(Set.of(20L))))
                .thenReturn(Stream.of(lot(1L), lot(2L), lot(3L)));
        LotSearch search = LotSearch.builder().keyword("PlantWH").build();

        Page<LotMasterResponse> page = service.search(CONTEXT, search, PageRequest.of(1, 1));

        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getId()).isEqualTo(2L);
            assertThat(row.getItemName()).isEqualTo("Item name");
            assertThat(row.getLocationName()).isEqualTo("Warehouse > Position");
            assertThat(row.getAvailable()).isEqualByComparingTo("7");
        });
        verify(repository).streamSearchCandidates(eq(137L), eq("tester"), eq(Set.of(-1L)), eq(Set.of(-1L)),
                eq(Set.of(-1L)), eq(Set.of(-1L)), eq(Set.of("#")), eq("#"), any(), any(), any(), any(),
                eq(-1), eq(Set.of(-2L)), eq(Set.of(20L)));
    }

    @Test
    void nullCatalogKeysRemainInJsonForWarehouseLevelLots() {
        LotMasterResponse response = new LotMasterResponse();
        response.setId(1L);
        ObjectMapper mapper = new ObjectMapper().setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);

        assertThat(mapper.valueToTree(response).has("locationId")).isTrue();
        assertThat(mapper.valueToTree(response).get("locationCode").isNull()).isTrue();
        assertThat(mapper.valueToTree(response).get("itemName").isNull()).isTrue();
    }

    private LotMaster lot(Long id) {
        return LotMaster.builder().id(id).companyId(137L).code("LOT-" + id).itemId(10L).siteId(20L)
                .warehouseId(30L).locationId(40L).available(new BigDecimal("7")).status(1).unit("BOX").build();
    }
}
