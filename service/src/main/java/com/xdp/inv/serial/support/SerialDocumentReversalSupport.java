package com.xdp.inv.serial.support;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tai va kiem tra snapshot chung cho DOCUMENT-CANCEL cua GR/GI.
 * Toan bo header, transaction, item, history va inventory duoc tai theo tap de
 * cac cancel-document handler khong query tung serial.
 */
@Component
@RequiredArgsConstructor
public class SerialDocumentReversalSupport {

    private final SerialTransactionSupport transactionSupport;
    private final InvHeaderRepo headerRepository;
    private final InvTransactionRepo transactionRepository;
    private final ItemRepo itemRepository;
    private final SerialRepo serialRepository;
    private final SerialTransactionRepo serialTransactionRepository;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;

    /**
     * Tai mot snapshot cho ca batch chung tu huy.
     *
     * <p>Vi du hai phieu DOCUMENT-CANCEL cung duoc duyet: method chi tai tap header
     * nguon, transaction, history va inventory theo tung nhom ID, sau do handler
     * lap tren snapshot trong bo nho.</p>
     */
    public SerialReversalData load(RequestContext context, List<InvHeaderDTO> cancelHeaders) {
        if (cancelHeaders == null || cancelHeaders.isEmpty()) {
            return new SerialReversalData(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Set.of());
        }
        Long companyId = context.getCompanyId();
        Map<Long, InvHeaderDTO> cancelHeaderById = validateCancelHeaders(cancelHeaders);
        Set<String> sourceCodes = cancelHeaderById.values().stream()
                .map(InvHeaderDTO::getRefCode)
                .collect(Collectors.toSet());
        Map<String, InvHeader> sourceHeaderByCode = headerRepository
                .findAllByCompanyIdAndCodeIn(companyId, sourceCodes).stream()
                .collect(Collectors.toMap(InvHeader::getCode, Function.identity()));
        Map<Long, Long> sourceHeaderIdByCancelHeader = new HashMap<>();
        for (InvHeaderDTO cancelHeader : cancelHeaderById.values()) {
            InvHeader sourceHeader = sourceHeaderByCode.get(cancelHeader.getRefCode());
            if (sourceHeader == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_cancel_not_found_source_header,
                        cancelHeader.getRefCode());
            }
            sourceHeaderIdByCancelHeader.put(cancelHeader.getId(), sourceHeader.getId());
        }

        Set<Long> sourceHeaderIds = new HashSet<>(sourceHeaderIdByCancelHeader.values());
        List<InvTransaction> sourceTransactions = transactionRepository
                .findByCompanyIdAndInvHeaderIdIn(companyId, sourceHeaderIds);
        Map<Long, List<InvTransaction>> transactionsByHeader = sourceTransactions.stream()
                .collect(Collectors.groupingBy(InvTransaction::getInvHeaderId));
        Set<Long> itemIds = sourceTransactions.stream()
                .map(InvTransaction::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Item> itemById = itemIds.isEmpty()
                ? Map.of()
                : itemRepository.findAllByCompanyIdAndIdIn(companyId, itemIds).stream()
                        .collect(Collectors.toMap(Item::getId, Function.identity()));
        List<SerialTransaction> sourceHistories = serialTransactionRepository
                .findByCompanyIdAndHeaderIdInAndState(
                        companyId, sourceHeaderIds, SerialState.ACTIVE.getValue());
        Map<Long, List<SerialTransaction>> historiesByHeader = sourceHistories.stream()
                .collect(Collectors.groupingBy(SerialTransaction::getHeaderId));
        for (Long sourceHeaderId : sourceHeaderIds) {
            validateHistory(
                    transactionsByHeader.getOrDefault(sourceHeaderId, List.of()),
                    itemById,
                    historiesByHeader.getOrDefault(sourceHeaderId, List.of()));
        }
        if (sourceHistories.isEmpty()) {
            return new SerialReversalData(
                    cancelHeaderById, sourceHeaderIdByCancelHeader,
                    historiesByHeader, Map.of(), Map.of(), Set.of());
        }

        Set<Long> serialIds = sourceHistories.stream()
                .map(SerialTransaction::getSerialId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        // Dong bo voi REPLACE/SPLIT/MERGE bang mot lan khoa theo tap serial.
        // Neu da tao quan he bien doi thi khong cho dao chung tu nguon lam sai lineage.
        serialInventoryCustomRepository.lockSerialIds(context, serialIds);
        if (serialTransactionRepository
                .existsByCompanyIdAndSerialIdInAndTransformationIdIsNotNull(
                        companyId, serialIds)) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transformation_already_linked,
                    serialIds.iterator().next());
        }
        long activeCount = serialRepository.countByCompanyIdAndIdInAndState(
                companyId, serialIds, SerialState.ACTIVE.getValue());
        if (serialIds.size() != sourceHistories.size() || activeCount != serialIds.size()) {
            throw new BusinessException(ValidationCode.serial_validate_cancel_not_found_master);
        }

        Map<Long, Map<Long, InvTransaction>> cancelTransactionsByHeader = transactionRepository
                .findByCompanyIdAndInvHeaderIdIn(companyId, cancelHeaderById.keySet()).stream()
                .filter(transaction -> transaction.getRefId() != null)
                .collect(Collectors.groupingBy(
                        InvTransaction::getInvHeaderId,
                        Collectors.toMap(InvTransaction::getRefId, Function.identity())));
        Map<Long, SerialInventory> inventoryBySerialId = serialInventoryRepository
                .findByCompanyIdAndSerialIdIn(companyId, serialIds).stream()
                .collect(Collectors.toMap(SerialInventory::getSerialId, Function.identity()));
        return new SerialReversalData(
                cancelHeaderById, sourceHeaderIdByCancelHeader, historiesByHeader,
                cancelTransactionsByHeader, inventoryBySerialId, serialIds);
    }

    /** Tim transaction dao tu refId cua transaction nguon. */
    public InvTransaction requireCancelTransaction(
            SerialReversalData data,
            InvHeaderDTO cancelHeader,
            SerialTransaction sourceHistory
    ) {
        InvTransaction transaction = data.cancelTransactionsByHeader()
                .getOrDefault(cancelHeader.getId(), Map.of())
                .get(sourceHistory.getTransactionId());
        if (transaction == null) {
            throw new BusinessException(
                    ValidationCode.serial_validate_cancel_not_found_transaction,
                    sourceHistory.getTransactionId());
        }
        return transaction;
    }

    /** Tao history CANCELLED de giu dau vet, khong xoa history ACTIVE ban dau. */
    public SerialTransaction createReverseHistory(
            SerialTransaction source,
            Long cancelHeaderId,
            Long cancelTransactionId
    ) {
        return SerialTransaction.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(source.getCompanyId())
                .headerId(cancelHeaderId)
                .transactionId(cancelTransactionId)
                .itemId(source.getItemId())
                .serialId(source.getSerialId())
                .quantity(BigDecimal.ONE)
                .state(SerialState.CANCELLED.getValue())
                .siteId(source.getSiteId())
                .warehouseId(source.getWarehouseId())
                .locationId(source.getLocationId())
                .lotId(source.getLotId())
                .build();
    }

    private Map<Long, InvHeaderDTO> validateCancelHeaders(List<InvHeaderDTO> cancelHeaders) {
        Map<Long, InvHeaderDTO> result = new LinkedHashMap<>();
        for (InvHeaderDTO cancelHeader : cancelHeaders) {
            if (cancelHeader == null || cancelHeader.getId() == null
                    || cancelHeader.getRefCode() == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_cancel_not_found_source_header,
                        cancelHeader == null ? "" : cancelHeader.getRefCode());
            }
            result.put(cancelHeader.getId(), cancelHeader);
        }
        return result;
    }

    private void validateHistory(
            List<InvTransaction> transactions,
            Map<Long, Item> itemById,
            List<SerialTransaction> histories
    ) {
        Map<Long, Long> actualByTransaction = histories.stream()
                .filter(history -> history.getTransactionId() != null)
                .collect(Collectors.groupingBy(
                        SerialTransaction::getTransactionId,
                        Collectors.counting()));
        Set<Long> transactionIds = new HashSet<>();
        for (InvTransaction transaction : transactions) {
            transactionIds.add(transaction.getId());
            Item item = transactionSupport.requireItem(transaction, itemById);
            int expected = SerialItemPolicy.requiresSerial(item)
                    ? transactionSupport.requireQuantity(transaction.getQuantity()) : 0;
            long actual = actualByTransaction.getOrDefault(transaction.getId(), 0L);
            if (actual != expected) {
                throw new BusinessException(
                        ValidationCode.serial_validate_cancel_history_mismatch,
                        transaction.getId(), expected, actual);
            }
        }
        Optional<Long> unknownId = actualByTransaction.keySet().stream()
                .filter(transactionId -> !transactionIds.contains(transactionId))
                .findFirst();
        if (unknownId.isPresent()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_cancel_history_mismatch,
                    unknownId.get(), 0, actualByTransaction.get(unknownId.get()));
        }
    }

}
