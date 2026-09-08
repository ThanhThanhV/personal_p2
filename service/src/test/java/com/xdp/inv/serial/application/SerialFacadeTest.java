package com.xdp.inv.serial.application;

import com.xdp.inv.serial.receipt.ReceiptSerialImportService;
import com.xdp.inv.serial.receipt.ReceiptSerialReversalService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SerialFacadeTest {

    @Test
    void facadeGiuBienTransactionVaChuyenCommandChoDispatcher() throws Exception {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialFacade facade = new SerialFacade(
                dispatcher,
                mock(ReceiptSerialImportService.class),
                mock(ReceiptSerialReversalService.class));
        SerialCommand command = mock(SerialCommand.class);

        facade.execute(command);

        verify(dispatcher).dispatch(command);
        Method method = SerialFacade.class.getMethod("execute", SerialCommand.class);
        assertThat(method.getAnnotation(Transactional.class)).isNotNull();
    }

    @Test
    void cacDauVaoNhapKhoDeuGiuBienTransaction() throws Exception {
        assertTransactional("createReceiptDraft", com.xdp.lib.dto.RequestContext.class, Long.class);
        assertTransactional("updateReceiptDraft", com.xdp.lib.dto.RequestContext.class, Long.class);
        assertTransactional("cancelReceiptDraft", com.xdp.lib.dto.RequestContext.class, Long.class);
        assertTransactional("approveReceipt", com.xdp.lib.dto.RequestContext.class, Long.class);
        assertTransactional("reverseReceiptDocuments", com.xdp.lib.dto.RequestContext.class, List.class);
        assertTransactional("importReceipt", com.xdp.lib.dto.RequestContext.class,
                com.xdp.inv.handler.import_data.dto.ImportSerials.class);
    }

    private void assertTransactional(String methodName, Class<?>... parameterTypes)
            throws NoSuchMethodException {
        Method method = SerialFacade.class.getMethod(methodName, parameterTypes);
        assertThat(method.getAnnotation(Transactional.class)).isNotNull();
    }
}
