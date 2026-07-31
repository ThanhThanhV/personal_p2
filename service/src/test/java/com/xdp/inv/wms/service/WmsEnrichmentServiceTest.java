package com.xdp.inv.wms.service;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.LotService;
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

@ExtendWith(MockitoExtension.class)
class WmsEnrichmentServiceTest {

    @Mock WarehouseLocationService warehouseLocationService;

    @Mock LotService lotService;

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
