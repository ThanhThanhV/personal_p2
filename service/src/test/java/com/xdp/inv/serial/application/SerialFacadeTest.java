package com.xdp.inv.serial.application;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SerialFacadeTest {

    @Test
    void facadeGiuBienTransactionVaChuyenCommandChoDispatcher() throws Exception {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialFacade facade = new SerialFacade(dispatcher);
        SerialCommand command = mock(SerialCommand.class);

        facade.execute(command);

        verify(dispatcher).dispatch(command);
        Method method = SerialFacade.class.getMethod("execute", SerialCommand.class);
        assertThat(method.getAnnotation(Transactional.class)).isNotNull();
    }
}
