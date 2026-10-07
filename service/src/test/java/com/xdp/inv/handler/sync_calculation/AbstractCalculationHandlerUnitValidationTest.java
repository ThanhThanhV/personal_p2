package com.xdp.inv.handler.sync_calculation;

import com.xdp.inv.service.ItemExchangeService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
                mock(RequestContext.class), row, "PCS", true);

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
        when(exchangeService.convertQuantity(context, 10L, "BOX", "EA", new BigDecimal("2")))
                .thenReturn(new BigDecimal("20"));

        BigDecimal result = handler.resolveBase(context, row, "EA", true);

        assertThat(result).isEqualByComparingTo("20");
        assertThat(row.getUnitBase()).isEqualTo("EA");
        assertThat(row.getBaseQuantity()).isEqualByComparingTo("20");
    }

    private static class ExposedCalculationHandler extends AbstractCalculationHandler {
        void setExchangeService(ItemExchangeService exchangeService) {
            this.itemExchangeService = exchangeService;
        }

        BigDecimal resolveBase(
                RequestContext context,
                InvTransactionDTO transaction,
                String itemBaseUnit,
                boolean preferStoredSnapshot
        ) {
            return resolveBaseQuantity(
                    context, transaction, itemBaseUnit, preferStoredSnapshot);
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
