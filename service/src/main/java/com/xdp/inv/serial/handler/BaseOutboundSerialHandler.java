package com.xdp.inv.serial.handler;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialInventorySelectionSupport;
import com.xdp.inv.serial.support.SerialItemPolicy;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.inv.serial.orchestration.SerialCommand;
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
 * Base handler cho cac nghiep vu giam ton serial.
 *
 * <p>GI, GI-RET va ADJ-OUT dung chung co che giu va
 * xuat serial. Handler con chi khai bao operation; khi co quy tac rieng co the
 * override dung action can mo rong va goi super de giu xu ly GI goc.</p>
 */
public abstract class BaseOutboundSerialHandler extends AbstractSerialLifecycleHandler {

    private final SerialInventorySelectionSupport selectionSupport;
    private final SerialTransactionSupport transactionSupport;
    private final SerialReservationSupport reservationSupport;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;

    protected BaseOutboundSerialHandler(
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
    public void create(RequestContext context, Long headerId) {
        create(context, headerId, List.of());
    }

    @Override
    protected void create(SerialCommand command) {
        create(command.context(), command.header().getId(), command.header().getSerials());
    }

    private void create(
            RequestContext context,
            Long headerId,
            List<com.xdp.scm_inv.sdk.dto.SerialDTO> requestedSerials
    ) {
        // Vi du GI quantity=2 tai LOT-A: chon 2 inventory AVAILABLE va tao 2 DRAFT.
        // Inventory van o LOT-A; create chi giu serial de phieu khac khong dung lai.
        // Chon ton mot lan cho ca phieu, sau do tao reservation trong bo nho.
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        Map<Long, Item> itemById = transactionSupport.loadItems(
                context.getCompanyId(), transactions);
        Map<Long, List<SerialInventory>> inventoriesByTransaction = requestedSerials == null
                || requestedSerials.isEmpty()
                ? selectionSupport.selectByTransactions(context, transactions, itemById)
                : selectionSupport.selectRequestedByTransactions(
                        context, transactions, itemById, requestedSerials);
        List<SerialTransaction> reservations = new ArrayList<>();
        for (InvTransaction transaction : transactions) {
            Item item = transactionSupport.requireItem(transaction, itemById);
            if (!SerialItemPolicy.requiresSerial(item)) {
                continue;
            }
            for (SerialInventory inventory : inventoriesByTransaction
                    .getOrDefault(transaction.getId(), List.of())) {
                reservations.add(SerialTransaction.of(
                        transaction, inventory, SerialState.DRAFT.getValue()));
            }
        }
        reservationSupport.reserveOutbound(context, reservations);
    }

    @Override
    public void update(RequestContext context, Long headerId) {
        // Vi du doi LOT-A sang LOT-B: nha reservation LOT-A roi chon lai tai LOT-B.
        // Release va create cung transaction; tao moi loi thi reservation cu duoc rollback.
        cancel(context, headerId);
        create(context, headerId);
    }

    @Override
    protected void update(SerialCommand command) {
        // Danh sach moi thay the tron ven reservation cu trong cung transaction.
        cancel(command.context(), command.header().getId());
        create(command);
    }

    @Override
    public void cancel(RequestContext context, Long headerId) {
        // Vi du phieu dang giu SN001/SN002: cancel chi xoa 2 DRAFT.
        // Master va inventory cua SN001/SN002 van giu nguyen tai vi tri cu.
        reservationSupport.release(context, headerId);
    }

    @Override
    public void approve(RequestContext context, Long headerId) {
        // Vi du phieu da giu SN001/SN002: approve phai xoa dung hai inventory nay
        // va ghi hai history ACTIVE, khong duoc chon lai SN003/SN004 luc duyet.
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        Map<Long, Item> itemById = transactionSupport.loadItems(
                context.getCompanyId(), transactions);
        List<SerialTransaction> reservations = reservationSupport.loadDrafts(
                context.getCompanyId(), headerId);
        Set<Long> serialIds = reservations.stream()
                .map(SerialTransaction::getSerialId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<SerialInventory> inventories = serialIds.isEmpty()
                ? List.of()
                : serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                        context.getCompanyId(), serialIds);
        Map<Long, List<SerialInventory>> inventoriesByTransaction = selectionSupport
                .selectReservedByTransactions(
                        context, transactions, itemById, reservations, inventories);

        List<SerialTransaction> activeHistories = new ArrayList<>();
        List<SerialInventory> inventoriesToDelete = new ArrayList<>();
        Set<Long> reservedTransactionIds = reservations.stream()
                .map(SerialTransaction::getTransactionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        for (InvTransaction transaction : transactions) {
            Item item = transactionSupport.requireItem(transaction, itemById);
            if (!SerialItemPolicy.requiresSerialForExecution(
                    transaction, reservedTransactionIds.contains(transaction.getId()))) {
                continue;
            }
            List<SerialInventory> selected = inventoriesByTransaction
                    .getOrDefault(transaction.getId(), List.of());
            for (SerialInventory inventory : selected) {
                activeHistories.add(SerialTransaction.of(
                        transaction, inventory, SerialState.ACTIVE.getValue()));
            }
            inventoriesToDelete.addAll(selected);
        }

        if (!inventoriesToDelete.isEmpty()) {
            // Delete co dieu kien snapshot; thieu mot dong cung phai rollback toan bo phieu.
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
            serialInventoryCustomRepository.insertSerialTransactions(context, activeHistories);
        }
    }
}
