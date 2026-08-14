package com.xdp.inv.report.inventory;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportTotal;
import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import com.xdp.inv.report.inventory.service.InventoryBalanceReportService;
import com.xdp.inv.report.inventory.service.InventoryBalanceRealtimeReportService;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryBalanceReportServiceTest {

    @Test
    void defaultsToLatestClosedMonth() {
        InventoryBalanceReportCustomRepo repository = mock(InventoryBalanceReportCustomRepo.class);
        InventoryBalanceReportService service = service(repository);
        LocalDate latest = LocalDate.of(2026, 8, 1);
        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();
        request.setIncludeRealtime(false);
        when(repository.findLatestClosedMonth(100L)).thenReturn(latest);
        when(repository.search(100L, latest, latest, request)).thenReturn(emptyResult());

        var response = service.search(100L, request, 0, 50);

        assertThat(response.fromMonth()).isEqualTo(latest);
        assertThat(response.toMonth()).isEqualTo(latest);
        verify(repository).search(100L, latest, latest, request);
    }

    @Test
    void normalizesSelectedRangeToFirstDayOfMonth() {
        InventoryBalanceReportCustomRepo repository = mock(InventoryBalanceReportCustomRepo.class);
        InventoryBalanceReportService service = service(repository);
        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();
        request.setIncludeRealtime(false);
        request.setFromMonth(LocalDate.of(2026, 1, 18));
        request.setToMonth(LocalDate.of(2026, 6, 30));
        when(repository.search(
                100L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 1), request
        )).thenReturn(emptyResult());

        var response = service.search(100L, request, 0, 50);

        assertThat(response.fromMonth()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(response.toMonth()).isEqualTo(LocalDate.of(2026, 6, 1));
    }

    @Test
    void rejectsInvalidPeriodAndSortDirection() {
        InventoryBalanceReportCustomRepo repository = mock(InventoryBalanceReportCustomRepo.class);
        InventoryBalanceReportService service = service(repository);
        InventoryBalanceReportRequest invalidPeriod = new InventoryBalanceReportRequest();
        invalidPeriod.setIncludeRealtime(false);
        invalidPeriod.setFromMonth(LocalDate.of(2026, 8, 1));
        invalidPeriod.setToMonth(LocalDate.of(2026, 1, 1));
        assertThatThrownBy(() -> service.search(100L, invalidPeriod, 0, 50)).isInstanceOf(BusinessException.class);

        InventoryBalanceReportRequest invalidSort = new InventoryBalanceReportRequest();
        invalidSort.setIncludeRealtime(false);
        invalidSort.setFromMonth(LocalDate.of(2026, 8, 1));
        invalidSort.setSortDirection("INVALID");
        assertThatThrownBy(() -> service.search(100L, invalidSort, 0, 50)).isInstanceOf(BusinessException.class);
    }

    private InventoryBalanceReportCustomRepo.SearchResult emptyResult() {
        BigDecimal zero = BigDecimal.ZERO;
        return new InventoryBalanceReportCustomRepo.SearchResult(
                List.of(), new InventoryBalanceReportTotal(zero, zero, zero, zero, zero, zero, zero, zero, false),
                0, null, null, 0, null, null, false);
    }

    private InventoryBalanceReportService service(InventoryBalanceReportCustomRepo repository) {
        return new InventoryBalanceReportService(repository, mock(InventoryBalanceRealtimeReportService.class),
                mock(com.xdp.inv.report.inventory.service.InventoryBalanceUnitEnricher.class));
    }
}
