package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.ItemExchangeDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

class TransferV2UnitConversionTest {

    @Test
    void createLineDoesNotLookupConcurrentMapWithNullId() {
        Map<Long, InvTransactionDTO> transactions = new ConcurrentHashMap<>();

        assertThat(TransferV2TransactionBusiness.findExistingTransaction(
                transactions, null)).isNull();
    }

    @Test
    void invalidCreateLineWithoutIdOrCheckIdReturnsCorrelatedBusinessError() {
        TransferV2TransactionBusiness business = new TransferV2TransactionBusiness(
                null, null, null, null, null);
        InvTransactionDTO line = InvTransactionDTO.builder()
                .itemCode("MISSING").quantity(BigDecimal.ONE).unit("EA").build();
        Map<Long, List<InfoMessageDTO>> messages = new ConcurrentHashMap<>();

        business.processBusiness(
                RequestContext.of(1L, "test"),
                InvHeader.builder().transaction("TRANSFER").build(),
                TransactionRequest.<InvTransactionDTO>builder()
                        .showError(true).transactions(List.of(line)).build(),
                new RefTransactionResponse(),
                messages
        );

        assertThat(line.getCheckId()).isNotNull();
        assertThat(messages).containsKey(line.getCheckId());
    }

    @Test
    void acceptsBaseUnitCaseInsensitively() {
        ItemDTO item = item("EA", List.of());

        var conversion = TransferV2TransactionBusiness.convertToBase(
                item, " ea ", new BigDecimal("3"));

        assertThat(conversion).isNotNull();
        assertThat(conversion.baseQuantity()).isEqualByComparingTo("3");
        assertThat(conversion.rate()).isEqualByComparingTo("1");
    }

    @Test
    void convertsAnAllowedExchangeUnitToBaseQuantity() {
        ItemDTO item = item("EA", List.of(ItemExchangeDTO.builder()
                .fromUnit("BOX").toUnit("EA").rate(new BigDecimal("12")).build()));

        var conversion = TransferV2TransactionBusiness.convertToBase(
                item, "box", new BigDecimal("2.5"));

        assertThat(conversion).isNotNull();
        assertThat(conversion.baseQuantity()).isEqualByComparingTo("30");
        assertThat(conversion.rate()).isEqualByComparingTo("12");
    }

    @Test
    void convertsReverseAndMultiStepExchangeUnitsAfterNormalizingCodes() {
        ItemDTO reverseItem = item("BOX", List.of(ItemExchangeDTO.builder()
                .fromUnit("BOX").toUnit("EA").rate(new BigDecimal("12")).build()));
        ItemDTO multiStepItem = item("EA", List.of(
                ItemExchangeDTO.builder()
                        .fromUnit("PALLET").toUnit(" box ").rate(new BigDecimal("20")).build(),
                ItemExchangeDTO.builder()
                        .fromUnit("BOX").toUnit("ea").rate(new BigDecimal("12")).build()));

        var reverse = TransferV2TransactionBusiness.convertToBase(
                reverseItem, "EA", new BigDecimal("24"));
        var multiStep = TransferV2TransactionBusiness.convertToBase(
                multiStepItem, "pallet", new BigDecimal("2"));

        assertThat(reverse).isNotNull();
        assertThat(reverse.baseQuantity()).isEqualByComparingTo("2");
        assertThat(multiStep).isNotNull();
        assertThat(multiStep.baseQuantity()).isEqualByComparingTo("480");
        assertThat(multiStep.rate()).isEqualByComparingTo("240");
    }

    @Test
    void rejectsInactiveOrInvalidExchangeRules() {
        ItemExchangeDTO inactive = ItemExchangeDTO.builder()
                .fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN).build();
        inactive.setStatus(0);
        ItemDTO item = item("EA", List.of(
                inactive,
                ItemExchangeDTO.builder()
                        .fromUnit("PACK").toUnit("EA").rate(BigDecimal.ZERO).build()));

        assertThat(TransferV2TransactionBusiness.convertToBase(
                item, "BOX", BigDecimal.ONE)).isNull();
        assertThat(TransferV2TransactionBusiness.convertToBase(
                item, "PACK", BigDecimal.ONE)).isNull();
    }

    @Test
    void rejectsUnknownUnitMissingExchangeAndNonPositiveQuantity() {
        ItemDTO item = item("EA", List.of(ItemExchangeDTO.builder()
                .fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN).build()));

        assertThat(TransferV2TransactionBusiness.convertToBase(
                item, "KG", BigDecimal.ONE)).isNull();
        assertThat(TransferV2TransactionBusiness.convertToBase(
                item, "BOX", null)).isNull();
        assertThat(TransferV2TransactionBusiness.convertToBase(
                item, "BOX", BigDecimal.ZERO)).isNull();
    }

    @Test
    void saveWithNullQuantityReturnsOnlyTheQuantityValidation() {
        TransferV2TransactionBusiness business = new TransferV2TransactionBusiness(
                null, null, null, null, null);
        RefTransactionResponse refs = new RefTransactionResponse();
        refs.getItemDTOMap().put("ITEM-1", ItemDTO.builder()
                .id(1L).code("ITEM-1").stock(true).unit("EA").build());
        InvTransactionDTO line = InvTransactionDTO.builder()
                .id(10L).checkId(10L).itemCode("ITEM-1").unit("EA").build();
        Map<Long, List<InfoMessageDTO>> messages = new HashMap<>();

        business.processBusiness(
                RequestContext.of(1L, "test"),
                InvHeader.builder().transaction("TRANSFER").build(),
                TransactionRequest.<InvTransactionDTO>builder()
                        .showError(true).transactions(List.of(line)).build(),
                refs,
                messages
        );

        assertThat(messages.get(10L))
                .extracting(InfoMessageDTO::getField)
                .containsExactly("quantity");
    }

    @Test
    void warehouseAvailabilityAggregatesPreviousLinesAndFailsClosedOnNull() {
        assertThat(TransferV2TransactionBusiness.hasSufficientWarehouseAvailability(
                new BigDecimal("10"), new BigDecimal("4"), new BigDecimal("6"))).isTrue();
        assertThat(TransferV2TransactionBusiness.hasSufficientWarehouseAvailability(
                new BigDecimal("10"), new BigDecimal("4.01"), new BigDecimal("6"))).isFalse();
        assertThat(TransferV2TransactionBusiness.hasSufficientWarehouseAvailability(
                null, BigDecimal.ONE, BigDecimal.ZERO)).isFalse();
        assertThat(TransferV2TransactionBusiness.hasSufficientWarehouseAvailability(
                BigDecimal.TEN, null, BigDecimal.ZERO)).isFalse();
    }

    private ItemDTO item(String unit, List<ItemExchangeDTO> exchanges) {
        return ItemDTO.builder().id(1L).code("ITEM-1").unit(unit).exchanges(exchanges).build();
    }
}
