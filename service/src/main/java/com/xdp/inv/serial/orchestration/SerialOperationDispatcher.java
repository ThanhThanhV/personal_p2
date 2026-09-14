package com.xdp.inv.serial.orchestration;

import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.handler.SerialOperationHandler;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Bo dieu phoi mot lenh serial den dung handler theo operation.
 *
 * <p>Dispatcher kiem tra command va action truoc khi goi handler. Nho vay moi
 * handler chi tap trung vao nghiep vu, khong lap lai validation dau vao.</p>
 */
@Component
@RequiredArgsConstructor
public class SerialOperationDispatcher {

    private final SerialOperationRegistry registry;

    public void dispatch(SerialCommand command) {
        validate(command);

        SerialOperationHandler handler = registry.get(command.operation());
        Set<SerialAction> supportedActions = handler.supportedActions();
        if (supportedActions == null || !supportedActions.contains(command.action())) {
            throw new BusinessException(
                    ValidationCode.serial_validate_handler_action_unsupported,
                    command.operation(),
                    command.action()
            );
        }
        handler.handle(command);
    }

    private void validate(SerialCommand command) {
        if (command == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_command_required
            );
        }
        if (command.context() == null
                || command.context().getCompanyId() == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_context_required
            );
        }
        if (command.header() == null || command.header().getId() == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_header_required
            );
        }
        if (command.operation() == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_operation_required
            );
        }
        if (command.action() == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_action_required
            );
        }
    }
}
