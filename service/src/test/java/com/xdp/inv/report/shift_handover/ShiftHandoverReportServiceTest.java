package com.xdp.inv.report.shift_handover;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.request.StorageRequests;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import java.util.Map;
import java.util.stream.Collectors;
import com.xdp.inv.report.common.ReportScalePolicy;
import com.xdp.inv.report.shift_handover.dto.*;
import com.xdp.inv.report.shift_handover.record.ShiftHandoverReportDataset;
import com.xdp.inv.report.shift_handover.record.ShiftHandoverReportLocationNode;
import com.xdp.inv.report.shift_handover.repository.ShiftHandoverReportRepository;
import com.xdp.inv.report.shift_handover.service.ShiftHandoverReportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.user.share.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ShiftHandoverReportServiceTest {
    private final ShiftHandoverReportRepository repo = mock(ShiftHandoverReportRepository.class);
    private final ReportScalePolicy scale = mock(ReportScalePolicy.class);
    private final UnitSharedService units = mock(UnitSharedService.class);
    private final UserService users = mock(UserService.class);
    private final MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
    private final ShiftHandoverReportService service = new ShiftHandoverReportService(repo, scale, units, users, catalog, new ObjectMapper());
    private final RequestContext context = RequestContext.of(100L, "tester");
    private final ShiftHandoverReportRequest request = new ShiftHandoverReportRequest();

    @BeforeEach
    void setup() {
        request.setFromDate(Instant.parse("2026-10-07T00:00:00Z"));
        request.setToDate(Instant.parse("2026-10-07T08:00:00Z"));
        when(scale.resolve(context)).thenReturn(new ReportScalePolicy.Scale(2, 3));
        hierarchy(List.of());
        when(catalog.itemConfigurations(any())).thenCallRealMethod();
    }

    @Test
    void rejectsInvalidContextPeriodPagingAndSortBeforeQuery() {
        assertThatThrownBy(() -> search(null, request, 0, 50, "DESC")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> search(context, null, 0, 50, "DESC")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> search(context, request, -1, 50, "DESC")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> search(context, request, 0, 501, "DESC")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> search(context, request, 0, 0, "DESC")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> search(context, request, 0, 50, "DROP TABLE")).isInstanceOf(BusinessException.class);
        request.setToDate(request.getFromDate());
        assertThatThrownBy(() -> search(context, request, 0, 50, "DESC")).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repo);
    }

    @Test
    void retainsEmptyPageTotalsAndSkipsRemoteEnrichment() {
        dataset(List.of(), 23);
        var result = search(context, request, 3, 10, null);
        assertThat(result.content()).isEmpty();
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.totalElements()).isEqualTo(23);
        assertThat(result.totals().amount()).isEqualByComparingTo("7.13");
        verify(repo).search(eq(100L), eq(request), eq(3), eq(10), eq(ShiftHandoverReportSort.QUANTITY), eq("DESC"), anyString());
        verifyNoInteractions(users, units);
    }

    @Test
    void remoteFailuresRetainIdsPrecisionAndOriginalRow() throws Exception {
        var original = row(3L);
        dataset(List.of(original), 1);
        when(users.getUserInfo(eq(100L), eq("tester"), isNull(), anySet())).thenThrow(new Exception("unavailable"));
        when(units.getAllUnitInfoByCompany(100L, "all", 1)).thenThrow(new IllegalStateException("unavailable"));
        var result = search(context, request, 0, 50, " asc ").content().getFirst();
        assertThat(result.getCreatorName()).isEqualTo("u1");
        assertThat(result.getUnitName()).isEqualTo("CAI");
        assertThat(result.getTotalQuantity()).isEqualByComparingTo("9007199254740993.124");
        assertThat(result.getTotalAmount()).isEqualByComparingTo("7.13");
        assertThat(original.getTotalAmount()).isEqualByComparingTo("7.125");
        assertThat(result.getMissingMasterData()).isTrue();
    }

    @Test
    void resolvesHierarchyWithinWarehouseAndStopsCycles() {
        var first = row(3L);
        var cycle = row(4L);
        var wrongWarehouse = row(5L);
        dataset(List.of(first, cycle, wrongWarehouse), 3);
        hierarchy(List.of(
                new ShiftHandoverReportLocationNode(3L, 1L, 2L, "LOC-3", "B", "BIN"),
                new ShiftHandoverReportLocationNode(2L, 1L, 1L, "LOC-2", "R", "RACK"),
                new ShiftHandoverReportLocationNode(1L, 1L, null, "LOC-1", "Z", "ZONE"),
                new ShiftHandoverReportLocationNode(4L, 1L, 4L, "LOC-4", "Loop", "CELL"),
                new ShiftHandoverReportLocationNode(5L, 2L, null, "LOC-5", "Other", "ZONE")));
        var rows = search(context, request, 0, 50, "DESC").content();
        assertThat(rows.getFirst().getZone()).isEqualTo("Z");
        assertThat(rows.getFirst().getRack()).isEqualTo("R");
        assertThat(rows.getFirst().getCell()).isEqualTo("B");
        assertThat(rows.getFirst().getZoneCode()).isEqualTo("LOC-1");
        assertThat(rows.getFirst().getZoneName()).isEqualTo("Z");
        assertThat(rows.getFirst().getRackCode()).isEqualTo("LOC-2");
        assertThat(rows.getFirst().getRackName()).isEqualTo("R");
        assertThat(rows.getFirst().getCellCode()).isEqualTo("LOC-3");
        assertThat(rows.getFirst().getCellName()).isEqualTo("B");
        assertThat(rows.getFirst().getCellId()).isEqualTo(3L);
        assertThat(rows.getFirst().getRowCode()).isEqualTo(rows.getFirst().getCellCode());
        assertThat(rows.getFirst().getRowName()).isEqualTo(rows.getFirst().getCellName());
        assertThat(rows.getFirst().getMissingMasterData()).isFalse();
        assertThat(rows.get(1).getMissingMasterData()).isTrue();
        assertThat(rows.get(2).getZone()).isNull();
        assertThat(rows.get(2).getMissingMasterData()).isTrue();
    }

    @Test
    void resolvesRowEnumAndKeepsUnrecognizedLocationParents() {
        dataset(List.of(row(3L), row(4L), row(5L)), 3);
        hierarchy(List.of(
                new ShiftHandoverReportLocationNode(3L, 1L, 2L, "LOC-3", "Ô 3", " rOw "),
                new ShiftHandoverReportLocationNode(4L, 1L, 2L, "LOC-4", "Không rõ", "UNKNOWN"),
                new ShiftHandoverReportLocationNode(5L, 1L, 2L, "LOC-5", "Chưa phân loại", null),
                new ShiftHandoverReportLocationNode(2L, 1L, 1L, "LOC-2", "Kệ", "RACK"),
                new ShiftHandoverReportLocationNode(1L, 1L, null, "LOC-1", "Khu", "ZONE")));

        var rows = search(context, request, 0, 50, "DESC").content();

        assertThat(rows.getFirst().getCell()).isEqualTo("Ô 3");
        assertThat(rows.get(1).getCell()).isNull();
        assertThat(rows.get(2).getCell()).isNull();
        assertThat(rows).allSatisfy(value -> {
            assertThat(value.getRack()).isEqualTo("Kệ");
            assertThat(value.getZone()).isEqualTo("Khu");
            assertThat(value.getMissingMasterData()).isFalse();
        });
    }

    @Test
    void exportUsesSameFiltersAndSort() {
        dataset(List.of(), 0);
        assertThat(service.export(context, request, ShiftHandoverReportSort.AMOUNT, "asc")).isEmpty();
        verify(repo).search(eq(100L), eq(request), eq(0), eq(Integer.MAX_VALUE), eq(ShiftHandoverReportSort.AMOUNT), eq("ASC"), anyString());
    }

    private ShiftHandoverReportResponse search(RequestContext c, ShiftHandoverReportRequest r,
            int page, int size, String direction) {
        return service.search(c, r, page, size, null, direction);
    }

    private void dataset(List<ShiftHandoverReportRow> rows, long count) {
        when(repo.search(anyLong(), any(), anyInt(), anyInt(), any(), anyString(), anyString())).thenReturn(
                new ShiftHandoverReportDataset(rows, count, new ShiftHandoverReportTotal(
                        null, null, null, new BigDecimal("7.125"), BigDecimal.ZERO,
                        new BigDecimal("7.125"), null, true)));
    }

    private ShiftHandoverReportRow row(Long locationId) {
        return ShiftHandoverReportRow.builder().warehouseId(1L).locationId(locationId)
                .createBy("u1").unit("CAI").missingMasterData(false)
                .totalQuantity(new BigDecimal("9007199254740993.1235"))
                .totalAmount(new BigDecimal("7.125")).totalUnitCost(new BigDecimal("1.425"))
                .inventoryAmount(BigDecimal.ZERO).costVarianceAmount(new BigDecimal("7.125")).build();
    }

    private void hierarchy(List<ShiftHandoverReportLocationNode> nodes) {
        Map<Long, WarehouseLocationDTO> locations = nodes.stream().collect(Collectors.toMap(
                ShiftHandoverReportLocationNode::id, node -> WarehouseLocationDTO.builder().id(node.id())
                        .warehouseId(node.warehouseId()).parentId(node.parentId()).code(node.code()).name(node.name()).type(node.type()).build()));
        when(catalog.references(any(), any(), eq(true))).thenReturn(new MdInventoryCatalog.CatalogReferences(
                Map.of(), Map.of(), Map.of(1L, WarehouseDTO.builder().id(1L).build()), locations));
    }

    @Test
    void loadsOneMdHierarchyBatchAndReusesTheSnapshotForFiltersAndResultLabels() throws Exception {
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        WarehouseLocationSharedService locations = mock(WarehouseLocationSharedService.class);
        MdInventoryCatalog actualCatalog = new MdInventoryCatalog(mock(CategorySharedService.class), items, sites, warehouses, locations);
        when(repo.findDimensions(100L, request)).thenReturn(List.<Object[]>of(
                new Object[]{1L, 2L, 3L, 4L}, new Object[]{1L, 2L, 3L, 4L}));
        when(items.findMapByIds(100L, "tester", Set.of(1L))).thenReturn(Map.of(1L,
                ItemDTO.builder().id(1L).code("MD-I").name("Hàng MD").unit("EA-MD")
                        .standardCost(new BigDecimal("123.123456789012345")).pricingMethod("STANDARD_COST").build()));
        when(sites.findMapByIds(100L, "tester", Set.of(2L)))
                .thenReturn(Map.of(2L, SiteDTO.builder().id(2L).code("MD-S").name("Nhà máy MD").build()));
        when(warehouses.findMapByIds(100L, "tester", Set.of(3L)))
                .thenReturn(Map.of(3L, WarehouseDTO.builder().id(3L).code("MD-W").name("Kho MD").build()));
        when(locations.resolveHierarchy(eq(100L), eq("tester"), any())).thenReturn(List.of(
                WarehouseLocationDTO.builder().id(4L).warehouseId(3L).parentId(10L).code("MD-C").name("Ô MD").type("CELL").pathName("Khu/Kệ/Ô").build(),
                WarehouseLocationDTO.builder().id(10L).warehouseId(3L).parentId(11L).code("MD-R").name("Kệ MD").type("RACK").build(),
                WarehouseLocationDTO.builder().id(11L).warehouseId(3L).code("MD-Z").name("Khu MD").type("ZONE").build()));
        ShiftHandoverReportRow raw = row(4L).toBuilder().itemId(1L).siteId(2L).warehouseId(3L)
                .zoneId(11L).rackId(10L).rowId(4L).unit("BOX-SNAPSHOT").refHeaderCode("AUD-SNAPSHOT").build();
        when(repo.search(eq(100L), eq(request), eq(0), eq(50), any(), eq("DESC"), anyString()))
                .thenAnswer(call -> {
                    ObjectMapper mapper = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
                    assertThat(mapper.readTree((String) call.getArgument(6)).path("items").get(0).path("standard_cost").decimalValue())
                            .isEqualByComparingTo("123.123456789012345");
                    assertThat(mapper.readTree((String) call.getArgument(6)).path("locations").findValuesAsText("code"))
                            .containsExactlyInAnyOrder("MD-C", "MD-R", "MD-Z");
                    return new ShiftHandoverReportDataset(List.of(raw, raw), 37,
                            new ShiftHandoverReportTotal(null, null, null, new BigDecimal("7.125"), BigDecimal.ZERO, BigDecimal.ZERO, null, true));
                });
        ShiftHandoverReportService actualService = new ShiftHandoverReportService(repo, scale, units, users, actualCatalog, new ObjectMapper());

        ShiftHandoverReportResponse response = actualService.search(context, request, 0, 50, ShiftHandoverReportSort.ITEM_CODE, "DESC");

        assertThat(response.totalElements()).isEqualTo(37);
        assertThat(response.content()).hasSize(2).allSatisfy(row -> {
            assertThat(row.getItemCode()).isEqualTo("MD-I");
            assertThat(row.getSiteName()).isEqualTo("Nhà máy MD");
            assertThat(row.getWarehouse()).isEqualTo("Kho MD");
            assertThat(row.getLocationPath()).isEqualTo("Khu/Kệ/Ô");
            assertThat(row.getZoneCode()).isEqualTo("MD-Z");
            assertThat(row.getRackCode()).isEqualTo("MD-R");
            assertThat(row.getCellCode()).isEqualTo("MD-C");
            assertThat(row.getUnit()).isEqualTo("BOX-SNAPSHOT");
            assertThat(row.getRefHeaderCode()).isEqualTo("AUD-SNAPSHOT");
            assertThat(row.getTotalAmount()).isEqualByComparingTo("7.13");
        });
        verify(items).findMapByIds(100L, "tester", Set.of(1L));
        verify(sites).findMapByIds(100L, "tester", Set.of(2L));
        verify(warehouses).findMapByIds(100L, "tester", Set.of(3L));
        ArgumentCaptor<StorageRequests.LookupRequest> lookup = ArgumentCaptor.forClass(StorageRequests.LookupRequest.class);
        verify(locations).resolveHierarchy(eq(100L), eq("tester"), lookup.capture());
        assertThat(lookup.getValue().ids()).containsExactly(4L);
        assertThat(lookup.getValue().status()).isEqualTo(-1);
        verifyNoMoreInteractions(items, sites, warehouses, locations);
        assertThat(raw.getItemCode()).isNull();
        assertThat(raw.getTotalAmount()).isEqualByComparingTo("7.125");
    }
}
