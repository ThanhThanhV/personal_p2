package com.xdp.inv.serial.receipt;

import com.xdp.inv.serial.application.SerialCommand;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.SerialOperationHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class ReceiptSerialHandler implements SerialOperationHandler {

    private final ReceiptSerialDraftService draftService;
    private final ReceiptSerialApprovalService approvalService;
    private final ReceiptSerialReversalService reversalService;

    @Override
    public SerialOperation operation() {
        return SerialOperation.RECEIPT;
    }

    @Override
    public Set<SerialAction> supportedActions() {
        return Set.of(
                SerialAction.CREATE_DRAFT,
                SerialAction.UPDATE_DRAFT,
                SerialAction.CANCEL_DRAFT,
                SerialAction.APPROVE,
                SerialAction.REVERSE_DOCUMENT);
    }

    @Override
    public void handle(SerialCommand command) {
        Long headerId = command.header().getId();
        switch (command.action()) {
            case CREATE_DRAFT -> draftService.create(command.context(), headerId);
            case UPDATE_DRAFT -> draftService.update(command.context(), headerId);
            case CANCEL_DRAFT -> draftService.cancel(command.context(), headerId);
            case APPROVE -> approvalService.approve(command.context(), headerId);
            case REVERSE_DOCUMENT -> reversalService.reverse(
                    command.context(), List.of(command.header()));
        }
    }
}
