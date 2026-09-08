package com.xdp.inv.serial.application;

import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.SerialOperationHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SerialOperationDispatcherTest {

    private final SerialOperationRegistry registry = mock(
            SerialOperationRegistry.class
    );
    private final SerialOperationHandler handler = mock(
            SerialOperationHandler.class
    );
    private final SerialOperationDispatcher dispatcher =
            new SerialOperationDispatcher(registry);

    private SerialCommand command;

    @BeforeEach
    void setUp() {
        command = new SerialCommand(
                RequestContext.of(137L, "tester"),
                InvHeaderDTO.builder().id(677134909626880L).build(),
                SerialOperation.RECEIPT,
                SerialAction.APPROVE
        );
    }

    @Test
    void dieuPhoiDungHandlerVaAction() {
        when(registry.get(SerialOperation.RECEIPT)).thenReturn(handler);
        when(handler.supportedActions()).thenReturn(Set.of(SerialAction.APPROVE));

        dispatcher.dispatch(command);

        verify(handler).handle(command);
    }

    @Test
    void handlerKhongHoTroActionPhaiBaoLoi() {
        when(registry.get(SerialOperation.RECEIPT)).thenReturn(handler);
        when(handler.supportedActions()).thenReturn(Set.of(SerialAction.CREATE_DRAFT));

        assertCode(
                ValidationCode.serial_validate_handler_action_unsupported,
                () -> dispatcher.dispatch(command)
        );
    }

    @Test
    void commandTrongPhaiBaoLoi() {
        assertCode(
                ValidationCode.serial_validate_command_required,
                () -> dispatcher.dispatch(null)
        );
    }

    @Test
    void contextTrongPhaiBaoLoi() {
        assertCode(
                ValidationCode.serial_validate_context_required,
                () -> dispatcher.dispatch(new SerialCommand(
                        null,
                        command.header(),
                        command.operation(),
                        command.action()
                ))
        );
    }

    @Test
    void headerTrongPhaiBaoLoi() {
        assertCode(
                ValidationCode.serial_validate_header_required,
                () -> dispatcher.dispatch(new SerialCommand(
                        command.context(),
                        null,
                        command.operation(),
                        command.action()
                ))
        );
    }

    @Test
    void nghiepVuTrongPhaiBaoLoi() {
        assertCode(
                ValidationCode.serial_validate_operation_required,
                () -> dispatcher.dispatch(new SerialCommand(
                        command.context(),
                        command.header(),
                        null,
                        command.action()
                ))
        );
    }

    @Test
    void actionTrongPhaiBaoLoi() {
        assertCode(
                ValidationCode.serial_validate_action_required,
                () -> dispatcher.dispatch(new SerialCommand(
                        command.context(),
                        command.header(),
                        command.operation(),
                        null
                ))
        );
    }

    private void assertCode(ValidationCode code, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(code.getCode(), exception.getCode());
    }
}
