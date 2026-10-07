package com.xdp.inv.report.warehouse_monthly;

import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.warehouse_monthly.dto.WarehouseMonthlyReportSearch;
import com.xdp.inv.report.warehouse_monthly.service.WarehouseMonthlyReportService;
import com.xdp.inv.report.warehouse_monthly.repository.WarehouseMonthlyReportRepository;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.md.sdk.shared.UnitSharedService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.PageImpl;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Category;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.md.sdk.dto.UnitInfo;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.assertj.core.api.Assertions.assertThat;

class WarehouseMonthlyReportServiceTest {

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
                50, 0L
        )).thenReturn(List.of());

        service.search(context(), search, PageRequest.of(0, 50));

        verify(reportRepository).search(
                100L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 1),
                List.of("SITE", "WAREHOUSE", "ITEM"),
                List.of(-1L), List.of(-1L), List.of("#"), List.of(-1L), List.of(-1L),
                50, 0L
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
                50, 0L
        )).thenReturn(List.of());

        service.search(context(), search, PageRequest.of(0, 50));

        verify(repository).findLatestClosedMonth(100L);
        verify(reportRepository).search(
                100L, latestMonth, latestMonth,
                List.of("SITE", "WAREHOUSE", "ITEM"),
                List.of(-1L), List.of(-1L), List.of("#"), List.of(-1L), List.of(-1L),
                50, 0L
        );
    }

    @Test
    void enrichesSearchRowsWithItemCategoriesAndUnitNameInBatch() {
        WarehouseMonthlySummaryRepo repository = mock(WarehouseMonthlySummaryRepo.class);
        ItemRepo itemRepo = mock(ItemRepo.class);
        CategoryRepo categoryRepo = mock(CategoryRepo.class);
        SiteRepo siteRepo = mock(SiteRepo.class);
        WarehouseRepo warehouseRepo = mock(WarehouseRepo.class);
        WarehouseLocationRepo locationRepo = mock(WarehouseLocationRepo.class);
        UnitSharedService unitService = mock(UnitSharedService.class);
        WarehouseMonthlyReportService service = new WarehouseMonthlyReportService(
                repository, mock(WarehouseMonthlyReportRepository.class), itemRepo,
                siteRepo, warehouseRepo, locationRepo, categoryRepo,
                unitService, scalePolicy());
        WarehouseMonthlySummary summary = WarehouseMonthlySummary.builder()
                .id(1L).companyId(100L).siteId(101L).warehouseId(201L).locationId(301L)
                .itemId(500L).unit("KG").build();
        Site site = Site.builder().id(101L).code("SITE-101").name("Nhà máy 101").build();
        Warehouse warehouse = Warehouse.builder().id(201L).code("WH-201").name("Kho 201")
                .type("warehouse").build();
        WarehouseLocation location = WarehouseLocation.builder().id(301L).code("LOC-301")
                .name("Vị trí 301").build();
        Item item = Item.builder().id(500L).code("ITEM-500").name("Hàng 500")
                .unit("KG").goodsTypeId(11L).goodsGroupId(22L).build();
        Category goodsType = Category.builder().id(11L).type("goods-type")
                .code("TYPE-11").name("Loại 11").build();
        Category goodsGroup = Category.builder().id(22L).type("goods-group")
                .code("GROUP-22").name("Nhóm 22").build();
        UnitInfo unit = mock(UnitInfo.class);
        when(unit.getCode()).thenReturn("KG");
        when(unit.getName()).thenReturn("Kilogram");
        when(itemRepo.findAllByIdInAndCompanyId(Set.of(500L), 100L)).thenReturn(List.of(item));
        when(siteRepo.findAllByIdInAndCompanyId(Set.of(101L), 100L)).thenReturn(List.of(site));
        when(warehouseRepo.findAllByIdInAndCompanyId(Set.of(201L), 100L)).thenReturn(List.of(warehouse));
        when(locationRepo.findAllByIdInAndCompanyId(Set.of(301L), 100L)).thenReturn(List.of(location));
        when(categoryRepo.findAllByIdInAndCompanyIdAndTypeIn(
                Set.of(11L, 22L), 100L, List.of("goods-type", "goods-group")))
                .thenReturn(List.of(goodsType, goodsGroup));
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
        return new WarehouseMonthlyReportService(repository, reportRepository, mock(ItemRepo.class),
                mock(SiteRepo.class), mock(WarehouseRepo.class), mock(WarehouseLocationRepo.class),
                mock(CategoryRepo.class), mock(UnitSharedService.class), scalePolicy());
    }

    @Test
    void roundsMonthlyReportQuantitiesAmountsAndAverageCost() {
        WarehouseMonthlySummaryRepo repository = mock(WarehouseMonthlySummaryRepo.class);
        WarehouseMonthlyReportRepository reportRepository = mock(WarehouseMonthlyReportRepository.class);
        ReportScalePolicy policy = mock(ReportScalePolicy.class);
        when(policy.resolve(org.mockito.ArgumentMatchers.any())).thenReturn(new ReportScalePolicy.Scale(0, 3));
        WarehouseMonthlyReportService service = new WarehouseMonthlyReportService(
                repository, reportRepository, mock(ItemRepo.class), mock(SiteRepo.class),
                mock(WarehouseRepo.class), mock(WarehouseLocationRepo.class), mock(CategoryRepo.class),
                mock(UnitSharedService.class), policy);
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
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt(), anyLong()))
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
