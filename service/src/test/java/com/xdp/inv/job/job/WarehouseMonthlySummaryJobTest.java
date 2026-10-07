package com.xdp.inv.job.job;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.job.dto.request.JobRunRequest;
import com.xdp.inv.service.summary.WarehouseMonthlySummaryService;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class WarehouseMonthlySummaryJobTest {

    private final WarehouseMonthlySummaryJob job = new WarehouseMonthlySummaryJob(
            mock(WarehouseMonthlySummaryService.class), new ObjectMapper().findAndRegisterModules());

    @Test
    void acceptsOneCompleteMonthForManualExecution() {
        JobRunRequest request = request(Map.of("year", 2026, "month", 8));

        job.validateRequest(request, true);
    }

    @Test
    void rejectsWarehouseSiteLocationAndItemScope() {
        assertThatThrownBy(() -> job.validateRequest(request(Map.of(
                "year", 2026,
                "month", 8,
                "warehouseIds", java.util.List.of(10L))), true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unsupported params")
                .hasMessageContaining("warehouseIds");
    }

    @Test
    void acceptsRangeForManualExecution() {
        job.validateRequest(request(Map.of(
                "action", "REBUILD_RANGE",
                "fromDate", LocalDate.of(2025, 1, 1),
                "toDate", LocalDate.of(2026, 8, 31))), true);
    }

    @Test
    void rejectsInvalidRangeAndMissingManualParams() {
        assertThatThrownBy(() -> job.validateRequest(request(Map.of(
                "action", "REBUILD_RANGE",
                "fromDate", LocalDate.of(2026, 9, 1),
                "toDate", LocalDate.of(2026, 8, 31))), true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fromDate");

        assertThatThrownBy(() -> job.validateRequest(new JobRunRequest(), true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("REBUILD_MONTH or REBUILD_RANGE");
    }

    @Test
    void scheduledExecutionMayDefaultToPreviousMonth() {
        job.validateRequest(null, false);
        job.validateRequest(new JobRunRequest(), false);
    }

    private static JobRunRequest request(Map<String, Object> params) {
        JobRunRequest request = new JobRunRequest();
        request.setParams(params);
        return request;
    }
}
