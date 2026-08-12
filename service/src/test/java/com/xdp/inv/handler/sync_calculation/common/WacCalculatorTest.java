package com.xdp.inv.handler.sync_calculation.common;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WacCalculatorTest {

    @Test
    void incrementalHandlerAndFullReplayProduceTheSameState() {
        WacCalculator.State fullReplay = WacCalculator.opening(BigDecimal.ZERO, BigDecimal.ZERO);
        fullReplay = WacCalculator.increase(fullReplay, bd("10"), bd("20000"));
        fullReplay = WacCalculator.increase(fullReplay, bd("10"), bd("30000"));
        fullReplay = WacCalculator.decrease(fullReplay, bd("4"), fullReplay.averageCost());
        fullReplay = WacCalculator.increase(fullReplay, bd("4"), bd("25000"));

        WacCalculator.State incremental = WacCalculator.opening(bd("20"), bd("25000"));
        incremental = WacCalculator.decrease(incremental, bd("4"), incremental.averageCost());
        incremental = WacCalculator.increase(incremental, bd("4"), bd("25000"));

        assertThat(incremental.quantity()).isEqualByComparingTo(fullReplay.quantity());
        assertThat(incremental.amount()).isEqualByComparingTo(fullReplay.amount());
        assertThat(incremental.averageCost()).isEqualByComparingTo(fullReplay.averageCost());
    }

    @Test
    void cancelReceiptRemovesOriginalCostAndRestoresPreviousWac() {
        WacCalculator.State state = WacCalculator.opening(bd("10"), bd("10000"));
        state = WacCalculator.increase(state, bd("10"), bd("20000"));
        state = WacCalculator.decrease(state, bd("10"), bd("20000"));

        assertThat(state.quantity()).isEqualByComparingTo("10");
        assertThat(state.averageCost()).isEqualByComparingTo("10000");
    }

    @Test
    void exactZeroQuantityClosesValueWithoutRounding() {
        WacCalculator.State state = WacCalculator.opening(bd("1.8"), bd("101600"));

        state = WacCalculator.decreaseAmount(state, bd("1.8"), bd("115200"));

        assertState(state, "0", "0", "0");
    }

    @Test
    void nonZeroQuantityStillRejectsNegativeInventoryValue() {
        WacCalculator.State state = WacCalculator.opening(bd("2"), bd("100"));

        assertThatThrownBy(() -> WacCalculator.decreaseAmount(state, bd("1"), bd("250")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Inventory value would become negative");
    }

    @Test
    void normalIssueKeepsWacAndCancelIssueRestoresSameValue() {
        WacCalculator.State state = WacCalculator.opening(bd("10"), bd("20000"));
        state = WacCalculator.decrease(state, bd("6"), state.averageCost());
        assertThat(state.averageCost()).isEqualByComparingTo("20000");
        state = WacCalculator.increase(state, bd("6"), bd("20000"));
        assertThat(state.quantity()).isEqualByComparingTo("10");
        assertThat(state.averageCost()).isEqualByComparingTo("20000");
    }

    @Test
    void priceOnlyAdjustmentChangesValueWithoutChangingQuantity() {
        WacCalculator.State state = WacCalculator.opening(bd("10"), bd("20000"));
        state = WacCalculator.increaseAmount(state, BigDecimal.ZERO, bd("50000"));

        assertThat(state.quantity()).isEqualByComparingTo("10");
        assertThat(state.averageCost()).isEqualByComparingTo("25000");
    }

    @Test
    void rejectsNegativeQuantityOrValue() {
        WacCalculator.State state = WacCalculator.opening(bd("2"), bd("100"));
        assertThatThrownBy(() -> WacCalculator.decrease(state, bd("3"), bd("100")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WacCalculator.decrease(state, bd("1"), bd("300")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void fullBusinessMatrixKeepsIncrementalAndMigrationReplayIdentical() {
        WacCalculator.State replay = WacCalculator.opening(BigDecimal.ZERO, BigDecimal.ZERO);

        // GR 10 @ 20,000; GR 5 @ 30,000 => 15 units / 350,000.
        replay = WacCalculator.increase(replay, bd("10"), bd("20000"));
        replay = WacCalculator.increase(replay, bd("5"), bd("30000"));
        assertState(replay, "15", "350000", "23333.33333333333333333333333333333");

        // GI 6 uses WAC at issue time; cancel GI restores exactly the same value.
        BigDecimal issueCost = replay.averageCost();
        replay = WacCalculator.decrease(replay, bd("6"), issueCost);
        WacCalculator.State afterIssue = replay;
        assertState(afterIssue, "9", "210000",
                "23333.33333333333333333333333333333");
        replay = WacCalculator.increase(replay, bd("6"), issueCost);
        assertState(replay, "15", "350000",
                "23333.33333333333333333333333333333");

        // Cancel the second GR at its original cost, restoring the state before that receipt.
        replay = WacCalculator.decrease(replay, bd("5"), bd("30000"));
        assertState(replay, "10", "200000", "20000");

        // Quantity adjustment then price-only adjustment.
        replay = WacCalculator.increaseAmount(replay, bd("2"), bd("50000"));
        replay = WacCalculator.increaseAmount(replay, BigDecimal.ZERO, bd("10000"));
        assertState(replay, "12", "260000",
                "21666.66666666666666666666666666667");

        // Transfer: source decreases at source WAC, target receives exactly that value.
        BigDecimal transferCost = replay.averageCost();
        WacCalculator.State source = WacCalculator.decrease(replay, bd("3"), transferCost);
        WacCalculator.State target = WacCalculator.increase(
                WacCalculator.opening(bd("2"), bd("10000")), bd("3"), transferCost);
        assertState(source, "9", "195000.0000000000000000000000000000", transferCost.toPlainString());
        assertState(target, "5", "85000.00000000000000000000000000001",
                "17000.00000000000000000000000000000");

        // Incremental handler starts at the checkpoint before adjustment/transfer.
        WacCalculator.State incremental = WacCalculator.opening(bd("10"), bd("20000"));
        incremental = WacCalculator.increaseAmount(incremental, bd("2"), bd("50000"));
        incremental = WacCalculator.increaseAmount(incremental, BigDecimal.ZERO, bd("10000"));
        incremental = WacCalculator.decrease(incremental, bd("3"), incremental.averageCost());
        assertThat(incremental.quantity()).isEqualByComparingTo(source.quantity());
        assertThat(incremental.amount()).isCloseTo(source.amount(),
                org.assertj.core.data.Offset.offset(bd("0.00000000000000000001")));
        assertThat(incremental.averageCost()).isCloseTo(source.averageCost(),
                org.assertj.core.data.Offset.offset(bd("0.00000000000000000001")));
    }

    private void assertState(WacCalculator.State state, String quantity, String amount, String average) {
        assertThat(state.quantity()).isEqualByComparingTo(quantity);
        assertThat(state.amount()).isCloseTo(bd(amount), org.assertj.core.data.Offset.offset(bd("0.00000000000000000001")));
        assertThat(state.averageCost()).isCloseTo(bd(average), org.assertj.core.data.Offset.offset(bd("0.00000000000000000001")));
    }

    private BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
