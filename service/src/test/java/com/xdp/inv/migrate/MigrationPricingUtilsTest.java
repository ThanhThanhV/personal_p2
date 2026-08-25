package com.xdp.inv.migrate;

import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigrationPricingUtilsTest {

    @Test
    void standardCostUsesConfiguredValuationInsteadOfActualCost() {
        BigDecimal result = MigrationPricingUtils.valuationUnitCost(
                "STANDARD_COST", new BigDecimal("80"), new BigDecimal("10000000"), 10L);

        assertThat(result).isEqualByComparingTo("80");
    }

    @Test
    void nonStandardCostKeepsActualCost() {
        BigDecimal result = MigrationPricingUtils.valuationUnitCost(
                "FIFO", null, new BigDecimal("125"), 10L);

        assertThat(result).isEqualByComparingTo("125");
    }

    @Test
    void standardCostWithoutPositiveConfigurationIsRejected() {
        assertThatThrownBy(() -> MigrationPricingUtils.valuationUnitCost(
                "STANDARD_COST", BigDecimal.ZERO, new BigDecimal("125"), 10L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void manualMigrationReplayReadsActualLotSnapshotForStandardCostWac() {
        assertThat(GrMigrationService.WAC_TRANSACTION_AMOUNT_SQL)
                .contains("unit_cost_at_time")
                .contains("STANDARD_COST")
                .contains("tx.unit_cost");
        assertThat(GiMigrationService.WAC_TRANSACTION_AMOUNT_SQL)
                .contains("unit_cost_at_time")
                .contains("STANDARD_COST")
                .contains("tx.unit_cost");
    }
}
