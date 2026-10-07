package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.migrate.service.grpo.GrPoMigrationService;
import com.xdp.inv.migrate.service.grpo.GrPoRetryBatchService;

import com.xdp.inv.migrate.dto.grpo.GrPoRetryBatchRequest;

import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GrPoRetryBatchServiceTest {

    private final GrPoMigrationService migrationService = mock(GrPoMigrationService.class);
    private final LogSyncDataService logService = mock(LogSyncDataService.class);
    private final GrPoRetryBatchService service = new GrPoRetryBatchService(migrationService, logService);
    private final RequestContext context = RequestContext.of(10L, "tester");

    @Test
    void continuesAfterOneVoucherFailsAndReturnsEverySelectedCode() {
        when(migrationService.sync(context, "GR-01")).thenReturn(syncSuccess("GR-01"));
        when(migrationService.sync(context, "GR-02")).thenThrow(new IllegalStateException("Missing item"));
        when(migrationService.sync(context, "GR-03")).thenReturn(syncSuccess("GR-03"));

        Map<String, Object> response = service.retry(context, GrPoRetryBatchRequest.builder()
                .codes(List.of("GR-01", "GR-02", "GR-03"))
                .build());

        assertEquals(3, response.get("total"));
        assertEquals(2, response.get("success"));
        assertEquals(1, response.get("failed"));
        assertEquals(0, response.get("skipped"));
        List<?> details = (List<?>) response.get("details");
        assertEquals(3, details.size());
        assertEquals("ERROR", ((Map<?, ?>) details.get(1)).get("status"));
        assertEquals("Missing item", ((Map<?, ?>) details.get(1)).get("messageError"));
        verify(logService).saveLog(any(LogSyncData.class));
        verify(migrationService).sync(context, "GR-03");
    }

    @Test
    void deduplicatesCodesAndReportsNoLongerEligibleVoucherAsSkipped() {
        when(migrationService.sync(context, "GR-01")).thenReturn(Map.of(
                "total", 0, "details", List.of()));

        Map<String, Object> response = service.retry(context, GrPoRetryBatchRequest.builder()
                .codes(List.of(" GR-01 ", "GR-01"))
                .build());

        assertEquals(1, response.get("total"));
        assertEquals(1, response.get("skipped"));
        assertEquals(1, ((List<?>) response.get("details")).size());
    }

    @Test
    void rejectsEmptySelection() {
        assertThrows(IllegalArgumentException.class,
                () -> service.retry(context, new GrPoRetryBatchRequest()));
    }

    private Map<String, Object> syncSuccess(String code) {
        return Map.of(
                "total", 1,
                "details", List.of(Map.of("code", code, "status", "success")));
    }
}
