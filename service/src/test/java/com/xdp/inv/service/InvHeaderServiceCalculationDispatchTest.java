package com.xdp.inv.service;

import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.handler.sync_calculation.gi.PickingGICalculationHandler;
import com.xdp.inv.service.header.posting.InvHeaderPostingService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class InvHeaderServiceCalculationDispatchTest {

    private static final RequestContext CONTEXT = RequestContext.of(1L, "test");

    @AfterEach
    void clearThreadLocal() {
        AbstractCalculationHandler.SKIP_GL_SYNC.remove();
    }

    @Test
    void regularGoodsIssueIsCalculatedExactlyOnce() {
        CalculationHandlerFactory factory = mock(CalculationHandlerFactory.class);
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(10L)
                .transaction(ApplicationConstants.TransactionType.GI.getValue())
                .build();

        InvHeaderPostingService.calculateApprovedDocumentOnce(
                factory,
                CONTEXT,
                ApplicationConstants.TransactionType.GI.getValue(),
                ApplicationConstants.STATUS_PENDING,
                header,
                false
        );

        verify(factory, times(1)).calculateDetails(
                CONTEXT,
                ApplicationConstants.TransactionType.GI.getValue(),
                ApplicationConstants.STATUS_PENDING,
                header,
                true
        );
        verify(factory, never()).calculateDetails(
                CONTEXT,
                PickingGICalculationHandler.TYPE,
                ApplicationConstants.STATUS_PENDING,
                header,
                true
        );
        verifyNoMoreInteractions(factory);
    }

    @Test
    void pickingGoodsIssueUsesOnlyPickingCalculation() {
        CalculationHandlerFactory factory = mock(CalculationHandlerFactory.class);
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(10L)
                .transaction(ApplicationConstants.TransactionType.GI.getValue())
                .build();

        InvHeaderPostingService.calculateApprovedDocumentOnce(
                factory,
                CONTEXT,
                ApplicationConstants.TransactionType.GI.getValue(),
                ApplicationConstants.STATUS_PENDING,
                header,
                true
        );

        verify(factory, times(1)).calculateDetails(
                CONTEXT,
                PickingGICalculationHandler.TYPE,
                ApplicationConstants.STATUS_PENDING,
                header,
                true
        );
        verify(factory, never()).calculateDetails(
                CONTEXT,
                ApplicationConstants.TransactionType.GI.getValue(),
                ApplicationConstants.STATUS_PENDING,
                header,
                true
        );
        verifyNoMoreInteractions(factory);
    }
}
