package com.xdp.inv.service;

import com.xdp.inv.model.LotMaster;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GoodsIssueServicePricingMethodTest {

    @Test
    void pickOrderingSupportsFifoLifoAndFefoWithoutMutatingLotCost() {
        Instant first = Instant.parse("2026-08-01T00:00:00Z");
        Instant second = Instant.parse("2026-08-02T00:00:00Z");
        LotMaster older = lot(1L, first, second);
        LotMaster newerEarlierExpiry = lot(2L, second, first);

        assertThat(GoodsIssueService.sortLotsForIssue(
                List.of(newerEarlierExpiry, older), "FIFO"))
                .extracting(LotMaster::getId)
                .containsExactly(1L, 2L);
        assertThat(GoodsIssueService.sortLotsForIssue(
                List.of(older, newerEarlierExpiry), "LIFO"))
                .extracting(LotMaster::getId)
                .containsExactly(2L, 1L);
        assertThat(GoodsIssueService.sortLotsForIssue(
                List.of(older, newerEarlierExpiry), "FEFO"))
                .extracting(LotMaster::getId)
                .containsExactly(2L, 1L);
        assertThat(GoodsIssueService.sortLotsForIssue(
                List.of(newerEarlierExpiry, older), " standard_cost "))
                .extracting(LotMaster::getId)
                .containsExactly(1L, 2L);
        assertThat(GoodsIssueService.sortLotsForIssue(
                List.of(newerEarlierExpiry, older), "manual_specific_cost"))
                .extracting(LotMaster::getId)
                .containsExactly(1L, 2L);

        assertThat(older.getUnitCost()).isEqualByComparingTo("10");
        assertThat(newerEarlierExpiry.getUnitCost()).isEqualByComparingTo("20");
    }

    private LotMaster lot(Long id, Instant receiverDate, Instant expiredDate) {
        return LotMaster.builder()
                .id(id)
                .receiverDate(receiverDate)
                .createDate(receiverDate)
                .expiredDate(expiredDate)
                .unitCost(id == 1L ? java.math.BigDecimal.TEN : new java.math.BigDecimal("20"))
                .build();
    }
}
