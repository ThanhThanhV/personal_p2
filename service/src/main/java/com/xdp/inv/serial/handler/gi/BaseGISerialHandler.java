package com.xdp.inv.serial.handler.gi;

import com.xdp.inv.serial.handler.AbstractSerialLifecycleHandler;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialInventorySelectionSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Base handler cho cac nghiep vu co transaction GI.
 *
 * <p>GI thuong va cac transType dac biet nhu GI-RET dung chung co che giu va
 * xuat serial. Handler con chi khai bao operation; khi co quy tac rieng co the
 * override dung action can mo rong va goi super de giu xu ly GI goc.</p>
 */
public abstract class BaseGISerialHandler extends AbstractSerialLifecycleHandler {

    private final SerialInventorySelectionSupport selectionSupport;
    private final SerialTransactionSupport transactionSupport;
    private final SerialReservationSupport reservationSupport;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;

    protected BaseGISerialHandler(
            SerialInventorySelectionSupport selectionSupport,
            SerialTransactionSupport transactionSupport,
            SerialReservationSupport reservationSupport,
            SerialInventoryRepo serialInventoryRepository,
            SerialInventoryCustomRepo serialInventoryCustomRepository
    ) {
        this.selectionSupport = selectionSupport;
        this.transactionSupport = transactionSupport;
        this.reservationSupport = reservationSupport;
        this.serialInventoryRepository = serialInventoryRepository;
        this.serialInventoryCustomRepository = serialInventoryCustomRepository;
    }

    @Override
    protected void create(RequestContext context, Long headerId) {
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        Map<Long, Item> itemById = transactionSupport.loadItems(
                context.getCompanyId(), transactions);
        Map<Long, List<SerialInventory>> inventoriesByTransaction = selectionSupport
                .selectByTransactions(context, transactions, itemById);
        List<InvTransactionSerial> reservations = new ArrayList<>();
        for (InvTransaction transaction : transactions) {
            Item item = transactionSupport.requireItem(transaction, itemById);
            if (!Boolean.TRUE.equals(item.getSerialRequired())) {
                continue;
            }
            for (SerialInventory inventory : inventoriesByTransaction
                    .getOrDefault(transaction.getId(), List.of())) {
                reservations.add(InvTransactionSerial.of(
                        transaction, inventory, SerialState.DRAFT.getValue()));
            }
        }
        reservationSupport.reserve(context, reservations);
    }

    @Override
    protected void update(RequestContext context, Long headerId) {
        cancel(context, headerId);
        create(context, headerId);
    }

    @Override
    protected void cancel(RequestContext context, Long headerId) {
        reservationSupport.release(context, headerId);
    }

    @Override
    protected void approve(RequestContext context, Long headerId) {
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        Map<Long, Item> itemById = transactionSupport.loadItems(
                context.getCompanyId(), transactions);
        List<InvTransactionSerial> reservations = reservationSupport.loadDrafts(
                context.getCompanyId(), headerId);
        Set<Long> serialIds = reservations.stream()
                .map(InvTransactionSerial::getSerialId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<SerialInventory> inventories = serialIds.isEmpty()
                ? List.of()
                : serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                        context.getCompanyId(), serialIds);
        Map<Long, List<SerialInventory>> inventoriesByTransaction = selectionSupport
                .selectReservedByTransactions(
                        context, transactions, itemById, reservations, inventories);

        List<InvTransactionSerial> activeHistories = new ArrayList<>();
        List<SerialInventory> inventoriesToDelete = new ArrayList<>();
        for (InvTransaction transaction : transactions) {
            Item item = transactionSupport.requireItem(transaction, itemById);
            if (!Boolean.TRUE.equals(item.getSerialRequired())) {
                continue;
            }
            List<SerialInventory> selected = inventoriesByTransaction
                    .getOrDefault(transaction.getId(), List.of());
            for (SerialInventory inventory : selected) {
                activeHistories.add(InvTransactionSerial.of(
                        transaction, inventory, SerialState.ACTIVE.getValue()));
            }
            inventoriesToDelete.addAll(selected);
        }

        if (!inventoriesToDelete.isEmpty()) {
            int deleted = serialInventoryCustomRepository.deleteAvailableAtPositions(
                    context, inventoriesToDelete);
            if (deleted != inventoriesToDelete.size()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_inventory_position_changed,
                        inventoriesToDelete.getFirst().getSerialId());
            }
        }
        reservationSupport.release(context, headerId);
        if (!activeHistories.isEmpty()) {
            serialInventoryCustomRepository.insertTransactionSerials(context, activeHistories);
        }
    }
}
