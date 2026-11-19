package com.xdp.inv.handler.import_data.gi;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.StockLimitService;
import com.xdp.inv.dto.response.StockLimitResult.Mode;
import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.text.MessageFormat;
import java.util.HashMap;
import java.util.Map;
import java.util.ResourceBundle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

class GiImportStockDiagnosticsTest {

    @ParameterizedTest
    @CsvSource({"BLOCK,true", "WARN,false"})
    void previousRowErrorDoesNotHideCurrentMinimumViolation(String mode, boolean blocked) {
        RequestContext context = RequestContext.of(137L, "test");
        GiImportHandler handler = new GiImportHandler();
        ItemWarehouseService warehouseService = mock(ItemWarehouseService.class, CALLS_REAL_METHODS);
        LotService lots = mock(LotService.class);
        ExecuteErpMdService accounting = mock(ExecuteErpMdService.class);
        when(lots.processUpdateLot(any(), anyBoolean(), anyMap(), any(InvTransactionDTO.class),
                any(), any(), any(InvHeaderDTO.class), any())).thenReturn(BigDecimal.ZERO);
        ReflectionTestUtils.setField(handler, "itemWarehouseService", warehouseService);
        ReflectionTestUtils.setField(handler, "lotService", lots);
        ReflectionTestUtils.setField(handler, "executeErpMdService", accounting);
        ItemDTO item = ItemDTO.builder().id(20L).code("A").unit("KG").minOnHand(100).build();
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getItemDTOMap().put("A", item);
        StockLimitService.Check check = new StockLimitService.Check(Mode.valueOf(mode), context,
                mock(MdItemExchangeService.class));
        check.addStock(BaseTransactionDTO.builder().itemCode("A").unit("KG").quantity(new BigDecimal("100")).build(),
                Map.of("A", item));
        refs.setStockLimitCheck(check);
        InvTransactionDTO row = InvTransactionDTO.builder().checkId(2L).itemId(20L).itemCode("A")
                .siteCode("S").warehouseCode("W").unit("KG").unitBase("KG").quantity(BigDecimal.TEN).build();
        refs.getItemWarehouseDTOMap().put(warehouseService.buildItemWarehouseKey(row),
                ItemWarehouseDTO.builder().available(new BigDecimal("1000")).build());
        ImportErrors errors = new ImportErrors();
        errors.addTransactionText(1L, "quantity", "Previous row error");
        ResourceBundle vietnamese = ResourceBundle.getBundle("language/message_vi");
        try (MockedStatic<MessageContext> messages = mockStatic(MessageContext.class)) {
            messages.when(() -> MessageContext.getMessage(any(), any(Object[].class)))
                    .thenAnswer(call -> MessageFormat.format(vietnamese.getString(call.getArgument(0)),
                            (Object[]) call.getArgument(1)));
            handler.processBusinessTransaction(context, new InvHeaderDTO(), row, refs, errors);
        }
        assertThat(errors.getTransactions().containsKey(2L)).isEqualTo(blocked);
        if (blocked) assertThat(errors.getTransactions().get(2L)).singleElement().satisfies(error -> {
            assertThat(error.getField()).isEqualTo("quantity");
            assertThat(error.getMessage()).contains("A", "90", "100");
        });
        else assertThat(check.result().getViolations()).singleElement().satisfies(warning ->
                assertThat(warning.afterQuantity()).isEqualByComparingTo("90"));
        verifyNoInteractions(accounting);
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
