package com.xdp.inv.migrate.service.support;

import com.xdp.inv.migrate.service.gi.GiMigrationService;
import com.xdp.inv.migrate.service.gr.GrMigrationService;

import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigrationPricingSupportTest {

    @Test
    void standardCostUsesConfiguredValuationInsteadOfActualCost() {
        BigDecimal result = MigrationPricingSupport.valuationUnitCost(
                "STANDARD_COST", new BigDecimal("80"), new BigDecimal("10000000"), 10L);

        assertThat(result).isEqualByComparingTo("80");
    }

    @Test
    void nonStandardCostKeepsActualCost() {
        BigDecimal result = MigrationPricingSupport.valuationUnitCost(
                "FIFO", null, new BigDecimal("125"), 10L);

        assertThat(result).isEqualByComparingTo("125");
    }

    @Test
    void standardCostWithoutPositiveConfigurationIsRejected() {
        assertThatThrownBy(() -> MigrationPricingSupport.valuationUnitCost(
                "STANDARD_COST", BigDecimal.ZERO, new BigDecimal("125"), 10L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void migrationReplayUsesReceiptAmountButRemovesManualIssueVarianceFromWac() throws Exception {
        assertThat(readStaticString(GrMigrationService.class, "WAC_TRANSACTION_AMOUNT_SQL"))
                .isEqualTo("COALESCE(tx.total_amount, 0)");
        assertThat(readStaticString(GiMigrationService.class, "WAC_TRANSACTION_AMOUNT_SQL"))
                .contains("MANUAL_SPECIFIC_COST")
                .contains("tx.total_amount")
                .contains("tx.cost_variance_amount");
    }

    private String readStaticString(Class<?> type, String fieldName) throws Exception {
        java.lang.reflect.Field field = type.getDeclaredField(fieldName);
        field.setAccessible(true);
        return (String) field.get(null);
    }

    @Test
    void manualSpecificCostKeepsIssueAndOriginalLotCostsSeparate() {
        BigDecimal issueCost = MigrationPricingSupport.issueUnitCost(
                "MANUAL_SPECIFIC_COST", new BigDecimal("150"), new BigDecimal("100"));

        assertThat(issueCost).isEqualByComparingTo("150");
        assertThat(MigrationPricingSupport.costVarianceAmount(
                "MANUAL_SPECIFIC_COST", new BigDecimal("10"), issueCost, new BigDecimal("100")))
                .isEqualByComparingTo("500");
    }

    @Test
    void manualSpecificCostSupportsNegativeVarianceAndZeroFallback() {
        assertThat(MigrationPricingSupport.costVarianceAmount(
                "MANUAL_SPECIFIC_COST", new BigDecimal("10"),
                new BigDecimal("80"), new BigDecimal("100")))
                .isEqualByComparingTo("-200");
        assertThat(MigrationPricingSupport.issueUnitCost(
                "MANUAL_SPECIFIC_COST", BigDecimal.ZERO, new BigDecimal("100")))
                .isEqualByComparingTo("100");
    }
}
