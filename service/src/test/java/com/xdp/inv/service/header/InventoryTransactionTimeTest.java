package com.xdp.inv.service.header;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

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

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GR-DR", "GR-PO", "GR-MATERIAL", "GR-PROD", "gr-dr"})
    void receiptsPreserveMidnightAndExplicitTime(String transactionType) {
        assertThat(InventoryTransactionTime.fillMidnight(MIDNIGHT, NOW, transactionType)).isEqualTo(MIDNIGHT);
        Instant explicit = Instant.parse("2026-09-30T17:41:48+07:00");
        assertThat(InventoryTransactionTime.fillMidnight(explicit, NOW, transactionType)).isEqualTo(explicit);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GI", "GI-OTHER", "GI-MATERIAL", "ADJ", "ADJ-IN", "ADJ-OUT", "TRANSFER",
            "INV_TRN", "INV-TRN", "gi-other"})
    void onlyEligibleMidnightTransactionsUseVietnamTime(String transactionType) {
        Instant now = Instant.parse("2026-11-10T17:41:48+07:00");
        Instant expected = Instant.parse("2026-09-30T17:41:48+07:00");
        assertThat(InventoryTransactionTime.fillMidnight(MIDNIGHT, now, transactionType)).isEqualTo(expected);
        assertThat(InventoryTransactionTime.fillMidnight(Instant.parse("2026-09-30T00:00:00+07:00"), now,
                transactionType)).isEqualTo(expected);
        assertThat(InventoryTransactionTime.fillMidnight(null, now, transactionType)).isNull();

        Instant explicit = Instant.parse("2026-09-30T15:56:23+07:00");
        assertThat(InventoryTransactionTime.fillMidnight(explicit, now, transactionType)).isEqualTo(explicit);
        Instant utcMidnight = Instant.parse("2026-09-30T00:00:00Z");
        assertThat(InventoryTransactionTime.fillMidnight(utcMidnight, now, transactionType)).isEqualTo(utcMidnight);
        assertThat(InventoryTransactionTime.fillMidnight(MIDNIGHT.plusMillis(500), now, transactionType))
                .isEqualTo(MIDNIGHT.plusMillis(500));
    }

    @Test
    void keepsSelectedVietnamDateWhenCurrentVietnamDayDiffersFromUtc() {
        Instant nextVietnamDay = Instant.parse("2026-11-10T20:12:34Z");
        assertThat(InventoryTransactionTime.fillMidnight(MIDNIGHT, nextVietnamDay, "GI"))
                .isEqualTo(Instant.parse("2026-09-30T03:12:34+07:00"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"REQ-GR", "REQ-GI", "OTHER"})
    void unrelatedOrMissingTypesPreserveRequestedTime(String transactionType) {
        assertThat(InventoryTransactionTime.fillMidnight(MIDNIGHT, NOW, transactionType)).isEqualTo(MIDNIGHT);
    }
}
