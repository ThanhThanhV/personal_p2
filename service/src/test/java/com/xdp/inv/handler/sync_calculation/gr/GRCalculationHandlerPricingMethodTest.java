package com.xdp.inv.handler.sync_calculation.gr;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import org.junit.jupiter.api.Test;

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
}
