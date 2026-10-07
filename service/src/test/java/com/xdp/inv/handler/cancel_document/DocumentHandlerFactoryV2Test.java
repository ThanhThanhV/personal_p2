package com.xdp.inv.handler.cancel_document;

import com.xdp.inv.handler.cancel_document.gi.GIDocumentHandlerV2;
import com.xdp.inv.handler.cancel_document.gr.GRDocumentHandlerV2;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocumentHandlerFactoryV2Test {

    @Test
    void routesGrAndGiCancellationToV2Handlers() {
        GRDocumentHandlerV2 gr = mock(GRDocumentHandlerV2.class);
        GIDocumentHandlerV2 gi = mock(GIDocumentHandlerV2.class);
        when(gr.getType()).thenReturn(ApplicationConstants.TransactionType.GR.name());
        when(gi.getType()).thenReturn(ApplicationConstants.TransactionType.GI.name());

        DocumentHandlerFactory factory = new DocumentHandlerFactory(List.of(gr, gi));

        assertThat(factory.get("gr")).isSameAs(gr);
        assertThat(factory.get("GI")).isSameAs(gi);
    }

    @Test
    void ignoresLegacyV1HandlersEvenWhenTransactionTypeMatches() {
        DocumentHandler legacyGr = mock(DocumentHandler.class);
        GRDocumentHandlerV2 gr = mock(GRDocumentHandlerV2.class);
        when(legacyGr.getType()).thenReturn(ApplicationConstants.TransactionType.GR.name());
        when(gr.getType()).thenReturn(ApplicationConstants.TransactionType.GR.name());

        DocumentHandlerFactory factory = new DocumentHandlerFactory(List.of(legacyGr, gr));

        assertThat(factory.get("GR")).isSameAs(gr);
    }
}
