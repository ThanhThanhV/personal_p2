package com.xdp.inv.service.header;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class GoodsIssueTransactionTimeTest {

    private static final Instant MIDNIGHT = Instant.parse("2026-09-29T17:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-10T08:12:34.567Z");
    private static final Instant SAVED = Instant.parse("2026-09-30T00:30:00Z");

    @Test
    void combinesSelectedVietnamDateWithCurrentVietnamTime() {
        assertThat(GoodsIssueTransactionTime.resolve("GI", null, MIDNIGHT, null, NOW))
                .isEqualTo(Instant.parse("2026-09-30T08:12:34Z"));
    }

    @Test
    void preservesSavedTimeOnSameDateAndExplicitTimes() {
        assertThat(GoodsIssueTransactionTime.resolve("GI", null, MIDNIGHT, SAVED, NOW)).isEqualTo(SAVED);
        assertThat(GoodsIssueTransactionTime.resolve("GI", null, SAVED, null, NOW)).isEqualTo(SAVED);
        assertThat(GoodsIssueTransactionTime.resolve("GI", null, MIDNIGHT, NOW, NOW))
                .isEqualTo(Instant.parse("2026-09-30T08:12:34Z"));
    }

    @Test
    void preservesReceiptReversalAndMissingDate() {
        assertThat(GoodsIssueTransactionTime.resolve("GR", null, MIDNIGHT, null, NOW)).isEqualTo(MIDNIGHT);
        assertThat(GoodsIssueTransactionTime.resolve("GI", "DOCUMENT-CANCEL", MIDNIGHT, null, NOW)).isEqualTo(MIDNIGHT);
        assertThat(GoodsIssueTransactionTime.resolve("GI", null, null, null, NOW)).isNull();
    }
}
