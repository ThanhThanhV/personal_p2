package com.xdp.inv.report.shift_handover;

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
    private final ShiftHandoverReportService service = new ShiftHandoverReportService(repo, scale, units, users);
    private final RequestContext context = RequestContext.of(100L, "tester");
    private final ShiftHandoverReportRequest request = new ShiftHandoverReportRequest();

    @BeforeEach
    void setup() {
        request.setFromDate(Instant.parse("2026-10-07T00:00:00Z"));
        request.setToDate(Instant.parse("2026-10-07T08:00:00Z"));
        when(scale.resolve(context)).thenReturn(new ReportScalePolicy.Scale(2, 3));
        when(repo.locations(anyLong(), anySet())).thenReturn(List.of());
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
        verify(repo).search(100L, request, 3, 10, ShiftHandoverReportSort.QUANTITY, "DESC");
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
        when(repo.locations(100L, Set.of(1L))).thenReturn(List.of(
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
        when(repo.locations(100L, Set.of(1L))).thenReturn(List.of(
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
        verify(repo).search(100L, request, 0, Integer.MAX_VALUE, ShiftHandoverReportSort.AMOUNT, "ASC");
    }

    private ShiftHandoverReportResponse search(RequestContext c, ShiftHandoverReportRequest r,
            int page, int size, String direction) {
        return service.search(c, r, page, size, null, direction);
    }

    private void dataset(List<ShiftHandoverReportRow> rows, long count) {
        when(repo.search(anyLong(), any(), anyInt(), anyInt(), any(), anyString())).thenReturn(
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
    @Test
    void optionsValidatesTenantAndPagingBeforeQuery() {
        var options = new ShiftHandoverLocationOptionsRequest();
        assertThatThrownBy(() -> service.locationOptions(null, ShiftHandoverLocationLevel.ZONE, options, 0, 50))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.locationOptions(context, ShiftHandoverLocationLevel.ROW, options, 0, 501))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repo);
        service.locationOptions(context, ShiftHandoverLocationLevel.RACK, options, 2, 25);
        verify(repo).locationOptions(100L, ShiftHandoverLocationLevel.RACK, options, 2, 25);
    }

}
