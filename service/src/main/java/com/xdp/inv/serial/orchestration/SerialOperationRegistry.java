package com.xdp.inv.serial.orchestration;

import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.SerialOperationHandler;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Registry cua Strategy/Handler serial.
 *
 * <p>Spring dua toan bo handler vao constructor. Moi operation chi duoc dang ky
 * mot handler; trung operation lam ung dung dung ngay luc khoi tao de tranh chay
 * nham nghiep vu.</p>
 */
@Component
public class SerialOperationRegistry {

    private final Map<SerialOperation, SerialOperationHandler> handlers;

    public SerialOperationRegistry(List<SerialOperationHandler> handlerList) {
        EnumMap<SerialOperation, SerialOperationHandler> registeredHandlers =
                new EnumMap<>(SerialOperation.class);

        for (SerialOperationHandler handler : handlerList) {
            SerialOperation operation = handler.operation();
            if (operation == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_operation_required
                );
            }
            if (registeredHandlers.putIfAbsent(operation, handler) != null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_handler_duplicate,
                        operation
                );
            }
        }

        this.handlers = Map.copyOf(registeredHandlers);
    }

    public SerialOperationHandler get(SerialOperation operation) {
        SerialOperationHandler handler = handlers.get(operation);
        if (handler == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_handler_not_found,
                    operation
            );
        }
        return handler;
    }
}
