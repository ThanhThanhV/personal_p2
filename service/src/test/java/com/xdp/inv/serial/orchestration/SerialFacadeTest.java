package com.xdp.inv.serial.orchestration;

import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.service.import_data.SerialImportService;
import com.xdp.inv.serial.service.gi.GISerialReversalService;
import com.xdp.inv.serial.service.gr.GRSerialReversalService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.BusinessType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class SerialFacadeTest {

    @Test
    void vongDoiChungTuDinhTuyenNhapXuatDieuChuyen() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialFacade facade = facade(dispatcher, mock(GRSerialReversalService.class),
                mock(GISerialReversalService.class));
        RequestContext context = RequestContext.of(137L, "test");

        facade.create(context, 1L, BusinessType.GR.getValue());
        facade.update(context, 2L, BusinessType.GI.getValue());
        facade.cancel(context, 3L, BusinessType.TRANSFER.getValue());
        facade.approve(context, 4L, BusinessType.TRANSFER.getValue());

        ArgumentCaptor<SerialCommand> captor = ArgumentCaptor.forClass(SerialCommand.class);
        verify(dispatcher, org.mockito.Mockito.times(4)).dispatch(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(SerialCommand::operation, SerialCommand::action)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                SerialOperation.GR, SerialAction.CREATE),
                        org.assertj.core.groups.Tuple.tuple(
                                SerialOperation.GI, SerialAction.UPDATE),
                        org.assertj.core.groups.Tuple.tuple(
                                SerialOperation.TRANSFER, SerialAction.CANCEL),
                        org.assertj.core.groups.Tuple.tuple(
                                SerialOperation.TRANSFER, SerialAction.APPROVE));
        assertThat(captor.getAllValues())
                .extracting(command -> command.header().getTransaction())
                .containsExactly("GR", "GI", "TRANSFER", "TRANSFER");
    }

    @Test
    void loaiChungTuChuaQuanLySerialThiKhongDispatch() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialFacade facade = facade(dispatcher, mock(GRSerialReversalService.class),
                mock(GISerialReversalService.class));

        facade.create(RequestContext.of(137L, "test"), 1L, "ADJ");

        verify(dispatcher, never()).dispatch(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void cacDauVaoCongKhaiDeuGiuBienTransaction() throws Exception {
        assertTransactional("create", RequestContext.class, Long.class, String.class);
        assertTransactional("update", RequestContext.class, Long.class, String.class);
        assertTransactional("cancel", RequestContext.class, Long.class, String.class);
        assertTransactional("approve", RequestContext.class, Long.class, String.class);
        assertTransactional("reverseDocuments", RequestContext.class, List.class, String.class);
        assertTransactional("importData", RequestContext.class,
                com.xdp.inv.handler.import_data.dto.ImportSerials.class);
    }

    @Test
    void huyChungTuNhapXuatChuyenNguyenDanhSachSangDungDichVuBatch() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        GRSerialReversalService grReversalService =
                mock(GRSerialReversalService.class);
        GISerialReversalService giReversalService =
                mock(GISerialReversalService.class);
        SerialFacade facade = facade(
                dispatcher, grReversalService, giReversalService);
        RequestContext context = RequestContext.of(137L, "test");
        List<InvHeaderDTO> headers = List.of(new InvHeaderDTO(), new InvHeaderDTO());

        facade.reverseDocuments(context, headers, BusinessType.GR.getValue());
        facade.reverseDocuments(context, headers, BusinessType.GI.getValue());

        verify(grReversalService).reverse(context, headers);
        verify(giReversalService).reverse(context, headers);
    }

    @Test
    void huyChungTuKhongHoTroDieuChuyen() {
        SerialFacade facade = facade(mock(SerialOperationDispatcher.class),
                mock(GRSerialReversalService.class),
                mock(GISerialReversalService.class));

        assertThrows(BusinessException.class, () -> facade.reverseDocuments(
                RequestContext.of(137L, "test"), List.of(),
                BusinessType.TRANSFER.getValue()));
    }

    private SerialFacade facade(
            SerialOperationDispatcher dispatcher,
            GRSerialReversalService grReversalService,
            GISerialReversalService giReversalService
    ) {
        return new SerialFacade(dispatcher, mock(SerialImportService.class),
                grReversalService, giReversalService);
    }

    private void assertTransactional(String methodName, Class<?>... parameterTypes)
            throws NoSuchMethodException {
        Method method = SerialFacade.class.getMethod(methodName, parameterTypes);
        assertThat(method.getAnnotation(Transactional.class)).isNotNull();
    }
}
