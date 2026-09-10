package com.xdp.inv.serial.orchestration;

import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.cancel_document.GISerialCancelDocumentHandler;
import com.xdp.inv.serial.handler.cancel_document.GRSerialCancelDocumentHandler;
import com.xdp.inv.serial.handler.import_data.SerialImportHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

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
    private final GRSerialCancelDocumentHandler grCancelDocumentHandler;
    private final GISerialCancelDocumentHandler giCancelDocumentHandler;

    /** Tao du lieu DRAFT cua serial sau khi chung tu moi da duoc luu. */
    @Transactional
    public void create(RequestContext context, InvHeader header) {
        dispatch(context, header, SerialAction.CREATE);
    }

    /** Tao serial cho header DTO tu luong dong bo lien service. */
    @Transactional
    public void create(RequestContext context, InvHeaderDTO header) {
        dispatch(context, header, SerialAction.CREATE);
        importInboundSerialsWhenProvided(context, header);
    }

    /** Can chinh du lieu DRAFT theo transaction va quantity moi nhat cua chung tu. */
    @Transactional
    public void update(RequestContext context, InvHeader header) {
        dispatch(context, header, SerialAction.UPDATE);
    }

    /** Cap nhat draft va thay snapshot supplier neu caller gui danh sach serial. */
    @Transactional
    public void update(RequestContext context, InvHeaderDTO header) {
        dispatch(context, header, SerialAction.UPDATE);
        importInboundSerialsWhenProvided(context, header);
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
            case GR -> grCancelDocumentHandler.reverse(context, cancelHeaders);
            case GI -> giCancelDocumentHandler.reverse(context, cancelHeaders);
            default -> throw new BusinessException(
                    ValidationCode.serial_validate_cancel_invalid_transaction_type,
                    transaction);
        }
    }

    @Transactional
    public ImportResult importData(RequestContext context, ImportSerials request) {
        return serialImportHandler.importData(context, request);
    }

    private void importInboundSerialsWhenProvided(RequestContext context, InvHeaderDTO header) {
        if (header == null || header.getSerials() == null || header.getSerials().isEmpty()) {
            return;
        }
        resolveTransactionReferences(header);
        ImportSerials request = new ImportSerials();
        request.setHeaderId(header.getId());
        request.setSerials(header.getSerials());
        serialImportHandler.importData(context, request);
    }

    /** Doi checkId UI sang transaction id da luu va kiem tra lot neu caller truyen. */
    private void resolveTransactionReferences(InvHeaderDTO header) {
        if (header.getTransactions() == null || header.getTransactions().isEmpty()) {
            return;
        }
        Map<Long, com.xdp.scm_inv.sdk.dto.InvTransactionDTO> byCheckId = header.getTransactions()
                .stream().filter(Objects::nonNull)
                .filter(transaction -> transaction.getCheckId() != null)
                .collect(Collectors.toMap(
                        com.xdp.scm_inv.sdk.dto.InvTransactionDTO::getCheckId,
                        Function.identity(), (first, ignored) -> first));
        for (com.xdp.scm_inv.sdk.dto.SerialDTO serial : header.getSerials()) {
            if (serial.getTransactionCheckId() == null) {
                continue;
            }
            com.xdp.scm_inv.sdk.dto.InvTransactionDTO transaction = byCheckId
                    .get(serial.getTransactionCheckId());
            if (transaction == null || transaction.getId() == null
                    || (serial.getLotCode() != null
                    && !serial.getLotCode().equalsIgnoreCase(transaction.getLotCode()))) {
                throw new BusinessException(
                        ValidationCode.serial_validate_import_not_found_transaction,
                        serial.getTransactionCheckId());
            }
            serial.setTransactionCheckId(transaction.getId());
        }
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
