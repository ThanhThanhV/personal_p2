package com.xdp.inv.serial.orchestration;

import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.service.import_data.SerialImportService;
import com.xdp.inv.serial.service.gi.GISerialReversalService;
import com.xdp.inv.serial.service.gr.GRSerialReversalService;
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
 * <p>Caller chi can biet header va transaction type. Facade giu bien transaction,
 * chuyen lenh sang dispatcher va khong chua quy tac rieng cua GR, GI hay TRANSFER.
 * Cach tach nay la Facade ket hop Strategy/Handler: them nghiep vu moi bang handler
 * moi, khong them chuoi if/else vao InvHeaderService.</p>
 */
@Service
@RequiredArgsConstructor
public class SerialFacade {

    private final SerialOperationDispatcher dispatcher;
    private final SerialImportService serialImportService;
    private final GRSerialReversalService grReversalService;
    private final GISerialReversalService giReversalService;

    /** Tao du lieu DRAFT cua serial sau khi chung tu moi da duoc luu. */
    @Transactional
    public void create(RequestContext context, Long headerId, String transactionType) {
        dispatch(context, headerId, transactionType, SerialAction.CREATE);
    }

    /** Can chinh du lieu DRAFT theo transaction va quantity moi nhat cua chung tu. */
    @Transactional
    public void update(RequestContext context, Long headerId, String transactionType) {
        dispatch(context, headerId, transactionType, SerialAction.UPDATE);
    }

    /** Huy du lieu DRAFT; khong dung de dao chung tu da duyet. */
    @Transactional
    public void cancel(RequestContext context, Long headerId, String transactionType) {
        dispatch(context, headerId, transactionType, SerialAction.CANCEL);
    }

    /** Ghi bien dong serial trong cung transaction voi nghiep vu kho. */
    @Transactional
    public void approve(RequestContext context, Long headerId, String transactionType) {
        dispatch(context, headerId, transactionType, SerialAction.APPROVE);
    }

    /** Dao serial cua DOCUMENT-CANCEL theo batch; hien chi ho tro GR va GI. */
    @Transactional
    public void reverseDocuments(
            RequestContext context,
            List<InvHeaderDTO> cancelHeaders,
            String transactionType
    ) {
        SerialOperation operation = SerialOperation.fromTransactionType(transactionType)
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.serial_validate_cancel_invalid_transaction_type,
                        transactionType));
        switch (operation) {
            case GR -> grReversalService.reverse(context, cancelHeaders);
            case GI -> giReversalService.reverse(context, cancelHeaders);
            default -> throw new BusinessException(
                    ValidationCode.serial_validate_cancel_invalid_transaction_type,
                    transactionType);
        }
    }

    @Transactional
    public ImportResult importData(RequestContext context, ImportSerials request) {
        return serialImportService.importData(context, request);
    }

    private void dispatch(
            RequestContext context,
            Long headerId,
            String transactionType,
            SerialAction action
    ) {
        // Loai chung tu chua co handler serial duoc bo qua de giu tuong thich luong cu.
        SerialOperation.fromTransactionType(transactionType)
                .ifPresent(operation -> dispatcher.dispatch(
                        command(context, headerId, transactionType, operation, action)));
    }

    private SerialCommand command(
            RequestContext context,
            Long headerId,
            String transactionType,
            SerialOperation operation,
            SerialAction action
    ) {
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(headerId);
        header.setTransaction(transactionType);
        return new SerialCommand(context, header, operation, action);
    }
}
