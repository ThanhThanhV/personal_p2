package com.xdp.inv.mcp;

import com.xdp.inv.mcp.utils.InvSearchUtils;
import com.xdp.inv.mcp.utils.InvToolInputUtils;
import com.xdp.inv.mcp.support.InvToolProblem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InvToolInputUtilsTest {

    @Test
    void inclusiveHistoryAllowsSameInstantWhileExpiryWindowRemainsExclusive() {
        Instant at = Instant.parse("2026-12-01T00:00:00Z");
        InvToolInputUtils.historyRange(at, at);
        assertThatThrownBy(() -> InvToolInputUtils.range(at, at)).isInstanceOf(InvToolProblem.class);
    }

    @Test
    void sharedCalendarAndPeriodHelpersRejectIncompleteOrExcessiveHistory() {
        assertThat(InvToolInputUtils.date("2026-12-01").toString()).isEqualTo("2026-12-01");
        assertThatThrownBy(() -> InvToolInputUtils.date("01/12/2026"))
                .isInstanceOf(InvToolProblem.class);
        assertThatThrownBy(() -> InvToolInputUtils.historyRange(null, null))
                .isInstanceOf(InvToolProblem.class);
        assertThatThrownBy(() -> InvToolInputUtils.historyRange(
                InvToolInputUtils.instant("2024-01-01T00:00:00Z"),
                InvToolInputUtils.instant("2026-01-01T00:00:00Z")
        )).isInstanceOf(InvToolProblem.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"#", "%", "A%B", "bad\\code", ""})
    void rejectsUnboundedSearchSentinels(String keyword) {
        assertThatThrownBy(() -> InvToolInputUtils.text(keyword, true))
                .isInstanceOf(InvToolProblem.class);
    }

    @Test
    void preservesBusinessSeparatorsInExactCodes() {
        assertThat(InvToolInputUtils.codes(Set.of(" GR_001 "), true)).containsExactly("GR_001");
        assertThat(InvToolInputUtils.text("GR_001", true)).isEqualTo("GR_001");
    }

    @ParameterizedTest
    @ValueSource(strings = {"yesterday", "2026-12-01", "2026-12-01T00:00:00"})
    void datesMustBeExplicitAndHaveOffset(String value) {
        assertThatThrownBy(() -> InvToolInputUtils.instant(value)).isInstanceOf(InvToolProblem.class);
    }

    @Test
    void keepsOffsetAndRejectsInvalidPagingAndInvertedRange() {
        assertThat(InvToolInputUtils.instant("2026-12-01T00:00:00+07:00").toString())
                .isEqualTo("2026-11-30T17:00:00Z");
        assertThatThrownBy(() -> InvToolInputUtils.page(-1, 20)).isInstanceOf(InvToolProblem.class);
        assertThatThrownBy(() -> InvToolInputUtils.page(0, 51)).isInstanceOf(InvToolProblem.class);
        assertThatThrownBy(() -> InvToolInputUtils.range(InvToolInputUtils.instant("2026-12-02T00:00:00Z"),
                InvToolInputUtils.instant("2026-12-01T00:00:00Z"))).isInstanceOf(InvToolProblem.class);
    }

    @Test
    void ranksExactCodesAheadOfNamesAndNormalizesVietnamese() {
        assertThat(InvToolInputUtils.searchKey("  Sữa ĐẬU nành ")).isEqualTo("sua dau nanh");
        assertThat(InvSearchUtils.score("TPS-001", "TPS-001", "Other"))
                .isLessThan(InvSearchUtils.score("TPS-001", "TPS-002", "TPS-001"));
        assertThat(InvSearchUtils.score("sua hanh nhan", "A", "Sữa hạnh nhân"))
                .isLessThan(InvSearchUtils.score("sua hanh nhan", "B", "Sữa hạnh nhanx"));
    }
}
