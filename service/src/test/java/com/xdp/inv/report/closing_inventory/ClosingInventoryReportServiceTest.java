package com.xdp.inv.report.closing_inventory;

import com.xdp.inv.report.closing_inventory.repository.ClosingInventoryReportRepository;
import com.xdp.inv.report.closing_inventory.repository.ClosingInventoryReportRepository.Row;
import com.xdp.inv.report.closing_inventory.service.ClosingInventoryReportService;
import com.xdp.inv.report.closing_inventory.dto.ClosingInventoryReportRequest;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

class ClosingInventoryReportServiceTest {

    @Test
    void reallocatesSiteValueSoEmptyWarehouseIsZeroAndSiteTotalIsPreserved() {
        Fixture fixture = fixture(List.of(row(10L, "WH-A", "0", "-100000", "10", "600000"),
                row(20L, "WH-B", "10", "700000", "10", "600000")));
        var result = fixture.service.search(fixture.context, request(), 0, 50);
        assertThat(result.content()).hasSize(2);
        assertThat(result.content().get(0).closingAmount()).isEqualByComparingTo("0");
        assertThat(result.content().get(0).valuationAdjustment()).isEqualByComparingTo("100000");
        assertThat(result.content().get(1).closingAmount()).isEqualByComparingTo("600000");
        assertThat(result.content().get(1).averageCost()).isEqualByComparingTo("60000");
        assertThat(result.total().closingAmount()).isEqualByComparingTo("600000");
    }

    @Test
    void filtersWarehouseOnlyAfterSiteWideAllocation() {
        Fixture fixture = fixture(List.of(row(10L, "WH-A", "1", "40", "3", "100"),
                row(20L, "WH-B", "2", "60", "3", "100")));
        ClosingInventoryReportRequest request = request();
        request.setWarehouseIds(List.of(10L));
        var result = fixture.service.search(fixture.context, request, 0, 50);
        assertThat(result.content()).hasSize(1);
        assertThat(result.content().get(0).closingAmount()).isEqualByComparingTo("33");
        assertThat(result.content().get(0).rawWarehouseAmount()).isEqualByComparingTo("40");
    }

    @Test
    void assignsRoundingRemainderSoWarehouseSumEqualsSiteAmount() {
        Fixture fixture = fixture(List.of(row(10L, "WH-A", "1", "40", "3", "100"),
                row(20L, "WH-B", "2", "60", "3", "100")));
        var result = fixture.service.search(fixture.context, request(), 0, 50);
        assertThat(result.content().stream().map(value -> value.closingAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("100");
        assertThat(result.content().stream().map(value -> value.valuationAdjustment())
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("0");
    }

    @Test
    void movingAverageUsesTheSameSiteWideAllocationAsAverage() {
        Fixture fixture = fixture(List.of(
                row(10L, "WH-A", "1", "40", "3", "100", "MOVING_AVERAGE"),
                row(20L, "WH-B", "2", "60", "3", "100", "MOVING_AVERAGE")));

        var result = fixture.service.search(fixture.context, request(), 0, 50);

        assertThat(result.content()).extracting(value -> value.closingAmount())
                .containsExactly(new BigDecimal("33"), new BigDecimal("67"));
        assertThat(result.total().closingAmount()).isEqualByComparingTo("100");
    }

    @Test
    void rejectsReversedDateRange() {
        Fixture fixture = fixture(List.of());
        ClosingInventoryReportRequest request = new ClosingInventoryReportRequest();
        request.setFromDate(LocalDate.of(2026, 8, 20));
        request.setToDate(LocalDate.of(2026, 8, 19));

        assertThatThrownBy(() -> fixture.service.search(fixture.context, request, 0, 50))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fromDate");
    }

    @Test
    void alwaysReturnsZeroRowsWithoutIncludeZeroRowsParameter() {
        Fixture fixture = fixture(List.of(row(10L, "WH-A", "0", "0", "0", "0")));
        ClosingInventoryReportRequest request = request();

        var result = fixture.service.search(fixture.context, request, 0, 50);

        assertThat(result.content()).hasSize(1);
        assertThat(result.content().get(0).closingQty()).isEqualByComparingTo("0");
        assertThat(result.content().get(0).closingAmount()).isEqualByComparingTo("0");
    }

    private Fixture fixture(List<Row> rows) {
        ClosingInventoryReportRepository repository = mock(ClosingInventoryReportRepository.class);
        ReportScalePolicy scalePolicy = mock(ReportScalePolicy.class);
        RequestContext context = RequestContext.of(100L, "tester");
        when(repository.findClosing(org.mockito.ArgumentMatchers.eq(100L), any(java.time.Instant.class),
                any(ClosingInventoryReportRequest.class))).thenReturn(rows);
        when(scalePolicy.resolve(context)).thenReturn(new ReportScalePolicy.Scale(0, 3));
        return new Fixture(new ClosingInventoryReportService(repository, scalePolicy), context);
    }

    private ClosingInventoryReportRequest request() {
        ClosingInventoryReportRequest request = new ClosingInventoryReportRequest();
        request.setToMonth(LocalDate.of(2026, 8, 19));
        return request;
    }

    private Row row(Long warehouseId, String warehouseCode, String qty, String amount,
                    String siteQty, String siteAmount) {
        return row(warehouseId, warehouseCode, qty, amount, siteQty, siteAmount, "MOVING_AVERAGE");
    }

    private Row row(Long warehouseId, String warehouseCode, String qty, String amount,
                    String siteQty, String siteAmount, String pricingMethod) {
        return new Row(1L, "SITE", "Nhà máy", warehouseId, warehouseCode, warehouseCode, "warehouse",
                1000L, "ITEM", "Hàng hóa", null, null, null, null, null, null,
                pricingMethod, true, "EA", new BigDecimal(qty), new BigDecimal(amount),
                new BigDecimal(siteQty), new BigDecimal(siteAmount));
    }

    private record Fixture(ClosingInventoryReportService service, RequestContext context) {}
}
