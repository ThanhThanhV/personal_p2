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
    private final GrPoMigrationReferenceSupport sources = mock(GrPoMigrationReferenceSupport.class);
    private final GrPoSyncAuditService service = new GrPoSyncAuditService(jdbc, sources);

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
        java.util.Date date = java.util.Date.from(java.time.Instant.parse("2026-08-15T00:00:00Z"));
        when(sources.sourceHeaders(eq(10L), any())).thenReturn(List.of(
                Map.of("id", 1L, "code", "GR-01", "document_date", date, "inventory_synced", false),
                Map.of("id", 2L, "code", "GR-02", "document_date", date, "inventory_synced", true)));
        when(jdbc.queryForList(anyString(), org.mockito.ArgumentMatchers.anyMap()))
                .thenReturn(List.of(Map.of("code", "GR-02", "inv_header_id", 10L, "inv_status", 5)))
                .thenReturn(List.of());
        GrPoSyncAuditRequest request = GrPoSyncAuditRequest.builder()
                .keyword(" gr ").fromDate(LocalDate.of(2026, 8, 1)).toDate(LocalDate.of(2026, 8, 31))
                .states(List.of("not_in_inv", "synced")).page(0).size(1).build();
        Map<String, Object> result = service.search(RequestContext.of(10L, "tester"), request);
        assertEquals(2L, result.get("totalElements"));
        assertEquals(2L, result.get("totalPages"));
        assertEquals(1, ((List<?>) result.get("content")).size());
        assertEquals(Map.of("NOT_IN_INV", 1L, "SYNC_ERROR", 0L, "SYNCED", 1L), result.get("summary"));
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, org.mockito.Mockito.times(2)).queryForList(sql.capture(), org.mockito.ArgumentMatchers.anyMap());
        assertTrue(sql.getAllValues().stream().noneMatch(query -> query.contains("scm_po_service.")));
        // SYNCED trong audit la da co phieu, marker van la gia tri PO qua API.
        request.setPage(1);
        when(jdbc.queryForList(anyString(), org.mockito.ArgumentMatchers.anyMap()))
                .thenReturn(List.of(Map.of("code", "GR-02", "inv_header_id", 10L, "inv_status", 5)))
                .thenReturn(List.of());
        result = service.search(RequestContext.of(10L, "tester"), request);
        Map<?, ?> row = (Map<?, ?>) ((List<?>) result.get("content")).getFirst();
        assertEquals(false, row.get("po_sync_marker"));
        assertEquals(true, row.get("can_sync_again"));
    }
}
