package com.xdp.inv.report.inventory;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportResponse;
import com.xdp.inv.report.inventory.service.InventoryBalanceReportService;
import com.xdp.inv.report.inventory.service.InventoryBalanceRealtimeReportService;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryBalanceReportServiceTest {

    @Test
    void defaultsToCurrentMonthWithoutAnyModeFlag() {
        InventoryBalanceRealtimeReportService queryService = mock(InventoryBalanceRealtimeReportService.class);
        InventoryBalanceReportResponse response = emptyResponse();
        when(queryService.search(any(), any(), any(), any(), any())).thenReturn(response);
        InventoryBalanceReportService service = new InventoryBalanceReportService(queryService);

        RequestContext context = RequestContext.of(100L, "tester");
        service.search(context, new InventoryBalanceReportRequest(), 0, 50);

        LocalDate currentMonth = LocalDate.now().withDayOfMonth(1);
        verify(queryService).search(eq(context), eq(currentMonth), eq(currentMonth), any(), any());
    }

    @Test
    void normalizesSelectedRangeToFirstDayOfMonth() {
        InventoryBalanceRealtimeReportService queryService = mock(InventoryBalanceRealtimeReportService.class);
        InventoryBalanceReportResponse response = emptyResponse();
        when(queryService.search(any(), any(), any(), any(), any())).thenReturn(response);
        InventoryBalanceReportService service = new InventoryBalanceReportService(queryService);
        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();
        request.setFromMonth(LocalDate.of(2026, 1, 18));
        request.setToMonth(LocalDate.of(2026, 6, 30));

        RequestContext context = RequestContext.of(100L, "tester");
        service.search(context, request, 0, 50);

        verify(queryService).search(eq(context), eq(LocalDate.of(2026, 1, 1)),
                eq(LocalDate.of(2026, 6, 1)), any(), eq(request));
        assertThat(request.getPage()).isZero();
        assertThat(request.getSize()).isEqualTo(50);
    }

    @Test
    void rejectsInvalidPeriodAndSortDirection() {
        InventoryBalanceReportService service = new InventoryBalanceReportService(
                mock(InventoryBalanceRealtimeReportService.class));
        InventoryBalanceReportRequest invalidPeriod = new InventoryBalanceReportRequest();
        invalidPeriod.setFromMonth(LocalDate.of(2026, 8, 1));
        invalidPeriod.setToMonth(LocalDate.of(2026, 1, 1));
        RequestContext context = RequestContext.of(100L, "tester");
        assertThatThrownBy(() -> service.search(context, invalidPeriod, 0, 50))
                .isInstanceOf(BusinessException.class);

        InventoryBalanceReportRequest invalidSort = new InventoryBalanceReportRequest();
        invalidSort.setFromMonth(LocalDate.of(2026, 8, 1));
        invalidSort.setSortDirection("INVALID");
        assertThatThrownBy(() -> service.search(context, invalidSort, 0, 50))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void exportIgnoresPayloadPagingAndRequestsTheWholeFilteredDataset() {
        InventoryBalanceRealtimeReportService queryService = mock(InventoryBalanceRealtimeReportService.class);
        InventoryBalanceReportResponse response = emptyResponse();
        when(queryService.search(any(), any(), any(), any(), any())).thenReturn(response);
        InventoryBalanceReportService service = new InventoryBalanceReportService(queryService);
        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();
        request.setPage(7);
        request.setSize(10);

        service.export(RequestContext.of(100L, "tester"), request);

        ArgumentCaptor<InventoryBalanceReportRequest> criteria =
                ArgumentCaptor.forClass(InventoryBalanceReportRequest.class);
        verify(queryService).search(any(), any(), any(), any(), criteria.capture());
        assertThat(criteria.getValue().getPage()).isZero();
        assertThat(criteria.getValue().getSize()).isEqualTo(Integer.MAX_VALUE);
    }

    private InventoryBalanceReportResponse emptyResponse() {
        InventoryBalanceReportResponse response = mock(InventoryBalanceReportResponse.class);
        when(response.content()).thenReturn(List.of());
        return response;
    }
}
