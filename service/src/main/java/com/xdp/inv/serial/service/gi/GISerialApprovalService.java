package com.xdp.inv.serial.service.gi;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.service.support.SerialInventorySelectionService;
import com.xdp.inv.serial.service.support.SerialReservationSupport;
import com.xdp.inv.serial.service.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Duyet serial cua GI bang dung reservation da giu khi tao/sua phieu.
 *
 * <p>Service tai inventory theo tap serial id, kiem tra lai item/lot/site/kho/vi
 * tri va xoa inventory bang dieu kien snapshot. Neu mot luong khac da thay doi ton,
 * so dong xoa khong khop va ca posting kho bi rollback.</p>
 */
@Service
@RequiredArgsConstructor
public class GISerialApprovalService {

    private final SerialInventorySelectionService selectionService;
    private final SerialTransactionSupport transactionSupport;
    private final SerialReservationSupport reservationSupport;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;

    public void approve(RequestContext context, Long headerId) {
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
        Map<Long, List<SerialInventory>> inventoriesByTransaction = selectionService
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
