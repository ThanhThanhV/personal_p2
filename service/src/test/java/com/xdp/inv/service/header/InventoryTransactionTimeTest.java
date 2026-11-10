package com.xdp.inv.service.header;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryTransactionTimeTest {

    private static final Instant MIDNIGHT = Instant.parse("2026-09-29T17:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-10T08:12:34.567Z");

    @Test
    void combinesSelectedVietnamDateWithCurrentVietnamTime() {
        assertThat(InventoryTransactionTime.fillMidnight(MIDNIGHT, NOW))
                .isEqualTo(Instant.parse("2026-09-30T08:12:34Z"));
    }

    @Test
    void preservesExplicitTimeIncludingMidnightUtcAndFractionalSeconds() {
        Instant utcMidnight = Instant.parse("2026-09-30T00:00:00Z");
        assertThat(InventoryTransactionTime.fillMidnight(utcMidnight, NOW)).isEqualTo(utcMidnight);
        assertThat(InventoryTransactionTime.fillMidnight(MIDNIGHT.plusMillis(500), NOW))
                .isEqualTo(MIDNIGHT.plusMillis(500));
    }

    @Test
    void preservesMissingDateForCallerValidation() {
        assertThat(InventoryTransactionTime.fillMidnight(null, NOW)).isNull();
    }
}
