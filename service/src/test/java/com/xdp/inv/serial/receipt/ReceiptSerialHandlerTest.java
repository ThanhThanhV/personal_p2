package com.xdp.inv.serial.receipt;

import com.xdp.inv.serial.application.SerialCommand;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ReceiptSerialHandlerTest {

    @Test
    void khaiBaoDayDuVongDoiNhapKhoVaChuyenDungDichVu() {
        ReceiptSerialDraftService draftService = mock(ReceiptSerialDraftService.class);
        ReceiptSerialApprovalService approvalService = mock(ReceiptSerialApprovalService.class);
        ReceiptSerialReversalService reversalService = mock(ReceiptSerialReversalService.class);
        ReceiptSerialHandler handler = new ReceiptSerialHandler(
                draftService, approvalService, reversalService);
        RequestContext context = RequestContext.of(137L, "test");
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(100L);

        handler.handle(command(context, header, SerialAction.CREATE_DRAFT));
        handler.handle(command(context, header, SerialAction.UPDATE_DRAFT));
        handler.handle(command(context, header, SerialAction.CANCEL_DRAFT));
        handler.handle(command(context, header, SerialAction.APPROVE));
        handler.handle(command(context, header, SerialAction.REVERSE_DOCUMENT));

        assertThat(handler.operation()).isEqualTo(SerialOperation.RECEIPT);
        assertThat(handler.supportedActions()).containsExactlyInAnyOrder(SerialAction.values());
        verify(draftService).create(context, 100L);
        verify(draftService).update(context, 100L);
        verify(draftService).cancel(context, 100L);
        verify(approvalService).approve(context, 100L);
        verify(reversalService).reverse(context, java.util.List.of(header));
    }

    private SerialCommand command(
            RequestContext context,
            InvHeaderDTO header,
            SerialAction action
    ) {
        return new SerialCommand(context, header, SerialOperation.RECEIPT, action);
    }
}
