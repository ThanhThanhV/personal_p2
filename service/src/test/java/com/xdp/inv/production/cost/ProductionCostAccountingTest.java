package com.xdp.inv.production.cost;

import com.xdp.inv.production.cost.ProductionCostRepository.Accounting;
import com.xdp.inv.production.cost.ProductionCostRepository.AccountingChange;
import com.xdp.inv.production.cost.ProductionCostRepository.Header;
import com.xdp.inv.production.cost.ProductionCostRepository.Line;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionCostAccountingTest {

    private final Header header = new Header(1L, "GR-TEST", 3L, "GR", "GR-PROD", 1, false,
            null, 88L, "PRO-88", BigDecimal.ZERO, false);
    private final Line line = new Line(11L, 1L, 0L, 99L, "MRP-INV-REQ", 88L, "PRO-88",
            new BigDecimal("2"), null, null, false, null, null, "FG-01", "Thành phẩm thử nghiệm", "BOX");

    @Test
    void bothSidesUseActualLineAmountAndSnapshotsPreserveTheirOriginalNullAndZero() {
        Accounting debit = account(110L, "DEBIT", null, false);
        Accounting credit = account(111L, "CREDIT", "0", false);

        ProductionCostAccounting.Plan plan = plan(List.of(debit, credit));

        assertThat(plan.snapshots()).extracting(AccountingChange::id).containsExactly(110L, 111L);
        assertThat(plan.updates()).hasSize(2).allSatisfy(change -> {
            assertThat(change.amount()).isEqualByComparingTo("3994");
            assertThat(change.version()).isEqualTo(3L);
        });
        assertThat(debit.amount()).isNull();
        assertThat(credit.amount()).isZero();
    }

    @Test
    void correctPreviouslyCapturedPairIsANoOp() {
        ProductionCostAccounting.Plan plan = plan(List.of(
                account(110L, "DEBIT", "3994.000000", true), account(111L, "CREDIT", "3994", true)));

        assertThat(plan.updates()).isEmpty();
        assertThat(plan.snapshots()).isEmpty();
    }

    @Test
    void uncapturedCorrectPairStillGetsABeforeSnapshotWithoutIncreasingAccountingVersions() {
        ProductionCostAccounting.Plan plan = plan(List.of(
                account(110L, "debit", "3994", false), account(111L, "credit", "3994", false)));

        assertThat(plan.snapshots()).hasSize(2);
        assertThat(plan.updates()).isEmpty();
    }

    @Test
    void aSingleStaleSideCanBeRepairedWithoutTouchingTheAlreadyCorrectSide() {
        ProductionCostAccounting.Plan plan = plan(List.of(
                account(110L, "DEBIT", "3994", false), account(111L, "CREDIT", "0", false)));

        assertThat(plan.snapshots()).hasSize(2);
        assertThat(plan.updates()).extracting(AccountingChange::id).containsExactly(111L);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3})
    void missingOrSplitPairsAreRejectedInsteadOfMultiplyingTheFullAmount(int count) {
        List<Accounting> rows = List.of(account(110L, "DEBIT", "0", false),
                account(111L, "CREDIT", "0", false), account(112L, "DEBIT", "0", false));

        expectInvalid(rows.subList(0, count));
    }

    @Test
    void unknownSideAndPreviouslyCapturedConflictingAmountAreRejected() {
        expectInvalid(List.of(account(110L, "OTHER", "0", false), account(111L, "CREDIT", "0", false)));
        expectInvalid(List.of(account(110L, "DEBIT", "10", true), account(111L, "CREDIT", "3994", true)));
    }

    private ProductionCostAccounting.Plan plan(List<Accounting> accountings) {
        return ProductionCostAccounting.plan(Map.of(11L, new BigDecimal("3994")), Map.of(11L, line),
                Map.of(1L, header), accountings);
    }

    private Accounting account(Long id, String type, String amount, boolean captured) {
        return new Accounting(id, 11L, 3L, null, type, "DEBIT".equalsIgnoreCase(type) ? "155" : "154",
                amount == null ? null : new BigDecimal(amount), captured);
    }

    private void expectInvalid(List<Accounting> accountings) {
        assertThatThrownBy(() -> plan(accountings)).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getCode())
                        .isEqualTo(ProductionCostValidation.ACCOUNTING_INVALID.getCode()));
    }
}
