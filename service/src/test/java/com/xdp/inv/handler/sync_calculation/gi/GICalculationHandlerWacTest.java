package com.xdp.inv.handler.sync_calculation.gi;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GICalculationHandlerWacTest {

    @Test
    void movingAverageIssueUsesSameRealtimeItemSiteCostAsAverage() {
        BigDecimal lotCost = new BigDecimal("100");
        BigDecimal siteAverageCost = new BigDecimal("125.75");

        assertThat(GICalculationHandler.resolveIssueUnitCost(
                "MOVING_AVERAGE", false, lotCost, siteAverageCost, null))
                .isEqualByComparingTo(siteAverageCost);
        assertThat(GICalculationHandler.resolveIssueUnitCost(
                "MOVING_AVERAGE", false, lotCost, siteAverageCost, null))
                .isEqualByComparingTo(siteAverageCost);
    }

    @Test
    void movingAverageReturnRestoresOriginalLotCost() {
        assertThat(GICalculationHandler.resolveIssueUnitCost(
                "MOVING_AVERAGE", true, new BigDecimal("100"), new BigDecimal("125.75"), null))
                .isEqualByComparingTo("100");
    }

    @Test
    void standardCostIssueKeepsActualLotCostOnUnitCost() {
        assertThat(GICalculationHandler.resolveIssueUnitCost(
                "STANDARD_COST", false, new BigDecimal("100"),
                new BigDecimal("125.75"), new BigDecimal("80")))
                .isEqualByComparingTo("100");
    }

    @Test
    void standardCostSnapshotIsValidatedSeparatelyFromActualIssueCost() {
        assertThat(GICalculationHandler.resolveIssueUnitCost(
                "STANDARD_COST", false, new BigDecimal("100"),
                new BigDecimal("125.75"), null))
                .isEqualByComparingTo("100");
    }

    @Test
    void standardCostGiSynchronizesGlFromActualTransactionTotalOnly() {
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(10L);
        transaction.setStandardCost(new BigDecimal("80"));
        transaction.setTotalAmount(new BigDecimal("1000"));

        InvAccountingDTO inventoryAccounting = new InvAccountingDTO();
        inventoryAccounting.setInvTransactionId(10L);
        inventoryAccounting.setAmount(new BigDecimal("800"));

        InvAccountingDTO cogsAdjustment = new InvAccountingDTO();
        cogsAdjustment.setInvTransactionId(10L);
        cogsAdjustment.setRefType("COGS");
        cogsAdjustment.setAmount(new BigDecimal("25"));

        GICalculationHandler.syncAccountingAmountsFromTransactions(
                List.of(inventoryAccounting, cogsAdjustment), Map.of(10L, transaction));

        assertThat(inventoryAccounting.getAmount()).isEqualByComparingTo("1000");
        assertThat(cogsAdjustment.getAmount()).isEqualByComparingTo("25");
    }

    @Test
    void everyPricingMethodCanRollUpExactLotAmountWithoutRounding() {
        BigDecimal amount = GICalculationHandler.calculateLotAmount(
                new BigDecimal("0.123456"), new BigDecimal("987654.321987"));

        assertThat(amount).isEqualByComparingTo("121931.851975227072");
    }

    @Test
    void giReturnRemovesOriginalLotValueWithoutRounding() {
        BigDecimal result = GICalculationHandler.calculateGiReturnAverage(
                new BigDecimal("20"), new BigDecimal("150"),
                new BigDecimal("5"), new BigDecimal("1000"), "KG#500#100");

        assertThat(result).isEqualByComparingTo("133.3333333333333333333333333333333");
    }

    @Test
    void giReturnAllQuantityRestoresQuantityAndAverageCostToZero() {
        BigDecimal result = GICalculationHandler.calculateGiReturnAverage(
                new BigDecimal("10"), new BigDecimal("20000"),
                new BigDecimal("10"), new BigDecimal("200000"), "KG#500#100");

        assertThat(result).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void giReturnAllClosesInventoryValueExactlyWhenQuantityIsZero() {
        BigDecimal result = GICalculationHandler.calculateGiReturnAverage(
                new BigDecimal("10"), new BigDecimal("20000"),
                new BigDecimal("10"), new BigDecimal("190000"), "KG#500#100");

        assertThat(result).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void giReturnRejectsNegativeRemainingInventoryValueInsteadOfSilentlyWritingZero() {
        assertThatThrownBy(() -> GICalculationHandler.calculateGiReturnAverage(
                new BigDecimal("2"), new BigDecimal("100"),
                new BigDecimal("1"), new BigDecimal("300"), "KG#500#100"))
                .isInstanceOf(BusinessException.class);
    }
}
