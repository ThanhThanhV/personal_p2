package com.xdp.inv.serial.service.gr;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Serial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.service.support.SerialTransactionSupport;
import com.xdp.inv.service.support.SequenceService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Duyet serial cua GR.
 *
 * <p>Serial system nhan ma tu mot dai sequence; serial supplier bat buoc da co ma
 * import. Sau validation, master, history va inventory duoc cap nhat theo batch
 * trong cung Spring transaction voi posting kho.</p>
 *
 * <p>Entity duoc detach truoc khi JDBC batch cap nhat de persistence context
 * khong flush lai snapshot DRAFT cu. So dong batch phai khop tuyet doi; neu khong,
 * exception duoc nem ra de rollback toan bo phieu.</p>
 */
@Service
@RequiredArgsConstructor
public class GRSerialApprovalService {

    private static final String SERIAL_PREFIX = "serial_";

    private final SerialTransactionSupport transactionSupport;
    private final SerialRepo serialRepository;
    private final InvTransactionSerialRepo transactionSerialRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;
    private final SequenceService sequenceService;
    private final EntityManager entityManager;

    public void approve(RequestContext context, Long headerId) {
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

        // Cap mot dai ma duy nhat cho ca phieu, khong goi sequence tung serial.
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

    private void activateSerials(
            RequestContext context,
            Long headerId,
            List<Serial> serials
    ) {
        try {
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
