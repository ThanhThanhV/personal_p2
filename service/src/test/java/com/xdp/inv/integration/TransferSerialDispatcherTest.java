/*
package com.xdp.inv.integration;

import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransferSerialDispatcherTest {

    private static final RequestContext CONTEXT = RequestContext.of(1L, "test");

    @Test
    void dispatchesTransferLifecycleWithoutChangingSerialImplementation() {
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        ExistingSerialService serialService = mock(ExistingSerialService.class);
        when(applicationContext.containsBean("serialService")).thenReturn(true);
        when(applicationContext.getBean("serialService")).thenReturn(serialService);
        TransferSerialDispatcher dispatcher = new TransferSerialDispatcher(applicationContext);

        dispatcher.createDraft(CONTEXT, 10L);
        dispatcher.updateDraft(CONTEXT, 10L);
        dispatcher.approve(CONTEXT, 10L);

        verify(serialService).createTransferSerialDraft(CONTEXT, 10L);
        verify(serialService).updateTransferSerialDraft(CONTEXT, 10L);
        verify(serialService).createTransferSerialApproved(CONTEXT, 10L);
    }

    @Test
    void remainsNoOpWhenSerialModuleIsNotInstalled() {
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        when(applicationContext.containsBean("serialService")).thenReturn(false);
        TransferSerialDispatcher dispatcher = new TransferSerialDispatcher(applicationContext);

        dispatcher.createDraft(CONTEXT, 10L);

        verify(applicationContext, never()).getBean("serialService");
    }

    public interface ExistingSerialService {
        void createTransferSerialDraft(RequestContext context, Long headerId);

        void updateTransferSerialDraft(RequestContext context, Long headerId);

        void createTransferSerialApproved(RequestContext context, Long headerId);
    }
}
*/
