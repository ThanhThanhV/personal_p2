package com.xdp.inv.serial.orchestration;

import com.xdp.inv.dto.request.SerialMergeRequest;
import com.xdp.inv.dto.request.SerialReplacementRequest;
import com.xdp.inv.dto.request.SerialSplitRequest;
import com.xdp.inv.dto.response.SerialTransformationResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.dto.ImportResult;
import com.xdp.inv.handler.import_data.dto.ImportSerials;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.cancel_document.GISerialCancelDocumentHandler;
import com.xdp.inv.serial.handler.cancel_document.GRSerialCancelDocumentHandler;
import com.xdp.inv.serial.handler.import_data.SerialImportHandler;
import com.xdp.inv.serial.handler.transformation.SerialTransformationHandler;
import com.xdp.inv.serial.support.SerialPolicySnapshotSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Dau vao duy nhat cho cac lenh lam thay doi serial.
 *
 * <p>Caller truyen nguyen entity hoac DTO cua header. Facade doc transaction va
 * transType tu cung mot object, chuyen lenh sang dispatcher va khong chua quy tac
 * rieng cua GR, GI hay TRANSFER. DTO dau vao duoc giu nguyen; entity chi duoc tao
 * snapshot gom id, transaction, transType va type de khong lam mat type AUDIT.
 * Cach tach nay la Facade ket hop Strategy/Handler: them nghiep vu moi bang handler
 * moi, khong them chuoi if/else vao InvHeaderService.</p>
 */
@Service
@RequiredArgsConstructor
public class SerialFacade {

    private static final int POLICY_STABILIZATION_ATTEMPTS = 3;

    private final SerialOperationDispatcher dispatcher;
    private final SerialImportHandler serialImportHandler;
    private final GRSerialCancelDocumentHandler grCancelDocumentHandler;
    private final GISerialCancelDocumentHandler giCancelDocumentHandler;
    private final SerialTransformationHandler transformationHandler;
    private final SerialPolicySnapshotSupport policySnapshotSupport;

    /** Tao du lieu DRAFT cua serial sau khi chung tu moi da duoc luu. */
    @Transactional
    public void create(RequestContext context, InvHeader header) {
        InvHeaderDTO snapshot = snapshot(header);
        if (isCancelDocument(snapshot)) {
            policySnapshotSupport.captureFromSource(context, snapshot.getId());
            return;
        }
        dispatch(context, header, SerialAction.CREATE);
        stabilizeCurrentPolicy(context, snapshot, false);
    }

    /** Tao serial cho header DTO tu luong dong bo lien service. */
    @Transactional
    public void create(RequestContext context, InvHeaderDTO header) {
        if (isCancelDocument(header)) {
            policySnapshotSupport.captureFromSource(context, header.getId());
            return;
        }
        resolveTransactionReferencesWhenProvided(header);
        dispatch(context, header, SerialAction.CREATE);
        importInboundSerialsWhenProvided(context, header);
        stabilizeCurrentPolicy(context, header, false);
    }

    /**
     * Tao serial trong luong import chung.
     *
     * <p>Luong import can tra loi theo ImportResult de FE hien thi theo dong,
     * vi vay khong nem BusinessException khi serial khong hop le. API tao/sua
     * thong thuong van dung create(...) va giu contract nem loi hien tai.</p>
     */
    @Transactional
    public ImportResult createForImport(RequestContext context, InvHeaderDTO header) {
        if (header == null || isCancelDocument(header)) {
            return ImportResult.success(0);
        }
        resolveTransactionReferencesWhenProvided(header);
        dispatch(context, header, SerialAction.CREATE);
        ImportResult serialImportResult = importInboundSerials(context, header);
        if (serialImportResult != null && !serialImportResult.isSuccess()) {
            return serialImportResult;
        }
        stabilizeCurrentPolicy(context, header, true);
        return ImportResult.success(1);
    }

    /** Can chinh du lieu DRAFT theo transaction va quantity moi nhat cua chung tu. */
    @Transactional
    public void update(RequestContext context, InvHeader header) {
        InvHeaderDTO snapshot = snapshot(header);
        if (isCancelDocument(snapshot)) {
            policySnapshotSupport.captureFromSource(context, snapshot.getId());
            return;
        }
        reconcile(context, snapshot);
        stabilizeCurrentPolicy(context, snapshot, false);
    }

    /** Cap nhat draft va thay snapshot supplier neu caller gui danh sach serial. */
    @Transactional
    public void update(RequestContext context, InvHeaderDTO header) {
        if (isCancelDocument(header)) {
            policySnapshotSupport.captureFromSource(context, header.getId());
            return;
        }
        resolveTransactionReferencesWhenProvided(header);
        reconcile(context, header);
        importInboundSerialsWhenProvided(context, header);
        stabilizeCurrentPolicy(context, header, false);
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

    /**
     * Dong bo cau hinh Item lan cuoi truoc workflow va dong bang snapshot.
     * Approval sau do chi doc inv_transaction.data, khong bam Item hien tai.
     */
    @Transactional
    public void prepareForSubmission(RequestContext context, InvHeader header) {
        prepareForSubmission(context, snapshot(header));
    }

    /**
     * Dong bang snapshot cho luong dong bo tu service ngoai khong tao entity
     * InvHeader tai caller. Dung truoc approve tu dong de co cung bat bien voi
     * luong start-request tren Web/Mobile.
     */
    @Transactional
    public void prepareForSubmission(RequestContext context, InvHeaderDTO header) {
        if (header == null || SerialOperation.fromDocumentTypes(
                header.getTransaction(), header.getTransType()).isEmpty()) {
            return;
        }
        if (isCancelDocument(header)) {
            policySnapshotSupport.captureFromSource(context, header.getId());
            return;
        }
        if (policySnapshotSupport.hasCurrentPolicyChanged(context, header.getId())) {
            dispatch(context, header, SerialAction.CANCEL);
            dispatch(context, header, SerialAction.CREATE);
        }
        stabilizeCurrentPolicy(context, header, true);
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

    /** Doi serial/thiet bi 1-1 va bao toan vi tri ton trong cung transaction. */
    @Transactional
    public SerialTransformationResponse replace(
            RequestContext context,
            SerialReplacementRequest request
    ) {
        return transformationHandler.replace(context, request);
    }

    /** Ghi quan he tach sau khi cac chung tu kho nguon/dich da duoc duyet. */
    @Transactional
    public SerialTransformationResponse split(
            RequestContext context,
            SerialSplitRequest request
    ) {
        return transformationHandler.split(context, request);
    }

    /** Ghi quan he gop sau khi cac chung tu kho nguon/dich da duoc duyet. */
    @Transactional
    public SerialTransformationResponse merge(
            RequestContext context,
            SerialMergeRequest request
    ) {
        return transformationHandler.merge(context, request);
    }

    private void importInboundSerialsWhenProvided(RequestContext context, InvHeaderDTO header) {
        ImportResult result = importInboundSerials(context, header);
        throwIfImportFailed(result, header == null ? null : header.getId());
    }

    private ImportResult importInboundSerials(RequestContext context, InvHeaderDTO header) {
        if (header == null || header.getSerials() == null || header.getSerials().isEmpty()) {
            return ImportResult.success(0);
        }
        SerialOperation operation = SerialOperation.fromDocumentTypes(
                header.getTransaction(), header.getTransType()).orElse(null);
        if (operation != SerialOperation.GR && operation != SerialOperation.ADJ_IN) {
            // GI/ADJ-OUT/TRANSFER doc danh sach trong handler de giu dung serial vat ly.
            return ImportResult.success(0);
        }
        ImportSerials request = new ImportSerials();
        request.setHeaderId(header.getId());
        request.setSerials(header.getSerials());
        return serialImportHandler.importData(context, request);
    }

    /**
     * Import chung phai rollback cung Header/Transaction/Lot neu serial loi.
     * Khong duoc coi ImportResult loi dong nhu ket qua thanh cong roi de den
     * buoc approve moi phat hien thieu serial.
     */
    private void throwIfImportFailed(ImportResult result, Long headerId) {
        if (result != null && result.isSuccess()) {
            return;
        }
        String message = firstImportErrorMessage(result == null ? null : result.getErrors());
        if (message == null || message.isBlank()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_import_not_found_draft,
                    headerId);
        }
        throw new BusinessException(message);
    }

    private String firstImportErrorMessage(ImportErrors errors) {
        if (errors == null) {
            return null;
        }
        return java.util.stream.Stream.of(
                        errors.getHeaders().values(),
                        errors.getTransactions().values(),
                        errors.getRows().values())
                .flatMap(Collection::stream)
                .flatMap(Collection::stream)
                .map(InfoMessageDTO::getMessage)
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private void resolveTransactionReferencesWhenProvided(InvHeaderDTO header) {
        if (header == null || header.getSerials() == null || header.getSerials().isEmpty()) {
            return;
        }
        resolveTransactionReferences(header);
    }

    /** Doi checkId UI sang transaction id da luu va kiem tra lot neu caller truyen. */
    private void resolveTransactionReferences(InvHeaderDTO header) {
        if (header.getTransactions() == null || header.getTransactions().isEmpty()) {
            return;
        }
        Map<Long, InvTransactionDTO> byCheckId = new java.util.LinkedHashMap<>();
        for (InvTransactionDTO transaction : header.getTransactions()) {
            if (transaction == null) {
                continue;
            }
            if (transaction.getCheckId() != null) {
                byCheckId.putIfAbsent(transaction.getCheckId(), transaction);
            }
            if (transaction.getId() != null) {
                byCheckId.putIfAbsent(transaction.getId(), transaction);
            }
        }
        SerialOperation operation = SerialOperation.fromDocumentTypes(
                header.getTransaction(), header.getTransType()).orElse(null);
        boolean inbound = operation == SerialOperation.GR || operation == SerialOperation.ADJ_IN;
        for (SerialDTO serial : header.getSerials()) {
            if (serial.getTransactionCheckId() == null) {
                continue;
            }
            InvTransactionDTO transaction = byCheckId
                    .get(serial.getTransactionCheckId());
            if (transaction == null || transaction.getId() == null
                    || (inbound && serial.getLotCode() != null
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
            dispatcher.dispatch(command(context, null, null, action));
            return;
        }
        dispatch(context, snapshot(header), action);
    }

    private void dispatch(
            RequestContext context,
            InvHeaderDTO header,
            SerialAction action
    ) {
        if (header == null) {
            dispatcher.dispatch(command(context, null, null, action));
            return;
        }
        String transaction = header.getTransaction();
        String transType = header.getTransType();
        // Loai chung tu chua co handler serial duoc bo qua de giu tuong thich luong cu.
        SerialOperation.fromDocumentTypes(transaction, transType)
                .ifPresent(operation -> dispatcher.dispatch(
                        command(context, header, operation, action)));
    }

    private SerialCommand command(
            RequestContext context,
            InvHeaderDTO header,
            SerialOperation operation,
            SerialAction action
    ) {
        return new SerialCommand(context, header, operation, action);
    }

    private void reconcile(RequestContext context, InvHeaderDTO header) {
        if (header == null || SerialOperation.fromDocumentTypes(
                header.getTransaction(), header.getTransType()).isEmpty()) {
            return;
        }
        if (isCancelDocument(header)) {
            policySnapshotSupport.captureFromSource(context, header.getId());
            return;
        }
        if (policySnapshotSupport.hasCurrentPolicyChanged(context, header.getId())) {
            // Doi bat/tat hoac system/supplier phai giai sach draft cu roi tao lai.
            dispatch(context, header, SerialAction.CANCEL);
            dispatch(context, header, SerialAction.CREATE);
            return;
        }
        dispatch(context, header, SerialAction.UPDATE);
    }

    private void stabilizeCurrentPolicy(
            RequestContext context,
            InvHeaderDTO header,
            boolean frozen
    ) {
        if (header == null || isCancelDocument(header)
                || SerialOperation.fromDocumentTypes(
                header.getTransaction(), header.getTransType()).isEmpty()) {
            return;
        }
        for (int attempt = 0; attempt < POLICY_STABILIZATION_ATTEMPTS; attempt++) {
            policySnapshotSupport.captureCurrent(context, header.getId(), frozen);
            if (!policySnapshotSupport.hasCurrentPolicyChanged(context, header.getId())) {
                return;
            }
            // Item doi cau hinh giua luc handler lap ke hoach va luc ghi snapshot.
            // Giai draft cu va tao lai de snapshot luon khop du lieu serial.
            dispatch(context, header, SerialAction.CANCEL);
            dispatch(context, header, SerialAction.CREATE);
            importInboundSerialsWhenProvided(context, header);
        }
        throw new BusinessException(
                ValidationCode.serial_validate_policy_concurrent_changed,
                header.getId());
    }

    private boolean isCancelDocument(InvHeaderDTO header) {
        return header != null && ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()
                .equals(header.getRefType());
    }

    private InvHeaderDTO snapshot(InvHeader header) {
        if (header == null) {
            return null;
        }
        InvHeaderDTO snapshot = new InvHeaderDTO();
        snapshot.setId(header.getId());
        snapshot.setTransaction(header.getTransaction());
        snapshot.setTransType(header.getTransType());
        snapshot.setType(header.getType());
        snapshot.setRefType(header.getRefType());
        snapshot.setRefCode(header.getRefCode());
        return snapshot;
    }
}
