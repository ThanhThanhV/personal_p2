package com.xdp.inv.mcp;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.mcp.dto.InvChatTrace.Lots;
import com.xdp.inv.mcp.repository.InvLotQueryRepository;
import com.xdp.inv.mcp.service.InvReportQueryService;
import com.xdp.inv.mcp.service.InvTraceQueryService;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvQueryScope.Scope;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportResponse;
import com.xdp.inv.report.inventory_alert.service.InventoryAlertReportService;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportResponse;
import com.xdp.inv.report.item_history.service.ItemHistoryReportServiceV2;
import com.xdp.inv.serial.query.SerialQueryHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InvReportAndTraceQueryTest {
    private final InvQueryScope scopes = mock(InvQueryScope.class);
    private final ItemHistoryReportServiceV2 movements = mock(ItemHistoryReportServiceV2.class);
    private final InventoryAlertReportService alerts = mock(InventoryAlertReportService.class);
    private final InvLotQueryRepository lots = mock(InvLotQueryRepository.class);
    private final SerialQueryHandler serials = mock(SerialQueryHandler.class);
    private final InvReportQueryService reports = new InvReportQueryService(scopes, movements, alerts);
    private final InvTraceQueryService trace = new InvTraceQueryService(scopes,
            mock(MdInventoryCatalog.class), lots, serials);
    private final RequestContext context = RequestContext.of(137L, "user");

    @Test
    void invertedExpiryWindowIsRejectedBeforeLotQuery() {
        assertThatThrownBy(() -> trace.lots(context, Set.of("HN"), Set.of(), Set.of("A"),
                "2026-12-03T00:00:00+07:00", "2026-12-02T00:00:00+07:00", true, 0, 20))
                .isInstanceOf(InvToolProblem.class);
        verifyNoInteractions(lots);
    }

    @Test
    void movementFiltersAreResolvedBeforeReportAndInclusiveInstantsAreNotChanged() {
        permit();
        when(movements.search(eq(context), any(), eq(0), eq(20), any(), eq("DESC")))
                .thenReturn(new ItemHistoryReportResponse(List.of(), 0, 20, 0, 0));
        reports.movements(context, Set.of("HN"), Set.of("WH"), Set.of("A"),
                "2026-11-01T00:00:00+07:00", "2026-12-01T00:00:00+07:00", 0, 20);
        ArgumentCaptor<ItemHistoryReportRequest> filter = ArgumentCaptor.forClass(ItemHistoryReportRequest.class);
        verify(movements).search(eq(context), filter.capture(), eq(0), eq(20), any(), eq("DESC"));
        assertThat(filter.getValue().getSiteIds()).containsExactly(1L);
        assertThat(filter.getValue().getWarehouseIds()).containsExactly(2L);
        assertThat(filter.getValue().getItemIds()).containsExactly(3L);
        assertThat(filter.getValue().getToDate()).isEqualTo(Instant.parse("2026-11-30T17:00:00Z"));
    }

    @Test
    void missingOrExcessiveMovementPeriodNeverQueriesReport() {
        assertThatThrownBy(() -> reports.movements(context, Set.of("HN"), Set.of(), Set.of("A"),
                null, null, 0, 20)).isInstanceOf(InvToolProblem.class);
        assertThatThrownBy(() -> reports.movements(context, Set.of("HN"), Set.of(), Set.of("A"),
                "2020-01-01T00:00:00Z", "2026-01-01T00:00:00Z", 0, 20)).isInstanceOf(InvToolProblem.class);
        verifyNoInteractions(movements);
    }

    @Test
    void alertUsesSelectedSitesAndExplicitDateAndDoesNotExposeReportMoney() {
        permit();
        when(alerts.search(eq(context), any(), anyInt(), anyInt())).thenReturn(new InventoryAlertReportResponse(
                LocalDate.of(2026, 11, 30), Instant.parse("2026-11-30T17:00:00Z"),
                BigDecimal.TEN, new BigDecimal("999999999"), List.of(), 0, 0, 20, 0));
        assertThat(reports.alerts(context, Set.of("HN"), Set.of("WH"), "2026-11-30", 0, 20).endOfDay())
                .isEqualTo(LocalDate.of(2026, 11, 30));
        ArgumentCaptor<InventoryAlertReportRequest> filter = ArgumentCaptor.forClass(InventoryAlertReportRequest.class);
        verify(alerts).search(eq(context), filter.capture(), eq(0), eq(20));
        assertThat(filter.getValue().getSiteIds()).containsExactly(1L);
        assertThat(filter.getValue().getWarehouseIds()).containsExactly(2L);
    }

    @Test
    void lotsPreserveRemainingQuantityAndExpiryWithoutCallingItAllocatedAvailability() {
        permit();
        LotMaster lot = new LotMaster();
        lot.setId(4L);
        lot.setItemId(3L);
        lot.setCode("LOT-1");
        lot.setAvailable(new BigDecimal("3.123456789"));
        lot.setUnit("KG");
        when(lots.search(eq(137L), anySet(), anySet(), anySet(), anyBoolean(), any(), any(), anyBoolean(), any()))
                .thenReturn(new PageImpl<>(List.of(lot)));
        Lots result = trace.lots(context, Set.of("HN"), Set.of("WH"), Set.of("A"),
                "2026-12-01T00:00:00+07:00", "2026-12-02T00:00:00+07:00", true, 0, 20);
        assertThat(result.rows().content().getFirst().getRemainingQuantity()).isEqualByComparingTo("3.123456789");
        verify(lots).search(eq(137L), eq(Set.of(1L)), eq(Set.of(3L)), eq(Set.of(2L)), eq(false),
                eq(Instant.parse("2026-11-30T17:00:00Z")), eq(Instant.parse("2026-12-01T17:00:00Z")), eq(true), any());
    }

    @Test
    void serialQueryAlwaysCarriesCurrentLocationScope() {
        permit();
        when(serials.search(eq(context), any(), any())).thenReturn(Page.<SerialSummaryResponse>empty());
        trace.serials(context, Set.of("HN"), Set.of("WH"), "SN-01", 0, 20);
        ArgumentCaptor<SerialFilter> filter = ArgumentCaptor.forClass(SerialFilter.class);
        verify(serials).search(eq(context), filter.capture(), any());
        assertThat(filter.getValue().getSiteIds()).containsExactly(1L);
        assertThat(filter.getValue().getWarehouseIds()).containsExactly(2L);
        assertThat(filter.getValue().getKeyword()).isEqualTo("SN-01");
    }

    @Test
    void permissionFailureStopsEveryReportAndTraceQuery() {
        when(scopes.resolve(any(), any(), any())).thenThrow(InvToolProblem.denied());
        assertThatThrownBy(() -> reports.alerts(context, Set.of("HN"), Set.of("WH"), "2026-11-30", 0, 20))
                .isInstanceOf(InvToolProblem.class);
        assertThatThrownBy(() -> trace.lots(context, Set.of("HN"), Set.of("WH"), Set.of("A"), null, null, true, 0, 20))
                .isInstanceOf(InvToolProblem.class);
        assertThatThrownBy(() -> trace.serials(context, Set.of("HN"), Set.of("WH"), "SN-01", 0, 20))
                .isInstanceOf(InvToolProblem.class);
        verifyNoInteractions(alerts, lots, serials);
    }

    private void permit() {
        when(scopes.resolve(context, Set.of("HN"), Set.of("WH")))
                .thenReturn(new Scope(Set.of(1L), Set.of(2L), Set.of("HN"), Set.of("WH")));
        ItemDTO item = new ItemDTO();
        item.setId(3L);
        when(scopes.items(context, Set.of("A"))).thenReturn(Map.of("A", item));
    }
}
