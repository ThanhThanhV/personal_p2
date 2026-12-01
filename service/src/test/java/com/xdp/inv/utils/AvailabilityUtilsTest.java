package com.xdp.inv.utils;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AvailabilityUtilsTest {
    @Test
    void optionalIdFiltersRejectNullEntriesNonPositiveIdsAndOversizedLists() {
        assertThat(ValidateUtils.invalidIds(null, 500)).isFalse();
        assertThat(ValidateUtils.invalidIds(Set.of(), 500)).isFalse();
        assertThat(ValidateUtils.invalidIds(Set.of(1L), 500)).isFalse();
        assertThat(ValidateUtils.invalidIds(Arrays.asList(1L, null), 500)).isTrue();
        assertThat(ValidateUtils.invalidIds(Set.of(0L), 500)).isTrue();
        assertThat(ValidateUtils.invalidIds(Set.of(-1L), 500)).isTrue();
        assertThat(ValidateUtils.invalidIds(LongStream.rangeClosed(1, 501).boxed().toList(), 500)).isTrue();
    }

    @Test
    void resolvePreservesInputsAndOnlyInvokesLookupWhenCodesArePresent() {
        Set<Long> ids = Set.of(1L, 2L);
        Set<Long> lookupIds = Set.of(2L, 3L);
        assertThat(MapUtils.resolveIds(ids, null, () -> {
            throw new AssertionError("Lookup must not run without codes");
        })).isSameAs(ids);
        assertThat(MapUtils.resolveIds(ids, Set.of("A"), () -> lookupIds)).containsExactly(2L);
        assertThat(ids).containsExactlyInAnyOrder(1L, 2L);
        assertThat(lookupIds).containsExactlyInAnyOrder(2L, 3L);
        assertThat(MapUtils.resolveIds(null, Set.of("A"), () -> lookupIds))
                .containsExactlyInAnyOrder(2L, 3L);
        assertThat(ValidateUtils.emptyResolved(Set.of("UNKNOWN"), Set.of())).isTrue();
        assertThat(ValidateUtils.emptyResolved(Set.of("UNKNOWN"), null)).isTrue();
        assertThat(ValidateUtils.emptyResolved(null, Set.of())).isFalse();
        assertThat(ValidateUtils.emptyResolved(Set.of("A"), Set.of(1L))).isFalse();
    }

    @Test
    void nullableSumPreservesMissingValuesAndExactNegativeQuantities() {
        assertThat(MapUtils.addNullable(null, null)).isNull();
        BigDecimal quantity = new BigDecimal("1.123456789");
        assertThat(MapUtils.addNullable(null, quantity)).isSameAs(quantity);
        assertThat(MapUtils.addNullable(quantity, null)).isSameAs(quantity);
        assertThat(MapUtils.addNullable(quantity, new BigDecimal("-2.123456789")))
                .isEqualByComparingTo("-1");
    }
}
