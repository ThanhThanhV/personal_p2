package com.xdp.inv.serial.handler.transfer;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.inv.serial.support.SerialItemPolicy;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.RefTypeLot;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Lap ke hoach serial cho mot phieu TRANSFER.
 *
 * <p>Moi {@code refCode} phai tao dung mot cap source-target, cung transaction,
 * item va quantity. Mot transaction co the co nhieu cap lot; tong quantity cua
 * cac cap phai bang quantity transaction neu item quan ly serial.</p>
 *
 * <p>Planner tai transaction, item va lot theo tap truoc khi lap; khong query DB
 * trong vong lap tung cap lot.</p>
 */
@Component
@RequiredArgsConstructor
public class TransferSerialPlanner {

    private final SerialTransactionSupport transactionSupport;
    private final LotTransactionRepo lotTransactionRepository;

    /**
     * Tai va kiem tra toan bo ke hoach source-target cua mot header.
     * Tong quantity cac cap cua item serial phai bang quantity transaction.
     */
    public TransferPlan load(RequestContext context, Long headerId) {
        return load(context, headerId, false, Set.of());
    }

    /** Approve doc cau hinh da dong bang tren inv_transaction. */
    public TransferPlan loadForExecution(
            RequestContext context,
            Long headerId,
            Set<Long> legacyTrackedTransactionIds
    ) {
        return load(context, headerId, true, legacyTrackedTransactionIds);
    }

    private TransferPlan load(
            RequestContext context,
            Long headerId,
            boolean useSnapshot,
            Set<Long> legacyTrackedTransactionIds
    ) {
        List<InvTransaction> transactions = transactionSupport.loadTransactions(
                context.getCompanyId(), headerId);
        Map<Long, InvTransaction> transactionById = transactions.stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        Map<Long, Item> itemById = transactionSupport.loadItems(
                context.getCompanyId(), transactions);
        List<LotTransaction> lots = lotTransactionRepository
                .findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)
                .sorted(Comparator.comparing(LotTransaction::getId))
                .toList();

        Map<String, List<LotTransaction>> lotsByRefCode = new LinkedHashMap<>();
        for (LotTransaction lot : lots) {
            if (lot.getRefCode() == null || lot.getRefCode().isBlank()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transfer_required_ref_code);
            }
            lotsByRefCode.computeIfAbsent(lot.getRefCode(), ignored -> new ArrayList<>())
                    .add(lot);
        }

        List<TransferPair> pairs = new ArrayList<>();
        Map<Long, Integer> quantityByTransaction = new LinkedHashMap<>();
        for (Map.Entry<String, List<LotTransaction>> entry : lotsByRefCode.entrySet()) {
            TransferPair pair = requirePair(entry.getKey(), entry.getValue(), transactionById,
                    itemById, useSnapshot, legacyTrackedTransactionIds);
            if (pair != null) {
                pairs.add(pair);
                quantityByTransaction.merge(
                        pair.source().getInvTransactionId(), pair.quantity(), Integer::sum);
            }
        }

        for (InvTransaction transaction : transactions) {
            Item item = transactionSupport.requireItem(transaction, itemById);
            if (!requiresSerial(
                    transaction, item, useSnapshot, legacyTrackedTransactionIds)) {
                continue;
            }
            int expected = transactionSupport.requireQuantity(transaction.getQuantity());
            int actual = quantityByTransaction.getOrDefault(transaction.getId(), 0);
            if (actual != expected) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_enough_inventory,
                        expected, actual);
            }
        }
        return new TransferPlan(pairs);
    }

    private TransferPair requirePair(
            String refCode,
            List<LotTransaction> lots,
            Map<Long, InvTransaction> transactionById,
            Map<Long, Item> itemById,
            boolean useSnapshot,
            Set<Long> legacyTrackedTransactionIds
    ) {
        List<LotTransaction> sources = lots.stream()
                .filter(lot -> RefTypeLot.SOURCE.key().equals(lot.getRefType()))
                .toList();
        List<LotTransaction> targets = lots.stream()
                .filter(lot -> RefTypeLot.TARGET.key().equals(lot.getRefType()))
                .toList();
        if (sources.isEmpty()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transfer_required_source, refCode);
        }
        if (targets.isEmpty()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transfer_required_target, refCode);
        }
        if (sources.size() != 1 || targets.size() != 1) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transfer_invalid_pair, refCode);
        }

        LotTransaction source = sources.getFirst();
        LotTransaction target = targets.getFirst();
        if (!Objects.equals(source.getInvTransactionId(), target.getInvTransactionId())) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transfer_transaction_mismatch, refCode);
        }
        InvTransaction transaction = transactionById.get(source.getInvTransactionId());
        if (transaction == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transfer_not_found_transaction, refCode);
        }
        Item item = transactionSupport.requireItem(transaction, itemById);
        if (!Objects.equals(transaction.getItemId(), source.getItemId())
                || !Objects.equals(transaction.getItemId(), target.getItemId())) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transfer_item_mismatch, refCode);
        }
        if (source.getQuantity() == null || target.getQuantity() == null
                || source.getQuantity().compareTo(target.getQuantity()) != 0) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transfer_quantity_mismatch, refCode);
        }
        if (!requiresSerial(transaction, item, useSnapshot, legacyTrackedTransactionIds)) {
            return null;
        }
        int quantity = transactionSupport.requireQuantity(source.getQuantity());
        return new TransferPair(source, target, quantity);
    }

    private boolean requiresSerial(
            InvTransaction transaction,
            Item item,
            boolean useSnapshot,
            Set<Long> legacyTrackedTransactionIds
    ) {
        return useSnapshot
                ? SerialItemPolicy.requiresSerialForExecution(
                        transaction, legacyTrackedTransactionIds.contains(transaction.getId()))
                : SerialItemPolicy.requiresSerial(item);
    }

}
