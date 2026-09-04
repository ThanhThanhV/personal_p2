package com.xdp.inv.handler.transaction;

import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;

class TransactionProcessorNullSafetyTest {

    private final TransactionProcessor processor = new TransactionProcessor();

    @Test
    void rejectsMissingRoutingDataAsBusinessError() {
        assertThrows(BusinessException.class, () -> processor.process(
                RequestContext.of(1L, "test"), null, InvHeader.builder().build(),
                new TransactionRequest<InvTransactionDTO>()));
        assertThrows(BusinessException.class, () -> processor.process(
                RequestContext.of(1L, "test"), "TRANSFER", null,
                new TransactionRequest<InvTransactionDTO>()));
    }

    @Test
    void rejectsUnsupportedRoutingBeforeBusinessProcessing() {
        assertThrows(BusinessException.class, () -> processor.process(
                RequestContext.of(1L, "test"), "UNKNOWN",
                InvHeader.builder().build(), new TransactionRequest<InvTransactionDTO>()));
        assertThrows(BusinessException.class, () -> processor.process(
                RequestContext.of(1L, "test"), "UNKNOWN-INTERNAL",
                InvHeader.builder().build(), new TransactionRequest<InvTransactionDTO>()));
    }

    @Test
    void rejectsNullTransactionElementBeforeHandlerLookup() {
        TransactionRequest<InvTransactionDTO> request = new TransactionRequest<>();
        request.setTransactions(java.util.Arrays.asList((InvTransactionDTO) null));

        assertThrows(BusinessException.class, () -> processor.process(
                RequestContext.of(1L, "test"), "TRANSFER",
                InvHeader.builder().build(), request));
    }

    @Test
    void normalizesExplicitNullTransactionListBeforeRouting() {
        TransactionRequest<InvTransactionDTO> request = new TransactionRequest<>();
        request.setTransactions(null);

        assertThrows(BusinessException.class, () -> processor.process(
                RequestContext.of(1L, "test"), "UNKNOWN",
                InvHeader.builder().build(), request));
        org.assertj.core.api.Assertions.assertThat(request.getTransactions()).isEmpty();
    }
}
