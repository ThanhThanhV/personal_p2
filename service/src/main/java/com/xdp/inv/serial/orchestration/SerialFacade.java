package com.xdp.inv.serial.orchestration;

import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.cancel_document.GISerialDocumentCancelHandler;
import com.xdp.inv.serial.handler.cancel_document.GRSerialDocumentCancelHandler;
import com.xdp.inv.serial.handler.import_data.SerialImportHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Dau vao duy nhat cho cac lenh lam thay doi serial.
 *
 * <p>Caller truyen nguyen entity hoac DTO cua header. Facade doc transaction va
 * transType tu cung mot object, chuyen lenh sang dispatcher va khong chua quy tac
 * rieng cua GR, GI hay TRANSFER.
 * Cach tach nay la Facade ket hop Strategy/Handler: them nghiep vu moi bang handler
 * moi, khong them chuoi if/else vao InvHeaderService.</p>
 */
@Service
@RequiredArgsConstructor
public class SerialFacade {

    private final SerialOperationDispatcher dispatcher;
    private final SerialImportHandler serialImportHandler;
    private final GRSerialDocumentCancelHandler grDocumentCancelHandler;
    private final GISerialDocumentCancelHandler giDocumentCancelHandler;

    /** Tao du lieu DRAFT cua serial sau khi chung tu moi da duoc luu. */
    @Transactional
    public void create(RequestContext context, InvHeader header) {
        dispatch(context, header, SerialAction.CREATE);
    }

    /** Tao serial cho header DTO tu luong dong bo lien service. */
    @Transactional
    public void create(RequestContext context, InvHeaderDTO header) {
        dispatch(context, header, SerialAction.CREATE);
    }

    /** Can chinh du lieu DRAFT theo transaction va quantity moi nhat cua chung tu. */
    @Transactional
    public void update(RequestContext context, InvHeader header) {
        dispatch(context, header, SerialAction.UPDATE);
    }

    /** Huy du lieu DRAFT; khong dung de dao chung tu da duyet. */
    @Transactional
    public void cancel(RequestContext context, InvHeader header) {
        dispatch(context, header, SerialAction.CANCEL);
    }

    /** Ghi bien dong serial trong cung transaction voi nghiep vu kho. */
    @Transactional
    public void approve(RequestContext context, InvHeaderDTO header) {
        dispatch(context, header, SerialAction.APPROVE);
    }

    /** Dao serial cua DOCUMENT-CANCEL theo batch; hien chi ho tro GR va GI. */
    @Transactional
    public void reverseDocuments(
            RequestContext context,
            List<InvHeaderDTO> cancelHeaders
    ) {
        if (cancelHeaders == null || cancelHeaders.isEmpty()
                || cancelHeaders.getFirst() == null) {
            throw new BusinessException(ValidationCode.serial_validate_header_required);
        }
        String transaction = cancelHeaders.getFirst().getTransaction();
        boolean sameTransaction = cancelHeaders.stream()
                .allMatch(header -> header != null
                        && transaction != null
                        && transaction.equalsIgnoreCase(header.getTransaction()));
        if (!sameTransaction) {
            throw new BusinessException(
                    ValidationCode.serial_validate_cancel_invalid_transaction_type,
                    transaction);
        }
        SerialOperation operation = SerialOperation.fromTransaction(transaction)
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.serial_validate_cancel_invalid_transaction_type,
                        transaction));
        switch (operation) {
            case GR -> grDocumentCancelHandler.reverse(context, cancelHeaders);
            case GI -> giDocumentCancelHandler.reverse(context, cancelHeaders);
            default -> throw new BusinessException(
                    ValidationCode.serial_validate_cancel_invalid_transaction_type,
                    transaction);
        }
    }

    @Transactional
    public ImportResult importData(RequestContext context, ImportSerials request) {
        return serialImportHandler.importData(context, request);
    }

    private void dispatch(
            RequestContext context,
            InvHeader header,
            SerialAction action
    ) {
        if (header == null) {
            dispatcher.dispatch(command(context, null, null, null, null, action));
            return;
        }
        dispatch(
                context,
                header.getId(),
                header.getTransaction(),
                header.getTransType(),
                action);
    }

    private void dispatch(
            RequestContext context,
            InvHeaderDTO header,
            SerialAction action
    ) {
        if (header == null) {
            dispatcher.dispatch(command(context, null, null, null, null, action));
            return;
        }
        dispatch(
                context,
                header.getId(),
                header.getTransaction(),
                header.getTransType(),
                action);
    }

    private void dispatch(
            RequestContext context,
            Long headerId,
            String transaction,
            String transType,
            SerialAction action
    ) {
        // Loai chung tu chua co handler serial duoc bo qua de giu tuong thich luong cu.
        SerialOperation.fromDocumentTypes(transaction, transType)
                .ifPresent(operation -> dispatcher.dispatch(
                        command(context, headerId, transaction, transType, operation, action)));
    }

    private SerialCommand command(
            RequestContext context,
            Long headerId,
            String transaction,
            String transType,
            SerialOperation operation,
            SerialAction action
    ) {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(headerId);
        header.setTransaction(transaction);
        header.setTransType(transType);
        return new SerialCommand(context, header, operation, action);
    }
}
