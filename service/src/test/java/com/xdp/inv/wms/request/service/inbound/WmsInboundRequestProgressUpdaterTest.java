package com.xdp.inv.wms.request.service.inbound;

import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsInboundRequestProgressUpdaterTest {

    @Mock private WmsRequestHeaderRepo headerRepo;
    @Mock private WmsRequestLineRepo lineRepo;

    private WmsInboundRequestProgressUpdater service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new WmsInboundRequestProgressUpdater(headerRepo, lineRepo);
        context = RequestContext.of(1L, "receiver");
    }

    @Test
    void aggregatesIncomingQuantitiesWithoutCompletingPartiallyReceivedRequest() {
        WmsRequestLine line = line(11L, 101L, "10", "3");
        when(lineRepo.streamAllByCompanyIdAndHeaderIdIn(1L, Set.of(101L)))
                .thenReturn(Stream.of(line));

        service.update(context, List.of(transaction(11L, "4")), List.of(line));

        assertThat(line.getExecutedQuantity()).isEqualByComparingTo("7");
        verify(lineRepo).saveAll(List.of(line));
        verify(lineRepo).flush();
        verify(headerRepo, never()).saveAll(any());
    }

    @Test
    void completesOnlyReqGrHeaderWhenAllItsLinesAreReceived() {
        WmsRequestLine line = line(11L, 101L, "10", "7");
        WmsRequestHeader header = WmsRequestHeader.builder()
                .id(101L).companyId(1L)
                .type(ApplicationConstants.WmsRequestType.REQ_GR.getCode())
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();
        when(lineRepo.streamAllByCompanyIdAndHeaderIdIn(1L, Set.of(101L)))
                .thenReturn(Stream.of(line));
        when(headerRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(Stream.of(header));

        service.update(context, List.of(transaction(11L, "3")), List.of(line));

        assertThat(line.getExecutedQuantity()).isEqualByComparingTo("10");
        assertThat(header.getState()).isEqualTo(ApplicationConstants.WmsRequestState.COMPLETED.getCode());
        assertThat(header.getUpdateBy()).isEqualTo("receiver");
        verify(headerRepo).saveAll(List.of(header));
        verify(headerRepo).flush();
    }

    @Test
    void doesNotCompleteRequestWhenRemainingQuantityWasNotReceived() {
        WmsRequestLine line = line(11L, 101L, "10", "8");
        line.setCancelledQuantity(BigDecimal.ZERO);
        when(lineRepo.streamAllByCompanyIdAndHeaderIdIn(1L, Set.of(101L)))
                .thenReturn(Stream.of(line));

        service.update(context, List.of(), List.of(line));

        assertThat(line.getExecutedQuantity()).isEqualByComparingTo("8");
        verify(headerRepo, never()).saveAll(any());
    }

    private WmsRequestLine line(Long id, Long headerId, String requested, String executed) {
        return WmsRequestLine.builder().id(id).headerId(headerId).companyId(1L)
                .reqQuantity(new BigDecimal(requested)).executedQuantity(new BigDecimal(executed)).build();
    }

    private InvTransactionDTO transaction(Long refId, String quantity) {
        return InvTransactionDTO.builder().refId(refId).quantity(new BigDecimal(quantity)).build();
    }
}
