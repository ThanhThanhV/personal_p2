package com.xdp.inv.serial.orchestration;

import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.SerialOperationHandler;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SerialOperationRegistryTest {

    @Test
    void traDungHandlerTheoNghiepVu() {
        SerialOperationHandler grHandler = handler(SerialOperation.GR);
        SerialOperationRegistry registry = new SerialOperationRegistry(
                List.of(grHandler)
        );

        assertThat(registry.get(SerialOperation.GR)).isSameAs(grHandler);
    }

    @Test
    void trungHandlerCungNghiepVuPhaiBaoLoi() {
        SerialOperationHandler first = handler(SerialOperation.GR);
        SerialOperationHandler second = handler(SerialOperation.GR);

        assertCode(
                ValidationCode.serial_validate_handler_duplicate,
                () -> new SerialOperationRegistry(List.of(first, second))
        );
    }

    @Test
    void khongCoHandlerPhaiBaoLoi() {
        SerialOperationRegistry registry = new SerialOperationRegistry(List.of());

        assertCode(
                ValidationCode.serial_validate_handler_not_found,
                () -> registry.get(SerialOperation.GI)
        );
    }

    @Test
    void handlerKhongKhaiBaoNghiepVuPhaiBaoLoi() {
        assertCode(
                ValidationCode.serial_validate_operation_required,
                () -> new SerialOperationRegistry(List.of(handler(null)))
        );
    }

    private SerialOperationHandler handler(SerialOperation operation) {
        SerialOperationHandler handler = mock(SerialOperationHandler.class);
        when(handler.operation()).thenReturn(operation);
        return handler;
    }

    private void assertCode(ValidationCode code, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(code.getCode(), exception.getCode());
    }
}
