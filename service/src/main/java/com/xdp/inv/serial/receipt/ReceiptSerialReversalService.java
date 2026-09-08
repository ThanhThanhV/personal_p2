package com.xdp.inv.serial.receipt;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.BusinessType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialInventoryState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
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

@Service
@RequiredArgsConstructor
public class ReceiptSerialReversalService {

    private final ReceiptSerialSupport support;
    private final InvHeaderRepo headerRepository;
    private final InvTransactionRepo transactionRepository;
    private final ItemRepo itemRepository;
    private final SerialRepo serialRepository;
    private final InvTransactionSerialRepo transactionSerialRepository;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;

    public void reverse(RequestContext context, List<InvHeaderDTO> cancelHeaders) {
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
        Map<Long, Item> itemById = itemRepository.findAllByCompanyIdAndIdIn(companyId, itemIds)
                .stream()
                .collect(Collectors.toMap(Item::getId, Function.identity()));
        List<InvTransactionSerial> sourceHistories = transactionSerialRepository
                .findByCompanyIdAndHeaderIdInAndState(
                        companyId, sourceHeaderIds, SerialState.ACTIVE.getValue());
        Map<Long, List<InvTransactionSerial>> historiesByHeader = sourceHistories.stream()
                .collect(Collectors.groupingBy(InvTransactionSerial::getHeaderId));
        for (Long sourceHeaderId : sourceHeaderIds) {
            validateHistory(
                    transactionsByHeader.getOrDefault(sourceHeaderId, List.of()),
                    itemById,
                    historiesByHeader.getOrDefault(sourceHeaderId, List.of()));
        }
        if (sourceHistories.isEmpty()) {
            return;
        }

        Set<Long> serialIds = sourceHistories.stream()
                .map(InvTransactionSerial::getSerialId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        long activeCount = serialRepository.countByCompanyIdAndIdInAndState(
                companyId, serialIds, SerialState.ACTIVE.getValue());
        if (serialIds.size() != sourceHistories.size() || activeCount != serialIds.size()) {
            throw new BusinessException(ValidationCode.serial_validate_cancel_not_found_master);
        }

        Set<Long> cancelHeaderIds = cancelHeaderById.keySet();
        Map<Long, Map<Long, InvTransaction>> cancelTransactionsByHeader = transactionRepository
                .findByCompanyIdAndInvHeaderIdIn(companyId, cancelHeaderIds).stream()
                .filter(transaction -> transaction.getRefId() != null)
                .collect(Collectors.groupingBy(
                        InvTransaction::getInvHeaderId,
                        Collectors.toMap(InvTransaction::getRefId, Function.identity())));
        Map<Long, SerialInventory> inventoryBySerialId = serialInventoryRepository
                .findByCompanyIdAndSerialIdIn(companyId, serialIds).stream()
                .collect(Collectors.toMap(SerialInventory::getSerialId, Function.identity()));

        List<SerialInventory> inventoriesToDelete = new ArrayList<>();
        List<InvTransactionSerial> reverseHistories = new ArrayList<>(sourceHistories.size());
        for (InvHeaderDTO cancelHeader : cancelHeaderById.values()) {
            Long sourceHeaderId = sourceHeaderIdByCancelHeader.get(cancelHeader.getId());
            Map<Long, InvTransaction> cancelTransactionBySource = cancelTransactionsByHeader
                    .getOrDefault(cancelHeader.getId(), Map.of());
            for (InvTransactionSerial sourceHistory : historiesByHeader
                    .getOrDefault(sourceHeaderId, List.of())) {
                InvTransaction cancelTransaction = cancelTransactionBySource
                        .get(sourceHistory.getTransactionId());
                if (cancelTransaction == null) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_cancel_not_found_transaction,
                            sourceHistory.getTransactionId());
                }
                SerialInventory inventory = inventoryBySerialId.get(sourceHistory.getSerialId());
                if (inventory == null) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_cancel_not_found_inventory,
                            sourceHistory.getSerialId(), BusinessType.GR.getValue());
                }
                validatePosition(inventory, sourceHistory);
                inventoriesToDelete.add(inventory);
                reverseHistories.add(createReverseHistory(
                        sourceHistory, cancelHeader.getId(), cancelTransaction.getId()));
            }
        }

        int deleted = serialInventoryCustomRepository.deleteAvailableAtPositions(
                context, inventoriesToDelete);
        if (deleted != inventoriesToDelete.size()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_inventory_position_changed,
                    inventoriesToDelete.getFirst().getSerialId());
        }
        int updated = serialRepository.updateStateByCompanyIdAndIds(
                companyId, serialIds,
                SerialState.ACTIVE.getValue(), SerialState.CANCELLED.getValue());
        if (updated != serialIds.size()) {
            throw new BusinessException(ValidationCode.serial_validate_cancel_not_found_master);
        }
        serialInventoryCustomRepository.insertTransactionSerials(context, reverseHistories);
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
            List<InvTransactionSerial> histories
    ) {
        Map<Long, Long> actualByTransaction = histories.stream()
                .filter(history -> history.getTransactionId() != null)
                .collect(Collectors.groupingBy(
                        InvTransactionSerial::getTransactionId,
                        Collectors.counting()));
        Set<Long> transactionIds = new HashSet<>();
        for (InvTransaction transaction : transactions) {
            transactionIds.add(transaction.getId());
            Item item = support.requireItem(transaction, itemById);
            int expected = Boolean.TRUE.equals(item.getSerialRequired())
                    ? support.requireSerialQuantity(transaction.getQuantity()) : 0;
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

    private void validatePosition(SerialInventory inventory, InvTransactionSerial history) {
        if (!Objects.equals(inventory.getItemId(), history.getItemId())
                || !SerialInventoryState.AVAILABLE.getValue().equals(inventory.getState())
                || inventory.getQuantity() == null
                || inventory.getQuantity().compareTo(BigDecimal.ONE) != 0
                || !Objects.equals(inventory.getSiteId(), history.getSiteId())
                || !Objects.equals(inventory.getWarehouseId(), history.getWarehouseId())
                || !Objects.equals(inventory.getLocationId(), history.getLocationId())
                || !Objects.equals(
                        support.normalizeLotId(inventory.getLotId()),
                        support.normalizeLotId(history.getLotId()))) {
            throw new BusinessException(
                    ValidationCode.serial_validate_inventory_position_changed,
                    history.getSerialId());
        }
    }

    private InvTransactionSerial createReverseHistory(
            InvTransactionSerial source,
            Long cancelHeaderId,
            Long cancelTransactionId
    ) {
        return InvTransactionSerial.builder()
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
}
