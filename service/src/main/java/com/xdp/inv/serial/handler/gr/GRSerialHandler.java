package com.xdp.inv.serial.handler.gr;

import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.AbstractSerialLifecycleHandler;
import com.xdp.inv.serial.service.gr.GRSerialApprovalService;
import com.xdp.inv.serial.service.gr.GRSerialDraftService;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Handler GR: tach dieu huong lifecycle khoi xu ly slot, approve va reversal. */
@Component
@RequiredArgsConstructor
public class GRSerialHandler extends AbstractSerialLifecycleHandler {

    private final GRSerialDraftService draftService;
    private final GRSerialApprovalService approvalService;

    @Override
    public SerialOperation operation() {
        return SerialOperation.GR;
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
