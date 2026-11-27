package com.xdp.inv.handler.import_data.gi;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.InvAccountingService;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.text.MessageFormat;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.ResourceBundle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class GiImportStockDiagnosticsTest {

    @Test
    void importDoesNotCreateMovementForAnUnusedZeroQuantityLot() {
        RequestContext context = RequestContext.builder().companyId(137L)
                .requestTime(Instant.parse("2026-11-19T08:00:00Z")).build();
        MdItemExchangeService exchanges = mock(MdItemExchangeService.class);
        when(exchanges.convertQuantity(any(RequestContext.class), anyString(), anyString(), anyString(),
                any(BigDecimal.class), any())).thenAnswer(call -> call.getArgument(4));
        LotService lots = new LotService(null, null, null, null, null, exchanges, null, null, null, null);
        GiImportHandler handler = new GiImportHandler();
        ReflectionTestUtils.setField(handler, "lotService", lots);
        ReflectionTestUtils.setField(handler, "itemWarehouseService", mock(ItemWarehouseService.class));
        ReflectionTestUtils.setField(handler, "invAccountingService", mock(InvAccountingService.class));
        ExecuteErpMdService erp = mock(ExecuteErpMdService.class);
        when(erp.getTransByCode(context, "IN004")).thenReturn(new TransCoaDTO());
        ReflectionTestUtils.setField(handler, "executeErpMdService", erp);

        InvHeaderDTO header = InvHeaderDTO.builder().id(3L).transaction("GI").transCode("IN004")
                .transDate(context.getRequestTime()).build();
        InvTransactionDTO line = InvTransactionDTO.builder().id(2L).checkId(2L).itemId(10L).itemCode("ITEM")
                .siteId(20L).warehouseId(30L).quantity(new BigDecimal("5")).baseQuantity(new BigDecimal("5"))
                .unit("KG").unitBase("KG").pricingMethod("LOT")
                .lotMasterDTOs(List.of(LotMasterDTO.builder().id(999L).quantity(BigDecimal.ZERO).build(),
                        LotMasterDTO.builder().id(1L).quantity(new BigDecimal("5")).build())).build();
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getItemDTOMap().put("ITEM", ItemDTO.builder().id(10L).code("ITEM").unit("KG").build());
        refs.setLotMasterDTOs(List.of(LotMasterDTO.builder().id(1L).code("LOT-1").itemId(10L)
                .itemCode("ITEM").siteId(20L).warehouseId(30L).unit("KG").quantity(BigDecimal.TEN)
                .available(BigDecimal.TEN).unitCost(BigDecimal.TEN).build()));
        ImportErrors errors = new ImportErrors();

        handler.processBusinessTransaction(context, header, line, refs, errors);

        assertThat(errors.hasError()).isFalse();
        assertThat(refs.getLotTransactionDTOMap().values()).singleElement().satisfies(row -> {
            assertThat(row.getLotId()).isEqualTo(1L);
            assertThat(row.getQuantity()).isEqualByComparingTo("5");
            assertThat(row.getAction()).isEqualTo("GI");
        });
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void reportsMissingBucketOrAvailableQuantityOnOriginalImportRow(boolean hasStock, boolean hasLocation) {
        GiImportHandler handler = new GiImportHandler();
        ItemWarehouseService warehouseService = mock(ItemWarehouseService.class, CALLS_REAL_METHODS);
        LotService lotService = mock(LotService.class);
        when(lotService.processUpdateLot(any(), anyBoolean(), anyMap(), any(InvTransactionDTO.class),
                any(), any(), any(InvHeaderDTO.class), any())).thenReturn(BigDecimal.ZERO);
        ReflectionTestUtils.setField(handler, "itemWarehouseService", warehouseService);
        ReflectionTestUtils.setField(handler, "lotService", lotService);

        InvTransactionDTO line = InvTransactionDTO.builder().checkId(51812L).itemId(20L).itemCode("TPS20091")
                .siteId(30L).siteCode("06QTMELLOW").warehouseId(40L).warehouseCode("MLBEP0101")
                .locationCode(hasLocation ? "LOC-A" : null)
                .unit("KG").unitBase("KG").quantity(new BigDecimal("2.17")).build();
        RefTransactionResponse response = new RefTransactionResponse();
        response.setItemWarehouseDTOMap(new HashMap<>());
        if (hasStock) {
            response.getItemWarehouseDTOMap().put(warehouseService.buildItemWarehouseKey(line),
                    ItemWarehouseDTO.builder().available(new BigDecimal("1.570000")).build());
        }

        ImportErrors errors = new ImportErrors();
        ResourceBundle vietnamese = ResourceBundle.getBundle("language/message_vi");
        try (MockedStatic<MessageContext> messages = mockStatic(MessageContext.class)) {
            messages.when(() -> MessageContext.getMessage(any(), any(Object[].class)))
                    .thenAnswer(call -> MessageFormat.format(vietnamese.getString(call.getArgument(0)),
                            (Object[]) call.getArgument(1)));
            handler.processBusinessTransaction(RequestContext.of(137L, "test"), new InvHeaderDTO(),
                    line, response, errors);
        }
        assertThat(errors.getTransactions()).containsOnlyKeys(51812L);
        assertThat(errors.getTransactions().get(51812L)).singleElement().satisfies(error -> {
            assertThat(error.getField()).isEqualTo("available");
            assertThat(error.getMessage()).contains("TPS20091", "06QTMELLOW", "MLBEP0101", "2.17 KG")
                    .contains(hasStock ? "tồn khả dụng khi import 1.57 KG" : "chưa có bản ghi tồn");
            assertThat(error.getMessage().contains("vị trí")).isEqualTo(hasLocation);
            assertThat(error.getMessage().contains("LOC-A")).isEqualTo(hasLocation);
        });
    }
}
