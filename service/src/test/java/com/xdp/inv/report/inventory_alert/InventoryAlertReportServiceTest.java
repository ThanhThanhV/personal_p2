package com.xdp.inv.report.inventory_alert;

import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRow;
import com.xdp.inv.report.inventory_alert.repository.InventoryAlertReportRepository;
import com.xdp.inv.report.inventory_alert.service.InventoryAlertReportService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryAlertReportServiceTest {

    @Test
    void usesClosedCheckpointAndKeepsDatabasePagingMetadata() {
        InventoryAlertReportRepository repository = mock(InventoryAlertReportRepository.class);
        ReportScalePolicy scalePolicy = scalePolicy();
        InventoryAlertReportService service = new InventoryAlertReportService(repository, scalePolicy);
        InventoryAlertReportRequest request = request(LocalDate.of(2026, 8, 21));
        LocalDate checkpoint = LocalDate.of(2026, 7, 1);
        when(repository.latestClosedCheckpoint(10L, LocalDate.of(2026, 8, 1), false))
                .thenReturn(checkpoint);
        when(repository.search(eq(10L), eq(checkpoint), any(), any(), eq(request), eq(1), eq(20)))
                .thenReturn(new InventoryAlertReportRepository.AlertPage(List.of(row()), 41,
                        new BigDecimal("7.123"), new BigDecimal("70.129")));

        var result = service.search(RequestContext.of(10L, "tester"), request, 1, 20);

        assertThat(result.content()).singleElement().satisfies(value -> {
            assertThat(value.no()).isEqualTo(21);
            assertThat(value.quantity()).isEqualByComparingTo("7.12");
            assertThat(value.amount()).isEqualByComparingTo("70.13");
        });
        assertThat(result.totalElements()).isEqualTo(41);
        assertThat(result.totalPages()).isEqualTo(3);
        verify(repository).search(eq(10L), eq(checkpoint), any(), any(), eq(request), eq(1), eq(20));
    }

    @Test
    void allowsCurrentMonthCheckpointOnlyForItsLastDay() {
        InventoryAlertReportRepository repository = mock(InventoryAlertReportRepository.class);
        InventoryAlertReportService service = new InventoryAlertReportService(repository, scalePolicy());
        InventoryAlertReportRequest request = request(LocalDate.of(2026, 8, 31));
        when(repository.latestClosedCheckpoint(10L, LocalDate.of(2026, 8, 1), true))
                .thenReturn(LocalDate.of(2026, 8, 1));
        when(repository.search(eq(10L), eq(LocalDate.of(2026, 8, 1)), any(), any(), eq(request), eq(0), eq(50)))
                .thenReturn(new InventoryAlertReportRepository.AlertPage(List.of(), 0,
                        BigDecimal.ZERO, BigDecimal.ZERO));

        var result = service.search(RequestContext.of(10L, "tester"), request, 0, 50);

        assertThat(result.content()).isEmpty();
        verify(repository).latestClosedCheckpoint(10L, LocalDate.of(2026, 8, 1), true);
    }

    @Test
    void rejectsMissingDateOrMissingCheckpoint() {
        InventoryAlertReportRepository repository = mock(InventoryAlertReportRepository.class);
        InventoryAlertReportService service = new InventoryAlertReportService(repository, scalePolicy());

        assertThatThrownBy(() -> service.search(RequestContext.of(10L, "tester"),
                new InventoryAlertReportRequest(), 0, 50)).isInstanceOf(RuntimeException.class);

        InventoryAlertReportRequest request = request(LocalDate.of(2026, 8, 21));
        when(repository.latestClosedCheckpoint(10L, LocalDate.of(2026, 8, 1), false)).thenReturn(null);
        assertThatThrownBy(() -> service.search(RequestContext.of(10L, "tester"), request, 0, 50))
                .isInstanceOf(RuntimeException.class);
    }

    private ReportScalePolicy scalePolicy() {
        ReportScalePolicy policy = mock(ReportScalePolicy.class);
        when(policy.resolve(any())).thenReturn(new ReportScalePolicy.Scale(2, 2));
        return policy;
    }

    private InventoryAlertReportRequest request(LocalDate toDate) {
        InventoryAlertReportRequest request = new InventoryAlertReportRequest();
        request.setToDate(toDate);
        return request;
    }

    private InventoryAlertReportRow row() {
        return new InventoryAlertReportRow(21, 1L, "VT01", "Vật tư 1", "KG", "KG",
                new BigDecimal("7.123"), BigDecimal.TEN, new BigDecimal("20"),
                new BigDecimal("70.129"));
    }
}
