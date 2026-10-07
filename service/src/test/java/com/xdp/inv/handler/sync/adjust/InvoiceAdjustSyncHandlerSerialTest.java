package com.xdp.inv.handler.sync.adjust;

import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.CoElementService;
import com.xdp.inv.service.LotService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class InvoiceAdjustSyncHandlerSerialTest {

    private final SerialFacade serialFacade = mock(SerialFacade.class);
    private final InvoiceAdjustSyncHandler handler = new InvoiceAdjustSyncHandler(
            mock(LotService.class), mock(CoElementService.class), serialFacade);
    private final RequestContext context = RequestContext.of(137L, "test");
    private final InvHeaderDTO header = InvHeaderDTO.builder()
            .id(99L).transaction("ADJ-IN").type("INVOICE").build();

    @ParameterizedTest
    @ValueSource(strings = {"ADJ-IN", "ADJ-OUT"})
    void syncThuCongChiTaoSerialDraft(String transaction) {
        header.setTransaction(transaction);
        handler.processSerialAfterSync(context, header, false);

        verify(serialFacade).create(context, header);
        verify(serialFacade, never()).prepareForSubmission(context, header);
        verify(serialFacade, never()).approve(context, header);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADJ-IN", "ADJ-OUT"})
    void syncTuDongTaoVaDuyetSerialTrongCungLuot(String transaction) {
        header.setTransaction(transaction);
        handler.processSerialAfterSync(context, header, true);

        InOrder order = inOrder(serialFacade);
        order.verify(serialFacade).create(context, header);
        order.verify(serialFacade).prepareForSubmission(context, header);
        order.verify(serialFacade).approve(context, header);
    }
}
