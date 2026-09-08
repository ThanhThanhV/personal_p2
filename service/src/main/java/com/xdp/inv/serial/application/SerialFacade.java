package com.xdp.inv.serial.application;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SerialFacade {

    private final SerialOperationDispatcher dispatcher;

    @Transactional
    public void execute(SerialCommand command) {
        dispatcher.dispatch(command);
    }
}
