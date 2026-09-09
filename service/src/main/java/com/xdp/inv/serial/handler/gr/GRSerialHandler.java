package com.xdp.inv.serial.handler.gr;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.AbstractSerialLifecycleHandler;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.inv.service.support.SequenceService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Handler quan ly tron ven vong doi serial cua transaction GR.
 *
 * <p>Cac vong lap chi lap ke hoach trong bo nho. Master, history va inventory
 * duoc ghi hoac xoa theo tap de khong goi DB tung serial.</p>
 */
@Component
@RequiredArgsConstructor
public class GRSerialHandler extends AbstractSerialLifecycleHandler {

    private static final String SERIAL_PREFIX = "serial_";

    private final SerialTransactionSupport transactionSupport;
    private final InvTransactionRepo transactionRepository;
    private final SerialRepo serialRepository;
    private final InvTransactionSerialRepo transactionSerialRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;
    private final SerialReservationSupport reservationSupport;
    private final SequenceService sequenceService;
    private final EntityManager entityManager;

    @Override
    public SerialOperation operation() {
        return SerialOperation.GR;
    }

    @Override
    protected void create(RequestContext context, Long headerId) {
        // Vi du GR quantity=2: tao 2 master DRAFT va 2 history DRAFT.
        // Slot supplier chua can co ma that; ma duoc gan boi import truoc approve.
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        persistNewSlots(context, transactions);
    }

    @Override
    protected void update(RequestContext context, Long headerId) {
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        Set<Long> currentIds = transactions.stream()
                .map(InvTransaction::getId)
                .collect(Collectors.toSet());
        Set<Long> previousIds = new HashSet<>(transactionSerialRepository
                .findByCompanyIdAndHeaderId(context.getCompanyId(), headerId));

        // Vi du quantity doi 2 -> 3 thi chi tao them 1 slot; 3 -> 1 thi xoa 2 slot cuoi.
        // Doi item phai xoa slot item cu va tao lai, khong tai su dung sai master.
        Set<Long> addedIds = new HashSet<>(currentIds);
        addedIds.removeAll(previousIds);
        Set<Long> deletedIds = new HashSet<>(previousIds);
        deletedIds.removeAll(currentIds);
        Set<Long> retainedIds = new HashSet<>(currentIds);
        retainedIds.retainAll(previousIds);

        if (!deletedIds.isEmpty()) {
            deleteByTransactionIds(context, deletedIds);
        }
        Map<Long, InvTransaction> transactionById = transactions.stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        List<InvTransaction> slotsToCreate = addedIds.stream()
                .map(transactionById::get)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(ArrayList::new));
        reconcileRetainedTransactions(context, retainedIds, slotsToCreate);
        persistNewSlots(context, slotsToCreate);
    }

    @Override
    protected void cancel(RequestContext context, Long headerId) {
        // Vi du GR DRAFT co SN001/SN002: cancel xoa ca 2 history va 2 master.
        // Day khong phai DOCUMENT-CANCEL, vi vay khong tao history dao.
        List<InvTransactionSerial> drafts = reservationSupport.loadDrafts(
                context.getCompanyId(), headerId);
        if (drafts.isEmpty()) {
            return;
        }
        reservationSupport.release(context, headerId);
        Set<Long> serialIds = drafts.stream()
                .map(InvTransactionSerial::getSerialId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (!serialIds.isEmpty()) {
            serialRepository.deleteByCompanyIdAndIdIn(context.getCompanyId(), serialIds);
        }
    }

    @Override
    protected void approve(RequestContext context, Long headerId) {
        // Serial system: cap ma tu sequence. Serial supplier: bat buoc da import ma.
        // Approve quantity=2 se activate 2 master, 2 history va tao 2 inventory.
        // Doc toan bo snapshot truoc batch dau tien de loi bat ky dong nao cung rollback.
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        if (transactions.isEmpty()) {
            return;
        }
        Map<Long, Item> itemById = transactionSupport.loadItems(
                context.getCompanyId(), transactions);
        Set<Long> transactionIds = transactions.stream()
                .map(InvTransaction::getId)
                .collect(Collectors.toSet());
        Map<Long, List<Serial>> serialsByTransaction = serialRepository
                .findByCompanyIdAndSourceTransactionIdInAndState(
                        context.getCompanyId(), transactionIds, SerialState.DRAFT.getValue())
                .stream()
                .collect(Collectors.groupingBy(Serial::getSourceTransactionId));
        Map<Long, List<InvTransactionSerial>> historiesByTransaction = transactionSerialRepository
                .findByCompanyIdAndTransactionIdInAndState(
                        context.getCompanyId(), transactionIds, SerialState.DRAFT.getValue())
                .stream()
                .collect(Collectors.groupingBy(InvTransactionSerial::getTransactionId));
        serialsByTransaction.values().stream().flatMap(Collection::stream)
                .forEach(entityManager::detach);
        historiesByTransaction.values().stream().flatMap(Collection::stream)
                .forEach(entityManager::detach);

        // Cap mot dai ma cho ca phieu, khong goi sequence tung serial.
        int generatedQuantity = transactions.stream()
                .filter(transaction -> {
                    Item item = transactionSupport.requireItem(transaction, itemById);
                    return Boolean.TRUE.equals(item.getSerialRequired())
                            && Boolean.TRUE.equals(item.getSystemSerial());
                })
                .mapToInt(transaction -> serialsByTransaction
                        .getOrDefault(transaction.getId(), List.of()).size())
                .sum();
        Iterator<String> generatedCodes = sequenceService.nextSerialCodes(
                context.getCompanyId(), SERIAL_PREFIX, generatedQuantity).iterator();

        List<Serial> serialsToActivate = new ArrayList<>();
        List<InvTransactionSerial> historiesToActivate = new ArrayList<>();
        List<SerialInventory> inventoriesToCreate = new ArrayList<>();
        for (InvTransaction transaction : transactions) {
            Item item = transactionSupport.requireItem(transaction, itemById);
            if (!Boolean.TRUE.equals(item.getSerialRequired())) {
                continue;
            }
            List<Serial> draftSerials = serialsByTransaction
                    .getOrDefault(transaction.getId(), List.of());
            List<InvTransactionSerial> draftHistories = historiesByTransaction
                    .getOrDefault(transaction.getId(), List.of());
            int required = transactionSupport.requireQuantity(transaction.getQuantity());
            if (draftSerials.size() != required) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_found_transaction,
                        transaction.getId());
            }
            if (draftHistories.size() != required) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_found_transaction_history,
                        transaction.getId());
            }
            for (Serial serial : draftSerials) {
                if (Boolean.TRUE.equals(item.getSystemSerial())) {
                    serial.setSerialCode(generatedCodes.next());
                } else if (serial.getSerialCode() == null || serial.getSerialCode().isBlank()) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_receipt_supplier_code_required,
                            item.getCode());
                }
                serial.setState(SerialState.ACTIVE.getValue());
                serialsToActivate.add(serial);
                inventoriesToCreate.add(SerialInventory.of(context, transaction, serial));
            }
            for (InvTransactionSerial history : draftHistories) {
                history.setSiteId(transaction.getSiteId());
                history.setWarehouseId(transaction.getWarehouseId());
                history.setLocationId(transaction.getLocationId());
                history.setLotId(transaction.getLotId());
                history.setState(SerialState.ACTIVE.getValue());
                historiesToActivate.add(history);
            }
        }

        activateSerials(context, headerId, serialsToActivate);
        int activatedHistories = serialInventoryCustomRepository.activateTransactionSerials(
                context, historiesToActivate);
        if (activatedHistories != historiesToActivate.size()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_not_found_transaction_history,
                    headerId);
        }
        serialInventoryCustomRepository.insertInventories(context, inventoriesToCreate);
    }

    private void reconcileRetainedTransactions(
            RequestContext context,
            Set<Long> retainedIds,
            List<InvTransaction> slotsToCreate
    ) {
        if (retainedIds.isEmpty()) {
            return;
        }
        List<InvTransaction> retained = transactionRepository
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), retainedIds);
        Map<Long, List<InvTransactionSerial>> historiesByTransaction = transactionSerialRepository
                .findByCompanyIdAndTransactionIdIn(context.getCompanyId(), retainedIds).stream()
                .collect(Collectors.groupingBy(InvTransactionSerial::getTransactionId));
        Map<Long, Long> countByTransaction = serialRepository
                .countGroupByTransactionId(context.getCompanyId(), retainedIds).stream()
                .collect(Collectors.toMap(row -> (Long) row[0], row -> (Long) row[1]));

        // Doi item thi tao lai; doi quantity thi chi them/xoa phan chenh lech.
        Set<Long> recreateIds = new HashSet<>();
        Set<Long> historyIdsToDelete = new HashSet<>();
        Set<Long> serialIdsToDelete = new HashSet<>();
        for (InvTransaction transaction : retained) {
            List<InvTransactionSerial> histories = historiesByTransaction
                    .getOrDefault(transaction.getId(), Collections.emptyList());
            if (!histories.isEmpty()
                    && !Objects.equals(histories.getFirst().getItemId(), transaction.getItemId())) {
                recreateIds.add(transaction.getId());
                slotsToCreate.add(transaction);
                continue;
            }
            int required = transactionSupport.requireQuantity(transaction.getQuantity());
            long actual = countByTransaction.getOrDefault(transaction.getId(), 0L);
            if (required > actual) {
                InvTransaction additional = new InvTransaction();
                BeanUtils.copyProperties(transaction, additional);
                additional.setQuantity(BigDecimal.valueOf(required - actual));
                slotsToCreate.add(additional);
            } else if (required < actual) {
                histories.stream()
                        .sorted(Comparator.comparing(InvTransactionSerial::getId).reversed())
                        .limit(actual - required)
                        .forEach(history -> {
                            historyIdsToDelete.add(history.getId());
                            if (history.getSerialId() != null) {
                                serialIdsToDelete.add(history.getSerialId());
                            }
                        });
            }
        }
        if (!recreateIds.isEmpty()) {
            deleteByTransactionIds(context, recreateIds);
        }
        if (!historyIdsToDelete.isEmpty()) {
            transactionSerialRepository.deleteByCompanyIdAndIdIn(
                    context.getCompanyId(), historyIdsToDelete);
        }
        if (!serialIdsToDelete.isEmpty()) {
            serialRepository.deleteByCompanyIdAndIdIn(context.getCompanyId(), serialIdsToDelete);
        }
    }

    private void deleteByTransactionIds(RequestContext context, Set<Long> transactionIds) {
        serialRepository.deleteByCompanyIdAndTransactionIdIn(context.getCompanyId(), transactionIds);
        transactionSerialRepository.deleteByCompanyIdAndTransactionIdIn(
                context.getCompanyId(), transactionIds);
    }

    private void persistNewSlots(RequestContext context, List<InvTransaction> transactions) {
        if (transactions.isEmpty()) {
            return;
        }
        Map<Long, Item> itemById = transactionSupport.loadItems(
                context.getCompanyId(), transactions);
        List<Serial> serials = new ArrayList<>();
        List<InvTransactionSerial> histories = new ArrayList<>();
        // Vong lap chi tao entity trong bo nho; hai lenh cuoi moi ghi DB theo batch.
        for (InvTransaction transaction : transactions) {
            Item item = transactionSupport.requireItem(transaction, itemById);
            if (!Boolean.TRUE.equals(item.getSerialRequired())) {
                continue;
            }
            int quantity = transactionSupport.requireQuantity(transaction.getQuantity());
            for (int index = 0; index < quantity; index++) {
                // Tao vi tri serial nhap kho, ma that duoc gan khi import hoac phe duyet.
                Serial serial = Serial.of(
                        context, transaction, item, null, null, SerialState.DRAFT.getValue());
                serials.add(serial);
                histories.add(InvTransactionSerial.of(
                        transaction, serial, SerialState.DRAFT.getValue()));
            }
        }
        serialInventoryCustomRepository.insertSerials(context, serials);
        reservationSupport.reserve(context, histories);
    }

    private void activateSerials(
            RequestContext context,
            Long headerId,
            List<Serial> serials
    ) {
        try {
            // So dong cap nhat phai khop snapshot de phat hien import/approve dong thoi.
            int activated = serialInventoryCustomRepository.activateSerials(context, serials);
            if (activated != serials.size()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_receipt_concurrent_changed,
                        headerId);
            }
        } catch (DataIntegrityViolationException exception) {
            String serialCode = serials.isEmpty() ? "" : serials.getFirst().getSerialCode();
            throw new BusinessException(
                    ValidationCode.serial_validate_exists_code,
                    serialCode);
        }
    }
}
