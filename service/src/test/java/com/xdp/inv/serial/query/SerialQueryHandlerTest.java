package com.xdp.inv.serial.query;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.SerialTransactionResponse;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.Serial;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SerialQueryHandlerTest {

    @Mock SerialRepo serialRepository;
    @Mock SerialInventoryRepo serialInventoryRepository;
    @Mock SerialTransactionRepo serialTransactionRepository;
    @InjectMocks SerialQueryHandler service;

    @Test
    void searchDungGiaTriMacDinhKhiKhongTruyenFilter() {
        RequestContext context = RequestContext.of(137L, "tester");
        PageRequest pageable = PageRequest.of(0, 20);
        Page<SerialSummaryResponse> expected = Page.empty(pageable);
        when(serialRepository.search(137L, "#", "#", pageable)).thenReturn(expected);

        assertThat(service.search(context, null, pageable)).isSameAs(expected);

        verify(serialRepository).search(137L, "#", "#", pageable);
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
        SerialTransactionRepo.LatestActiveTransaction latestIssue =
                new SerialTransactionRepo.LatestActiveTransaction() {
                    @Override
                    public Long getSerialId() {
                        return 20L;
                    }

                    @Override
                    public String getTransaction() {
                        return "GI";
                    }
                };
        when(serialRepository.search(137L, "#", "#", pageable)).thenReturn(page);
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
        when(serialRepository.searchByHeader(
                137L, "SER-01", List.of(10L, 11L), 99L, pageable)).thenReturn(expected);

        assertThat(service.searchByHeader(context, filter, pageable)).isSameAs(expected);

        verify(serialRepository).searchByHeader(
                137L, "SER-01", List.of(10L, 11L), 99L, pageable);
    }

    @Test
    void detailsTraTonVaLichSuTheoDungCompany() {
        RequestContext context = RequestContext.of(137L, "tester");
        SerialInventory inventory = SerialInventory.builder().id(1L).serialId(20L).build();
        Serial serial = Serial.builder().id(20L).serialCode("SN-20").state("ACTIVE").build();
        List<SerialTransactionResponse> histories = List.of(
                new SerialTransactionResponse());
        when(serialRepository.findByCompanyIdAndId(137L, 20L)).thenReturn(Optional.of(serial));
        when(serialInventoryRepository.findByCompanyIdAndSerialId(137L, 20L))
                .thenReturn(Optional.of(inventory));
        when(serialTransactionRepository.getTransactionBySerialId(137L, 20L))
                .thenReturn(histories);

        var result = service.details(context, 20L);

        assertThat(result.getInventory().getId()).isEqualTo(inventory.getId());
        assertThat(result.getInventory().getSerialId()).isEqualTo(inventory.getSerialId());
        assertThat(result.getTransactionSerials()).isSameAs(histories);
        assertThat(result.getLifecycleStatus()).isEqualTo("IN_STOCK");
    }

    @Test
    void detailsNhanBietSerialDaXuatHetKho() {
        RequestContext context = RequestContext.of(137L, "tester");
        Serial serial = Serial.builder().id(20L).serialCode("SN-20").state("ACTIVE").build();
        SerialTransactionResponse issued = new SerialTransactionResponse();
        issued.setTransaction("GI");
        issued.setHistoryState("ACTIVE");
        when(serialRepository.findByCompanyIdAndId(137L, 20L)).thenReturn(Optional.of(serial));
        when(serialInventoryRepository.findByCompanyIdAndSerialId(137L, 20L))
                .thenReturn(Optional.empty());
        when(serialTransactionRepository.getTransactionBySerialId(137L, 20L))
                .thenReturn(List.of(issued));

        var result = service.details(context, 20L);

        assertThat(result.getInventory()).isNull();
        assertThat(result.isInStock()).isFalse();
        assertThat(result.getLifecycleStatus()).isEqualTo("OUT_OF_STOCK");
    }

    @Test
    void detailsNhanBietMasterSupplierChuaDuocGanGr() {
        RequestContext context = RequestContext.of(137L, "tester");
        Serial serial = Serial.builder().id(21L).serialCode("SUP-21")
                .sourceType("supplier").state("DRAFT").build();
        when(serialRepository.findByCompanyIdAndId(137L, 21L)).thenReturn(Optional.of(serial));
        when(serialInventoryRepository.findByCompanyIdAndSerialId(137L, 21L))
                .thenReturn(Optional.empty());
        when(serialTransactionRepository.getTransactionBySerialId(137L, 21L))
                .thenReturn(List.of());

        var result = service.details(context, 21L);

        assertThat(result.getLifecycleStatus()).isEqualTo("PRE_REGISTERED");
        assertThat(result.isDataValid()).isTrue();
    }
}
