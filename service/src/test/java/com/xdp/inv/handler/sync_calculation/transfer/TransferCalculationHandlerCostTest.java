package com.xdp.inv.handler.sync_calculation.transfer;

import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class TransferCalculationHandlerCostTest {

    @Test
    void mergeExistingTargetLotPreservesTotalInventoryValue() {
        LotMasterDTO target = new LotMasterDTO();
        target.setAvailable(new BigDecimal("10"));
        target.setQuantity(new BigDecimal("10"));
        target.setUnitCost(new BigDecimal("200"));
        target.setTotalAmount(new BigDecimal("2000"));

        TransferCalculationHandler.mergeLot(target, new BigDecimal("10"), new BigDecimal("100"));

        assertThat(target.getAvailable()).isEqualByComparingTo("20");
        assertThat(target.getQuantity()).isEqualByComparingTo("20");
        assertThat(target.getTotalAmount()).isEqualByComparingTo("3000");
        assertThat(target.getUnitCost()).isEqualByComparingTo("150");
    }
}
