package com.xdp.inv.handler.sync_calculation;

import com.xdp.inv.service.ItemExchangeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionTransferDTO;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.ItemWarehouseService;
import com.xdp.inv.service.ItemSiteService;
import com.xdp.inv.handler.sync_calculation.gr.GRCalculationHandler;
import com.xdp.inv.handler.sync_calculation.gi.GICalculationHandler;
import com.xdp.inv.handler.sync_calculation.adjust.AdjustCalculationHandler;
import com.xdp.inv.handler.sync_calculation.transfer.TransferV2CalculationHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Connection;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AbstractCalculationHandlerUnitValidationTest {

    private final ExposedCalculationHandler handler = new ExposedCalculationHandler();

    @Test
    void shouldNormalizeCalculationUnits() {
        InvTransactionDTO row = InvTransactionDTO.builder()
                .unit(" kg ")
                .unitBase(" ea ")
                .build();

        Map<String, Object> validate = handler.validateUnit(
                row, new HashMap<>(Map.of("status", "success")), false
        );

        assertThat(validate.get("status")).isEqualTo("success");
        assertThat(row.getUnit()).isEqualTo("KG");
        assertThat(row.getUnitBase()).isEqualTo("EA");
    }

    @Test
    void shouldReturnValidationMessageWhenThrowIsDisabled() {
        InvTransactionDTO row = InvTransactionDTO.builder().unit("A B").build();

        Map<String, Object> validate = handler.validateUnit(
                row, new HashMap<>(Map.of("status", "success")), false
        );

        assertThat(validate.get("status")).isEqualTo("error");
        assertThat(validate.get("messages")).asList().isNotEmpty();
    }

    @Test
    void shouldThrowWhenThrowModeIsEnabled() {
        InvTransactionDTO row = InvTransactionDTO.builder().unit("H\u1ED8P").build();

        assertThatThrownBy(() -> handler.validateUnit(
                row, new HashMap<>(Map.of("status", "success")), true
        )).isInstanceOf(BusinessException.class);
    }

    @Test
    void shouldUseCompleteStoredSnapshotWithoutConvertingAgain() {
        ItemExchangeService exchangeService = mock(ItemExchangeService.class);
        handler.setExchangeService(exchangeService);
        InvTransactionDTO row = InvTransactionDTO.builder()
                .itemId(10L)
                .unit("BOX")
                .quantity(new BigDecimal("2"))
                .unitBase("EA")
                .baseQuantity(new BigDecimal("20"))
                .build();

        BigDecimal result = handler.resolveBase(
                mock(RequestContext.class), row, ItemDTO.builder().id(10L).unit("PCS").build(), true);

        assertThat(result).isEqualByComparingTo("20");
        assertThat(row.getUnitBase()).isEqualTo("EA");
        verifyNoInteractions(exchangeService);
    }

    @Test
    void shouldFallbackToCurrentItemUnitWhenSnapshotIsIncomplete() {
        ItemExchangeService exchangeService = mock(ItemExchangeService.class);
        RequestContext context = mock(RequestContext.class);
        handler.setExchangeService(exchangeService);
        InvTransactionDTO row = InvTransactionDTO.builder()
                .itemId(10L)
                .unit("BOX")
                .quantity(new BigDecimal("2"))
                .baseQuantity(new BigDecimal("999"))
                .build();
        ItemDTO item = ItemDTO.builder().id(10L).companyId(7L).unit("EA").status(1).build();
        when(exchangeService.convertQuantity(10L, "BOX", "EA", new BigDecimal("2"), item))
                .thenReturn(new BigDecimal("20"));

        BigDecimal result = handler.resolveBase(context, row, item, true);

        assertThat(result).isEqualByComparingTo("20");
        assertThat(row.getUnitBase()).isEqualTo("EA");
        assertThat(row.getBaseQuantity()).isEqualByComparingTo("20");
        verify(exchangeService).convertQuantity(10L, "BOX", "EA", new BigDecimal("2"), item);
        verifyNoMoreInteractions(exchangeService);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("inventoryItemCases")
    void invalidItemBlocksEveryCalculationBeforeStockChangesEvenWithCompleteSnapshot(
            String type, boolean isThrow, int status, String itemType, String code) {
        AbstractCalculationHandler calculation = switch (type) {
            case "GR" -> new GRCalculationHandler();
            case "GI" -> new GICalculationHandler();
            case "ADJ-IN" -> new AdjustCalculationHandler();
            default -> new TransferV2CalculationHandler();
        };
        RequestContext context = RequestContext.of(10L, "test");
        ItemService itemService = mock(ItemService.class);
        ItemWarehouseService warehouses = mock(ItemWarehouseService.class);
        ItemExchangeService exchanges = mock(ItemExchangeService.class);
        ReflectionTestUtils.setField(calculation, "itemService", itemService);
        ReflectionTestUtils.setField(calculation, "configService", mock(ConfigService.class));
        ReflectionTestUtils.setField(calculation, "lotService", mock(LotService.class));
        com.xdp.inv.repository.LotTransactionRepo lotTransactions = mock(com.xdp.inv.repository.LotTransactionRepo.class);
        when(lotTransactions.findStandardCostSnapshotsByLotIds(eq(10L), anySet()))
                .thenAnswer(call -> java.util.stream.Stream.empty());
        ReflectionTestUtils.setField(calculation, "lotTransactionRepo", lotTransactions);
        ReflectionTestUtils.setField(calculation, "itemWarehouseService", warehouses);
        ReflectionTestUtils.setField(calculation, "itemExchangeService", exchanges);
        when(itemService.findMapByIds(context, Set.of(10L))).thenReturn(Map.of(10L,
                ItemDTO.builder().id(10L).code("ITEM-01").unit("EA").status(status).itemType(itemType).build()));
        InvTransactionDTO transaction = InvTransactionDTO.builder().id(1L).itemId(10L).itemCode("ITEM-01")
                .unit("EA").unitBase("EA").quantity(BigDecimal.ONE).baseQuantity(BigDecimal.ONE)
                .pricingMethod("FIFO").build();
        LotTransactionDTO source = LotTransactionDTO.builder().id(2L).invTransactionId(1L).itemId(10L)
                .refCode("TRF-1").refType("source").lotId(3L).unit("EA").unitBase("EA")
                .quantity(BigDecimal.ONE).baseQuantity(BigDecimal.ONE).pricingMethod("FIFO").build();
        LotTransactionDTO target = LotTransactionDTO.builder().id(4L).invTransactionId(1L).itemId(10L)
                .refCode("TRF-1").refType("target").unit("EA").unitBase("EA")
                .quantity(BigDecimal.ONE).baseQuantity(BigDecimal.ONE).pricingMethod("FIFO").build();
        CalculationResult result = CalculationResult.builder().validate(new HashMap<>(Map.of("status", "success")))
                .invTransactions(List.of(transaction))
                .lotTransactions(type.equals("TRANSFER") ? List.of(source, target) : List.of(source)).build();
        InvHeaderDTO header = InvHeaderDTO.builder().id(1L).transaction(type).type("DIRECT").build();
        Object[] calculationArgs = "GR".equals(type)
                ? new Object[]{context, header, result, false, isThrow, false}
                : new Object[]{context, header, result, false, isThrow};

        if (isThrow) {
            assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(calculation, "processCalculation",
                    calculationArgs))
                    .isInstanceOfSatisfying(BusinessException.class,
                            error -> assertThat(error.getCode()).isEqualTo(code));
        } else {
            ReflectionTestUtils.invokeMethod(calculation, "processCalculation", calculationArgs);
            assertThat(result.getValidate().get("status")).isEqualTo("error");
        }
        verify(itemService, times(1)).findMapByIds(context, Set.of(10L));
        verifyNoInteractions(warehouses, exchanges);
    }

    static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> inventoryItemCases() {
        return java.util.stream.Stream.of("GR", "GI", "ADJ-IN", "TRANSFER")
                .flatMap(type -> java.util.stream.Stream.of(true, false).flatMap(isThrow ->
                        java.util.stream.Stream.of(
                                org.junit.jupiter.params.provider.Arguments.of(type, isThrow, 0, "item", "6403"),
                                org.junit.jupiter.params.provider.Arguments.of(type, isThrow, 1, "service", "6413"),
                                org.junit.jupiter.params.provider.Arguments.of(type, isThrow, 1, "asset", "6413"))));
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("transferTargetCases")
    void invalidTransferTargetIsLoadedInSameBatchAndBlocksStockChanges(
            boolean nestedTarget, boolean isThrow, int status, String type, String code) {
        TransferV2CalculationHandler calculation = new TransferV2CalculationHandler();
        RequestContext context = RequestContext.of(10L, "test");
        ItemService items = mock(ItemService.class);
        ItemWarehouseService warehouses = mock(ItemWarehouseService.class);
        ItemSiteService sites = mock(ItemSiteService.class);
        LotService lots = mock(LotService.class);
        ReflectionTestUtils.setField(calculation, "itemService", items);
        ReflectionTestUtils.setField(calculation, "configService", mock(ConfigService.class));
        ReflectionTestUtils.setField(calculation, "itemExchangeService", mock(ItemExchangeService.class));
        ReflectionTestUtils.setField(calculation, "itemWarehouseService", warehouses);
        ReflectionTestUtils.setField(calculation, "itemSiteService", sites);
        ReflectionTestUtils.setField(calculation, "lotService", lots);
        ItemDTO sourceItem = ItemDTO.builder().id(10L).code("SOURCE-ITEM").unit("EA").status(1).build();
        ItemDTO targetItem = ItemDTO.builder().id(20L).code("TARGET-ITEM").unit("EA").status(status).itemType(type).build();
        when(items.findMapByIds(context, Set.of(10L))).thenReturn(Map.of(10L, sourceItem));
        when(items.findMapByIds(context, Set.of(10L, 20L))).thenReturn(Map.of(10L, sourceItem, 20L, targetItem));
        LotTransactionDTO source = LotTransactionDTO.builder().id(1L).itemId(10L)
                .refCode("TRF-1").refType("source").lotId(3L).unit("EA").unitBase("EA")
                .quantity(BigDecimal.ONE).baseQuantity(BigDecimal.ONE).pricingMethod("FIFO").build();
        LotTransactionDTO target = LotTransactionDTO.builder().id(2L).itemId(20L)
                .refCode("TRF-1").refType("target").unit("EA").unitBase("EA")
                .quantity(BigDecimal.ONE).baseQuantity(BigDecimal.ONE).pricingMethod("FIFO").build();
        if (nestedTarget) {
            source.setLotTransactionTransferDTO(LotTransactionTransferDTO.builder().id(2L).itemId(20L)
                    .refCode("TRF-1").refType("target").unit("EA").quantity(BigDecimal.ONE).build());
        }
        CalculationResult result = CalculationResult.builder().validate(new HashMap<>(Map.of("status", "success")))
                .lotTransactions(nestedTarget ? List.of(source) : List.of(source, target)).build();
        InvHeaderDTO header = InvHeaderDTO.builder().id(1L).transaction("TRANSFER").type("DIRECT").build();

        if (isThrow) {
            assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(calculation, "processCalculation",
                    context, header, result, nestedTarget, true))
                    .isInstanceOfSatisfying(BusinessException.class,
                            error -> assertThat(error.getCode()).isEqualTo(code));
        } else {
            ReflectionTestUtils.invokeMethod(calculation, "processCalculation", context, header, result, nestedTarget, false);
            assertThat(result.getValidate().get("status")).isEqualTo("error");
            assertThat(result.getValidate().get("messages")).asList()
                    .contains(MessageContext.getMessage(status == 0 ? "item.validate.inactive"
                            : "item.validate.non_inventory_type", new Object[]{"TARGET-ITEM"}));
        }
        verify(items).findMapByIds(context, Set.of(10L, 20L));
        verifyNoMoreInteractions(items);
        verifyNoInteractions(warehouses, sites, lots);
    }

    static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> transferTargetCases() {
        return java.util.stream.Stream.of(true, false).flatMap(nested ->
                java.util.stream.Stream.of(true, false).flatMap(isThrow -> java.util.stream.Stream.of(
                        org.junit.jupiter.params.provider.Arguments.of(nested, isThrow, 0, "item", "6403"),
                        org.junit.jupiter.params.provider.Arguments.of(nested, isThrow, 1, "service", "6413"),
                        org.junit.jupiter.params.provider.Arguments.of(nested, isThrow, 1, "asset", "6413"))));
    }

    private static class ExposedCalculationHandler extends AbstractCalculationHandler {
        void setExchangeService(ItemExchangeService exchangeService) {
            this.itemExchangeService = exchangeService;
        }

        BigDecimal resolveBase(
                RequestContext context,
                InvTransactionDTO transaction,
                ItemDTO item,
                boolean preferStoredSnapshot
        ) {
            return resolveBaseQuantity(
                    context, transaction, item, preferStoredSnapshot);
        }

        Map<String, Object> validateUnit(
                InvTransactionDTO transaction,
                Map<String, Object> validate,
                boolean isThrow
        ) {
            return validateAndNormalizeCalculationUnit(transaction, validate, isThrow);
        }

        @Override
        protected void saveBatchOptionAll(
                Connection connection,
                RequestContext context,
                InvHeaderDTO invHeaderDTO,
                CalculationResult rs,
                boolean isSync
        ) {
            // Khong luu du lieu trong unit test validate.
        }
    }
}
