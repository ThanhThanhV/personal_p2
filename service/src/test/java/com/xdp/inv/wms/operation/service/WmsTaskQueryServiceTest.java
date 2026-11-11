package com.xdp.inv.wms.operation.service;

import com.xdp.inv.dto.projection.ReferenceQuantityProjection;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.wms.operation.dto.WmsPutAwaySourceHeaderDTO;
import com.xdp.inv.wms.operation.dto.WmsPutAwaySourceLineDTO;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.operation.service.query.WmsTaskQueryService;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WmsTaskQueryServiceTest {

    @Test
    void putAwayFiltersStockBeforePagingAndReusesItemBatchForAllQuantities() {
        InvHeaderRepo headers = mock(InvHeaderRepo.class);
        InvTransactionRepo transactions = mock(InvTransactionRepo.class);
        WmsTaskLineRepo taskLines = mock(WmsTaskLineRepo.class);
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items, sites, warehouses, locations);
        WmsTaskQueryService service = new WmsTaskQueryService(mock(WmsTaskRepo.class), taskLines,
                mock(WmsPickingExecutionRepo.class), mock(WmsRequestFulfillmentRepo.class), headers, transactions,
                mock(LotMasterRepo.class), catalog, mock(WmsConfigService.class));
        RequestContext context = RequestContext.of(137L, "tester");
        PageRequest pageable = PageRequest.of(0, 1);
        Set<Integer> excluded = Set.of(ApplicationConstants.STATUS_REJECTED, ApplicationConstants.STATUS_CANCELLED);
        when(headers.findPutAwaySourceItemIds(137L, "#", "GR", 1, excluded)).thenReturn(Set.of(100L, 101L, 102L));
        when(items.findMapByIds(137L, "tester", Set.of(100L, 101L, 102L))).thenReturn(Map.of(
                100L, ItemDTO.builder().id(100L).code("MD-100").stock(true).build(),
                101L, ItemDTO.builder().id(101L).stock(false).build(),
                102L, ItemDTO.builder().id(102L).stock(true).build()));
        when(headers.searchAvailablePutAwaySources(137L, "#", "GR", 1, "PUT_AWAY", excluded, excluded,
                "CANCELLED", ApplicationConstants.EPSILON, Set.of(100L, 102L), pageable))
                .thenReturn(new PageImpl<>(List.of(InvHeader.builder().id(10L).code("GR-10").build()), pageable, 3));
        AtomicBoolean closed = new AtomicBoolean();
        when(transactions.findPutAwaySourceLinesByHeaderIds(137L, Set.of(10L))).thenAnswer(call -> Stream.of(
                line(1L, 100L, "5.123456789012"), line(2L, 101L, "100"), line(3L, 102L, "1"))
                .onClose(() -> closed.set(true)));
        when(sites.findMapByIds(137L, "tester", Set.of(20L))).thenAnswer(call -> {
            assertThat(closed).isTrue();
            return Map.of(20L, SiteDTO.builder().id(20L).code("MD-SITE").build());
        });
        when(warehouses.findMapByIds(137L, "tester", Set.of(30L))).thenReturn(Map.of(
                30L, WarehouseDTO.builder().id(30L).code("MD-WH").build()));
        ReferenceQuantityProjection first = allocated(1L, "2.000000000001");
        ReferenceQuantityProjection exhausted = allocated(3L, "1");
        when(taskLines.sumAllocatedQuantityByReferenceIds(eq(137L), eq("PUT_AWAY"), eq(excluded), eq("CANCELLED"), anySet()))
                .thenAnswer(call -> Stream.of(first, exhausted));

        Page<WmsPutAwaySourceHeaderDTO> result = service.searchAvailablePutAwaySources(context, null, pageable);

        assertThat(result.getTotalElements()).isEqualTo(3);
        assertThat(result.getContent()).hasSize(1);
        WmsPutAwaySourceHeaderDTO header = result.getContent().getFirst();
        assertThat(header.getReceivedQuantity()).isEqualByComparingTo("6.123456789012");
        assertThat(header.getAllocatedQuantity()).isEqualByComparingTo("3.000000000001");
        assertThat(header.getAvailableQuantity()).isEqualByComparingTo("3.123456789011");
        assertThat(header.getAvailableLineCount()).isEqualTo(1);
        verify(items).findMapByIds(137L, "tester", Set.of(100L, 101L, 102L));
        verify(taskLines).sumAllocatedQuantityByReferenceIds(137L, "PUT_AWAY", excluded, "CANCELLED", Set.of(1L, 3L));
        verifyNoInteractions(locations);
    }

    private WmsPutAwaySourceLineDTO line(Long id, Long itemId, String quantity) {
        return WmsPutAwaySourceLineDTO.builder().id(id).headerId(10L).itemId(itemId).siteId(20L)
                .warehouseId(30L).receivedQuantity(new BigDecimal(quantity)).unit("BOX").build();
    }

    private ReferenceQuantityProjection allocated(Long id, String quantity) {
        ReferenceQuantityProjection result = mock(ReferenceQuantityProjection.class);
        when(result.getRefId()).thenReturn(id);
        when(result.getQuantity()).thenReturn(new BigDecimal(quantity));
        return result;
    }
}
