package com.xdp.inv.serial.handler;

import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.lib.dto.RequestContext;

import java.util.Set;

/**
 * Template Method cho bon action on dinh cua vong doi serial.
 *
 * <p>Class nay chi dieu huong action; code GR, GI va TRANSFER nam o service rieng.
 * Vi vay sua quy tac xuat kho khong anh huong nhap kho hoac dieu chuyen.</p>
 */
public abstract class AbstractSerialLifecycleHandler implements SerialOperationHandler {

    private static final Set<SerialAction> SUPPORTED_ACTIONS = Set.of(
            SerialAction.CREATE,
            SerialAction.UPDATE,
            SerialAction.CANCEL,
            SerialAction.APPROVE);

    @Override
    public Set<SerialAction> supportedActions() {
        return SUPPORTED_ACTIONS;
    }

    @Override
    public final void handle(SerialCommand command) {
        RequestContext context = command.context();
        Long headerId = command.header().getId();
        switch (command.action()) {
            case CREATE -> create(context, headerId);
            case UPDATE -> update(context, headerId);
            case CANCEL -> cancel(context, headerId);
            case APPROVE -> approve(context, headerId);
        }
    }

    protected abstract void create(RequestContext context, Long headerId);

    protected abstract void update(RequestContext context, Long headerId);

    protected abstract void cancel(RequestContext context, Long headerId);

    protected abstract void approve(RequestContext context, Long headerId);
}
