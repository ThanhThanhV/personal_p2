package com.xdp.inv.report.inventory_alert;

import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.repository.InventoryAlertReportRepository;
import com.xdp.inv.report.inventory_alert.repository.InventoryAlertReportRepository.InventoryAlertSourceRow;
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
    void aggregatesWarehousesAndKeepsOnlyValuesOutsideConfiguredLimits() {
        InventoryAlertReportRepository repository = mock(InventoryAlertReportRepository.class);
        RequestContext context = RequestContext.of(10L, "tester");
        when(repository.snapshot(eq(10L), any(), any())).thenReturn(List.of(
                row(1L, "VT01", "Vật tư 1", "3", "30", 10, 20),
                row(1L, "VT01", "Vật tư 1", "4", "40", 10, 20),
                row(2L, "VT02", "Vật tư 2", "15", "150", 10, 20)));
        InventoryAlertReportService service = new InventoryAlertReportService(repository);
        InventoryAlertReportRequest request = request();
        request.setGoodsGroupIds(List.of(5L));
        request.setUnits(List.of("KG"));

        var result = service.search(context, request, 0, 50);

        assertThat(result.content()).singleElement().satisfies(alert -> {
            assertThat(alert.no()).isEqualTo(1);
            assertThat(alert.itemCode()).isEqualTo("VT01");
            assertThat(alert.quantity()).isEqualByComparingTo("7");
            assertThat(alert.minimumQuantity()).isEqualByComparingTo("10");
            assertThat(alert.maximumQuantity()).isEqualByComparingTo("20");
            assertThat(alert.amount()).isEqualByComparingTo("70");
        });
        assertThat(result.totalQuantity()).isEqualByComparingTo("7");
        assertThat(result.totalAmount()).isEqualByComparingTo("70");

        verify(repository).snapshot(eq(10L), any(), eq(request));
    }

    @Test
    void returnsAboveMaximumAsAlertAndAssignsPageSequence() {
        InventoryAlertReportRepository repository = mock(InventoryAlertReportRepository.class);
        RequestContext context = RequestContext.of(10L, "tester");
        when(repository.snapshot(eq(10L), any(), any())).thenReturn(List.of(
                row(1L, "A", "A", "25", "250", 10, 20),
                row(2L, "B", "B", "5", "50", 10, 20)));
        InventoryAlertReportService service = new InventoryAlertReportService(repository);

        var result = service.search(context, request(), 1, 1);

        assertThat(result.totalElements()).isEqualTo(2);
        assertThat(result.totalPages()).isEqualTo(2);
        assertThat(result.content()).singleElement().satisfies(alert -> {
            assertThat(alert.no()).isEqualTo(2);
            assertThat(alert.itemCode()).isEqualTo("B");
        });
    }

    @Test
    void doesNotAlertAtBoundaryOrWhenBothLimitsAreMissing() {
        InventoryAlertReportRepository repository = mock(InventoryAlertReportRepository.class);
        when(repository.snapshot(eq(10L), any(), any())).thenReturn(List.of(
                row(1L, "BOUNDARY", "Boundary", "10", "100", 10, 20),
                row(2L, "NO-LIMIT", "No limit", "0", "0", null, null)));

        var result = new InventoryAlertReportService(repository)
                .search(RequestContext.of(10L, "tester"), request(), 0, 50);

        assertThat(result.content()).isEmpty();
        assertThat(result.totalElements()).isZero();
    }

    @Test
    void rejectsMissingOrReversedPeriod() {
        InventoryAlertReportRepository repository = mock(InventoryAlertReportRepository.class);
        InventoryAlertReportService service = new InventoryAlertReportService(repository);
        InventoryAlertReportRequest missing = new InventoryAlertReportRequest();

        assertThatThrownBy(() -> service.search(RequestContext.of(10L, "tester"), missing, 0, 50))
                .isInstanceOf(RuntimeException.class);

        InventoryAlertReportRequest reversed = request();
        reversed.setFromDate(LocalDate.of(2026, 8, 21));
        assertThatThrownBy(() -> service.search(RequestContext.of(10L, "tester"), reversed, 0, 50))
                .isInstanceOf(RuntimeException.class);
    }

    private InventoryAlertReportRequest request() {
        InventoryAlertReportRequest request = new InventoryAlertReportRequest();
        request.setFromDate(LocalDate.of(2026, 8, 1));
        request.setToDate(LocalDate.of(2026, 8, 20));
        return request;
    }

    private InventoryAlertSourceRow row(Long itemId, String itemCode, String itemName,
                                        String quantity, String amount, Integer minimum, Integer maximum) {
        return new InventoryAlertSourceRow(itemId, itemCode, itemName, "KG",
                new BigDecimal(quantity), new BigDecimal(amount), minimum, maximum);
    }
}
