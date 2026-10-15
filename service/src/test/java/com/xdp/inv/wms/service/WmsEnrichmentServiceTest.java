package com.xdp.inv.wms.service;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.service.WarehouseLocationService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.wms.request.dto.WmsOutboundSummaryDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.CategoryClient;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseLocationDTO;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsEnrichmentServiceTest {

    @Mock
    WarehouseLocationService warehouseLocationService;

    @Mock
    LotService lotService;
    @Mock
    ItemService itemService;
    @Mock
    SiteService siteService;
    @Mock
    WarehouseService warehouseService;

    @Mock
    CategoryClient categoryClient;

    @Mock
    ItemRepo itemRepo;

    @Mock
    WarehouseRepo warehouseRepo;

    @Mock
    WarehouseLocationRepo warehouseLocationRepo;

    @Mock
    LotMasterRepo lotMasterRepo;

    @Mock
    CategoryRepo categoryRepo;

    @InjectMocks
    WmsEnrichmentService service;

    @ParameterizedTest
    @ValueSource(strings = {"TRANSACTION", "LOT_TRANSACTION", "REQUEST_SYNC"})
    void legacySyncResolvesCodesAgainstLocalMasterData(String sourceType) {
        RequestContext context = RequestContext.of(137L, "tester");
        when(itemService.findMapByCodes(context, Set.of("ITEM-IN"))).thenReturn(Map.of(
                "ITEM-IN", ItemDTO.builder().id(10L).code("ITEM-LOCAL").build()));
        when(warehouseService.findMapByCodes(context, Set.of("WH-IN"))).thenReturn(Map.of(
                "WH-IN", WarehouseDTO.builder().id(30L).code("WH-LOCAL").build()));
        if (!"REQUEST_SYNC".equals(sourceType)) {
            when(siteService.findMapByCodes(context, Set.of("SITE-IN"))).thenReturn(Map.of(
                    "SITE-IN", SiteDTO.builder().id(20L).code("SITE-LOCAL").build()));
        }

        if ("LOT_TRANSACTION".equals(sourceType)) {
            LotTransactionDTO transaction = LotTransactionDTO.builder()
                    .itemCode("ITEM-IN").siteCode("SITE-IN").warehouseCode("WH-IN").build();
            service.enrichLotTransactionDTOs(context, List.of(transaction));
            assertEquals("ITEM-LOCAL", transaction.getItemCode());
            assertEquals("SITE-LOCAL", transaction.getSiteCode());
            assertEquals("WH-LOCAL", transaction.getWarehouseCode());
        } else {
            InvTransactionDTO transaction = InvTransactionDTO.builder()
                    .itemCode("ITEM-IN").siteCode("SITE-IN").warehouseCode("WH-IN").build();
            if ("REQUEST_SYNC".equals(sourceType)) {
                WmsRequestLine target = WmsRequestLine.builder().build();
                service.enrichRequestLinesFromDTOs(context, List.of(target), List.of(transaction));
                assertEquals(10L, target.getItemId());
                assertEquals(30L, target.getWarehouseId());
                verifyNoInteractions(siteService);
            } else {
                service.enrichTransactionDTOs(context, List.of(transaction));
                assertEquals("ITEM-LOCAL", transaction.getItemCode());
                assertEquals("SITE-LOCAL", transaction.getSiteCode());
                assertEquals("WH-LOCAL", transaction.getWarehouseCode());
            }
        }
        verify(itemService).findMapByCodes(context, Set.of("ITEM-IN"));
        verify(warehouseService).findMapByCodes(context, Set.of("WH-IN"));
        if (!"REQUEST_SYNC".equals(sourceType)) {
            verify(siteService).findMapByCodes(context, Set.of("SITE-IN"));
        }
        verifyNoMoreInteractions(itemService, siteService, warehouseService);
    }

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
        verify(itemService).findMapByCodes(context, Set.of("ITEM-001"));
        verify(siteService).findMapByCodes(context, Set.of("SITE-HCM"));
        verify(warehouseService).findMapByCodes(context, Set.of("WH-HCM"));
        verifyNoInteractions(categoryClient);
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

        when(itemService.findMapByIds(context, Set.of(10L))).thenReturn(Map.of(
                10L,
                ItemDTO.builder().id(10L).code("ITEM-001").name("Hàng 001").build()
        ));
        when(siteService.findMapByIds(context, Set.of(20L))).thenReturn(Map.of(
                20L,
                SiteDTO.builder().id(20L).code("SITE-HCM").build()
        ));
        when(warehouseService.findMapByIds(context, Set.of(30L))).thenReturn(Map.of(
                30L,
                WarehouseDTO.builder().id(30L).code("WH-HCM").build()
        ));
        when(warehouseLocationService.findMapByIds(context, Set.of(40L))).thenReturn(Map.of(
                40L,
                WarehouseLocationDTO.builder().id(40L).code("A-01").build()
        ));
        when(lotMasterRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(50L))).thenReturn(Stream.of(
                LotMaster.builder().id(50L).code("LOT-001").build()
        ));

        WmsOutboundSummaryDTO.Line duplicate = WmsOutboundSummaryDTO.Line.builder()
                .itemId(10L).siteId(20L).warehouseId(30L).locationId(40L).lotId(50L).build();
        WmsOutboundSummaryDTO.Line empty = WmsOutboundSummaryDTO.Line.builder().build();
        service.enrichMasterDataCodes(context, List.of(line, duplicate, empty));

        assertEquals("ITEM-001", line.getItemCode());
        assertEquals("Hàng 001", line.getItemName());
        assertEquals("SITE-HCM", line.getSiteCode());
        assertEquals("WH-HCM", line.getWarehouseCode());
        assertEquals("A-01", line.getLocationCode());
        assertEquals("LOT-001", line.getLotCode());
        assertEquals("ITEM-001", duplicate.getItemCode());
        assertEquals("A-01", duplicate.getLocationCode());
        assertNull(empty.getItemCode());
        assertNull(empty.getLocationCode());
        verify(itemService).findMapByIds(context, Set.of(10L));
        verify(siteService).findMapByIds(context, Set.of(20L));
        verify(warehouseService).findMapByIds(context, Set.of(30L));
        verify(warehouseLocationService).findMapByIds(context, Set.of(40L));
        verifyNoMoreInteractions(itemService, siteService, warehouseService, warehouseLocationService);
    }
}
