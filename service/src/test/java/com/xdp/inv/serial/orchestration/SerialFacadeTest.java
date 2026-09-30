package com.xdp.inv.serial.orchestration;

import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.serial.handler.cancel_document.GISerialCancelDocumentHandler;
import com.xdp.inv.serial.handler.cancel_document.GRSerialCancelDocumentHandler;
import com.xdp.inv.serial.handler.import_data.SerialImportHandler;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.serial.handler.transformation.SerialTransformationHandler;
import com.xdp.inv.serial.support.SerialPolicySnapshotSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.BusinessType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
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
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

class SerialFacadeTest {

    @Test
    void vongDoiChungTuDinhTuyenNhapXuatDieuChinhVaDieuChuyen() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialFacade facade = facade(dispatcher, mock(GRSerialCancelDocumentHandler.class),
                mock(GISerialCancelDocumentHandler.class));
        RequestContext context = RequestContext.of(137L, "test");

        facade.create(context, entity(1L, BusinessType.GR.getValue(), null));
        facade.update(context, entity(2L, BusinessType.GI.getValue(), null));
        facade.cancel(context, entity(3L, BusinessType.TRANSFER.getValue(), null));
        facade.approve(context, dto(4L, BusinessType.TRANSFER.getValue(), null));
        facade.create(context, auditEntity(5L, TransactionType.ADJ_IN.getValue()));
        facade.update(context, auditEntity(6L, TransactionType.ADJ_OUT.getValue()));

        ArgumentCaptor<SerialCommand> captor = ArgumentCaptor.forClass(SerialCommand.class);
        verify(dispatcher, org.mockito.Mockito.times(6)).dispatch(captor.capture());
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
                                SerialOperation.TRANSFER, SerialAction.APPROVE),
                        org.assertj.core.groups.Tuple.tuple(
                                SerialOperation.ADJ_IN, SerialAction.CREATE),
                        org.assertj.core.groups.Tuple.tuple(
                                SerialOperation.ADJ_OUT, SerialAction.UPDATE));
        assertThat(captor.getAllValues())
                .extracting(command -> command.header().getTransaction())
                .containsExactly("GR", "GI", "TRANSFER", "TRANSFER", "ADJ-IN", "ADJ-OUT");
        assertThat(captor.getAllValues().subList(4, 6))
                .extracting(command -> command.header().getType())
                .containsOnly("AUDIT");
    }

    @Test
    void loaiChungTuChuaQuanLySerialThiKhongDispatch() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialFacade facade = facade(dispatcher, mock(GRSerialCancelDocumentHandler.class),
                mock(GISerialCancelDocumentHandler.class));

        facade.create(RequestContext.of(137L, "test"), entity(1L, "ADJ", null));

        verify(dispatcher, never()).dispatch(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void giRetDuocDinhTuyenRiengDuTransactionLaGi() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialFacade facade = facade(dispatcher, mock(GRSerialCancelDocumentHandler.class),
                mock(GISerialCancelDocumentHandler.class));
        RequestContext context = RequestContext.of(137L, "test");

        facade.create(context, dto(
                10L, BusinessType.GI.getValue(), TransactionType.GI_RET.getValue()));

        ArgumentCaptor<SerialCommand> captor = ArgumentCaptor.forClass(SerialCommand.class);
        verify(dispatcher).dispatch(captor.capture());
        assertThat(captor.getValue().operation()).isEqualTo(SerialOperation.GI_RET);
        assertThat(captor.getValue().header().getTransaction()).isEqualTo("GI");
        assertThat(captor.getValue().header().getTransType()).isEqualTo("GI-RET");
    }

    @Test
    void adjOutGiuDanhSachSerialTrongCommandVaKhongGoiImportNhapKho() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialImportHandler importHandler = mock(SerialImportHandler.class);
        SerialFacade facade = new SerialFacade(
                dispatcher, importHandler, mock(GRSerialCancelDocumentHandler.class),
                mock(GISerialCancelDocumentHandler.class),
                mock(SerialTransformationHandler.class),
                mock(SerialPolicySnapshotSupport.class));
        SerialDTO serial = SerialDTO.builder().serialCode("SN-001")
                .transactionCheckId(-1L).lotCode("LOT-A").build();
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .id(200L).checkId(-1L).lotCode("LOT-KHAC").build();
        InvHeaderDTO header = InvHeaderDTO.builder().id(100L).type("AUDIT")
                .transaction("ADJ-OUT").transactions(List.of(transaction))
                .serials(List.of(serial)).build();

        facade.create(RequestContext.of(137L, "test"), header);

        ArgumentCaptor<SerialCommand> captor = ArgumentCaptor.forClass(SerialCommand.class);
        verify(dispatcher).dispatch(captor.capture());
        assertThat(captor.getValue().header().getSerials()).containsExactly(serial);
        assertThat(serial.getTransactionCheckId()).isEqualTo(200L);
        verify(importHandler, never()).importData(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void importSerialLoiPhaiNhatExceptionDeRollbackToanBoImportChungTu() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialImportHandler importHandler = mock(SerialImportHandler.class);
        SerialPolicySnapshotSupport policy = mock(SerialPolicySnapshotSupport.class);
        SerialFacade facade = new SerialFacade(
                dispatcher, importHandler, mock(GRSerialCancelDocumentHandler.class),
                mock(GISerialCancelDocumentHandler.class),
                mock(SerialTransformationHandler.class), policy);
        ImportErrors errors = new ImportErrors();
        errors.addRow(1L, "supplierSerialCode",
                com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode
                        .serial_validate_import_not_enough_quantity,
                1, "PHONE-01", 2, 1);
        when(importHandler.importData(any(), any()))
                .thenReturn(ImportResult.errors(0, errors));

        InvHeaderDTO header = dto(10L, BusinessType.GR.getValue(), "GR-PO");
        header.setSerials(List.of(SerialDTO.builder()
                .itemCode("PHONE-01")
                .supplierSerialCode("SUP-001")
                .build()));

        assertThrows(BusinessException.class, () -> facade.create(
                RequestContext.of(137L, "test"), header));
        verify(importHandler).importData(any(), any());
    }

    @Test
    void importSerialLoiTraImportResultChoFeKhongNemException() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialImportHandler importHandler = mock(SerialImportHandler.class);
        SerialFacade facade = new SerialFacade(
                dispatcher, importHandler, mock(GRSerialCancelDocumentHandler.class),
                mock(GISerialCancelDocumentHandler.class),
                mock(SerialTransformationHandler.class),
                mock(SerialPolicySnapshotSupport.class));
        ImportErrors errors = new ImportErrors();
        errors.addRow(7L, "supplierSerialCode",
                com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode
                        .serial_validate_import_not_enough_quantity,
                1, "ITEM-01", 2, 0);
        when(importHandler.importData(any(), any()))
                .thenReturn(ImportResult.errors(0, errors));

        InvHeaderDTO header = dto(10L, BusinessType.GR.getValue(), "GR-PO");
        header.setSerials(List.of(SerialDTO.builder()
                .itemCode("ITEM-01")
                .supplierSerialCode("SUP-001")
                .build()));

        ImportResult result = facade.createForImport(
                RequestContext.of(137L, "test"), header);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getErrors()).isSameAs(errors);
        verify(importHandler).importData(any(), any());
    }

    @Test
    void cacDauVaoCongKhaiDeuGiuBienTransaction() throws Exception {
        assertTransactional("create", RequestContext.class, InvHeader.class);
        assertTransactional("create", RequestContext.class, InvHeaderDTO.class);
        assertTransactional("createForImport", RequestContext.class, InvHeaderDTO.class);
        assertTransactional("update", RequestContext.class, InvHeader.class);
        assertTransactional("cancel", RequestContext.class, InvHeader.class);
        assertTransactional("approve", RequestContext.class, InvHeaderDTO.class);
        assertTransactional("prepareForSubmission", RequestContext.class, InvHeader.class);
        assertTransactional("prepareForSubmission", RequestContext.class, InvHeaderDTO.class);
        assertTransactional("reverseDocuments", RequestContext.class, List.class);
        assertTransactional("importData", RequestContext.class,
                com.xdp.inv.handler.import_data.dto.ImportSerials.class);
        assertTransactional("replace", RequestContext.class,
                com.xdp.inv.dto.request.SerialReplacementRequest.class);
        assertTransactional("split", RequestContext.class,
                com.xdp.inv.dto.request.SerialSplitRequest.class);
        assertTransactional("merge", RequestContext.class,
                com.xdp.inv.dto.request.SerialMergeRequest.class);
    }

    @Test
    void huyChungTuNhapXuatChuyenNguyenDanhSachSangDungDichVuBatch() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        GRSerialCancelDocumentHandler grCancelDocumentHandler =
                mock(GRSerialCancelDocumentHandler.class);
        GISerialCancelDocumentHandler giCancelDocumentHandler =
                mock(GISerialCancelDocumentHandler.class);
        SerialFacade facade = facade(
                dispatcher, grCancelDocumentHandler, giCancelDocumentHandler);
        RequestContext context = RequestContext.of(137L, "test");
        List<InvHeaderDTO> grHeaders = List.of(
                dto(1L, BusinessType.GR.getValue(), "GR-PO"),
                dto(2L, BusinessType.GR.getValue(), "GR-PO"));
        List<InvHeaderDTO> giHeaders = List.of(
                dto(3L, BusinessType.GI.getValue(), "GI-RET"),
                dto(4L, BusinessType.GI.getValue(), "GI-RET"));

        facade.reverseDocuments(context, grHeaders);
        facade.reverseDocuments(context, giHeaders);

        verify(grCancelDocumentHandler).reverse(context, grHeaders);
        verify(giCancelDocumentHandler).reverse(context, giHeaders);
    }

    @Test
    void huyChungTuKhongHoTroDieuChuyen() {
        SerialFacade facade = facade(mock(SerialOperationDispatcher.class),
                mock(GRSerialCancelDocumentHandler.class),
                mock(GISerialCancelDocumentHandler.class));

        assertThrows(BusinessException.class, () -> facade.reverseDocuments(
                RequestContext.of(137L, "test"),
                List.of(dto(1L, BusinessType.TRANSFER.getValue(), "TRANSFER"))));
    }

    @Test
    void huyChungTuKhongHoTroDieuChinhTangGiam() {
        SerialFacade facade = facade(mock(SerialOperationDispatcher.class),
                mock(GRSerialCancelDocumentHandler.class),
                mock(GISerialCancelDocumentHandler.class));
        RequestContext context = RequestContext.of(137L, "test");

        assertThrows(BusinessException.class, () -> facade.reverseDocuments(
                context, List.of(dto(1L, TransactionType.ADJ_IN.getValue(), "ADJ-IN"))));
        assertThrows(BusinessException.class, () -> facade.reverseDocuments(
                context, List.of(dto(2L, TransactionType.ADJ_OUT.getValue(), "ADJ-OUT"))));
    }

    @Test
    void updateDoiCauHinhThiGiaiDraftCuVaTaoLai() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialPolicySnapshotSupport policy = mock(SerialPolicySnapshotSupport.class);
        SerialFacade facade = new SerialFacade(
                dispatcher, mock(SerialImportHandler.class),
                mock(GRSerialCancelDocumentHandler.class),
                mock(GISerialCancelDocumentHandler.class),
                mock(SerialTransformationHandler.class), policy);
        RequestContext context = RequestContext.of(137L, "test");
        when(policy.hasCurrentPolicyChanged(context, 10L)).thenReturn(true, false);

        facade.update(context, entity(10L, BusinessType.GR.getValue(), null));

        ArgumentCaptor<SerialCommand> captor = ArgumentCaptor.forClass(SerialCommand.class);
        verify(dispatcher, org.mockito.Mockito.times(2)).dispatch(captor.capture());
        assertThat(captor.getAllValues()).extracting(SerialCommand::action)
                .containsExactly(SerialAction.CANCEL, SerialAction.CREATE);
        verify(policy).captureCurrent(context, 10L, false);
    }

    @Test
    void guiDuyetKhongDoiCauHinhThiGiuNguyenReservationVaChiDongBang() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialPolicySnapshotSupport policy = mock(SerialPolicySnapshotSupport.class);
        SerialFacade facade = new SerialFacade(
                dispatcher, mock(SerialImportHandler.class),
                mock(GRSerialCancelDocumentHandler.class),
                mock(GISerialCancelDocumentHandler.class),
                mock(SerialTransformationHandler.class), policy);
        RequestContext context = RequestContext.of(137L, "test");
        when(policy.hasCurrentPolicyChanged(context, 10L)).thenReturn(false);

        facade.prepareForSubmission(
                context, entity(10L, BusinessType.GI.getValue(), null));

        verify(dispatcher, never()).dispatch(org.mockito.ArgumentMatchers.any());
        verify(policy).captureCurrent(context, 10L, true);
    }

    @Test
    void guiDuyetHuyChungTuLaySnapshotTuPhieuNguon() {
        SerialOperationDispatcher dispatcher = mock(SerialOperationDispatcher.class);
        SerialPolicySnapshotSupport policy = mock(SerialPolicySnapshotSupport.class);
        SerialFacade facade = new SerialFacade(
                dispatcher, mock(SerialImportHandler.class),
                mock(GRSerialCancelDocumentHandler.class),
                mock(GISerialCancelDocumentHandler.class),
                mock(SerialTransformationHandler.class), policy);
        RequestContext context = RequestContext.of(137L, "test");
        InvHeader header = entity(10L, BusinessType.GR.getValue(), null);
        header.setRefType(com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefType
                .DOCUMENT_CANCEL.getValue());

        facade.prepareForSubmission(context, header);

        verify(policy).captureFromSource(context, 10L);
        verify(dispatcher, never()).dispatch(org.mockito.ArgumentMatchers.any());
    }

    private SerialFacade facade(
            SerialOperationDispatcher dispatcher,
            GRSerialCancelDocumentHandler grCancelDocumentHandler,
            GISerialCancelDocumentHandler giCancelDocumentHandler
    ) {
        return new SerialFacade(dispatcher, mock(SerialImportHandler.class),
                grCancelDocumentHandler, giCancelDocumentHandler,
                mock(SerialTransformationHandler.class),
                mock(SerialPolicySnapshotSupport.class));
    }

    private void assertTransactional(String methodName, Class<?>... parameterTypes)
            throws NoSuchMethodException {
        Method method = SerialFacade.class.getMethod(methodName, parameterTypes);
        assertThat(method.getAnnotation(Transactional.class)).isNotNull();
    }

    private InvHeader entity(Long id, String transaction, String transType) {
        return InvHeader.builder().id(id).transaction(transaction).transType(transType).build();
    }

    private InvHeader auditEntity(Long id, String transaction) {
        return InvHeader.builder().id(id).transaction(transaction).type("AUDIT").build();
    }

    private InvHeaderDTO dto(Long id, String transaction, String transType) {
        return InvHeaderDTO.builder().id(id).transaction(transaction).transType(transType).build();
    }
}
