package com.xdp.inv.serial.handler.gr;

import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.service.gr.GRSerialApprovalService;
import com.xdp.inv.serial.service.gr.GRSerialDraftService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class GRSerialHandlerTest {

    @Test
    void khaiBaoDayDuVongDoiNhapKhoVaChuyenDungDichVu() {
        GRSerialDraftService draftService = mock(GRSerialDraftService.class);
        GRSerialApprovalService approvalService = mock(GRSerialApprovalService.class);
        GRSerialHandler handler = new GRSerialHandler(draftService, approvalService);
        RequestContext context = RequestContext.of(137L, "test");
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(100L);

        handler.handle(command(context, header, SerialAction.CREATE));
        handler.handle(command(context, header, SerialAction.UPDATE));
        handler.handle(command(context, header, SerialAction.CANCEL));
        handler.handle(command(context, header, SerialAction.APPROVE));

        assertThat(handler.operation()).isEqualTo(SerialOperation.GR);
        assertThat(handler.supportedActions()).containsExactlyInAnyOrder(SerialAction.values());
        verify(draftService).create(context, 100L);
        verify(draftService).update(context, 100L);
        verify(draftService).cancel(context, 100L);
        verify(approvalService).approve(context, 100L);
    }

    private SerialCommand command(
            RequestContext context,
            InvHeaderDTO header,
            SerialAction action
    ) {
        return new SerialCommand(context, header, SerialOperation.GR, action);
    }
}
