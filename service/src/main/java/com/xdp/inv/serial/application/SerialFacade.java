package com.xdp.inv.serial.application;

import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.receipt.ReceiptSerialImportService;
import com.xdp.inv.serial.receipt.ReceiptSerialReversalService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class SerialFacade {

    private final SerialOperationDispatcher dispatcher;
    private final ReceiptSerialImportService receiptImportService;
    private final ReceiptSerialReversalService receiptReversalService;

    @Transactional
    public void execute(SerialCommand command) {
        dispatcher.dispatch(command);
    }

    @Transactional
    public void createReceiptDraft(RequestContext context, Long headerId) {
        execute(receiptCommand(context, headerId, SerialAction.CREATE_DRAFT));
    }

    @Transactional
    public void updateReceiptDraft(RequestContext context, Long headerId) {
        execute(receiptCommand(context, headerId, SerialAction.UPDATE_DRAFT));
    }

    @Transactional
    public void cancelReceiptDraft(RequestContext context, Long headerId) {
        execute(receiptCommand(context, headerId, SerialAction.CANCEL_DRAFT));
    }

    @Transactional
    public void approveReceipt(RequestContext context, Long headerId) {
        execute(receiptCommand(context, headerId, SerialAction.APPROVE));
    }

    @Transactional
    public void reverseReceiptDocuments(
            RequestContext context,
            List<InvHeaderDTO> cancelHeaders
    ) {
        receiptReversalService.reverse(context, cancelHeaders);
    }

    @Transactional
    public ImportResult importReceipt(RequestContext context, ImportSerials request) {
        return receiptImportService.importData(context, request);
    }

    private SerialCommand receiptCommand(
            RequestContext context,
            Long headerId,
            SerialAction action
    ) {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(headerId);
        return new SerialCommand(context, header, SerialOperation.RECEIPT, action);
    }
}
