package com.xdp.inv.serial.service.gr;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Serial;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.service.support.SerialReservationSupport;
import com.xdp.inv.serial.service.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Quan ly cac slot serial DRAFT cua GR.
 *
 * <p>Create tao dung so slot theo quantity. Update so sanh tap transaction cu va
 * moi de them, bot hoac tao lai slot khi doi item. Cancel xoa ca history DRAFT va
 * serial master DRAFT, khong de lai master mo coi.</p>
 *
 * <p>Cac vong lap chi lap ke hoach trong bo nho; moi nhom du lieu duoc ghi/xoa
 * bang bulk query hoac JDBC batch.</p>
 */
@Service
@RequiredArgsConstructor
public class GRSerialDraftService {

    private final SerialTransactionSupport transactionSupport;
    private final InvTransactionRepo transactionRepository;
    private final SerialRepo serialRepository;
    private final InvTransactionSerialRepo transactionSerialRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;
    private final SerialReservationSupport reservationSupport;

    public void create(RequestContext context, Long headerId) {
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        persistNewSlots(context, transactions);
    }

    public void update(RequestContext context, Long headerId) {
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        Set<Long> currentIds = transactions.stream()
                .map(InvTransaction::getId)
                .collect(Collectors.toSet());
        Set<Long> previousIds = new HashSet<>(transactionSerialRepository
                .findByCompanyIdAndHeaderId(context.getCompanyId(), headerId));

        // Chia transaction thanh ba nhom de chi thay doi phan thuc su bi sua.
        Set<Long> addedIds = new HashSet<>(currentIds);
        addedIds.removeAll(previousIds);
        Set<Long> deletedIds = new HashSet<>(previousIds);
        deletedIds.removeAll(currentIds);
        Set<Long> retainedIds = new HashSet<>(currentIds);
        retainedIds.retainAll(previousIds);

        if (!deletedIds.isEmpty()) {
            deleteByTransactionIds(context, deletedIds);
        }

        List<InvTransaction> slotsToCreate = new ArrayList<>();
        Map<Long, InvTransaction> transactionById = transactions.stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        addedIds.stream().map(transactionById::get).filter(Objects::nonNull)
                .forEach(slotsToCreate::add);
        reconcileRetainedTransactions(context, retainedIds, slotsToCreate);
        persistNewSlots(context, slotsToCreate);
    }

    public void cancel(RequestContext context, Long headerId) {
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
}
