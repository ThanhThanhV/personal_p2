package com.xdp.inv.report.inventory_status;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportResponse;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRow;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportTotal;
import com.xdp.inv.report.inventory.dto.InventoryBalanceScope;
import com.xdp.inv.report.inventory.service.InventoryBalanceReportService;
import com.xdp.inv.report.inventory_status.service.InventoryStatusReportService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryStatusReportServiceTest {

    @Test
    void projectsVerifiedInventoryBalanceAndForcesWarehouseScope() {
        InventoryBalanceReportService inventoryService = mock(InventoryBalanceReportService.class);
        RequestContext context = RequestContext.of(100L, "tester");
        InventoryBalanceReportRow row = row("10.125", "3.250", "2.125", "11.250");
        InventoryBalanceReportResponse source = new InventoryBalanceReportResponse(
                LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 1), 1, true,
                null, null, false, Instant.parse("2026-08-31T23:59:59Z"), InventoryBalanceScope.WAREHOUSE,
                new InventoryBalanceReportTotal(new BigDecimal("10.125"), BigDecimal.ZERO,
                        new BigDecimal("3.250"), BigDecimal.ZERO, new BigDecimal("2.125"), BigDecimal.ZERO,
                        new BigDecimal("11.250"), BigDecimal.ZERO, false),
                List.of(row), 0, 50, 1, 1);
        when(inventoryService.search(eq(context), any(), eq(0), eq(50))).thenReturn(source);
        InventoryStatusReportService service = new InventoryStatusReportService(inventoryService);
        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();
        request.setScope(InventoryBalanceScope.LOCATION);

        var result = service.search(context, request, 0, 50);

        ArgumentCaptor<InventoryBalanceReportRequest> criteria =
                ArgumentCaptor.forClass(InventoryBalanceReportRequest.class);
        verify(inventoryService).search(eq(context), criteria.capture(), eq(0), eq(50));
        assertThat(criteria.getValue().getScope()).isEqualTo(InventoryBalanceScope.WAREHOUSE);
        assertThat(result.content()).singleElement().satisfies(status -> {
            assertThat(status.openingStock()).isEqualByComparingTo("10.125");
            assertThat(status.inboundDuringPeriod()).isEqualByComparingTo("3.250");
            assertThat(status.outboundDuringPeriod()).isEqualByComparingTo("2.125");
            assertThat(status.endingInventory()).isEqualByComparingTo("11.250");
            assertThat(status.openingStock().add(status.inboundDuringPeriod())
                    .subtract(status.outboundDuringPeriod())).isEqualByComparingTo(status.endingInventory());
        });
    }

    @Test
    void exportUsesAllInventoryRowsAndForcesWarehouseScope() {
        InventoryBalanceReportService inventoryService = mock(InventoryBalanceReportService.class);
        RequestContext context = RequestContext.of(100L, "tester");
        when(inventoryService.export(eq(context), any())).thenReturn(
                List.of(row("1", "2", "0.5", "2.5")));
        InventoryStatusReportService service = new InventoryStatusReportService(inventoryService);
        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();
        request.setScope(InventoryBalanceScope.LOCATION);

        var result = service.export(context, request);

        ArgumentCaptor<InventoryBalanceReportRequest> criteria =
                ArgumentCaptor.forClass(InventoryBalanceReportRequest.class);
        verify(inventoryService).export(eq(context), criteria.capture());
        assertThat(criteria.getValue().getScope()).isEqualTo(InventoryBalanceScope.WAREHOUSE);
        assertThat(result).singleElement().satisfies(row ->
                assertThat(row.endingInventory()).isEqualByComparingTo("2.5"));
    }

    private InventoryBalanceReportRow row(String opening, String inbound, String outbound, String ending) {
        return new InventoryBalanceReportRow(
                1L, "S1", "Site", 2L, "W1", "Warehouse", "warehouse",
                null, null, null, null, 3L, "I1", "Item", 4L, "GT", "Goods type",
                5L, "GG", "Goods group", "MOVING_AVERAGE", "EA", "Each",
                new BigDecimal(opening), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal(inbound), BigDecimal.ZERO, new BigDecimal(outbound), BigDecimal.ZERO,
                new BigDecimal(ending), BigDecimal.ZERO, BigDecimal.ZERO);
    }
}
