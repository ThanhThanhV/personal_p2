package com.xdp.inv.report.inventory;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;
import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import com.xdp.inv.report.inventory.service.InventoryBalanceRealtimeReportService;
import com.xdp.inv.report.inventory.service.InventoryBalanceUnitEnricher;
import com.xdp.inv.report.common.ReportScalePolicy;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryBalanceRealtimeReportServiceTest {

    @Test
    void missingCheckpointUsesZeroOpeningAndStillReturnsMovements() {
        InventoryBalanceReportCustomRepo reportRepo = mock(InventoryBalanceReportCustomRepo.class);
        InventoryBalanceUnitEnricher unitEnricher = mock(InventoryBalanceUnitEnricher.class);

        InventoryBalanceReportRow dimensions = new InventoryBalanceReportRow(
                10L, "S1", "Site", 20L, "W1", "Warehouse", null,
                null, null, null, null, 30L, "I1", "Item", null, null, null,
                null, null, null, "MOVING_AVERAGE", "EA", null,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO);
        var raw = new InventoryBalanceReportCustomRepo.ReportDataRow(
                LocalDate.of(2026, 8, 1), dimensions, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("5"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("50"), BigDecimal.ZERO, null, null, false);
        when(reportRepo.searchReportDataset(anyLong(), any(), any(), any(), any()))
                .thenReturn(new InventoryBalanceReportCustomRepo.ReportDataset(List.of(raw), null, null));
        when(unitEnricher.enrich(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

        InventoryBalanceRealtimeReportService service = new InventoryBalanceRealtimeReportService(
                reportRepo, unitEnricher, scalePolicy());
        var response = service.search(com.xdp.lib.dto.RequestContext.of(1L, "tester"), LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 1),
                Instant.parse("2026-08-15T00:00:00Z"), new InventoryBalanceReportRequest());

        assertThat(response.content()).singleElement().satisfies(row -> {
            assertThat(row.openingQty()).isZero();
            assertThat(row.openingAmount()).isZero();
            assertThat(row.importQty()).isEqualByComparingTo("5");
            assertThat(row.importAmount()).isEqualByComparingTo("50");
            assertThat(row.closingQty()).isEqualByComparingTo("5");
            assertThat(row.closingAmount()).isEqualByComparingTo("50");
        });
        verify(reportRepo, times(1)).searchReportDataset(anyLong(), any(), any(), any(), any());
    }

    @Test
    void roundsRowsAndTotalsWithCompanyReportScale() {
        InventoryBalanceReportCustomRepo reportRepo = mock(InventoryBalanceReportCustomRepo.class);
        InventoryBalanceUnitEnricher unitEnricher = mock(InventoryBalanceUnitEnricher.class);
        InventoryBalanceReportRow dimensions = new InventoryBalanceReportRow(
                10L, "S1", "Site", 20L, "W1", "Warehouse", null,
                null, null, null, null, 30L, "I1", "Item", null, null, null,
                null, null, null, "MOVING_AVERAGE", "EA", null,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO);
        var raw = new InventoryBalanceReportCustomRepo.ReportDataRow(
                LocalDate.of(2026, 8, 1), dimensions, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("1.23456"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("12.6"), BigDecimal.ZERO, null, null, false);
        when(reportRepo.searchReportDataset(anyLong(), any(), any(), any(), any()))
                .thenReturn(new InventoryBalanceReportCustomRepo.ReportDataset(List.of(raw), null, null));
        when(unitEnricher.enrich(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        ReportScalePolicy policy = mock(ReportScalePolicy.class);
        when(policy.resolve(any())).thenReturn(new ReportScalePolicy.Scale(0, 3));
        InventoryBalanceRealtimeReportService service = new InventoryBalanceRealtimeReportService(
                reportRepo, unitEnricher, policy);

        var response = service.search(com.xdp.lib.dto.RequestContext.of(1L, "tester"), LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 1),
                Instant.parse("2026-08-15T00:00:00Z"), new InventoryBalanceReportRequest());

        assertThat(response.content()).singleElement().satisfies(row -> {
            assertThat(row.importQty()).isEqualByComparingTo("1.235");
            assertThat(row.importAmount()).isEqualByComparingTo("13");
            assertThat(row.closingAverageCost()).isEqualByComparingTo("10");
        });
        assertThat(response.total().importQty()).isEqualByComparingTo("1.235");
        assertThat(response.total().importAmount()).isEqualByComparingTo("13");
    }

    private ReportScalePolicy scalePolicy() {
        ReportScalePolicy policy = mock(ReportScalePolicy.class);
        when(policy.resolve(any())).thenReturn(new ReportScalePolicy.Scale(0, 3));
        return policy;
    }

}
