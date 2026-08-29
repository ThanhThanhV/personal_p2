package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.migrate.service.grpo.GrPoSyncAuditService;

import com.xdp.inv.migrate.dto.grpo.GrPoSyncAuditRequest;

import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;

class GrPoSyncAuditServiceTest {

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final GrPoSyncAuditService service = new GrPoSyncAuditService(jdbc);

    @Test
    void rejectsUnknownSyncStateBeforeQueryingDatabase() {
        GrPoSyncAuditRequest request = GrPoSyncAuditRequest.builder()
                .states(List.of("KAFKA_BROKEN"))
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> service.search(RequestContext.of(1L, "tester"), request));
    }

    @Test
    void rejectsInvalidDateRangeBeforeQueryingDatabase() {
        GrPoSyncAuditRequest request = GrPoSyncAuditRequest.builder()
                .fromDate(LocalDate.of(2026, 8, 31))
                .toDate(LocalDate.of(2026, 8, 1))
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> service.search(RequestContext.of(1L, "tester"), request));
    }

    @Test
    void buildsFilteredPagedAuditAndReturnsSummary() {
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(2L);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class)))
                .thenReturn(List.of(Map.of("code", "GR-01", "sync_state", "NOT_IN_INV")))
                .thenReturn(List.of(
                        Map.of("sync_state", "NOT_IN_INV", "total", 2L),
                        Map.of("sync_state", "SYNCED", "total", 5L)));

        GrPoSyncAuditRequest request = GrPoSyncAuditRequest.builder()
                .codes(List.of("GR-01"))
                .keyword(" gr ")
                .fromDate(LocalDate.of(2026, 8, 1))
                .toDate(LocalDate.of(2026, 8, 31))
                .states(List.of("not_in_inv", "sync_error"))
                .page(2)
                .size(25)
                .build();

        Map<String, Object> result = service.search(RequestContext.of(10L, "tester"), request);

        assertEquals(2, result.get("page"));
        assertEquals(25, result.get("size"));
        assertEquals(2L, result.get("totalElements"));
        assertEquals(1L, result.get("totalPages"));
        assertEquals(1, ((List<?>) result.get("content")).size());
        assertEquals(Map.of("NOT_IN_INV", 2L, "SYNC_ERROR", 0L, "SYNCED", 5L), result.get("summary"));

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> paramsCaptor = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc).queryForObject(sqlCaptor.capture(), paramsCaptor.capture(), eq(Long.class));
        String sql = sqlCaptor.getValue();
        SqlParameterSource params = paramsCaptor.getValue();
        assertTrue(sql.contains("LEFT JOIN LATERAL"));
        assertTrue(sql.contains("ORDER BY h.create_date DESC NULLS LAST, h.id DESC LIMIT 1"));
        assertTrue(sql.contains("IN (:auditStates)"));
        assertEquals(10L, params.getValue("companyId"));
        assertEquals(50L, params.getValue("offset"));
        assertEquals("%gr%", params.getValue("keyword"));
        assertEquals(LocalDate.of(2026, 9, 1), params.getValue("toDateExclusive"));
        assertEquals(List.of("NOT_IN_INV", "SYNC_ERROR"), params.getValue("auditStates"));
    }
}
