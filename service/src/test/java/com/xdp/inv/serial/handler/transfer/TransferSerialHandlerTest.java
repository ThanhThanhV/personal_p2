package com.xdp.inv.serial.handler.transfer;

import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.service.transfer.TransferSerialApprovalService;
import com.xdp.inv.serial.service.transfer.TransferSerialDraftService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class TransferSerialHandlerTest {

    @Test
    void khaiBaoDayDuVongDoiDieuChuyenVaChuyenDungDichVu() {
        TransferSerialDraftService draftService = mock(TransferSerialDraftService.class);
        TransferSerialApprovalService approvalService = mock(TransferSerialApprovalService.class);
        TransferSerialHandler handler = new TransferSerialHandler(draftService, approvalService);
        RequestContext context = RequestContext.of(137L, "test");
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(100L);

        handler.handle(command(context, header, SerialAction.CREATE));
        handler.handle(command(context, header, SerialAction.UPDATE));
        handler.handle(command(context, header, SerialAction.CANCEL));
        handler.handle(command(context, header, SerialAction.APPROVE));

        assertThat(handler.operation()).isEqualTo(SerialOperation.TRANSFER);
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
        return new SerialCommand(context, header, SerialOperation.TRANSFER, action);
    }
}
