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
    void migrationReplayUsesReceiptAmountButRemovesManualIssueVarianceFromWac() {
        assertThat(GrMigrationService.WAC_TRANSACTION_AMOUNT_SQL)
                .isEqualTo("COALESCE(tx.total_amount, 0)");
        assertThat(GiMigrationService.WAC_TRANSACTION_AMOUNT_SQL)
                .contains("MANUAL_SPECIFIC_COST")
                .contains("tx.total_amount")
                .contains("tx.cost_variance_amount");
    }

    @Test
    void manualSpecificCostKeepsIssueAndOriginalLotCostsSeparate() {
        BigDecimal issueCost = MigrationPricingUtils.issueUnitCost(
                "MANUAL_SPECIFIC_COST", new BigDecimal("150"), new BigDecimal("100"));

        assertThat(issueCost).isEqualByComparingTo("150");
        assertThat(MigrationPricingUtils.costVarianceAmount(
                "MANUAL_SPECIFIC_COST", new BigDecimal("10"), issueCost, new BigDecimal("100")))
                .isEqualByComparingTo("500");
    }

    @Test
    void manualSpecificCostSupportsNegativeVarianceAndZeroFallback() {
        assertThat(MigrationPricingUtils.costVarianceAmount(
                "MANUAL_SPECIFIC_COST", new BigDecimal("10"),
                new BigDecimal("80"), new BigDecimal("100")))
                .isEqualByComparingTo("-200");
        assertThat(MigrationPricingUtils.issueUnitCost(
                "MANUAL_SPECIFIC_COST", BigDecimal.ZERO, new BigDecimal("100")))
                .isEqualByComparingTo("100");
    }
}
