package com.xdp.inv.service.summary;

import com.xdp.inv.dto.search.WarehouseMonthlyReportSearch;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.CategoryRepo;
import com.xdp.md.sdk.shared.UnitSharedService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.PageImpl;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Category;
import com.xdp.md.sdk.dto.UnitInfo;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;

class WarehouseMonthlyReportServiceTest {

    @Test
    void usesRepositorySentinelsWhenFiltersAreEmpty() {
        WarehouseMonthlySummaryRepo repository = mock(WarehouseMonthlySummaryRepo.class);
        WarehouseMonthlyReportService service = service(repository);
        WarehouseMonthlyReportSearch search = new WarehouseMonthlyReportSearch();
        search.setFromMonth(LocalDate.of(2026, 1, 15));
        search.setToMonth(LocalDate.of(2026, 6, 30));

        when(repository.report(
                100L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 1),
                List.of("SITE", "WAREHOUSE", "ITEM"),
                List.of(-1L), List.of(-1L), List.of("#"), List.of(-1L), List.of(-1L),
                50, 0L
        )).thenReturn(List.of());

        service.search(100L, search, PageRequest.of(0, 50));

        verify(repository).report(
                100L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 1),
                List.of("SITE", "WAREHOUSE", "ITEM"),
                List.of(-1L), List.of(-1L), List.of("#"), List.of(-1L), List.of(-1L),
                50, 0L
        );
    }

    @Test
    void usesLatestPersistedMonthWhenDateRangeIsEmpty() {
        WarehouseMonthlySummaryRepo repository = mock(WarehouseMonthlySummaryRepo.class);
        WarehouseMonthlyReportService service = service(repository);
        WarehouseMonthlyReportSearch search = new WarehouseMonthlyReportSearch();
        LocalDate latestMonth = LocalDate.of(2026, 8, 1);
        when(repository.findLatestClosedMonth(100L)).thenReturn(latestMonth);
        when(repository.report(
                100L, latestMonth, latestMonth,
                List.of("SITE", "WAREHOUSE", "ITEM"),
                List.of(-1L), List.of(-1L), List.of("#"), List.of(-1L), List.of(-1L),
                50, 0L
        )).thenReturn(List.of());

        service.search(100L, search, PageRequest.of(0, 50));

        verify(repository).findLatestClosedMonth(100L);
        verify(repository).report(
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
        UnitSharedService unitService = mock(UnitSharedService.class);
        WarehouseMonthlyReportService service = new WarehouseMonthlyReportService(
                repository, itemRepo, categoryRepo, unitService);
        WarehouseMonthlySummary summary = WarehouseMonthlySummary.builder()
                .id(1L).companyId(100L).itemId(500L).unit("KG").build();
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
        when(categoryRepo.findAllByIdInAndCompanyIdAndTypeIn(
                Set.of(11L, 22L), 100L, List.of("goods-type", "goods-group")))
                .thenReturn(List.of(goodsType, goodsGroup));
        when(unitService.getAllUnitInfoByCompany(100L, "all", 1)).thenReturn(List.of(unit));

        var result = service.enrichData(100L, new PageImpl<>(List.of(summary)));

        assertThat(result.getContent()).singleElement().satisfies(row -> {
            assertThat(row.itemCode()).isEqualTo("ITEM-500");
            assertThat(row.goodsTypeCode()).isEqualTo("TYPE-11");
            assertThat(row.goodsGroupCode()).isEqualTo("GROUP-22");
            assertThat(row.unit()).isEqualTo("KG");
            assertThat(row.unitName()).isEqualTo("Kilogram");
        });
    }

    private WarehouseMonthlyReportService service(WarehouseMonthlySummaryRepo repository) {
        return new WarehouseMonthlyReportService(repository, mock(ItemRepo.class),
                mock(CategoryRepo.class), mock(UnitSharedService.class));
    }
}
