package com.xdp.inv.job.job;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.job.dto.request.JobRunRequest;
import com.xdp.inv.service.summary.WarehouseMonthlySummaryService;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class WarehouseMonthlySummaryJobTest {

    private final WarehouseMonthlySummaryJob job = new WarehouseMonthlySummaryJob(
            mock(WarehouseMonthlySummaryService.class), new ObjectMapper());

    @Test
    void acceptsOnlyOneCompleteMonthForManualExecution() {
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
    void rejectsRangeAndMissingMonthForManualExecution() {
        assertThatThrownBy(() -> job.validateRequest(request(Map.of(
                "action", "REBUILD_RANGE",
                "year", 2026,
                "month", 8)), true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("one complete month");

        assertThatThrownBy(() -> job.validateRequest(new JobRunRequest(), true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("requires year/month");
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
