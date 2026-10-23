package com.xdp.inv.report.support.purchase_transaction;

import com.xdp.inv.report.support.purchase_transaction.dto.*;
import com.xdp.inv.report.support.purchase_transaction.repository.PurchaseMovementRepository;
import com.xdp.inv.report.support.purchase_transaction.service.PurchaseMovementService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PurchaseMovementServiceTest {
    private final PurchaseMovementRepository repository = mock(PurchaseMovementRepository.class);
    private final PurchaseMovementService service = new PurchaseMovementService(repository);
    private final RequestContext context = RequestContext.of(137L, "test");

    @Test
    void requiresDocumentDateRangeAndCompanyBeforeQuery() {
        PurchaseMovementRequest filter = request(); filter.setToDate(null);
        assertThatThrownBy(() -> service.find(context, filter)).isInstanceOf(BusinessException.class);
        PurchaseMovementRequest reversed = request(); reversed.setToDate(reversed.getFromDate().minusSeconds(1));
        assertThatThrownBy(() -> service.find(context, reversed)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.find(RequestContext.of(0L, "test"), request())).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void normalizesAllTransactionsAndQueriesOnceWithOverflowSentinel() {
        when(repository.find(eq(137L), any(), eq(50_001))).thenReturn(List.of());
        service.find(context, request());
        ArgumentCaptor<PurchaseMovementRequest> capture = ArgumentCaptor.forClass(PurchaseMovementRequest.class);
        verify(repository).find(eq(137L), capture.capture(), eq(50_001));
        assertThat(capture.getValue().getTransactions()).containsExactly("GR", "ADJ-IN", "ADJ-OUT", "TRANSFER");
    }

    @Test
    void refusesTruncatedDatasetAndUnsupportedTransactions() {
        PurchaseMovementRequest invalid = request(); invalid.setTransactions(List.of("GI"));
        assertThatThrownBy(() -> service.find(context, invalid)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
        when(repository.find(eq(137L), any(), eq(50_001)))
                .thenReturn(Collections.nCopies(50_001, (PurchaseTransactionMovement) null));
        assertThatThrownBy(() -> service.find(context, request())).isInstanceOf(BusinessException.class);
    }

    private PurchaseMovementRequest request() {
        PurchaseMovementRequest request = new PurchaseMovementRequest();
        request.setFromDate(Instant.parse("2026-09-30T17:00:00Z"));
        request.setToDate(Instant.parse("2026-10-31T16:59:59Z"));
        return request;
    }
}
