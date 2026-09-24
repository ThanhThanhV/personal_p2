package com.xdp.inv.service;

import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.PrdMatIssueLineDTO;
import com.xdp.scm_inv.sdk.dto.search.PrdMatIssueSearch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PrdMatIssueQueryServiceTest {

    @Mock
    private InvTransactionRepo invTransactionRepo;

    @Mock
    private InvHeaderRepo invHeaderRepo;

    private PrdMatIssueQueryService service;

    @BeforeEach
    void setUp() {
        service = new PrdMatIssueQueryService(invTransactionRepo, invHeaderRepo);
    }

    @Test
    void marksIssueLineCanceledFromCancelDocument() {
        Instant fromDate = Instant.parse("2026-09-01T00:00:00Z");
        Instant toDate = Instant.parse("2026-09-30T23:59:59Z");
        PrdMatIssueLineDTO line = PrdMatIssueLineDTO.builder()
                .transactionId(11L)
                .giCode("GI-001")
                .prdOrdId(21L)
                .build();
        when(invTransactionRepo.findProductionMaterialIssueLines(137L, fromDate, toDate, null))
                .thenReturn(List.of(line));
        when(invHeaderRepo.findCanceledDocumentCodes(137L, Set.of("GI-001")))
                .thenReturn(Set.of("GI-001"));

        List<PrdMatIssueLineDTO> result = service.search(
                RequestContext.of(137L, "tester"),
                PrdMatIssueSearch.builder().fromDate(fromDate).toDate(toDate).build());

        assertThat(result).singleElement().extracting(PrdMatIssueLineDTO::isCanceled).isEqualTo(true);
    }

    @Test
    void rejectsReversedDateRange() {
        PrdMatIssueSearch search = PrdMatIssueSearch.builder()
                .fromDate(Instant.parse("2026-10-01T00:00:00Z"))
                .toDate(Instant.parse("2026-09-01T00:00:00Z"))
                .build();

        assertThatThrownBy(() -> service.search(RequestContext.of(137L, "tester"), search))
                .isInstanceOf(BusinessException.class);
    }
}
