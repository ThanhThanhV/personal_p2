package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.handler.sync_calculation.common.WacCalculator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Demo số học: mười GR cùng số lượng, hủy GR thứ năm rồi replay các GR phía sau. */
class CancellationTenReceiptsWacTest {

    @Test
    void cancelFifthReceiptRecalculatesEveryFollowingAverageCost() {
        WacCalculator.State state = WacCalculator.opening(BigDecimal.ZERO, BigDecimal.ZERO);
        List<BigDecimal> replayedAverages = new ArrayList<>();
        for (int receipt = 1; receipt <= 10; receipt++) {
            BigDecimal cost = new BigDecimal(90 + receipt * 10); // 100, 110, ..., 190
            state = WacCalculator.increase(state, BigDecimal.TEN, cost);
            if (receipt == 5) {
                state = WacCalculator.decrease(state, BigDecimal.TEN, cost);
                assertState(state, "40", "4600", "115");
            }
            if (receipt >= 6) replayedAverages.add(state.averageCost());
        }

        assertThat(replayedAverages).extracting(BigDecimal::toPlainString).containsExactly(
                "122", "128.3333333333333333333333333333333",
                "134.2857142857142857142857142857143", "140",
                "145.5555555555555555555555555555556");
        assertState(state, "90", "13100", "145.5555555555555555555555555555556");
    }

    private void assertState(WacCalculator.State state, String quantity, String amount, String average) {
        assertThat(state.quantity()).isEqualByComparingTo(quantity);
        assertThat(state.amount()).isEqualByComparingTo(amount);
        assertThat(state.averageCost()).isEqualByComparingTo(average);
    }
}
