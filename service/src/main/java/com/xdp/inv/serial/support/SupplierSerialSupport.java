package com.xdp.inv.serial.support;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

/** Xu ly claim/release pool serial nha cung cap theo tap. */
@Component
@RequiredArgsConstructor
public class SupplierSerialSupport {

    private final SerialInventoryCustomRepo customRepository;
    private final SerialReservationSupport reservationSupport;

    /**
     * Tu dong lay serial supplier chua dung theo item va quantity.
     * Vi du hai dong cung PHONE se dung chung pool nhung moi serial chi duoc claim mot lan.
     */
    public void claimAvailable(
            RequestContext context,
            List<InvTransaction> transactions,
            Map<Long, ItemDTO> itemById
    ) {
        List<InvTransaction> supplierTransactions = transactions.stream()
                .filter(transaction -> SerialItemPolicy.usesSupplierSerial(itemById.get(transaction.getItemId())))
                .sorted(Comparator.comparing(InvTransaction::getId))
                .toList();
        if (supplierTransactions.isEmpty()) {
            return;
        }
        Map<Long, Integer> requiredByItem = new LinkedHashMap<>();
        for (InvTransaction transaction : supplierTransactions) {
            int quantity = SerialTransactionSupport.requireWholeQuantity(transaction.getQuantity());
            requiredByItem.merge(transaction.getItemId(), quantity, Integer::sum);
        }
        List<Serial> available = customRepository.findUnclaimedSupplierSerials(context, requiredByItem);
        Map<Long, Queue<Serial>> availableByItem = new LinkedHashMap<>();
        for (Serial serial : available) {
            availableByItem.computeIfAbsent(serial.getItemId(), ignored -> new ArrayDeque<>()).add(serial);
        }

        List<Serial> claimed = new ArrayList<>();
        List<SerialTransaction> histories = new ArrayList<>();
        for (InvTransaction transaction : supplierTransactions) {
            ItemDTO item = itemById.get(transaction.getItemId());
            int required = SerialTransactionSupport.requireWholeQuantity(transaction.getQuantity());
            Queue<Serial> pool = availableByItem.getOrDefault(transaction.getItemId(), new ArrayDeque<>());
            if (pool.size() < required) {
                throw new BusinessException(
                        ValidationCode.serial_validate_receipt_supplier_pool_not_enough,
                        item.getCode(), required, pool.size(), required - pool.size());
            }
            for (int index = 0; index < required; index++) {
                Serial serial = pool.remove();
                serial.setSourceTransactionId(transaction.getId());
                serial.setSourceTransactionCode(transaction.getCode());
                claimed.add(serial);
                histories.add(SerialTransaction.of(transaction, serial,
                        com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState.DRAFT.getValue()));
            }
        }
        int affected = customRepository.claimSupplierSerials(context, claimed);
        if (affected != claimed.size()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_import_concurrent_changed,
                    supplierTransactions.getFirst().getInvHeaderId());
        }
        reservationSupport.reserve(context, histories);
    }

    public void release(RequestContext context, List<Serial> serials, Long headerId) {
        if (serials.isEmpty()) {
            return;
        }
        int affected = customRepository.releaseSupplierSerials(context, serials);
        if (affected != serials.size()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_import_concurrent_changed,
                    headerId);
        }
    }
}
