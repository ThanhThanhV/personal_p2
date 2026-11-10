package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.response.InvAuditResponse;
import com.xdp.inv.dto.response.InvAuditDetailResponse;
import com.xdp.inv.dto.response.ItemAuditDetail;
import com.xdp.inv.dto.search.InvAuditDetailSearch;
import com.xdp.inv.dto.search.InvAuditSearch;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.InvAuditRepo;
import com.xdp.inv.repository.InvAuditDetailRepo;
import com.xdp.inv.service.support.EntityReferenceResolver;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.request.StorageRequests;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.math.BigDecimal;
import static org.mockito.ArgumentMatchers.anySet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class InvAuditMdReadTest {

    @Test
    void detailsReuseMdBatchAndKeepIdPriorityStorageScopeSortAndPageCount() {
        InvAuditDetailResponse warehouse = InvAuditDetailResponse.builder().id(1L).itemId(10L).siteId(20L)
                .warehouseId(30L).lotId(501L).unit("BOX").available(BigDecimal.TEN).build();
        InvAuditDetailResponse located = InvAuditDetailResponse.builder().id(2L).itemId(10L).siteId(20L)
                .warehouseId(30L).locationId(40L).lotId(502L).unit("BOX").available(BigDecimal.ONE).build();
        InvAuditDetailResponse orphan = InvAuditDetailResponse.builder().id(3L).itemId(11L).siteId(20L)
                .warehouseId(30L).locationId(999L).lotId(503L).unit("EA").build();
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items, sites, warehouses, locations);
        InvAuditDetailRepo repository = mock(InvAuditDetailRepo.class);
        InvAuditService service = new InvAuditService(null, null, null, repository, null, catalog,
                null, null, null, null, null);
        RequestContext context = RequestContext.of(137L, "tester");
        when(repository.streamCatalogCandidates(eq(137L), eq(7L), eq("#"), eq("#"), eq(-1), eq(-1L), eq("#")))
                .thenAnswer(call -> Stream.of(orphan, located, warehouse));
        when(items.findMapByIds(137L, "tester", Set.of(10L, 11L))).thenReturn(Map.of(
                10L, ItemDTO.builder().id(10L).code("A").name("MD A").minOnHand(2).build(),
                11L, ItemDTO.builder().id(11L).code("B").name("MD B").build()));
        when(sites.findMapByIds(137L, "tester", Set.of(20L))).thenReturn(Map.of(20L,
                SiteDTO.builder().id(20L).code("SITE").build()));
        when(warehouses.findMapByIds(137L, "tester", Set.of(30L))).thenReturn(Map.of(30L,
                WarehouseDTO.builder().id(30L).siteId(20L).code("WH").build()));
        when(locations.findMapByIds(137L, "tester", Set.of(40L, 999L))).thenReturn(Map.of(40L,
                WarehouseLocationDTO.builder().id(40L).warehouseId(30L).code("LOC").build()));

        List<InvAuditDetailResponse> rows = service.loadCatalogDetails(context, 7L, "#",
                InvAuditDetailSearch.builder().siteId(20L).siteCode("WRONG").storageScope("LOCATION").build());

        assertThat(rows).containsExactly(located);
        assertThat(located.getItemName()).isEqualTo("MD A");
        assertThat(located.getMinOnHand()).isEqualTo(2);
        assertThat(located.getUnit()).isEqualTo("BOX");
        assertThat(located.getAvailable()).isEqualByComparingTo("1");
        assertThat(service.projectDetails(rows, ItemAuditDetail.class).getFirst().getLocationCode()).isEqualTo("LOC");
        verify(items).findMapByIds(137L, "tester", Set.of(10L, 11L));
        verify(sites).findMapByIds(137L, "tester", Set.of(20L));
        verify(warehouses).findMapByIds(137L, "tester", Set.of(30L));
        verify(locations).findMapByIds(137L, "tester", Set.of(40L, 999L));
        verifyNoMoreInteractions(items, sites, warehouses, locations);
    }

    @Test
    void siteScopeIsResolvedBeforePagingAndExistingDtoKeepsThePublicProjectionShape() {
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        ItemSharedService items = mock(ItemSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items,
                sites, warehouses, locations);
        InvAuditRepo repository = mock(InvAuditRepo.class);
        InvAuditService service = new InvAuditService(null, null, repository, null, null, catalog,
                null, null, mock(EntityReferenceResolver.class), null, null);
        RequestContext context = RequestContext.of(137L, "tester");
        when(repository.findCatalogDimensions(137L, -1L, -1L, -1L, -1, null, null))
                .thenReturn(List.<Object[]>of(new Object[]{null, 20L, 30L, 40L}));
        when(sites.findMapByIds(137L, "tester", Set.of(20L))).thenReturn(Map.of(20L,
                SiteDTO.builder().id(20L).code("MD-SITE").permission("READ_GROUP").build()));
        when(warehouses.findMapByIds(137L, "tester", Set.of(30L))).thenReturn(Map.of(30L,
                WarehouseDTO.builder().id(30L).code("MD-WH").build()));
        when(locations.findMapByIds(137L, "tester", Set.of(40L))).thenReturn(Map.of(40L,
                WarehouseLocationDTO.builder().id(40L).code("MD-LOC").build()));
        when(sites.checkRoles(eq(137L), eq("tester"), any(StorageRequests.LookupRequest.class)))
                .thenReturn(Map.of(20L, "member"));
        InvAuditResponse raw = new SpelAwareProxyProjectionFactory().createProjection(InvAuditResponse.class,
                Map.of("id", 1L, "code", "AUDIT", "siteId", 20L, "warehouseId", 30L, "locationId", 40L));
        PageRequest pageable = PageRequest.of(1, 1);
        when(repository.search(137L, "tester", Set.of(20L), "#", -1L, -1L, -1L, "#", null, null,
                Set.of("#"), -1, pageable)).thenReturn(new PageImpl<>(List.of(raw), pageable, 8));

        Page<InvAuditResponse> page = service.search(context, new InvAuditSearch(), pageable);

        assertThat(page.getTotalElements()).isEqualTo(8);
        assertThat(page.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getId()).isEqualTo(1L);
            assertThat(row.getSiteCode()).isEqualTo("MD-SITE");
            assertThat(row.getWarehouseCode()).isEqualTo("MD-WH");
            assertThat(row.getLocationCode()).isEqualTo("MD-LOC");
            ObjectMapper mapper = new ObjectMapper();
            assertThat(mapper.valueToTree(row).has("workflowConfig")).isFalse();
            assertThat(mapper.valueToTree(row).has("involves")).isFalse();
            assertThat(mapper.valueToTree(row).has("siteId")).isFalse();
        });
        verify(sites).findMapByIds(137L, "tester", Set.of(20L));
        verify(sites).checkRoles(eq(137L), eq("tester"), any(StorageRequests.LookupRequest.class));
        verify(warehouses).findMapByIds(137L, "tester", Set.of(30L));
        verify(locations).findMapByIds(137L, "tester", Set.of(40L));
        verifyNoMoreInteractions(sites, warehouses, locations);
        verifyNoInteractions(items);
    }
}
