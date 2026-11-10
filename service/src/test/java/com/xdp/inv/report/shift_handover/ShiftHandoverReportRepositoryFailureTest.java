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
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.time.Instant;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.math.BigDecimal;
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
        assertQueryFailure(catchThrowable(() -> repository.findDimensions(100L, request())), cause);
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
        repository.search(100L, request(), 0, 50, ShiftHandoverReportSort.QUANTITY, "DESC", "{}");
    }

    private ShiftHandoverReportRequest request() {
        ShiftHandoverReportRequest request = new ShiftHandoverReportRequest();
        request.setFromDate(Instant.parse("2026-10-07T00:00:00Z"));
        request.setToDate(Instant.parse("2026-10-07T08:00:00Z"));
        return request;
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void bindsMdSnapshotAndMapsOnlyRawMovementColumns() throws Exception {
        ReflectionTestUtils.setField(repository, "schema", "scm_inv_service");
        Set<String> removed = Set.of("item_code", "item_name", "site_code", "site_name", "warehouse_code", "warehouse",
                "zone_code", "zone_name", "rack_code", "rack_name", "row_code", "row_name", "location_code", "location_name", "location_path");
        ResultSet raw = mock(ResultSet.class, withSettings().defaultAnswer(call -> {
            if (call.getArguments().length > 0 && call.getArgument(0) instanceof String column && removed.contains(column)) {
                throw new AssertionError("Row mapper still reads removed MD column " + column);
            }
            return RETURNS_DEFAULTS.answer(call);
        }));
        when(raw.getLong(anyString())).thenReturn(1L);
        when(raw.getTimestamp("trans_date")).thenReturn(Timestamp.from(request().getFromDate()));
        when(raw.getBigDecimal("total_amount")).thenReturn(new BigDecimal("123.123456789012345"));
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(call -> List.of(((RowMapper) call.getArgument(2)).mapRow(raw, 0)));

        assertThat(repository.search(100L, request(), 0, 50, ShiftHandoverReportSort.ITEM_CODE, "ASC", "{}")
                .rows().getFirst().getTotalAmount()).isEqualByComparingTo("123.123456789012345");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> values = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc).query(sql.capture(), values.capture(), any(RowMapper.class));
        NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(sql.getValue()), values.getValue(), null);
        String runnable = sql.getValue().substring(sql.getValue().indexOf("*/") + 2);
        assertThat(runnable).doesNotContain("scm_inv_service.item ", "scm_inv_service.site ", "scm_inv_service.warehouse ", "scm_inv_service.warehouse_location ")
                .contains("jsonb_to_recordset", "md_locations", "UNION ALL", "PARTITION BY inv_transaction_id", "COALESCE(lh.create_date, lh.trans_date)",
                        "lt.standard_cost, it.standard_cost, i.standard_cost", "totals LEFT JOIN paged ON TRUE");
        String projection = runnable.substring(runnable.lastIndexOf("SELECT totals.*"));
        for (String column : removed) {
            assertThat(projection).doesNotContain("paged." + column + ",");
        }
    }
}
