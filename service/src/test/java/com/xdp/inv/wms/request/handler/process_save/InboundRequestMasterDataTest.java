package com.xdp.inv.wms.request.handler.process_save;

import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InboundRequestMasterDataTest {
    private static final RequestContext CONTEXT = RequestContext.of(137L, "tester");
    @Mock ItemService itemService;
    @Mock SiteService siteService;
    @Mock WarehouseService warehouseService;
    @Mock ItemClient itemClient;
    @Mock SiteClient siteClient;
    @Mock WarehouseClient warehouseClient;
    @InjectMocks InboundRequestProcessSaveHandler handler;

    @Test
    void acceptsLocalItemWithColdCacheAndNoRemoteLookup() {
        stubIds(item());
        assertTrue(handler.validate(CONTEXT, header(), List.of(line()), false).isEmpty());
        verifyNoInteractions(itemClient, siteClient, warehouseClient);
    }

    @Test
    void acceptsCodesWithoutIds() {
        WmsRequestLineDTO line = line();
        line.setItemId(null);
        line.setItemCode("IP_ZIMJI_001");
        line.setWarehouseId(null);
        line.setWarehouseCode("MLBEP0101");
        line.setSiteId(null);
        line.setSiteCode("06QTGINZA");
        when(itemService.findMapByCodes(CONTEXT, Set.of("IP_ZIMJI_001")))
                .thenReturn(Map.of("IP_ZIMJI_001", item()));
        when(warehouseService.findMapByCodes(CONTEXT, Set.of("MLBEP0101")))
                .thenReturn(Map.of("MLBEP0101", warehouse()));
        when(siteService.findMapByIds(CONTEXT, Set.of(20L)))
                .thenReturn(Map.of(20L, site()));
        when(siteService.findMapByCodes(CONTEXT, Set.of("06QTGINZA")))
                .thenReturn(Map.of("06QTGINZA", site()));

        assertTrue(handler.validate(CONTEXT, header(), List.of(line), false).isEmpty());
        assertEquals(10L, line.getItemId());
        verifyNoInteractions(itemClient, siteClient, warehouseClient);
    }

    @Test
    void resolvesItemCodeBeforeStaleId() {
        stubIds(item());
        WmsRequestLineDTO line = line();
        line.setItemCode("CURRENT");
        ItemDTO current = ItemDTO.builder().id(11L).code("CURRENT").unit("BAO").build();
        when(itemService.findMapByCodes(CONTEXT, Set.of("CURRENT")))
                .thenReturn(Map.of("CURRENT", current));

        assertTrue(handler.validate(CONTEXT, header(), List.of(line), false).isEmpty());
        assertEquals(11L, line.getItemId());
    }

    @Test
    void doesNotAcceptUnknownCodeUsingAnUnrelatedValidId() {
        stubIds(item());
        WmsRequestLineDTO line = line();
        line.setItemCode("UNKNOWN");
        assertTrue(handler.validate(CONTEXT, header(), List.of(line), false).get(1L)
                .stream().anyMatch(message -> "itemCode".equals(message.getField())));
    }

    @Test
    void acceptsActiveUnitConversionFromLocalItem() {
        ItemDTO item = item();
        item.setExchanges(List.of(ItemExchangeDTO.builder().fromUnit("BAO").toUnit("KG").build()));
        stubIds(item);
        WmsRequestLineDTO line = line();
        line.setUnit("KG");
        assertTrue(handler.validate(CONTEXT, header(), List.of(line), false).isEmpty());
    }

    @Test
    void stillRejectsInvalidUnit() {
        stubIds(item());
        WmsRequestLineDTO line = line();
        line.setUnit("INVALID");
        assertTrue(handler.validate(CONTEXT, header(), List.of(line), false).get(1L)
                .stream().anyMatch(message -> "unit".equals(message.getField())));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"0,item,6403", "1,service,6413", "1,asset,6413"})
    void invalidInventoryItemReturnsRowErrorOrNumericExceptionWithoutExtraLookups(int status, String type, String code) {
        ItemDTO inactive = item();
        inactive.setStatus(status);
        inactive.setItemType(type);
        stubIds(inactive);
        assertTrue(handler.validate(CONTEXT, header(), List.of(line()), false).get(1L)
                .stream().anyMatch(message -> "itemCode".equals(message.getField())));
        BusinessException error = assertThrows(BusinessException.class,
                () -> handler.validate(CONTEXT, header(), List.of(line()), true));
        assertEquals(code, error.getCode());
        assertArrayEquals(new Object[]{inactive.getCode()}, error.getArgs());
        verify(itemService, times(2)).findMapByIds(CONTEXT, Set.of(10L));
        verifyNoInteractions(itemClient, siteClient, warehouseClient);
    }

    @Test
    void rejectsItemAbsentFromCurrentCompanyWithoutConsultingCache() {
        when(warehouseService.findMapByIds(CONTEXT, Set.of(30L))).thenReturn(Map.of(30L, warehouse()));
        when(siteService.findMapByIds(CONTEXT, Set.of(20L))).thenReturn(Map.of(20L, site()));
        assertTrue(handler.validate(CONTEXT, header(), List.of(line()), false).get(1L)
                .stream().anyMatch(message -> "itemCode".equals(message.getField())));
        verify(itemService).findMapByIds(CONTEXT, Set.of(10L));
        verifyNoInteractions(itemClient, siteClient, warehouseClient);
    }

    @Test
    void databaseFailureIsNotDisguisedAsMissingItem() {
        IllegalStateException failure = new IllegalStateException("Database unavailable");
        when(itemService.findMapByIds(CONTEXT, Set.of(10L))).thenThrow(failure);
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> handler.validate(CONTEXT, header(), List.of(line()), false)));
    }

    @Test
    void missingItemMessagesIncludeLineAndCodeInAllLanguages() {
        for (Locale locale : List.of(Locale.ENGLISH, Locale.forLanguageTag("vi"), Locale.forLanguageTag("lo"))) {
            String template = ResourceBundle.getBundle("language/message", locale)
                    .getString("wms_request_line.validate.not_found.item_code");
            String message = new MessageFormat(template, locale).format(new Object[]{7, "IP_ZIMJI_001"});
            assertTrue(message.contains("7"));
            assertTrue(message.contains("IP_ZIMJI_001"));
            assertTrue(message.contains("cid"));
            assertFalse(message.contains("{0}"));
        }
    }

    private void stubIds(ItemDTO item) {
        when(itemService.findMapByIds(CONTEXT, Set.of(10L))).thenReturn(Map.of(10L, item));
        when(warehouseService.findMapByIds(CONTEXT, Set.of(30L))).thenReturn(Map.of(30L, warehouse()));
        when(siteService.findMapByIds(CONTEXT, Set.of(20L))).thenReturn(Map.of(20L, site()));
    }

    private ItemDTO item() {
        return ItemDTO.builder().id(10L).code("IP_ZIMJI_001").unit("BAO").build();
    }

    private WarehouseDTO warehouse() {
        return WarehouseDTO.builder().id(30L).code("MLBEP0101").siteId(20L).build();
    }

    private SiteDTO site() {
        return SiteDTO.builder().id(20L).code("06QTGINZA").build();
    }

    private WmsRequestHeaderDTO header() {
        return WmsRequestHeaderDTO.builder().type("REQ-GR").mode("DIRECT").build();
    }

    private WmsRequestLineDTO line() {
        return WmsRequestLineDTO.builder().lineNo(1).itemId(10L).siteId(20L)
                .warehouseId(30L).reqQuantity(1D).unit("BAO").build();
    }
}
