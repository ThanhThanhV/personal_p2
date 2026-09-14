package com.xdp.inv.serial.handler;

import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AbstractSerialLifecycleHandlerTest {

    @Test
    void handlerChuanChiDieuPhoiBonActionVongDoi() {
        TestHandler handler = new TestHandler();
        RequestContext context = RequestContext.of(137L, "test");
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(100L);

        handler.handle(command(context, header, SerialAction.CREATE));
        handler.handle(command(context, header, SerialAction.UPDATE));
        handler.handle(command(context, header, SerialAction.CANCEL));
        handler.handle(command(context, header, SerialAction.APPROVE));

        assertThat(handler.supportedActions()).containsExactlyInAnyOrder(
                SerialAction.CREATE,
                SerialAction.UPDATE,
                SerialAction.CANCEL,
                SerialAction.APPROVE);
        assertThat(handler.calls).isEqualTo(4);
    }

    private SerialCommand command(
            RequestContext context,
            InvHeaderDTO header,
            SerialAction action
    ) {
        return new SerialCommand(context, header, SerialOperation.TRANSFER, action);
    }

    private static class TestHandler extends AbstractSerialLifecycleHandler {

        private int calls;

        @Override
        public SerialOperation operation() {
            return SerialOperation.TRANSFER;
        }

        @Override
        protected void create(RequestContext context, Long headerId) {
            calls++;
        }

        @Override
        protected void update(RequestContext context, Long headerId) {
            calls++;
        }

        @Override
        protected void cancel(RequestContext context, Long headerId) {
            calls++;
        }

        @Override
        protected void approve(RequestContext context, Long headerId) {
            calls++;
        }
    }
}
