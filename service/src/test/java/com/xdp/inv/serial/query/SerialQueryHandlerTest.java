package com.xdp.inv.serial.query;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.SerialTransactionResponse;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.LatestActiveSerialTransaction;
import com.xdp.inv.repository.SerialDetailsView;
import com.xdp.inv.repository.custom.SerialQueryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.scm_inv.sdk.dto.InventoryDimensionDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;

@ExtendWith(MockitoExtension.class)
class SerialQueryHandlerTest {

    @Mock SerialRepo serialRepository;
    @Mock SerialTransactionRepo serialTransactionRepository;
    @Mock SerialQueryCustomRepo serialQueryRepository;
    @Mock MdInventoryCatalog mdInventoryCatalog;
    @InjectMocks SerialQueryHandler service;

    @Test
    void searchDungGiaTriMacDinhKhiKhongTruyenFilter() {
        RequestContext context = RequestContext.of(137L, "tester");
        PageRequest pageable = PageRequest.of(0, 20);
        Page<SerialSummaryResponse> expected = Page.empty(pageable);
        when(serialQueryRepository.search(eq(137L), any(SerialFilter.class), eq(pageable)))
                .thenReturn(expected);

        assertThat(service.search(context, null, pageable)).isSameAs(expected);

        ArgumentCaptor<SerialFilter> filterCaptor = ArgumentCaptor.forClass(SerialFilter.class);
        verify(serialQueryRepository).search(eq(137L), filterCaptor.capture(), eq(pageable));
        assertThat(filterCaptor.getValue().getKeyword()).isNull();
        assertThat(filterCaptor.getValue().getItemIds()).isEmpty();
    }

    @Test
    void searchDoiChieuLichSuCuoiTheoTapDeTinhDungLifecycle() {
        RequestContext context = RequestContext.of(137L, "tester");
        PageRequest pageable = PageRequest.of(0, 20);
        SerialSummaryResponse issued = SerialSummaryResponse.builder()
                .id(20L).state("ACTIVE").inStock(false).reserved(false)
                .sourceTransactionId(10L).build();
        SerialSummaryResponse invalid = SerialSummaryResponse.builder()
                .id(21L).state("ACTIVE").inStock(false).reserved(false)
                .sourceTransactionId(11L).build();
        Page<SerialSummaryResponse> page = new PageImpl<>(List.of(issued, invalid));
        LatestActiveSerialTransaction latestIssue =
                new LatestActiveSerialTransaction() {
                    @Override
                    public Long getSerialId() {
                        return 20L;
                    }

                    @Override
                    public String getTransaction() {
                        return "GI";
                    }
                };
        when(serialQueryRepository.search(eq(137L), any(SerialFilter.class), eq(pageable)))
                .thenReturn(page);
        when(serialTransactionRepository.findLatestActiveBySerialIds(
                137L, Set.of(20L, 21L), "ACTIVE"))
                .thenReturn(List.of(latestIssue));

        Page<SerialSummaryResponse> result = service.search(context, null, pageable);

        assertThat(result.getContent().get(0).getLifecycleStatus()).isEqualTo("OUT_OF_STOCK");
        assertThat(result.getContent().get(1).getLifecycleStatus()).isEqualTo("INCONSISTENT");
        verify(serialTransactionRepository).findLatestActiveBySerialIds(
                137L, Set.of(20L, 21L), "ACTIVE");
    }

    @Test
    void searchByHeaderTruyenDungFilterVaCompany() {
        RequestContext context = RequestContext.of(137L, "tester");
        PageRequest pageable = PageRequest.of(1, 10);
        SerialFilter filter = SerialFilter.builder()
                .keyword("  SER-01  ")
                .headerId(99L)
                .transactionIds(List.of(10L, 11L))
                .build();
        Page<SerialByHeaderResponse> expected = new PageImpl<>(List.of());
        when(serialQueryRepository.searchByHeader(137L, filter, pageable)).thenReturn(expected);

        assertThat(service.searchByHeader(context, filter, pageable)).isSameAs(expected);

        verify(serialQueryRepository).searchByHeader(137L, filter, pageable);
        assertThat(filter.getKeyword()).isEqualTo("SER-01");
    }

    @Test
    void searchByHeaderTruyenDayDuBoLocVanHanh() {
        RequestContext context = RequestContext.of(137L, "tester");
        PageRequest pageable = PageRequest.of(0, 20);
        Instant fromDate = Instant.parse("2026-09-01T00:00:00Z");
        Instant toDate = Instant.parse("2026-09-30T23:59:59Z");
        SerialFilter filter = SerialFilter.builder()
                .state("ACTIVE")
                .sourceType("supplier")
                .itemIds(List.of(101L))
                .lotIds(List.of(201L))
                .siteIds(List.of(301L))
                .warehouseIds(List.of(401L))
                .locationIds(List.of(501L))
                .inStock(true)
                .reserved(false)
                .transaction("GI")
                .transType("GI-RET")
                .historyState("ACTIVE")
                .headerStatus(1)
                .fromDate(fromDate)
                .toDate(toDate)
                .build();
        when(serialQueryRepository.searchByHeader(137L, filter, pageable))
                .thenReturn(Page.empty(pageable));

        service.searchByHeader(context, filter, pageable);

        verify(serialQueryRepository).searchByHeader(137L, filter, pageable);
    }

    @Test
    void exportDungQueryKhongPhanTrangVaGiuBoLoc() {
        RequestContext context = RequestContext.of(137L, "tester");
        SerialFilter filter = SerialFilter.builder().serialIds(List.of(20L, 21L)).build();
        List<SerialSummaryResponse> expected = List.of();
        when(serialQueryRepository.export(137L, filter)).thenReturn(expected);

        assertThat(service.export(context, filter)).isSameAs(expected);

        verify(serialQueryRepository).export(137L, filter);
    }

    @Test
    void exportByHeaderDungQueryKhongPhanTrang() {
        RequestContext context = RequestContext.of(137L, "tester");
        SerialFilter filter = SerialFilter.builder().headerId(99L).build();
        List<SerialByHeaderResponse> expected = List.of(new SerialByHeaderResponse());
        when(serialQueryRepository.exportByHeader(137L, filter)).thenReturn(expected);

        assertThat(service.exportByHeader(context, filter)).isSameAs(expected);

        verify(serialQueryRepository).exportByHeader(137L, filter);
    }

    @Test
    void detailsTraTonVaLichSuTheoDungCompany() {
        RequestContext context = RequestContext.of(137L, "tester");
        SerialDetailsView details = mock(SerialDetailsView.class);
        when(details.getSerialId()).thenReturn(20L);
        when(details.getSerialCode()).thenReturn("SN-20");
        when(details.getSupplierSerialCode()).thenReturn("SUP-20");
        when(details.getMasterState()).thenReturn("ACTIVE");
        when(details.getItemId()).thenReturn(2L);
        when(details.getItemCode()).thenReturn("ITEM-20");
        when(details.getItemName()).thenReturn("San pham 20");
        when(details.getInventoryId()).thenReturn(1L);
        when(details.getLocationCode()).thenReturn("A-01");
        List<SerialTransactionResponse> histories = List.of(
                new SerialTransactionResponse());
        when(serialRepository.findDetailsView(137L, 20L)).thenReturn(Optional.of(details));
        when(serialTransactionRepository.getTransactionBySerialId(137L, 20L))
                .thenReturn(histories);
        doAnswer(call -> {
            List<InventoryDimensionDTO> rows = call.getArgument(1);
            rows.forEach(row -> {
                row.setItemCode("ITEM-20");
                row.setItemName("San pham 20");
            });
            return null;
        }).when(mdInventoryCatalog).enrichDimensions(eq(context), any());

        var result = service.details(context, 20L);

        assertThat(result.getInventory().getId()).isEqualTo(1L);
        assertThat(result.getInventory().getSerialId()).isEqualTo(20L);
        assertThat(result.getInventory().getLocationCode()).isEqualTo("A-01");
        assertThat(result.getSupplierSerialCode()).isEqualTo("SUP-20");
        assertThat(result.getItemName()).isEqualTo("San pham 20");
        assertThat(result.getTransactionSerials()).isSameAs(histories);
        assertThat(result.getLifecycleStatus()).isEqualTo("IN_STOCK");
    }

    @Test
    void detailsNhanBietSerialDaXuatHetKho() {
        RequestContext context = RequestContext.of(137L, "tester");
        SerialDetailsView details = mock(SerialDetailsView.class);
        when(details.getSerialId()).thenReturn(20L);
        when(details.getMasterState()).thenReturn("ACTIVE");
        when(details.getInventoryId()).thenReturn(null);
        SerialTransactionResponse issued = new SerialTransactionResponse();
        issued.setTransaction("GI");
        issued.setHistoryState("ACTIVE");
        when(serialRepository.findDetailsView(137L, 20L)).thenReturn(Optional.of(details));
        when(serialTransactionRepository.getTransactionBySerialId(137L, 20L))
                .thenReturn(List.of(issued));

        var result = service.details(context, 20L);

        assertThat(result.getInventory()).isNull();
        assertThat(result.isInStock()).isFalse();
        assertThat(result.getLifecycleStatus()).isEqualTo("OUT_OF_STOCK");
    }

    @Test
    void historyBienDoiKhongCheMatMovementKhoGanNhat() {
        RequestContext context = RequestContext.of(137L, "tester");
        SerialDetailsView details = mock(SerialDetailsView.class);
        when(details.getSerialId()).thenReturn(20L);
        when(details.getMasterState()).thenReturn("ACTIVE");
        when(details.getInventoryId()).thenReturn(null);
        SerialTransactionResponse transformation = new SerialTransactionResponse();
        transformation.setTransformationType("SPLIT");
        transformation.setHistoryState("ACTIVE");
        SerialTransactionResponse issued = new SerialTransactionResponse();
        issued.setTransaction("GI");
        issued.setHistoryState("ACTIVE");
        when(serialRepository.findDetailsView(137L, 20L)).thenReturn(Optional.of(details));
        when(serialTransactionRepository.getTransactionBySerialId(137L, 20L))
                .thenReturn(List.of(transformation, issued));

        var result = service.details(context, 20L);

        assertThat(result.getLifecycleStatus()).isEqualTo("OUT_OF_STOCK");
        assertThat(result.getTransactionSerials()).hasSize(2);
    }

    @Test
    void detailsNhanBietMasterSupplierChuaDuocGanGr() {
        RequestContext context = RequestContext.of(137L, "tester");
        SerialDetailsView details = mock(SerialDetailsView.class);
        when(details.getSerialId()).thenReturn(21L);
        when(details.getSerialCode()).thenReturn("SUP-21");
        when(details.getSourceType()).thenReturn("supplier");
        when(details.getMasterState()).thenReturn("DRAFT");
        when(details.getSourceTransactionId()).thenReturn(null);
        when(details.getInventoryId()).thenReturn(null);
        when(serialRepository.findDetailsView(137L, 21L)).thenReturn(Optional.of(details));
        when(serialTransactionRepository.getTransactionBySerialId(137L, 21L))
                .thenReturn(List.of());

        var result = service.details(context, 21L);

        assertThat(result.getLifecycleStatus()).isEqualTo("PRE_REGISTERED");
        assertThat(result.isDataValid()).isTrue();
    }
}
