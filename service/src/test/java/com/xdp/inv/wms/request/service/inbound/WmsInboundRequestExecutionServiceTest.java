package com.xdp.inv.wms.request.service.inbound;

import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsInboundRequestExecutionServiceTest {

    @Mock private WmsInboundRequestValidator validator;
    @Mock private WmsInboundRequestProgressUpdater progressUpdater;
    @Mock private InvHeaderDTO header;
    @Mock private InvTransactionDTO transaction;

    private WmsInboundRequestExecutionService service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new WmsInboundRequestExecutionService(validator, progressUpdater);
        context = RequestContext.of(1L, "receiver");
    }

    @Test
    void validatesThenUpdatesProgressWhenReferencedLinesExist() {
        List<InvTransactionDTO> transactions = List.of(transaction);
        List<WmsRequestLine> lines = List.of(WmsRequestLine.builder().id(10L).build());
        when(validator.validateAndLoad(context, header, transactions)).thenReturn(lines);

        service.validateAndUpdateProgress(context, header, transactions);

        verify(progressUpdater).update(context, transactions, lines);
    }

    @Test
    void doesNotUpdateProgressWhenNoRequestLineIsReferenced() {
        List<InvTransactionDTO> transactions = List.of(transaction);
        when(validator.validateAndLoad(context, header, transactions)).thenReturn(List.of());

        service.validateAndUpdateProgress(context, header, transactions);

        verify(progressUpdater, never()).update(context, transactions, List.of());
    }

    @Test
    void validationOnlyDelegatesWithoutUpdatingProgress() {
        List<InvTransactionDTO> transactions = List.of(transaction);

        service.validateReference(context, header, transactions);

        verify(validator).validateAndLoad(context, header, transactions);
        verify(progressUpdater, never()).update(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }
}