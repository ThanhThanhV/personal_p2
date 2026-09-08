package com.xdp.inv.serial.application;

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
        SerialOperationHandler receiptHandler = handler(SerialOperation.RECEIPT);
        SerialOperationRegistry registry = new SerialOperationRegistry(
                List.of(receiptHandler)
        );

        assertThat(registry.get(SerialOperation.RECEIPT)).isSameAs(receiptHandler);
    }

    @Test
    void trungHandlerCungNghiepVuPhaiBaoLoi() {
        SerialOperationHandler first = handler(SerialOperation.RECEIPT);
        SerialOperationHandler second = handler(SerialOperation.RECEIPT);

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
                () -> registry.get(SerialOperation.ISSUE)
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
