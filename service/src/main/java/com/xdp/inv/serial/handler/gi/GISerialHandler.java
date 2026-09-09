package com.xdp.inv.serial.handler.gi;

import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.AbstractSerialLifecycleHandler;
import com.xdp.inv.serial.service.gi.GISerialApprovalService;
import com.xdp.inv.serial.service.gi.GISerialDraftService;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Handler GI: tach dieu huong lifecycle khoi reservation, approve va reversal. */
@Component
@RequiredArgsConstructor
public class GISerialHandler extends AbstractSerialLifecycleHandler {

    private final GISerialDraftService draftService;
    private final GISerialApprovalService approvalService;

    @Override
    public SerialOperation operation() {
        return SerialOperation.GI;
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
