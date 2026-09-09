package com.xdp.inv.serial.handler.transfer;

import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.AbstractSerialLifecycleHandler;
import com.xdp.inv.serial.service.transfer.TransferSerialApprovalService;
import com.xdp.inv.serial.service.transfer.TransferSerialDraftService;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Handler TRANSFER: dieu huong lifecycle den draft service va approval service. */
@Component
@RequiredArgsConstructor
public class TransferSerialHandler extends AbstractSerialLifecycleHandler {

    private final TransferSerialDraftService draftService;
    private final TransferSerialApprovalService approvalService;

    @Override
    public SerialOperation operation() {
        return SerialOperation.TRANSFER;
    }

    @Override
    protected void create(RequestContext context, Long headerId) {
        draftService.create(context, headerId);
    }

    @Override
    protected void update(RequestContext context, Long headerId) {
        draftService.update(context, headerId);
    }

    @Override
    protected void cancel(RequestContext context, Long headerId) {
        draftService.cancel(context, headerId);
    }

    @Override
    protected void approve(RequestContext context, Long headerId) {
        approvalService.approve(context, headerId);
    }
}
