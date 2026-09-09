package com.xdp.inv.serial.handler;

import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;

import java.util.Set;

public interface SerialOperationHandler {

    SerialOperation operation();

    Set<SerialAction> supportedActions();

    void handle(SerialCommand command);
}
