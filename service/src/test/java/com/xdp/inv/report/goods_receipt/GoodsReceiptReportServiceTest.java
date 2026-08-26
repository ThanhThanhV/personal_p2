package com.xdp.inv.report.goods_receipt;

import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportRequest;
import com.xdp.inv.report.goods_receipt.repository.GoodsReceiptReportRepository;
import com.xdp.inv.report.goods_receipt.service.GoodsReceiptReportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GoodsReceiptReportServiceTest {

    @Test
    void defaultsToReceiptTransactionsAndPagesByHeader() {
        GoodsReceiptReportRepository repository = mock(GoodsReceiptReportRepository.class);
        when(repository.searchHeaders(eq(100L), any(), eq(0), eq(10)))
                .thenReturn(new GoodsReceiptReportRepository.HeaderDataset(List.of(), 51));
        GoodsReceiptReportService service = new GoodsReceiptReportService(repository);

        var response = service.search(RequestContext.of(100L, "tester"), null, 0, 10);

        ArgumentCaptor<GoodsReceiptReportRequest> criteria =
                ArgumentCaptor.forClass(GoodsReceiptReportRequest.class);
        verify(repository).searchHeaders(eq(100L), criteria.capture(), eq(0), eq(10));
        assertThat(criteria.getValue().getTransactions())
                .containsExactly("GR", "ADJ-IN", "TRN", "TRANSFER");
        assertThat(response.totalElements()).isEqualTo(51);
        assertThat(response.totalPages()).isEqualTo(6);
    }

    @Test
    void rejectsInvalidPeriodAndNonReceiptTransaction() {
        GoodsReceiptReportService service = new GoodsReceiptReportService(mock(GoodsReceiptReportRepository.class));
        GoodsReceiptReportRequest period = new GoodsReceiptReportRequest();
        period.setFromDocumentDate(Instant.parse("2026-08-31T00:00:00Z"));
        period.setToDocumentDate(Instant.parse("2026-08-01T00:00:00Z"));
        assertThatThrownBy(() -> service.search(RequestContext.of(100L, "tester"), period, 0, 50))
                .isInstanceOf(BusinessException.class);

        GoodsReceiptReportRequest transaction = new GoodsReceiptReportRequest();
        transaction.setTransactions(List.of("GI"));
        assertThatThrownBy(() -> service.search(RequestContext.of(100L, "tester"), transaction, 0, 50))
                .isInstanceOf(BusinessException.class);

        assertThatThrownBy(() -> service.search(RequestContext.of(100L, "tester"), null, -1, 10))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.search(RequestContext.of(100L, "tester"), null, 0, 51))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void exportReturnsAllHeadersWithoutPagingLimit() {
        GoodsReceiptReportRepository repository = mock(GoodsReceiptReportRepository.class);
        when(repository.searchHeaders(eq(100L), any(), eq(0), eq(Integer.MAX_VALUE)))
                .thenReturn(new GoodsReceiptReportRepository.HeaderDataset(List.of(), 0));
        GoodsReceiptReportService service = new GoodsReceiptReportService(repository);

        assertThat(service.export(RequestContext.of(100L, "tester"), null)).isEmpty();

        ArgumentCaptor<GoodsReceiptReportRequest> criteria =
                ArgumentCaptor.forClass(GoodsReceiptReportRequest.class);
        verify(repository).searchHeaders(eq(100L), criteria.capture(), eq(0), eq(Integer.MAX_VALUE));
        assertThat(criteria.getValue().getTransactions())
                .containsExactly("GR", "ADJ-IN", "TRN", "TRANSFER");
    }
}
