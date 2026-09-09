package com.xdp.inv.serial.service.query;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.InvTransactionSerialResponse;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvTransactionSerialRepo;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SerialQueryServiceTest {

    @Mock SerialRepo serialRepository;
    @Mock SerialInventoryRepo serialInventoryRepository;
    @Mock InvTransactionSerialRepo transactionSerialRepository;
    @InjectMocks SerialQueryService service;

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
        List<InvTransactionSerialResponse> histories = List.of(
                new InvTransactionSerialResponse());
        when(serialInventoryRepository.findByCompanyIdAndSerialId(137L, 20L))
                .thenReturn(Optional.of(inventory));
        when(transactionSerialRepository.getTransactionBySerialId(137L, 20L))
                .thenReturn(histories);

        var result = service.details(context, 20L);

        assertThat(result.getInventory().getId()).isEqualTo(inventory.getId());
        assertThat(result.getInventory().getSerialId()).isEqualTo(inventory.getSerialId());
        assertThat(result.getTransactionSerials()).isSameAs(histories);
    }

    @Test
    void detailsTraDtoRongKhiSerialKhongConTonKho() {
        RequestContext context = RequestContext.of(137L, "tester");
        when(serialInventoryRepository.findByCompanyIdAndSerialId(137L, 20L))
                .thenReturn(Optional.empty());
        when(transactionSerialRepository.getTransactionBySerialId(137L, 20L))
                .thenReturn(List.of());

        var result = service.details(context, 20L);

        assertThat(result.getInventory()).isNotNull();
        assertThat(result.getInventory().getSerialId()).isNull();
        assertThat(result.getTransactionSerials()).isEmpty();
    }
}
