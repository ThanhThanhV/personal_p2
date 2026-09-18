package com.xdp.inv.serial.handler;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialCodeGenerationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.inv.serial.support.SerialItemPolicy;
import com.xdp.inv.serial.support.SupplierSerialSupport;
import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataIntegrityViolationException;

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
 * Base handler quan ly vong doi serial cho cac nghiep vu tang ton.
 *
 * <p>GR va ADJ-IN dung chung tao slot, can chinh va kich hoat serial. Cac vong lap chi lap ke hoach trong bo nho. Master, history va inventory
 * duoc ghi hoac xoa theo tap de khong goi DB tung serial.</p>
 */
@RequiredArgsConstructor
public abstract class BaseInboundSerialHandler extends AbstractSerialLifecycleHandler {

    private final SerialTransactionSupport transactionSupport;
    private final InvTransactionRepo transactionRepository;
    private final SerialRepo serialRepository;
    private final SerialTransactionRepo serialTransactionRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;
    private final SerialReservationSupport reservationSupport;
    private final SerialCodeGenerationSupport codeGenerationSupport;
    private final EntityManager entityManager;
    private final SupplierSerialSupport supplierSerialSupport;

    @Override
    public void create(RequestContext context, Long headerId) {
        create(context, headerId, true);
    }

    /**
     * Payload co danh sach supplier se duoc import handler gan dung snapshot.
     * Khong claim pool truoc roi release lai trong cung mot lan luu.
     */
    @Override
    protected void create(SerialCommand command) {
        create(command.context(), command.header().getId(), !hasExplicitSerials(command));
    }

    private void create(RequestContext context, Long headerId, boolean autoClaimSupplier) {
        // System tao ma ngay. Supplier chi auto-claim khi UI khong gui snapshot cu the.
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        persistNewSlots(context, transactions, autoClaimSupplier);
    }

    @Override
    public void update(RequestContext context, Long headerId) {
        update(context, headerId, true);
    }

    @Override
    protected void update(SerialCommand command) {
        update(command.context(), command.header().getId(), !hasExplicitSerials(command));
    }

    private void update(RequestContext context, Long headerId, boolean autoClaimSupplier) {
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        Set<Long> currentIds = transactions.stream()
                .map(InvTransaction::getId)
                .collect(Collectors.toSet());
        Set<Long> previousIds = new HashSet<>(serialTransactionRepository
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
        persistNewSlots(context, slotsToCreate, autoClaimSupplier);
    }

    @Override
    public void cancel(RequestContext context, Long headerId) {
        // Supplier duoc tra ve pool; system DRAFT moi bi xoa master.
        List<SerialTransaction> drafts = reservationSupport.loadDrafts(
                context.getCompanyId(), headerId);
        Set<Long> serialIds = drafts.stream()
                .map(SerialTransaction::getSerialId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<Serial> historySerials = serialIds.isEmpty() ? List.of()
                : serialRepository.findAllByCompanyIdAndIdIn(context.getCompanyId(), serialIds);
        Set<Long> transactionIds = transactionSupport.loadTransactions(
                        context.getCompanyId(), headerId).stream()
                .map(InvTransaction::getId)
                .collect(Collectors.toSet());
        // Du lieu legacy co the co master da gan transaction nhung khong co history DRAFT.
        // Tai theo tap transaction de huy/update khong de lai master rong mo coi.
        List<Serial> transactionSerials = transactionIds.isEmpty() ? List.of()
                : serialRepository.findByCompanyIdAndSourceTransactionIdInAndState(
                        context.getCompanyId(), transactionIds, SerialState.DRAFT.getValue());
        Map<Long, Serial> serialById = new java.util.LinkedHashMap<>();
        historySerials.forEach(serial -> serialById.put(serial.getId(), serial));
        transactionSerials.forEach(serial -> serialById.put(serial.getId(), serial));
        if (drafts.isEmpty() && serialById.isEmpty()) {
            return;
        }
        if (!drafts.isEmpty()) {
            reservationSupport.release(context, headerId);
        }
        releaseOrDelete(context, headerId, List.copyOf(serialById.values()));
    }

    @Override
    public void approve(RequestContext context, Long headerId) {
        // Ma system da duoc cap luc tao draft; supplier da duoc claim tu pool.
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
        Map<Long, List<SerialTransaction>> historiesByTransaction = serialTransactionRepository
                .findByCompanyIdAndTransactionIdInAndState(
                        context.getCompanyId(), transactionIds, SerialState.DRAFT.getValue())
                .stream()
                .collect(Collectors.groupingBy(SerialTransaction::getTransactionId));
        serialsByTransaction.values().stream().flatMap(Collection::stream)
                .forEach(entityManager::detach);
        historiesByTransaction.values().stream().flatMap(Collection::stream)
                .forEach(entityManager::detach);

        List<Serial> serialsToActivate = new ArrayList<>();
        List<SerialTransaction> historiesToActivate = new ArrayList<>();
        List<SerialInventory> inventoriesToCreate = new ArrayList<>();
        for (InvTransaction transaction : transactions) {
            Item item = transactionSupport.requireItem(transaction, itemById);
            List<Serial> draftSerials = serialsByTransaction
                    .getOrDefault(transaction.getId(), List.of());
            List<SerialTransaction> draftHistories = historiesByTransaction
                    .getOrDefault(transaction.getId(), List.of());
            if (!SerialItemPolicy.requiresSerialForExecution(
                    transaction, !draftSerials.isEmpty() || !draftHistories.isEmpty())) {
                continue;
            }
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
                if (serial.getSerialCode() == null || serial.getSerialCode().isBlank()) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_receipt_system_code_required,
                            item.getCode());
                }
                if (SerialItemPolicy.usesSupplierSerial(item)
                        && (serial.getSupplierSerialCode() == null
                        || serial.getSupplierSerialCode().isBlank())) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_receipt_supplier_code_required,
                            item.getCode());
                }
                serial.setState(SerialState.ACTIVE.getValue());
                serialsToActivate.add(serial);
                inventoriesToCreate.add(SerialInventory.of(context, transaction, serial));
            }
            for (SerialTransaction history : draftHistories) {
                history.setSiteId(transaction.getSiteId());
                history.setWarehouseId(transaction.getWarehouseId());
                history.setLocationId(transaction.getLocationId());
                history.setLotId(transaction.getLotId());
                history.setState(SerialState.ACTIVE.getValue());
                historiesToActivate.add(history);
            }
        }

        activateSerials(context, headerId, serialsToActivate);
        int activatedHistories = serialInventoryCustomRepository.activateSerialTransactions(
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
        Map<Long, List<SerialTransaction>> historiesByTransaction = serialTransactionRepository
                .findByCompanyIdAndTransactionIdIn(context.getCompanyId(), retainedIds).stream()
                .collect(Collectors.groupingBy(SerialTransaction::getTransactionId));
        Map<Long, Long> countByTransaction = serialRepository
                .countGroupByTransactionId(context.getCompanyId(), retainedIds).stream()
                .collect(Collectors.toMap(row -> (Long) row[0], row -> (Long) row[1]));

        // Doi item thi tao lai; doi quantity thi chi them/xoa phan chenh lech.
        Set<Long> recreateIds = new HashSet<>();
        Set<Long> historyIdsToDelete = new HashSet<>();
        Set<Long> serialIdsToDelete = new HashSet<>();
        for (InvTransaction transaction : retained) {
            List<SerialTransaction> histories = historiesByTransaction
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
                        .sorted(Comparator.comparing(SerialTransaction::getId).reversed())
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
            serialTransactionRepository.deleteByCompanyIdAndIdIn(
                    context.getCompanyId(), historyIdsToDelete);
        }
        if (!serialIdsToDelete.isEmpty()) {
            List<Serial> serials = serialRepository.findAllByCompanyIdAndIdIn(
                    context.getCompanyId(), serialIdsToDelete);
            releaseOrDelete(context, null, serials);
        }
    }

    private void deleteByTransactionIds(RequestContext context, Set<Long> transactionIds) {
        List<Serial> serials = serialRepository
                .findByCompanyIdAndSourceTransactionIdInAndState(
                        context.getCompanyId(), transactionIds, SerialState.DRAFT.getValue());
        serialTransactionRepository.deleteByCompanyIdAndTransactionIdIn(
                context.getCompanyId(), transactionIds);
        releaseOrDelete(context, null, serials);
    }

    private void persistNewSlots(
            RequestContext context,
            List<InvTransaction> transactions,
            boolean autoClaimSupplier
    ) {
        if (transactions.isEmpty()) {
            return;
        }
        Map<Long, Item> itemById = transactionSupport.loadItems(
                context.getCompanyId(), transactions);
        List<Serial> serials = new ArrayList<>();
        List<SerialTransaction> histories = new ArrayList<>();
        int systemQuantity = transactions.stream()
                .filter(transaction -> SerialItemPolicy.usesSystemSerial(itemById.get(transaction.getItemId())))
                .mapToInt(transaction -> transactionSupport.requireQuantity(transaction.getQuantity()))
                .sum();
        // System lay ma tu MD GenCode refId serial. Supplier claim master import truoc.
        // Supplier thieu phai fail toan bo, khong fallback sang ma system.
        Iterator<String> generatedCodes = systemQuantity == 0
                ? List.<String>of().iterator()
                : codeGenerationSupport.generate(context, systemQuantity).iterator();
        // Vong lap chi tao entity trong bo nho; hai lenh cuoi moi ghi DB theo batch.
        for (InvTransaction transaction : transactions) {
            Item item = transactionSupport.requireItem(transaction, itemById);
            if (!SerialItemPolicy.usesSystemSerial(item)) {
                continue;
            }
            int quantity = transactionSupport.requireQuantity(transaction.getQuantity());
            for (int index = 0; index < quantity; index++) {
                // Ma system ton tai ngay khi luu GR de UI co the xem va in tem.
                Serial serial = Serial.of(
                        context, transaction, item, generatedCodes.next(), null,
                        SerialState.DRAFT.getValue());
                serials.add(serial);
                histories.add(SerialTransaction.of(
                        transaction, serial, SerialState.DRAFT.getValue()));
            }
        }
        serialInventoryCustomRepository.insertSerials(context, serials);
        reservationSupport.reserve(context, histories);
        if (autoClaimSupplier) {
            supplierSerialSupport.claimAvailable(context, transactions, itemById);
        }
    }

    private boolean hasExplicitSerials(SerialCommand command) {
        return command.header().getSerials() != null && !command.header().getSerials().isEmpty();
    }

    private void releaseOrDelete(
            RequestContext context,
            Long headerId,
            List<Serial> serials
    ) {
        List<Serial> supplier = serials.stream()
                .filter(serial -> com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialSourceType.SUPPLIER
                        .getValue().equals(serial.getSourceType()))
                .toList();
        List<Serial> system = serials.stream()
                .filter(serial -> !com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialSourceType.SUPPLIER
                        .getValue().equals(serial.getSourceType()))
                .toList();
        supplierSerialSupport.release(context, supplier, headerId);
        if (!system.isEmpty()) {
            serialRepository.deleteByCompanyIdAndIdIn(context.getCompanyId(), system.stream()
                    .map(Serial::getId).collect(Collectors.toSet()));
        }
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
