package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.migrate.service.syncaudit.GrPoSyncAuditService;

import com.xdp.inv.migrate.dto.syncaudit.GrPoSyncAuditRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
        verifyNoInteractions(jdbc, sources);
    }

    @Test
    void rejectsInvalidDateRangeBeforeQueryingDatabase() {
        GrPoSyncAuditRequest request = GrPoSyncAuditRequest.builder()
                .fromDate(LocalDate.of(2026, 8, 31))
                .toDate(LocalDate.of(2026, 8, 1))
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> service.search(RequestContext.of(1L, "tester"), request));
        verifyNoInteractions(jdbc, sources);
    }

    @Test
    void buildsFilteredPagedAuditAndReturnsSummary() {
        Date date = Date.from(Instant.parse("2026-08-15T00:00:00Z"));
        when(sources.sourceHeaders(eq(10L), any())).thenReturn(List.of(
                Map.of("id", 1L, "code", "GR-01", "document_date", date, "inventory_synced", false),
                Map.of("id", 2L, "code", "GR-02", "document_date", date, "inventory_synced", true)));
        when(jdbc.queryForList(anyString(), anyMap()))
                .thenReturn(List.of(Map.of("code", "GR-02", "inv_header_id", 10L, "inv_status", 5)))
                .thenReturn(List.of());
        GrPoSyncAuditRequest request = GrPoSyncAuditRequest.builder()
                .keyword(" gr ").fromDate(LocalDate.of(2026, 8, 1)).toDate(LocalDate.of(2026, 8, 31))
                .states(List.of("not_in_inv", "synced")).page(0).size(1).build();
        Map<String, Object> result = service.search(RequestContext.of(10L, "tester"), request);
        assertEquals(2L, result.get("totalElements"));
        assertEquals(2L, result.get("totalPages"));
        assertEquals(1, ((List<?>) result.get("content")).size());
        assertEquals(Map.of("NOT_IN_INV", 1L, "SYNC_ERROR", 0L, "SYNCED", 1L, "SYNC_PENDING", 0L), result.get("summary"));
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).queryForList(sql.capture(), anyMap());
        assertTrue(sql.getAllValues().stream().noneMatch(query -> query.contains("scm_po_service.")));
        // SYNCED trong audit la da co phieu, marker van la gia tri PO qua API.
        request.setPage(1);
        when(jdbc.queryForList(anyString(), anyMap()))
                .thenReturn(List.of(Map.of("code", "GR-02", "inv_header_id", 10L, "inv_status", 5)))
                .thenReturn(List.of());
        result = service.search(RequestContext.of(10L, "tester"), request);
        Map<?, ?> row = (Map<?, ?>) ((List<?>) result.get("content")).getFirst();
        assertEquals(false, row.get("po_sync_marker"));
        assertEquals(true, row.get("can_sync_again"));
    }

    @Test
    void identifiesPoApiFailureWithoutExposingUpstreamPayload() {
        RuntimeException upstream = new IllegalStateException("private SQL, credential, upstream payload");
        when(sources.sourceHeaders(eq(10L), any())).thenThrow(upstream);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.search(RequestContext.of(10L, "tester"), null));

        assertTrue(failure.getMessage().contains("SCM PO qua API /gr-header/inventory-refs"));
        assertTrue(!failure.getMessage().contains("private SQL"));
        assertEquals(upstream, failure.getCause());
        verifyNoInteractions(jdbc);
    }

    @Test
    void identifiesPoCodesApiFailure() {
        when(sources.sourceHeaders(eq(10L), any())).thenThrow(new IllegalStateException("upstream failed"));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.search(RequestContext.of(10L, "tester"),
                        GrPoSyncAuditRequest.builder().codes(List.of("GR-01")).build()));

        assertTrue(failure.getMessage().contains("SCM PO qua API /gr-header/get-by-codes"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void identifiesMissingInvColumnAndKeepsSqlOnlyInCause() {
        when(sources.sourceHeaders(eq(10L), any())).thenReturn(List.of(Map.of("code", "GR-01")));
        BadSqlGrammarException cause = new BadSqlGrammarException("receipt read", "private SQL",
                new SQLException("ERROR: column \"data\" does not exist\nprivate detail", "42703"));
        when(jdbc.queryForList(anyString(), anyMap())).thenThrow(cause);

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.search(RequestContext.of(10L, "tester"), null));

        assertTrue(failure.getMessage().contains("scm_inv_service.inv_header"));
        assertTrue(failure.getMessage().contains("Thiếu cột \"data\""));
        assertTrue(failure.getMessage().contains("SQLSTATE 42703"));
        assertTrue(failure.getMessage().contains("GR-01"));
        assertTrue(!failure.getMessage().contains("private"));
        assertEquals(cause, failure.getCause());
    }

    @Test
    void readsAllReceiptsAndLogsInTwoQueriesBeforeMergingMoreThanOneBatch() {
        List<Map<String, Object>> headers = IntStream.rangeClosed(1, 501)
                .mapToObj(index -> Map.<String, Object>of("id", (long) index, "code", "GR-" + index)).toList();
        when(sources.sourceHeaders(eq(10L), any())).thenReturn(headers);
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of());

        Map<String, Object> result = service.search(RequestContext.of(10L, "tester"), null);

        assertEquals(501L, result.get("totalElements"));
        assertEquals(Map.of("NOT_IN_INV", 501L, "SYNC_ERROR", 0L, "SYNCED", 0L, "SYNC_PENDING", 0L), result.get("summary"));
        verify(jdbc, times(2)).queryForList(anyString(), anyMap());
    }

    @Test
    void skipsInvReadsWhenSourceIsEmpty() {
        when(sources.sourceHeaders(eq(10L), any())).thenReturn(List.of());

        Map<String, Object> result = service.search(RequestContext.of(10L, "tester"), null);

        assertEquals(0L, result.get("totalElements"));
        assertEquals(Map.of("NOT_IN_INV", 0L, "SYNC_ERROR", 0L, "SYNCED", 0L, "SYNC_PENDING", 0L), result.get("summary"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void missingEligiblePoSourceIsReportedWithoutCallingItAnInventorySyncError() {
        when(sources.sourceHeaders(eq(10L), any())).thenReturn(List.of(
                Map.of("id", 1L, "code", "GR-01")));
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of());

        Map<String, Object> result = service.search(RequestContext.of(10L, "tester"),
                GrPoSyncAuditRequest.builder().codes(List.of("GR-01", "MISSING")).build());

        assertEquals(List.of("MISSING"), result.get("sourceNotFoundCodes"));
        assertEquals(1L, result.get("totalElements"));
    }
}
