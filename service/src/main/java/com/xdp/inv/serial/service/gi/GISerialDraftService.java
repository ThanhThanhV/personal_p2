package com.xdp.inv.serial.service.gi;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.serial.service.support.SerialInventorySelectionService;
import com.xdp.inv.serial.service.support.SerialReservationSupport;
import com.xdp.inv.serial.service.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Tao va giai reservation serial DRAFT cua GI.
 *
 * <p>Create chon ton cho tat ca transaction trong mot lan va ghi reservation theo
 * batch. Update giai tap cu roi lap ke hoach lai trong cung transaction. Cancel
 * chi giai reservation, khong xoa serial master va khong thay doi inventory.</p>
 */
@Service
@RequiredArgsConstructor
public class GISerialDraftService {

    private final SerialInventorySelectionService selectionService;
    private final SerialTransactionSupport transactionSupport;
    private final SerialReservationSupport reservationSupport;

    public void create(RequestContext context, Long headerId) {
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        Map<Long, Item> itemById = transactionSupport.loadItems(
                context.getCompanyId(), transactions);
        Map<Long, List<SerialInventory>> inventoriesByTransaction = selectionService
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

    public void update(RequestContext context, Long headerId) {
        cancel(context, headerId);
        create(context, headerId);
    }

    public void cancel(RequestContext context, Long headerId) {
        reservationSupport.release(context, headerId);
    }

}
