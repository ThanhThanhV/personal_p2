package com.xdp.inv.handler.sync_calculation.gr;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class GRCalculationHandlerPricingMethodTest {

    @Test
    void keepsTransactionSnapshotWhenItemMethodHasChanged() {
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .pricingMethod("FIFO")
                .build();
        ItemDTO item = ItemDTO.builder()
                .pricingMethod("MOVING_AVERAGE")
                .build();

        assertThat(GRCalculationHandler.resolvePricingMethod(transaction, item))
                .isEqualTo("FIFO");
    }

    @Test
    void fallsBackToItemMethodForLegacyTransactionWithoutSnapshot() {
        InvTransactionDTO transaction = new InvTransactionDTO();
        ItemDTO item = ItemDTO.builder()
                .pricingMethod("FEFO")
                .build();

        assertThat(GRCalculationHandler.resolvePricingMethod(transaction, item))
                .isEqualTo("FEFO");
    }

    @Test
    void baseCalculationViewDoesNotOverwriteSourceUnitAndQuantity() {
        InvTransactionDTO source = InvTransactionDTO.builder()
                .unit("BOX")
                .quantity(new BigDecimal("2"))
                .unitBase("EA")
                .baseQuantity(new BigDecimal("20"))
                .unitCost(new BigDecimal("100"))
                .totalAmount(new BigDecimal("200"))
                .build();

        InvTransactionDTO calculation = GRCalculationHandler.baseCalculationView(
                source, "EA", new BigDecimal("20"), new BigDecimal("10"));

        assertThat(source.getUnit()).isEqualTo("BOX");
        assertThat(source.getQuantity()).isEqualByComparingTo("2");
        assertThat(source.getUnitCost()).isEqualByComparingTo("100");
        assertThat(calculation.getUnit()).isEqualTo("EA");
        assertThat(calculation.getQuantity()).isEqualByComparingTo("20");
        assertThat(calculation.getUnitCost()).isEqualByComparingTo("10");
    }
}
