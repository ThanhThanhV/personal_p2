package com.xdp.inv.serial.support;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialSourceType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Quan ly snapshot cau hinh serial tren inv_transaction.
 *
 * <p>Class nay chi doc Item theo tap va ghi snapshot bang mot JDBC batch. UI
 * khong duoc quyen ghi serialPolicy. Phieu nhap bam cau hinh moi nhat; phieu da
 * gui duyet bam snapshot trong DB.</p>
 */
@Component
@RequiredArgsConstructor
public class SerialPolicySnapshotSupport {

    private final SerialTransactionSupport transactionSupport;
    private final InvTransactionRepo transactionRepository;
    private final SerialTransactionRepo serialTransactionRepository;
    private final InvTransactionCustomRepo transactionCustomRepository;
    private final EntityManager entityManager;

    /** Kiem tra bat/tat serial hoac doi nguon system/supplier so voi lan luu truoc. */
    public boolean hasCurrentPolicyChanged(RequestContext context, Long headerId) {
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        Map<Long, Item> itemById = transactionSupport.loadItems(
                context.getCompanyId(), transactions);
        for (InvTransaction transaction : transactions) {
            Item item = transactionSupport.requireItem(transaction, itemById);
            SerialPolicySnapshot current = SerialPolicySnapshot.fromItem(item, false);
            SerialPolicySnapshot stored = SerialPolicySnapshot.fromTransaction(transaction)
                    .orElse(null);
            if (stored == null
                    || stored.version() != SerialPolicySnapshot.CURRENT_VERSION
                    || !stored.sameConfiguration(current)) {
                return true;
            }
        }
        return false;
    }

    /** Luu cau hinh Item moi nhat; frozen=true tai diem gui duyet. */
    public void captureCurrent(RequestContext context, Long headerId, boolean frozen) {
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        if (transactions.isEmpty()) {
            return;
        }
        Map<Long, Item> itemById = transactionSupport.loadItems(
                context.getCompanyId(), transactions);
        for (InvTransaction transaction : transactions) {
            Item item = transactionSupport.requireItem(transaction, itemById);
            // Tach entity truoc khi JDBC tang version de JPA khong flush lai
            // snapshot bang version cu tai thoi diem commit.
            entityManager.detach(transaction);
            SerialPolicySnapshot.fromItem(item, frozen).writeTo(transaction);
        }
        persist(context, transactions);
    }

    /**
     * DOCUMENT-CANCEL sao chep snapshot cua transaction nguon qua refId.
     * Du lieu legacy khong co snapshot duoc suy ra tu history ACTIVE, khong doc
     * cau hinh Item hien tai vi Item co the da bi bat/tat sau khi phieu nguon duyet.
     */
    public void captureFromSource(RequestContext context, Long cancelHeaderId) {
        List<InvTransaction> cancelTransactions = transactionSupport.loadTransactions(
                context.getCompanyId(), cancelHeaderId);
        if (cancelTransactions.isEmpty()) {
            return;
        }
        Set<Long> sourceIds = cancelTransactions.stream()
                .map(InvTransaction::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, InvTransaction> sourceById = sourceIds.isEmpty() ? Map.of()
                : transactionRepository.findAllByCompanyIdAndIdIn(
                        context.getCompanyId(), sourceIds).stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        Set<Long> legacyIds = sourceById.values().stream()
                .filter(source -> SerialPolicySnapshot.fromTransaction(source).isEmpty())
                .map(InvTransaction::getId)
                .collect(Collectors.toSet());
        Set<Long> trackedLegacyIds = legacyIds.isEmpty() ? Set.of()
                : serialTransactionRepository.findByCompanyIdAndTransactionIdInAndState(
                        context.getCompanyId(), legacyIds, SerialState.ACTIVE.getValue()).stream()
                .map(SerialTransaction::getTransactionId)
                .collect(Collectors.toCollection(HashSet::new));

        for (InvTransaction cancel : cancelTransactions) {
            InvTransaction source = sourceById.get(cancel.getRefId());
            if (source == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_cancel_not_found_transaction,
                        cancel.getRefId());
            }
            SerialPolicySnapshot snapshot = SerialPolicySnapshot.fromTransaction(source)
                    .map(value -> new SerialPolicySnapshot(
                            value.version(), value.required(), value.sourceType(), true))
                    .orElseGet(() -> new SerialPolicySnapshot(
                            SerialPolicySnapshot.CURRENT_VERSION,
                            trackedLegacyIds.contains(source.getId()),
                            SerialSourceType.SYSTEM.getValue(),
                            true));
            entityManager.detach(cancel);
            snapshot.writeTo(cancel);
        }
        persist(context, cancelTransactions);
    }

    private void persist(RequestContext context, List<InvTransaction> transactions) {
        int affected = transactionCustomRepository.updateSerialPolicySnapshots(
                context, transactions);
        if (affected != transactions.size()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_policy_snapshot_update_failed,
                    affected, transactions.size());
        }
    }
}
