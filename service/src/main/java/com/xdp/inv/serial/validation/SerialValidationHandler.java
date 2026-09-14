package com.xdp.inv.serial.validation;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.inv.serial.support.SerialItemPolicy;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Kiem tra read-only de doi chieu chung tu va ba bang serial.
 * Khong dung so ton hien tai de ket luan phieu da duyet bi sai vi serial co the
 * da tiep tuc duoc xuat hoac dieu chuyen boi chung tu phat sinh sau.
 */
@Component
@RequiredArgsConstructor
public class SerialValidationHandler {

    static final String DRAFT_HISTORY_MISMATCH =
            "serial.validate.snapshot.draft_history.mismatch";
    static final String ACTIVE_HISTORY_MISMATCH =
            "serial.validate.snapshot.active_history.mismatch";
    static final String MASTER_MISMATCH =
            "serial.validate.snapshot.master.mismatch";
    static final String UNEXPECTED_DRAFT_HISTORY =
            "serial.validate.snapshot.draft_history.unexpected";
    static final String UNEXPECTED_ACTIVE_HISTORY =
            "serial.validate.snapshot.active_history.unexpected";
    static final String STATUS_NOT_EVALUATED =
            "serial.validate.snapshot.status.not_evaluated";

    private final InvHeaderRepo headerRepository;
    private final SerialTransactionRepo serialTransactionRepository;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SerialRepo serialRepository;
    private final SerialTransactionSupport transactionSupport;

    /**
     * Tao snapshot doi soat cho mot header ma khong thay doi du lieu.
     *
     * <p>Vi du GR NEW quantity=2 can hai history DRAFT; GR APPROVED quantity=2
     * can hai history ACTIVE va hai master ACTIVE. Inventory hien tai khong duoc
     * dung de ket luan phieu APPROVED sai vi serial co the da di chuyen tiep.</p>
     */
    @Transactional(readOnly = true)
    public SerialValidationResult validate(RequestContext context, Long headerId) {
        if (headerId == null) {
            throw new BusinessException(ValidationCode.serial_validate_header_required);
        }
        InvHeader header = headerRepository
                .findByCompanyIdAndId(context.getCompanyId(), headerId)
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.serial_validate_snapshot_header_not_found,
                        headerId));
        SerialOperation operation = SerialOperation.fromDocumentTypes(
                        header.getTransaction(), header.getTransType())
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.serial_validate_snapshot_operation_unsupported,
                        header.getTransaction()));

        List<InvTransaction> transactions = transactionSupport
                .loadTransactions(context.getCompanyId(), headerId);
        Map<Long, Item> itemById = transactionSupport
                .loadItems(context.getCompanyId(), transactions);
        List<SerialTransaction> draftHistories = serialTransactionRepository
                .findByCompanyIdAndHeaderIdAndState(
                        context.getCompanyId(), headerId, SerialState.DRAFT.getValue());
        List<SerialTransaction> activeHistories = serialTransactionRepository
                .findByCompanyIdAndHeaderIdAndState(
                        context.getCompanyId(), headerId, SerialState.ACTIVE.getValue());
        Set<Long> trackedTransactionIds = new HashSet<>();
        draftHistories.stream().map(SerialTransaction::getTransactionId)
                .filter(java.util.Objects::nonNull).forEach(trackedTransactionIds::add);
        activeHistories.stream().map(SerialTransaction::getTransactionId)
                .filter(java.util.Objects::nonNull).forEach(trackedTransactionIds::add);
        int expectedQuantity = transactions.stream()
                .mapToInt(transaction -> expectedQuantity(
                        transaction, itemById, header.getStatus(), trackedTransactionIds))
                .sum();
        Set<Long> serialIds = collectSerialIds(draftHistories, activeHistories);
        long masterQuantity = serialIds.isEmpty()
                ? 0L
                : serialRepository.countByCompanyIdAndIdInAndState(
                        context.getCompanyId(), serialIds,
                        masterState(operation, header.getStatus()));
        int inventoryQuantity = serialIds.isEmpty()
                ? 0
                : serialInventoryRepository
                        .findByCompanyIdAndSerialIdIn(context.getCompanyId(), serialIds)
                        .size();

        List<SerialValidationIssue> issues = new ArrayList<>();
        validateLifecycleCounts(
                header.getStatus(), operation, expectedQuantity,
                draftHistories.size(), activeHistories.size(), masterQuantity, issues);
        return new SerialValidationResult(
                headerId,
                operation.name(),
                header.getStatus(),
                expectedQuantity,
                draftHistories.size(),
                activeHistories.size(),
                masterQuantity,
                inventoryQuantity,
                issues.isEmpty(),
                List.copyOf(issues));
    }

    private int expectedQuantity(
            InvTransaction transaction,
            Map<Long, Item> itemById,
            Integer headerStatus,
            Set<Long> trackedTransactionIds
    ) {
        Item item = transactionSupport.requireItem(transaction, itemById);
        boolean submitted = ApplicationConstants.STATUS_PENDING.equals(headerStatus)
                || ApplicationConstants.STATUS_APPROVED.equals(headerStatus);
        boolean required = submitted
                ? SerialItemPolicy.requiresSerialForExecution(
                transaction, trackedTransactionIds.contains(transaction.getId()))
                : SerialItemPolicy.requiresSerial(item);
        return required
                ? transactionSupport.requireQuantity(transaction.getQuantity())
                : 0;
    }

    private Set<Long> collectSerialIds(
            List<SerialTransaction> draftHistories,
            List<SerialTransaction> activeHistories
    ) {
        Set<Long> serialIds = new HashSet<>();
        draftHistories.stream()
                .map(SerialTransaction::getSerialId)
                .filter(java.util.Objects::nonNull)
                .forEach(serialIds::add);
        activeHistories.stream()
                .map(SerialTransaction::getSerialId)
                .filter(java.util.Objects::nonNull)
                .forEach(serialIds::add);
        return serialIds;
    }

    private String masterState(SerialOperation operation, Integer headerStatus) {
        return !isInbound(operation)
                || ApplicationConstants.STATUS_APPROVED.equals(headerStatus)
                ? SerialState.ACTIVE.getValue()
                : SerialState.DRAFT.getValue();
    }

    private void validateLifecycleCounts(
            Integer headerStatus,
            SerialOperation operation,
            int expected,
            int draftHistoryQuantity,
            int activeHistoryQuantity,
            long masterQuantity,
            List<SerialValidationIssue> issues
    ) {
        if (ApplicationConstants.STATUS_NEW.equals(headerStatus)
                || ApplicationConstants.STATUS_PENDING.equals(headerStatus)) {
            addMismatch(issues, DRAFT_HISTORY_MISMATCH, expected, draftHistoryQuantity);
            addMismatch(issues, UNEXPECTED_ACTIVE_HISTORY, 0, activeHistoryQuantity);
            if (isInbound(operation)) {
                addMismatch(issues, MASTER_MISMATCH, expected, masterQuantity);
            }
            return;
        }
        if (ApplicationConstants.STATUS_APPROVED.equals(headerStatus)) {
            addMismatch(issues, ACTIVE_HISTORY_MISMATCH, expected, activeHistoryQuantity);
            addMismatch(issues, UNEXPECTED_DRAFT_HISTORY, 0, draftHistoryQuantity);
            // Nghiep vu tang ton so huu master moi; giam ton/transfer tham chieu master cu.
            if (isInbound(operation)) {
                addMismatch(issues, MASTER_MISMATCH, expected, masterQuantity);
            }
            return;
        }
        issues.add(new SerialValidationIssue(
                STATUS_NOT_EVALUATED, 0, headerStatus != null ? headerStatus : -1));
    }

    private boolean isInbound(SerialOperation operation) {
        return SerialOperation.GR == operation || SerialOperation.ADJ_IN == operation;
    }

    private void addMismatch(
            List<SerialValidationIssue> issues,
            String messageKey,
            long expected,
            long actual
    ) {
        if (expected != actual) {
            issues.add(new SerialValidationIssue(messageKey, expected, actual));
        }
    }
}
