package com.xdp.inv.report.warehouse_monthly;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.warehouse_monthly.dto.WarehouseMonthlyReportRow;
import com.xdp.inv.report.warehouse_monthly.dto.WarehouseMonthlyReportSearch;
import com.xdp.inv.report.warehouse_monthly.repository.WarehouseMonthlyReportRepository;
import com.xdp.inv.report.warehouse_monthly.service.WarehouseMonthlyReportService;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class WarehouseMonthlyReportServiceTest {

    @Test
    void reportReadsMdItemsOnceForUnitsAndMapsOnlyPagedStorageAndCategories() throws Exception {
        WarehouseMonthlySummaryRepo summaries = mock(WarehouseMonthlySummaryRepo.class);
        WarehouseMonthlyReportRepository reports = mock(WarehouseMonthlyReportRepository.class);
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        CategorySharedService categories = mock(CategorySharedService.class);
        MdInventoryCatalog catalog = new MdInventoryCatalog(categories, items, sites, warehouses, locations);
        when(items.findMapByIds(100L, "tester", Set.of(500L, 501L))).thenReturn(Map.of(
                500L, ItemDTO.builder().id(500L).code("MD-ITEM").name("Hàng MD").unit("EA")
                        .goodsTypeId(11L).goodsGroupId(22L).build(),
                501L, ItemDTO.builder().id(501L).code("OTHER").unit("KG").goodsTypeId(99L).build()));
        when(sites.findMapByIds(100L, "tester", Set.of(101L)))
                .thenReturn(Map.of(101L, SiteDTO.builder().id(101L).code("MD-SITE").build()));
        when(warehouses.findMapByIds(100L, "tester", Set.of(201L)))
                .thenReturn(Map.of(201L, WarehouseDTO.builder().id(201L).code("MD-WH").type("warehouse").build()));
        when(locations.findMapByIds(100L, "tester", Set.of(301L)))
                .thenReturn(Map.of(301L, WarehouseLocationDTO.builder().id(301L).code("MD-LOC").build()));
        when(categories.findMapByIds(100L, "tester", Set.of(11L, 22L))).thenReturn(Map.of(
                11L, CategoryDetailsDTO.builder().id(11L).type("goods-type").code("TYPE-11").build(),
                22L, CategoryDetailsDTO.builder().id(22L).type("goods-group").code("GROUP-22").build()));
        when(reports.findItemIds(eq(100L), any(), any(), anyList(), anyList(), anyList(), anyList(), anyList()))
                .thenReturn(List.of(500L, 501L));
        BigDecimal precise = new BigDecimal("1.123456789012");
        when(reports.search(eq(100L), any(), any(), anyList(), anyList(), anyList(), anyList(), anyList(), anyList(),
                eq(1), eq(1L), anyString())).thenAnswer(call -> {
            String payload = call.getArgument(11);
            assertThat(new ObjectMapper().readTree(payload)).hasSize(2);
            assertThat(payload).contains("\"unit\":\"EA\"", "\"unit\":\"KG\"");
            return List.of(new WarehouseMonthlyReportRepository.Row(LocalDate.of(2026, 8, 1), 101L, 201L,
                    "bin", 301L, 500L, "EA", precise, precise, precise, precise, precise, precise, precise, precise,
                    precise, 7L));
        });
        ReportScalePolicy policy = mock(ReportScalePolicy.class);
        when(policy.resolve(any())).thenReturn(new ReportScalePolicy.Scale(12, 12));
        WarehouseMonthlyReportService service = new WarehouseMonthlyReportService(catalog, summaries, reports,
                mock(UnitSharedService.class), policy, new ObjectMapper());
        WarehouseMonthlyReportSearch request = new WarehouseMonthlyReportSearch();
        request.setFromMonth(LocalDate.of(2026, 8, 1));

        Page<WarehouseMonthlyReportRow> result = service.search(context(), request, PageRequest.of(1, 1));

        assertThat(result.getTotalElements()).isEqualTo(7);
        assertThat(result.getContent()).singleElement().satisfies(row -> {
            assertThat(row.siteCode()).isEqualTo("MD-SITE");
            assertThat(row.warehouseCode()).isEqualTo("MD-WH");
            assertThat(row.locationCode()).isEqualTo("MD-LOC");
            assertThat(row.itemCode()).isEqualTo("MD-ITEM");
            assertThat(row.goodsTypeCode()).isEqualTo("TYPE-11");
            assertThat(row.goodsGroupCode()).isEqualTo("GROUP-22");
            assertThat(row.openingQty()).isEqualByComparingTo(precise);
            assertThat(row.closingAmount()).isEqualByComparingTo(precise);
        });
        verify(items).findMapByIds(100L, "tester", Set.of(500L, 501L));
        verify(categories).findMapByIds(100L, "tester", Set.of(11L, 22L));
        verifyNoMoreInteractions(items, categories);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rawReportMapperKeepsAmountsAndNeverReadsRemovedMetadataColumns() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        WarehouseMonthlyReportRepository reports = new WarehouseMonthlyReportRepository(jdbc);
        ReflectionTestUtils.setField(reports, "dbSchema", "scm_inv_service");
        ResultSet row = mock(ResultSet.class);
        when(row.getLong(anyString())).thenReturn(1L);
        when(row.getString(anyString())).thenAnswer(call -> {
            String column = call.getArgument(0);
            assertThat(column).isIn("unit", "location_type");
            return "unit".equals(column) ? "EA" : "bin";
        });
        when(row.getBigDecimal(anyString())).thenReturn(new BigDecimal("1.123456789012"));
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenAnswer(call -> {
            NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(call.getArgument(0)),
                    call.getArgument(1), null);
            String sql = ((String) call.getArgument(0)).replaceAll("(?s)/\\*.*?\\*/", "");
            assertThat(sql).contains("LEFT JOIN md_units md", "COALESCE(s.unit, md.unit)", "GROUP BY 1, 2, 3, 4, 5, 6, 7",
                            "ARRAY_AGG(opening_qty ORDER BY month_date)", "ARRAY_AGG(closing_amount ORDER BY month_date DESC)",
                            "COUNT(*) OVER ()", "LIMIT :limit OFFSET :offset")
                    .doesNotContain("scm_inv_service.item ", "scm_inv_service.site ", "scm_inv_service.category ",
                            "scm_inv_service.warehouse ", "scm_inv_service.warehouse_location ", "AS item_code", "CAST(NULL");
            RowMapper<WarehouseMonthlyReportRepository.Row> mapper = call.getArgument(2);
            return List.of(mapper.mapRow(row, 0));
        });

        List<WarehouseMonthlyReportRepository.Row> result = reports.search(100L, LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 9, 1), List.of("ITEM"), List.of(-1L), List.of(-1L), List.of("#"),
                List.of(-1L), List.of(-1L), 50, 0L, "[]");

        assertThat(result.getFirst().itemCode()).isNull();
        assertThat(result.getFirst().closingAmount()).isEqualByComparingTo("1.123456789012");
    }

    @Test
    void usesRepositorySentinelsWhenFiltersAreEmpty() {
        WarehouseMonthlySummaryRepo repository = mock(WarehouseMonthlySummaryRepo.class);
        WarehouseMonthlyReportRepository reportRepository = mock(WarehouseMonthlyReportRepository.class);
        WarehouseMonthlyReportService service = service(repository, reportRepository);
        WarehouseMonthlyReportSearch search = new WarehouseMonthlyReportSearch();
        search.setFromMonth(LocalDate.of(2026, 1, 15));
        search.setToMonth(LocalDate.of(2026, 6, 30));

        when(reportRepository.search(
                100L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 1),
                List.of("SITE", "WAREHOUSE", "ITEM"),
                List.of(-1L), List.of(-1L), List.of("#"), List.of(-1L), List.of(-1L),
                50, 0L, "[]"
        )).thenReturn(List.of());

        service.search(context(), search, PageRequest.of(0, 50));

        verify(reportRepository).search(
                100L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 1),
                List.of("SITE", "WAREHOUSE", "ITEM"),
                List.of(-1L), List.of(-1L), List.of("#"), List.of(-1L), List.of(-1L),
                50, 0L, "[]"
        );
    }

    @Test
    void usesLatestPersistedMonthWhenDateRangeIsEmpty() {
        WarehouseMonthlySummaryRepo repository = mock(WarehouseMonthlySummaryRepo.class);
        WarehouseMonthlyReportRepository reportRepository = mock(WarehouseMonthlyReportRepository.class);
        WarehouseMonthlyReportService service = service(repository, reportRepository);
        WarehouseMonthlyReportSearch search = new WarehouseMonthlyReportSearch();
        LocalDate latestMonth = LocalDate.of(2026, 8, 1);
        when(repository.findLatestClosedMonth(100L)).thenReturn(latestMonth);
        when(reportRepository.search(
                100L, latestMonth, latestMonth,
                List.of("SITE", "WAREHOUSE", "ITEM"),
                List.of(-1L), List.of(-1L), List.of("#"), List.of(-1L), List.of(-1L),
                50, 0L, "[]"
        )).thenReturn(List.of());

        service.search(context(), search, PageRequest.of(0, 50));

        verify(repository).findLatestClosedMonth(100L);
        verify(reportRepository).search(
                100L, latestMonth, latestMonth,
                List.of("SITE", "WAREHOUSE", "ITEM"),
                List.of(-1L), List.of(-1L), List.of("#"), List.of(-1L), List.of(-1L),
                50, 0L, "[]"
        );
    }

    @Test
    void enrichesSearchRowsWithItemCategoriesAndUnitNameInBatch() {
        WarehouseMonthlySummaryRepo repository = mock(WarehouseMonthlySummaryRepo.class);
        MdInventoryCatalog mdCatalog = mock(MdInventoryCatalog.class);
        UnitSharedService unitService = mock(UnitSharedService.class);
        WarehouseMonthlyReportService service = new WarehouseMonthlyReportService(
                mdCatalog, repository, mock(WarehouseMonthlyReportRepository.class), unitService, scalePolicy(), new ObjectMapper());
        WarehouseMonthlySummary summary = WarehouseMonthlySummary.builder()
                .id(1L).companyId(100L).siteId(101L).warehouseId(201L).locationId(301L)
                .itemId(500L).unit("KG").build();
        SiteDTO site = SiteDTO.builder().id(101L).code("SITE-101").name("Nhà máy 101").build();
        WarehouseDTO warehouse = WarehouseDTO.builder().id(201L).code("WH-201").name("Kho 201")
                .type("warehouse").build();
        WarehouseLocationDTO location = WarehouseLocationDTO.builder().id(301L).code("LOC-301")
                .name("Vị trí 301").build();
        ItemDTO item = ItemDTO.builder().id(500L).code("ITEM-500").name("Hàng 500")
                .unit("KG").goodsTypeId(11L).goodsGroupId(22L).build();
        CategoryDetailsDTO goodsType = CategoryDetailsDTO.builder().id(11L).type("goods-type")
                .code("TYPE-11").name("Loại 11").build();
        CategoryDetailsDTO goodsGroup = CategoryDetailsDTO.builder().id(22L).type("goods-group")
                .code("GROUP-22").name("Nhóm 22").build();
        UnitInfo unit = mock(UnitInfo.class);
        when(unit.getCode()).thenReturn("KG");
        when(unit.getName()).thenReturn("Kilogram");
        when(mdCatalog.itemsByIds(any(), eq(Set.of(500L)))).thenReturn(Map.of(500L, item));
        when(mdCatalog.sitesByIds(any(), eq(Set.of(101L)))).thenReturn(Map.of(101L, site));
        when(mdCatalog.warehousesByIds(any(), eq(Set.of(201L)))).thenReturn(Map.of(201L, warehouse));
        when(mdCatalog.locationsByIds(any(), eq(Set.of(301L)))).thenReturn(Map.of(301L, location));
        when(mdCatalog.categoriesByIds(any(), eq(Set.of(11L, 22L))))
                .thenReturn(Map.of(11L, goodsType, 22L, goodsGroup));
        when(unitService.getAllUnitInfoByCompany(100L, "all", 1)).thenReturn(List.of(unit));

        var result = service.enrichData(context(), new PageImpl<>(List.of(summary)));

        assertThat(result.getContent()).singleElement().satisfies(row -> {
            assertThat(row.siteCode()).isEqualTo("SITE-101");
            assertThat(row.warehouseCode()).isEqualTo("WH-201");
            assertThat(row.locationCode()).isEqualTo("LOC-301");
            assertThat(row.itemCode()).isEqualTo("ITEM-500");
            assertThat(row.goodsTypeCode()).isEqualTo("TYPE-11");
            assertThat(row.goodsGroupCode()).isEqualTo("GROUP-22");
            assertThat(row.unit()).isEqualTo("KG");
            assertThat(row.unitName()).isEqualTo("Kilogram");
        });
    }

    private WarehouseMonthlyReportService service(
            WarehouseMonthlySummaryRepo repository, WarehouseMonthlyReportRepository reportRepository) {
        return new WarehouseMonthlyReportService(mock(MdInventoryCatalog.class), repository, reportRepository, mock(UnitSharedService.class), scalePolicy(), new ObjectMapper());
    }

    @Test
    void roundsMonthlyReportQuantitiesAmountsAndAverageCost() {
        WarehouseMonthlySummaryRepo repository = mock(WarehouseMonthlySummaryRepo.class);
        WarehouseMonthlyReportRepository reportRepository = mock(WarehouseMonthlyReportRepository.class);
        ReportScalePolicy policy = mock(ReportScalePolicy.class);
        when(policy.resolve(org.mockito.ArgumentMatchers.any())).thenReturn(new ReportScalePolicy.Scale(0, 3));
        WarehouseMonthlyReportService service = new WarehouseMonthlyReportService(
                mock(MdInventoryCatalog.class), repository, reportRepository, mock(UnitSharedService.class), policy, new ObjectMapper());
        WarehouseMonthlyReportSearch search = new WarehouseMonthlyReportSearch();
        search.setFromMonth(LocalDate.of(2026, 8, 1));
        search.setToMonth(LocalDate.of(2026, 8, 1));
        WarehouseMonthlyReportRepository.Row row = new WarehouseMonthlyReportRepository.Row(
                LocalDate.of(2026, 8, 1),
                null, null, null,
                null, null, null, null,
                null, null, null, null,
                null, null, null, null, null, null, null, null, null, "EA",
                new BigDecimal("1.23456"), new BigDecimal("12.6"),
                new BigDecimal("2.34567"), new BigDecimal("23.5"),
                new BigDecimal("0.00051"), new BigDecimal("0.5"),
                new BigDecimal("3.57972"), new BigDecimal("35.6"),
                new BigDecimal("9.945"), 1L);
        when(reportRepository.search(anyLong(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt(), anyLong(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(List.of(row));

        var result = service.search(context(), search, PageRequest.of(0, 50));

        assertThat(result.getContent()).singleElement().satisfies(resultRow -> {
            assertThat(resultRow.openingQty()).isEqualByComparingTo("1.235");
            assertThat(resultRow.openingAmount()).isEqualByComparingTo("13");
            assertThat(resultRow.importQty()).isEqualByComparingTo("2.346");
            assertThat(resultRow.exportQty()).isEqualByComparingTo("0.001");
            assertThat(resultRow.closingAmount()).isEqualByComparingTo("36");
            assertThat(resultRow.averageCost()).isEqualByComparingTo("10");
        });
    }

    private ReportScalePolicy scalePolicy() {
        ReportScalePolicy policy = mock(ReportScalePolicy.class);
        when(policy.resolve(org.mockito.ArgumentMatchers.any())).thenReturn(new ReportScalePolicy.Scale(0, 3));
        return policy;
    }

    private com.xdp.lib.dto.RequestContext context() {
        return com.xdp.lib.dto.RequestContext.of(100L, "tester");
    }
}
