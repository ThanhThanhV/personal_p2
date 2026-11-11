package com.xdp.inv.report.goods_issue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportRequest;
import com.xdp.inv.report.goods_issue.repository.GoodsIssueReportRepository;
import com.xdp.inv.report.goods_issue.service.GoodsIssueReportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GoodsIssueReportServiceTest {

    @Test
    void defaultsToIssueTransactionsAndPagesByHeader() {
        GoodsIssueReportRepository repository = mock(GoodsIssueReportRepository.class);
        when(repository.searchHeaders(eq(100L), any(), eq(0), eq(10), anyString()))
                .thenReturn(new GoodsIssueReportRepository.HeaderDataset(List.of(), 51));
        GoodsIssueReportService service = new GoodsIssueReportService(repository, catalog(), new ObjectMapper());

        var response = service.search(RequestContext.of(100L, "tester"), null, 0, 10);

        ArgumentCaptor<GoodsIssueReportRequest> criteria =
                ArgumentCaptor.forClass(GoodsIssueReportRequest.class);
        verify(repository).searchHeaders(eq(100L), criteria.capture(), eq(0), eq(10), anyString());
        assertThat(criteria.getValue().getTransactions()).containsExactly("GI", "ADJ-OUT", "TRANSFER");
        assertThat(response.totalElements()).isEqualTo(51);
        assertThat(response.totalPages()).isEqualTo(6);
    }

    @Test
    void normalizesIssueTransactionCodes() {
        GoodsIssueReportRepository repository = mock(GoodsIssueReportRepository.class);
        when(repository.searchHeaders(eq(100L), any(), eq(0), eq(10), anyString()))
                .thenReturn(new GoodsIssueReportRepository.HeaderDataset(List.of(), 0));
        GoodsIssueReportService service = new GoodsIssueReportService(repository, catalog(), new ObjectMapper());
        GoodsIssueReportRequest request = new GoodsIssueReportRequest();
        request.setTransactions(List.of(" gi ", "adj-out", "GI"));

        service.search(RequestContext.of(100L, "tester"), request, 0, 10);

        ArgumentCaptor<GoodsIssueReportRequest> criteria =
                ArgumentCaptor.forClass(GoodsIssueReportRequest.class);
        verify(repository).searchHeaders(eq(100L), criteria.capture(), eq(0), eq(10), anyString());
        assertThat(criteria.getValue().getTransactions()).containsExactly("GI", "ADJ-OUT");
    }

    @Test
    void rejectsInvalidRequest() {
        GoodsIssueReportService service = new GoodsIssueReportService(mock(GoodsIssueReportRepository.class), catalog(), new ObjectMapper());
        GoodsIssueReportRequest period = new GoodsIssueReportRequest();
        period.setFromDocumentDate(Instant.parse("2026-08-31T00:00:00Z"));
        period.setToDocumentDate(Instant.parse("2026-08-01T00:00:00Z"));
        assertThatThrownBy(() -> service.search(RequestContext.of(100L, "tester"), period, 0, 50))
                .isInstanceOf(BusinessException.class);

        GoodsIssueReportRequest transaction = new GoodsIssueReportRequest();
        transaction.setTransactions(List.of("GR"));
        assertThatThrownBy(() -> service.search(RequestContext.of(100L, "tester"), transaction, 0, 50))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.search(null, null, 0, 10))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.search(RequestContext.of(100L, "tester"), null, -1, 10))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.search(RequestContext.of(100L, "tester"), null, 0, 51))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void exportReturnsAllHeadersWithoutPagingLimit() {
        GoodsIssueReportRepository repository = mock(GoodsIssueReportRepository.class);
        when(repository.searchHeaders(eq(100L), any(), eq(0), eq(Integer.MAX_VALUE), anyString()))
                .thenReturn(new GoodsIssueReportRepository.HeaderDataset(List.of(), 0));
        GoodsIssueReportService service = new GoodsIssueReportService(repository, catalog(), new ObjectMapper());

        assertThat(service.export(RequestContext.of(100L, "tester"), null)).isEmpty();

        ArgumentCaptor<GoodsIssueReportRequest> criteria =
                ArgumentCaptor.forClass(GoodsIssueReportRequest.class);
        verify(repository).searchHeaders(eq(100L), criteria.capture(), eq(0), eq(Integer.MAX_VALUE), anyString());
        assertThat(criteria.getValue().getTransactions()).containsExactly("GI", "ADJ-OUT", "TRANSFER");
    }

    // Fixture rỗng cho kiểm tra paging/validation và smoke số liệu; mapping MD có test riêng.
    static MdInventoryCatalog catalog() {
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        when(catalog.references(any(), any())).thenReturn(
                new MdInventoryCatalog.CatalogReferences(Map.of(), Map.of(), Map.of(), Map.of()));
        return catalog;
    }
}
