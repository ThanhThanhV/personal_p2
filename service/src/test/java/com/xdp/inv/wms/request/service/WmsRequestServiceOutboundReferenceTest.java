package com.xdp.inv.wms.request.service;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.service.WarehouseLocationService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.request.dto.WmsRequestLineRefDTO;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WmsRequestServiceOutboundReferenceTest {
    @Mock
    WmsRequestHeaderRepo requestHeaderRepo;
    @Mock
    WmsRequestLineRepo requestLineRepo;
    @Mock
    ItemService itemService;
    @Mock
    SiteService siteService;
    @Mock
    WarehouseService warehouseService;
    @Mock
    WarehouseLocationService warehouseLocationService;
    @InjectMocks
    WmsRequestService service;

    @Test
    void requestDetailsResolveBothSidesFromLocalMasterDataInBatch() {
        RequestContext context = RequestContext.of(137L, "tester");
        WmsRequestHeader header = WmsRequestHeader.builder().id(1L).companyId(137L)
                .code("REQ-TRANSFER-1").type("REQ-TRANSFER").build();
        WmsRequestLine line = WmsRequestLine.builder().id(2L).itemId(10L).siteId(20L).toSiteId(21L)
                .warehouseId(30L).toWarehouseId(31L).locationId(40L).toLocationId(41L)
                .reqQuantity(BigDecimal.ONE).build();
        WmsRequestLine second = WmsRequestLine.builder().id(3L).itemId(10L).siteId(20L)
                .warehouseId(30L).reqQuantity(BigDecimal.ONE).build();
        when(requestHeaderRepo.findByCompanyIdAndId(137L, 1L)).thenReturn(Optional.of(header));
        when(requestLineRepo.findByCompanyIdAndRequestCode(137L, header.getCode())).thenReturn(List.of(line, second));
        when(itemService.findMapByIds(context, Set.of(10L))).thenReturn(Map.of(
                10L, ItemDTO.builder().id(10L).code("ITEM-LOCAL").name("Hàng nội bộ").build()));
        when(siteService.findMapByIds(context, Set.of(20L, 21L))).thenReturn(Map.of(
                20L, SiteDTO.builder().id(20L).code("SITE-FROM").build(),
                21L, SiteDTO.builder().id(21L).code("SITE-TO").build()));
        when(warehouseService.findMapByIds(context, Set.of(30L, 31L))).thenReturn(Map.of(
                30L, WarehouseDTO.builder().id(30L).code("WH-FROM").build(),
                31L, WarehouseDTO.builder().id(31L).code("WH-TO").build()));
        when(warehouseLocationService.findMapByIds(context, Set.of(40L, 41L))).thenReturn(Map.of(
                40L, WarehouseLocationDTO.builder().id(40L).code("LOC-FROM").build(),
                41L, WarehouseLocationDTO.builder().id(41L).code("LOC-TO").build()));

        var response = service.getRequestDetail(context, 1L, false);

        assertEquals(2, response.getLines().size());
        var row = response.getLines().getFirst();
        assertEquals("ITEM-LOCAL", row.getItemCode());
        assertEquals("SITE-FROM", row.getSiteCode());
        assertEquals("SITE-TO", row.getToSiteCode());
        assertEquals("WH-FROM", row.getWarehouseCode());
        assertEquals("WH-TO", row.getToWarehouseCode());
        assertEquals("LOC-FROM", row.getLocationCode());
        assertEquals("LOC-TO", row.getToLocationCode());
        assertNull(response.getLines().get(1).getLocationCode());
        verify(itemService).findMapByIds(context, Set.of(10L));
        verify(siteService).findMapByIds(context, Set.of(20L, 21L));
        verify(warehouseService).findMapByIds(context, Set.of(30L, 31L));
        verify(warehouseLocationService).findMapByIds(context, Set.of(40L, 41L));
        verifyNoMoreInteractions(itemService, siteService, warehouseService, warehouseLocationService);
    }

    @Test
    void outboundReferenceKeepsOfficialWarehouseLotWhenThereIsNoPhysicalLocation() {
        var execution = WmsPickingExecution.builder()
                .id(1L).requestLineId(2L).requestAllocationId(3L).lotId(4L).quantity(BigDecimal.ONE).build();
        var requestLine = WmsRequestLineRefDTO.builder().id(2L).build();
        var lot = LotMaster.builder().id(4L).code("LOT-4").build();
        WmsRequestLineRefDTO row = ReflectionTestUtils.invokeMethod(service,
                "toOutboundPickingLine", requestLine, execution, null, Map.of(), lot, BigDecimal.ONE);
        assertNotNull(row);
        assertEquals(4L, row.getLotId());
        assertEquals("LOT-4", row.getLotCode());
        assertNull(row.getFromLocationId());
        assertNull(row.getInventoryLocationId());
        assertEquals(1D, row.getAvailableQuantity());
    }
}
