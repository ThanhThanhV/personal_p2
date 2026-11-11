package com.xdp.inv.report.closing_inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.closing_inventory.dto.ClosingInventoryReportRequest;
import com.xdp.inv.report.closing_inventory.repository.ClosingInventoryReportRepository.Row;
import com.xdp.inv.report.closing_inventory.repository.ClosingInventoryReportRepository;
import com.xdp.inv.report.closing_inventory.service.ClosingInventoryReportService;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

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
        verify(fixture.repository).findClosing(eq(100L), any(), eq(request), anyString(), eq(false), eq(List.of(1L)));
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
        when(repository.findClosing(eq(100L), any(Instant.class), any(ClosingInventoryReportRequest.class),
                anyString(), anyBoolean(), anyList())).thenReturn(rows);
        when(repository.findDimensions(eq(100L), any(), any())).thenReturn(rows.stream()
                .map(row -> new Object[]{row.itemId(), row.siteId(), row.warehouseId(), null}).toList());
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        Map<Long, ItemDTO> itemMap = new HashMap<>();
        Map<Long, SiteDTO> siteMap = new HashMap<>();
        Map<Long, WarehouseDTO> warehouseMap = new HashMap<>();
        for (Row row : rows) {
            itemMap.put(row.itemId(), ItemDTO.builder().id(row.itemId()).code(row.itemCode()).name(row.itemName())
                    .pricingMethod(row.pricingMethod()).unit(row.unit()).stock(row.stock()).build());
            siteMap.put(row.siteId(), SiteDTO.builder().id(row.siteId()).code(row.siteCode()).name(row.siteName()).build());
            warehouseMap.put(row.warehouseId(), WarehouseDTO.builder().id(row.warehouseId()).siteId(row.siteId())
                    .code(row.warehouseCode()).name(row.warehouseName()).type(row.warehouseType()).build());
        }
        when(items.findMapByIds(eq(100L), eq("tester"), any())).thenReturn(itemMap);
        when(sites.findMapByIds(eq(100L), eq("tester"), any())).thenReturn(siteMap);
        when(warehouses.findMapByIds(eq(100L), eq("tester"), any())).thenReturn(warehouseMap);
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items, sites,
                warehouses, mock(WarehouseLocationSharedService.class));
        when(scalePolicy.resolve(context)).thenReturn(new ReportScalePolicy.Scale(0, 3));
        return new Fixture(new ClosingInventoryReportService(repository, scalePolicy, catalog, new ObjectMapper()),
                context, repository, items);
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

    @Test
    void missingMdItemStopsValuationInsteadOfDroppingStockRows() {
        Fixture fixture = fixture(List.of(row(10L, "WH-A", "1", "10", "1", "10")));
        when(fixture.items.findMapByIds(100L, "tester", Set.of(1000L))).thenReturn(Map.of());

        assertThatThrownBy(() -> fixture.service.search(fixture.context, request(), 0, 50))
                .isInstanceOf(BusinessException.class);
        verify(fixture.repository, never()).findClosing(any(), any(), any(), anyString(), anyBoolean(), anyList());
    }

    @Test
    void wholeSiteUsesOneMdItemBatchAndFiltersWarehouseCodeAfterAllocation() {
        Fixture fixture = fixture(List.of(row(10L, "WH-A", "1", "40", "3", "100"),
                row(20L, "WH-B", "2", "60", "3", "100")));
        ClosingInventoryReportRequest request = request();
        request.setWarehouseCodes(List.of("WH-A"));

        assertThat(fixture.service.search(fixture.context, request, 0, 50).content()).singleElement()
                .satisfies(row -> {
                    assertThat(row.warehouseCode()).isEqualTo("WH-A");
                    assertThat(row.closingAmount()).isEqualByComparingTo("33");
                });

        verify(fixture.items).findMapByIds(100L, "tester", Set.of(1000L));
        verifyNoMoreInteractions(fixture.items);
        verify(fixture.repository).findClosing(eq(100L), any(), eq(request), anyString(), eq(false), eq(List.of(1L)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rawSqlKeepsSnapshotsAndSiteValuationAndReadsNoCatalogLabelColumns() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        ClosingInventoryReportRepository repository = new ClosingInventoryReportRepository(jdbc);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        ResultSet rows = mock(ResultSet.class);
        when(rows.getLong(anyString())).thenReturn(1L);
        when(rows.getString(anyString())).thenAnswer(call -> {
            assertThat((String) call.getArgument(0)).isEqualTo("unit");
            return "EA";
        });
        when(rows.getBigDecimal(anyString())).thenReturn(new BigDecimal("1.123456789012"));
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenAnswer(call -> {
            NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(call.getArgument(0)),
                    call.getArgument(1), null);
            String sql = ((String) call.getArgument(0)).replaceAll("(?s)/\\*.*?\\*/", "");
            assertThat(sql).contains("JOIN md_items i", "h.company_id = :companyId", "h.trans_date < :toExclusive",
                            "DISTINCT ON (h.item_warehouse_id)", "layer.standard_cost, tx.standard_cost, i.standard_cost, 0",
                            "SUM(available * standard_cost)", "SUM(wc.raw_closing_qty) AS site_closing_qty",
                            "h.site_id IN (:warehouseSiteIds)", "ORDER BY lt.create_date ASC, lt.id ASC")
                    .doesNotContain("scm_inv_service.item ", "scm_inv_service.site ", "scm_inv_service.warehouse ",
                            "scm_inv_service.category ", "AS item_code", "AS site_name", "CAST(NULL");
            MapSqlParameterSource parameters = call.getArgument(1);
            assertThat(parameters.getValue("catalog")).isEqualTo("[]");
            assertThat(parameters.getValue("allWarehouses")).isEqualTo(false);
            assertThat(parameters.getValue("warehouseSiteIds")).isEqualTo(List.of(1L));
            RowMapper<Row> mapper = call.getArgument(2);
            return List.of(mapper.mapRow(rows, 0));
        });

        List<Row> result = repository.findClosing(100L, Instant.parse("2026-08-31T17:00:00Z"), request(),
                "[]", false, List.of(1L));

        assertThat(result.getFirst().rawClosingAmount()).isEqualByComparingTo("1.123456789012");
        assertThat(result.getFirst().itemCode()).isNull();
    }

    private record Fixture(ClosingInventoryReportService service, RequestContext context,
                           ClosingInventoryReportRepository repository, ItemSharedService items) {}
}
