package com.xdp.inv.wms.service;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.service.WarehouseLocationService;
import com.xdp.inv.wms.request.dto.WmsOutboundSummaryDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.CategoryClient;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.client.WarehouseLocationClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class WmsEnrichmentServiceTest {

    @Mock WarehouseLocationService warehouseLocationService;

    @Mock LotService lotService;
    @Mock ItemService itemService;
    @Mock SiteService siteService;
    @Mock WarehouseService warehouseService;

    @Mock SiteClient siteClient;

    @Mock WarehouseClient warehouseClient;

    @Mock ItemClient itemClient;

    @Mock WarehouseLocationClient warehouseLocationClient;

    @Mock CategoryClient categoryClient;

    @Mock ItemRepo itemRepo;

    @Mock WarehouseRepo warehouseRepo;

    @Mock WarehouseLocationRepo warehouseLocationRepo;

    @Mock LotMasterRepo lotMasterRepo;

    @Mock CategoryRepo categoryRepo;

    @InjectMocks WmsEnrichmentService service;

    @Test
    void requestSaveUsesLocalMasterDataInsteadOfRemoteCache() {
        RequestContext context = RequestContext.of(137L, "tester");
        WmsRequestLineDTO source = WmsRequestLineDTO.builder()
                .itemId(999L).itemCode("ITEM-001").siteCode("SITE-HCM")
                .warehouseCode("WH-HCM").build();
        WmsRequestLine target = WmsRequestLine.builder().itemId(999L).build();
        when(itemService.findMapByCodes(context, Set.of("ITEM-001"))).thenReturn(Map.of(
                "ITEM-001", ItemDTO.builder().id(10L).code("ITEM-001").itemType("GOODS").build()));
        when(siteService.findMapByCodes(context, Set.of("SITE-HCM"))).thenReturn(Map.of(
                "SITE-HCM", SiteDTO.builder().id(20L).code("SITE-HCM").build()));
        when(warehouseService.findMapByCodes(context, Set.of("WH-HCM"))).thenReturn(Map.of(
                "WH-HCM", WarehouseDTO.builder().id(30L).code("WH-HCM").siteId(20L).build()));

        service.enrichRequestLinesFromLineDTOs(context, List.of(target), List.of(source));

        assertEquals(10L, target.getItemId());
        assertEquals(20L, target.getSiteId());
        assertEquals(30L, target.getWarehouseId());
        assertEquals("GOODS", target.getItemType());
        verifyNoInteractions(itemClient, siteClient, warehouseClient, categoryClient);
    }

    @Test
    void enrichesAllMasterCodesFromIdsInBatch() {
        RequestContext context = RequestContext.of(1L, "tester");
        WmsOutboundSummaryDTO.Line line = WmsOutboundSummaryDTO.Line.builder()
                .itemId(10L)
                .siteId(20L)
                .warehouseId(30L)
                .locationId(40L)
                .lotId(50L)
                .build();

        when(itemClient.getMapByID(context, Set.of(10L))).thenReturn(Map.of(
                10L,
                ItemDTO.builder().id(10L).code("ITEM-001").name("Hàng 001").build()
        ));
        when(siteClient.getMapByID(context, Set.of(20L))).thenReturn(Map.of(
                20L,
                SiteDTO.builder().id(20L).code("SITE-HCM").build()
        ));
        when(warehouseClient.getMapByID(context, Set.of(30L))).thenReturn(Map.of(
                30L,
                WarehouseDTO.builder().id(30L).code("WH-HCM").build()
        ));
        when(warehouseLocationClient.getMapByID(context, Set.of(40L))).thenReturn(Map.of(
                40L,
                WarehouseLocationDTO.builder().id(40L).code("A-01").build()
        ));
        when(lotMasterRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(50L))).thenReturn(Stream.of(
                LotMaster.builder().id(50L).code("LOT-001").build()
        ));

        service.enrichMasterDataCodes(context, List.of(line));

        assertEquals("ITEM-001", line.getItemCode());
        assertEquals("Hàng 001", line.getItemName());
        assertEquals("SITE-HCM", line.getSiteCode());
        assertEquals("WH-HCM", line.getWarehouseCode());
        assertEquals("A-01", line.getLocationCode());
        assertEquals("LOT-001", line.getLotCode());
    }
}
