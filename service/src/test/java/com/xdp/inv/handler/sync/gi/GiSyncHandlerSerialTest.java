package com.xdp.inv.handler.sync.gi;

import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class GiSyncHandlerSerialTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "test");

    @Test
    void giRetThuCongTaoReservationNhungChuaXoaTon() {
        SerialFacade facade = mock(SerialFacade.class);
        GiSyncHandler handler = handler(facade);
        InvHeaderDTO header = giRetHeader();

        handler.processSerialAfterSync(CONTEXT, header, TransactionType.GI_RET, false);

        verify(facade).create(CONTEXT, header);
        verify(facade, never()).prepareForSubmission(CONTEXT, header);
        verify(facade, never()).approve(CONTEXT, header);
    }

    @Test
    void giRetTuDongTaoVaDuyetTrongCungLuongDongBo() {
        SerialFacade facade = mock(SerialFacade.class);
        GiSyncHandler handler = handler(facade);
        InvHeaderDTO header = giRetHeader();

        handler.processSerialAfterSync(CONTEXT, header, TransactionType.GI_RET, true);

        InOrder order = inOrder(facade);
        order.verify(facade).create(CONTEXT, header);
        order.verify(facade).prepareForSubmission(CONTEXT, header);
        order.verify(facade).approve(CONTEXT, header);
    }

    @Test
    void giSoKhongBiNhanThanhGiRet() {
        SerialFacade facade = mock(SerialFacade.class);
        GiSyncHandler handler = handler(facade);

        InvHeaderDTO header = giRetHeader();
        handler.processSerialAfterSync(CONTEXT, header, TransactionType.GI_SO, true);

        verify(facade, never()).create(CONTEXT, header);
        verify(facade, never()).approve(CONTEXT, header);
    }

    private GiSyncHandler handler(SerialFacade facade) {
        return new GiSyncHandler(null, null, null, null, facade);
    }

    private InvHeaderDTO giRetHeader() {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(100L);
        header.setTransaction("GI");
        header.setTransType("GI-RET");
        return header;
    }
}
