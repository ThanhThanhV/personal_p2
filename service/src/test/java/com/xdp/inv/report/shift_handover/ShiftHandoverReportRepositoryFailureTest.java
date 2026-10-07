package com.xdp.inv.report.shift_handover;

import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportRequest;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportSort;
import com.xdp.inv.report.shift_handover.repository.ShiftHandoverReportRepository;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShiftHandoverReportRepositoryFailureTest {
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final ShiftHandoverReportRepository repository = new ShiftHandoverReportRepository(jdbc);

    @Test
    void missingTotalsUsesReportMessageKey() {
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());

        assertThatThrownBy(this::search)
                .isInstanceOfSatisfying(BusinessException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo(ValidationCode.shift_handover_report_totals_missing.getCode());
                    assertThat(exception.getMessage()).isEqualTo("shift_handover_report.totals.missing");
                });
    }

    @Test
    void databaseFailuresUseMessageKeyAndKeepCauseForBothQueries() {
        var cause = new DataAccessResourceFailureException("private database details");
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenThrow(cause);

        assertQueryFailure(catchThrowable(this::search), cause);
        assertQueryFailure(catchThrowable(() -> repository.locations(100L, Set.of(1L))), cause);
    }

    @Test
    void missingSqlResourceUsesMessageKeyAndKeepsIoCause() {
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(
                ShiftHandoverReportRepository.class, "load", "report/shift_handover/missing.sql"))
                .isInstanceOfSatisfying(BusinessException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo(ValidationCode.shift_handover_report_sql_unavailable.getCode());
                    assertThat(exception.getMessage()).isEqualTo("shift_handover_report.sql.unavailable");
                    assertThat(exception.getCause()).isInstanceOf(IOException.class);
                });
    }

    private void assertQueryFailure(Throwable throwable, Throwable cause) {
        assertThat(throwable).isInstanceOfSatisfying(BusinessException.class, exception -> {
            assertThat(exception.getCode()).isEqualTo(ValidationCode.shift_handover_report_query_failed.getCode());
            assertThat(exception.getMessage()).isEqualTo("shift_handover_report.query.failed");
            assertThat(exception.getMessage()).doesNotContain("private database details");
            assertThat(exception.getCause()).isSameAs(cause);
        });
    }

    private void search() {
        ReflectionTestUtils.setField(repository, "schema", "scm_inv_service_h2");
        var request = new ShiftHandoverReportRequest();
        request.setFromDate(Instant.parse("2026-10-07T00:00:00Z"));
        request.setToDate(Instant.parse("2026-10-07T08:00:00Z"));
        repository.search(100L, request, 0, 50, ShiftHandoverReportSort.QUANTITY, "DESC");
    }
}
