package com.xdp.inv.service.report;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryReportServiceOpeningAmountTest {

    @Test
    void clearsRoundingResidualWhenClosingQuantityIsZero() {
        assertThat(InventoryReportService.normalizeClosingAmount(
                new BigDecimal("0.000"), new BigDecimal("-1")))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void keepsClosingAmountWhenStockRemains() {
        assertThat(InventoryReportService.normalizeClosingAmount(
                new BigDecimal("1.000"), new BigDecimal("39613")))
                .isEqualByComparingTo("39613");
    }

    @Test
    void averageItemUsesOnHandSnapshotAtPeriodStart() {
        BigDecimal quantity = InventoryReportService.calculateOpeningQuantity(
                "MOVING_AVERAGE",
                new BigDecimal("28"),
                new BigDecimal("38")
        );

        assertThat(quantity).isEqualByComparingTo("38");
    }

    @Test
    void averageItemUsesCostSnapshotAtPeriodStart() {
        BigDecimal amount = InventoryReportService.calculateOpeningAmount(
                "MOVING_AVERAGE",
                new BigDecimal("28"),
                new BigDecimal("924000"),
                new BigDecimal("34458.32142857142857142857142857143")
        );

        assertThat(amount).isEqualByComparingTo("964833.00000000000000000000000000004");
    }

    @Test
    void nonAverageItemKeepsHistoricalFlowAmount() {
        BigDecimal amount = InventoryReportService.calculateOpeningAmount(
                "FIFO",
                new BigDecimal("28"),
                new BigDecimal("924000"),
                new BigDecimal("34458.32142857142857142857142857143")
        );

        assertThat(amount).isEqualByComparingTo("924000");
    }
}
