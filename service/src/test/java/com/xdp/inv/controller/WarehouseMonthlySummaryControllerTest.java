package com.xdp.inv.controller;

import com.xdp.inv.dto.response.WarehouseMonthlySummaryDataResponse;
import com.xdp.inv.dto.search.WarehouseMonthlySummarySearch;
import com.xdp.inv.job.service.core.JobSubmissionService;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.report.warehouse_monthly.service.WarehouseMonthlyReportService;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.service.summary.WarehouseMonthlySummaryService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WarehouseMonthlySummaryControllerTest {

    @Test
    void exportUsesTheSearchFiltersWithoutPagination() {
        WarehouseMonthlySummaryRepo repository = mock(WarehouseMonthlySummaryRepo.class);
        WarehouseMonthlyReportService reportService = mock(WarehouseMonthlyReportService.class);
        WarehouseMonthlySummaryController controller = new WarehouseMonthlySummaryController(
                mock(WarehouseMonthlySummaryService.class), mock(JobSubmissionService.class),
                repository, reportService);
        WarehouseMonthlySummarySearch search = new WarehouseMonthlySummarySearch();
        search.setFromMonth(LocalDate.of(2026, 6, 15));
        search.setToMonth(LocalDate.of(2026, 8, 20));
        search.setWarehouseIds(List.of(10L, 20L));

        Page<WarehouseMonthlySummary> source = new PageImpl<>(List.of());
        Page<WarehouseMonthlySummaryDataResponse> enriched = new PageImpl<>(List.of());
        when(repository.searchDataByPayload(
                anyLong(), any(LocalDate.class), any(LocalDate.class),
                anyBoolean(), anyList(), anyBoolean(), anyList(), anyBoolean(), anyList(),
                anyBoolean(), anyList(), anyBoolean(), anyList(), any(Pageable.class)))
                .thenReturn(source);
        when(reportService.enrichData(any(RequestContext.class), same(source))).thenReturn(enriched);

        controller.exportData(100L, "tester", search);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).searchDataByPayload(
                eq(100L), eq(LocalDate.of(2026, 6, 1)), eq(LocalDate.of(2026, 8, 1)),
                eq(false), eq(List.of(-1L)), eq(true), eq(List.of(10L, 20L)),
                eq(false), eq(List.of("__none__")), eq(false), eq(List.of(-1L)),
                eq(false), eq(List.of(-1L)), pageable.capture());
        assertThat(pageable.getValue().isUnpaged()).isTrue();
        verify(reportService).enrichData(any(RequestContext.class), same(source));
    }
}
