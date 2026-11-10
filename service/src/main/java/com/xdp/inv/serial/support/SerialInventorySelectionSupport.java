package com.xdp.inv.serial.support;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.AvailabilityRequest;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialInventoryState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Chon va kiem tra serial inventory theo item/lot/site/kho/vi tri.
 *
 * <p>Nhu cau trung vi tri duoc gom truoc khi query. Custom repository lay dung
 * so serial can va loai serial dang bi phieu khac giu DRAFT ngay tai database.
 * Ket qua duoc phan bo trong bo nho cho tung transaction hoac lot.</p>
 */
@Component
@RequiredArgsConstructor
public class SerialInventorySelectionSupport {

    private final SerialTransactionSupport transactionSupport;
    private final LotTransactionRepo lotTransactionRepository;
    private final LotMasterRepo lotMasterRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;
    private final SerialRepo serialRepository;
    private final SerialInventoryRepo serialInventoryRepository;

    /**
     * Chon dung danh sach serial caller gui cho GI/ADJ-OUT.
     *
     * <p>Vi du kiem ke he thong co SN001, SN002 nhung vat ly chi con SN002:
     * ADJ-OUT gui SN001 va handler giu dung SN001, khong tu chon SN002. Master,
     * inventory va lot duoc tai theo tap; vong lap chi doi chieu trong bo nho.</p>
     */
    public Map<Long, List<SerialInventory>> selectRequestedByTransactions(
            RequestContext context,
            List<InvTransaction> transactions,
            Map<Long, ItemDTO> itemById,
            List<SerialDTO> requestedSerials
    ) {
        Map<Long, InvTransaction> transactionById = transactions.stream()
                .filter(transaction -> SerialItemPolicy.requiresSerial(
                        transactionSupport.requireItem(transaction, itemById)))
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        Map<Long, List<LotTransaction>> lotsByTransaction = loadLotsByTransaction(
                context.getCompanyId(), transactionById.keySet());

        Set<String> codes = new LinkedHashSet<>();
        for (SerialDTO requested : requestedSerials) {
            String code = requested == null ? null : requestedCode(requested);
            if (code == null || code.isBlank()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_selection_serial_code_required);
            }
            if (!CodeValidator.isValidCode(code)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_selection_serial_code_invalid, code);
            }
            if (requested.getSupplierSerialCode() != null
                    && !requested.getSupplierSerialCode().isBlank()) {
                requested.setSupplierSerialCode(code);
            } else {
                requested.setSerialCode(code);
            }
            if (!codes.add(code)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_selection_serial_code_duplicate, code);
            }
        }

        Map<String, Serial> serialByCode = serialRepository
                .findByCompanyIdAndNormalizedAnySerialCodeIn(context.getCompanyId(), codes)
                .stream().collect(HashMap::new, (result, serial) -> {
                    putRequestedAlias(result, codes, serial.getSerialCode(), serial);
                    putRequestedAlias(result, codes, serial.getSupplierSerialCode(), serial);
                }, HashMap::putAll);
        if (serialByCode.size() != codes.size()) {
            String missing = codes.stream().filter(code -> !serialByCode.containsKey(code))
                    .findFirst().orElse("");
            throw new BusinessException(
                    ValidationCode.serial_validate_selection_serial_not_found, missing);
        }
        Set<Long> serialIds = serialByCode.values().stream()
                .map(Serial::getId).collect(Collectors.toSet());
        Map<Long, SerialInventory> inventoryBySerialId = serialInventoryRepository
                .findByCompanyIdAndSerialIdIn(context.getCompanyId(), serialIds).stream()
                .collect(Collectors.toMap(SerialInventory::getSerialId, Function.identity()));
        Map<Long, String> lotCodeById = loadRequestedLotCodes(
                context, requestedSerials, inventoryBySerialId.values());

        Map<Long, Map<SerialPosition, Integer>> remainingByTransaction = new LinkedHashMap<>();
        for (Map.Entry<Long, InvTransaction> entry : transactionById.entrySet()) {
            Map<SerialPosition, Integer> remaining = new LinkedHashMap<>();
            for (LotTransaction lot : lotsByTransaction.get(entry.getKey())) {
                remaining.merge(position(lot),
                        transactionSupport.requireQuantity(lot.getQuantity()), Integer::sum);
            }
            remainingByTransaction.put(entry.getKey(), remaining);
        }

        Map<Long, List<SerialInventory>> result = new LinkedHashMap<>();
        for (SerialDTO requested : requestedSerials) {
            String requestedCode = requestedCode(requested);
            Serial serial = serialByCode.get(requestedCode);
            SerialInventory inventory = inventoryBySerialId.get(serial.getId());
            if (inventory == null
                    || !SerialInventoryState.AVAILABLE.getValue().equals(inventory.getState())
                    || inventory.getQuantity() == null
                    || inventory.getQuantity().compareTo(BigDecimal.ONE) != 0) {
                throw new BusinessException(
                        ValidationCode.serial_validate_selection_inventory_not_found,
                        requestedCode);
            }
            validateRequestedLotCode(requested, inventory, lotCodeById, requestedCode);
            Long transactionId = resolveRequestedTransaction(
                    requested, serial, inventory, transactionById, itemById,
                    remainingByTransaction);
            SerialPosition inventoryPosition = position(inventory);
            Map<SerialPosition, Integer> remaining = remainingByTransaction.get(transactionId);
            remaining.put(inventoryPosition, remaining.get(inventoryPosition) - 1);
            result.computeIfAbsent(transactionId, ignored -> new ArrayList<>()).add(inventory);
        }
        boolean quantityMismatch = remainingByTransaction.values().stream()
                .flatMap(map -> map.values().stream()).anyMatch(quantity -> quantity != 0);
        if (quantityMismatch) {
            throw new BusinessException(
                    ValidationCode.serial_validate_selection_quantity_mismatch);
        }
        return result;
    }

    /**
     * Chon dung serial caller gui cho TRANSFER va phan bo vao cac source lot.
     * Target lot khong duoc dung de doi chieu vi serial van nam o bucket nguon khi tao draft.
     */
    public Map<Long, List<SerialInventory>> selectRequestedByTransferLots(
            RequestContext context,
            List<LotTransaction> sourceLots,
            List<SerialDTO> requestedSerials
    ) {
        Set<String> codes = new LinkedHashSet<>();
        for (SerialDTO requested : requestedSerials) {
            String code = requested == null ? null : requestedCode(requested);
            if (code == null || code.isBlank()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_selection_serial_code_required);
            }
            if (!CodeValidator.isValidCode(code)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_selection_serial_code_invalid, code);
            }
            if (requested.getSupplierSerialCode() != null
                    && !requested.getSupplierSerialCode().isBlank()) {
                requested.setSupplierSerialCode(code);
            } else {
                requested.setSerialCode(code);
            }
            if (!codes.add(code)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_selection_serial_code_duplicate, code);
            }
        }

        Map<String, Serial> serialByCode = serialRepository
                .findByCompanyIdAndNormalizedAnySerialCodeIn(context.getCompanyId(), codes)
                .stream().collect(HashMap::new, (result, serial) -> {
                    putRequestedAlias(result, codes, serial.getSerialCode(), serial);
                    putRequestedAlias(result, codes, serial.getSupplierSerialCode(), serial);
                }, HashMap::putAll);
        if (serialByCode.size() != codes.size()) {
            String missing = codes.stream().filter(code -> !serialByCode.containsKey(code))
                    .findFirst().orElse("");
            throw new BusinessException(
                    ValidationCode.serial_validate_selection_serial_not_found, missing);
        }
        Set<Long> serialIds = serialByCode.values().stream()
                .map(Serial::getId).collect(Collectors.toSet());
        Map<Long, SerialInventory> inventoryBySerialId = serialInventoryRepository
                .findByCompanyIdAndSerialIdIn(context.getCompanyId(), serialIds).stream()
                .collect(Collectors.toMap(SerialInventory::getSerialId, Function.identity()));
        Map<Long, String> lotCodeById = loadRequestedLotCodes(
                context, requestedSerials, inventoryBySerialId.values());

        Long headerId = sourceLots.isEmpty() ? null : sourceLots.getFirst().getInvHeaderId();
        List<InvTransaction> transactions = headerId == null ? List.of()
                : transactionSupport.loadTransactions(context.getCompanyId(), headerId);
        Map<Long, ItemDTO> itemById = transactionSupport.loadItems(context, transactions);
        Map<Long, Integer> remainingByLot = new LinkedHashMap<>();
        for (LotTransaction source : sourceLots) {
            remainingByLot.put(source.getId(),
                    transactionSupport.requireQuantity(source.getQuantity()));
        }

        Map<Long, List<SerialInventory>> result = new LinkedHashMap<>();
        for (SerialDTO requested : requestedSerials) {
            String code = requestedCode(requested);
            Serial serial = serialByCode.get(code);
            SerialInventory inventory = inventoryBySerialId.get(serial.getId());
            if (inventory == null
                    || !SerialInventoryState.AVAILABLE.getValue().equals(inventory.getState())
                    || inventory.getQuantity() == null
                    || inventory.getQuantity().compareTo(BigDecimal.ONE) != 0) {
                throw new BusinessException(
                        ValidationCode.serial_validate_selection_inventory_not_found, code);
            }
            validateRequestedLotCode(requested, inventory, lotCodeById, code);
            String itemCode = CodeValidator.normalizeCode(requested.getItemCode());
            ItemDTO inventoryItem = itemById.get(inventory.getItemId());
            if (itemCode != null && !itemCode.isBlank()) {
                if (inventoryItem == null || !itemCode.equals(
                        CodeValidator.normalizeCode(inventoryItem.getCode()))) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_selection_item_mismatch,
                            code, itemCode);
                }
                requested.setItemCode(itemCode);
            }
            if (!Objects.equals(serial.getItemId(), inventory.getItemId())) {
                throw new BusinessException(
                        ValidationCode.serial_validate_selection_item_mismatch,
                        code, itemCode);
            }

            LotTransaction matched = sourceLots.stream()
                    .filter(source -> remainingByLot.getOrDefault(source.getId(), 0) > 0)
                    .filter(source -> requested.getTransactionCheckId() == null
                            || Objects.equals(requested.getTransactionCheckId(),
                            source.getInvTransactionId()))
                    .filter(source -> Objects.equals(source.getItemId(), inventory.getItemId()))
                    .filter(source -> Objects.equals(position(source), position(inventory)))
                    .findFirst().orElse(null);
            if (matched == null) {
                ValidationCode error = requested.getTransactionCheckId() == null
                        ? ValidationCode.serial_validate_selection_position_mismatch
                        : ValidationCode.serial_validate_selection_transaction_mismatch;
                throw new BusinessException(error, code, requested.getTransactionCheckId());
            }
            remainingByLot.put(matched.getId(), remainingByLot.get(matched.getId()) - 1);
            result.computeIfAbsent(matched.getId(), ignored -> new ArrayList<>())
                    .add(inventory);
        }
        if (remainingByLot.values().stream().anyMatch(quantity -> quantity != 0)) {
            throw new BusinessException(
                    ValidationCode.serial_validate_selection_quantity_mismatch);
        }
        return result;
    }

    private Map<Long, String> loadRequestedLotCodes(
            RequestContext context,
            List<SerialDTO> requestedSerials,
            java.util.Collection<SerialInventory> inventories
    ) {
        boolean requiresLotCode = requestedSerials.stream()
                .filter(Objects::nonNull)
                .map(SerialDTO::getLotCode)
                .anyMatch(code -> code != null && !code.isBlank());
        if (!requiresLotCode) {
            return Map.of();
        }
        Set<Long> lotIds = inventories.stream().map(SerialInventory::getLotId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (lotIds.isEmpty()) {
            return Map.of();
        }
        return lotMasterRepository.findAllByCompanyIdAndIdIn(
                        context.getCompanyId(), lotIds).stream()
                .collect(Collectors.toMap(
                        LotMaster::getId,
                        LotMaster::getCode));
    }

    private void validateRequestedLotCode(
            SerialDTO requested,
            SerialInventory inventory,
            Map<Long, String> lotCodeById,
            String serialCode
    ) {
        String requestedLotCode = CodeValidator.normalizeCode(requested.getLotCode());
        if (requestedLotCode == null || requestedLotCode.isBlank()) {
            return;
        }
        String actualLotCode = CodeValidator.normalizeCode(lotCodeById.get(inventory.getLotId()));
        if (!requestedLotCode.equals(actualLotCode)) {
            throw new BusinessException(
                    ValidationCode.serial_validate_selection_position_mismatch,
                    serialCode);
        }
        requested.setLotCode(requestedLotCode);
    }

    /**
     * Cho phep quet ma noi bo hoac ma vat ly nha cung cap bang mot batch query.
     */
    private String requestedCode(SerialDTO requested) {
        String supplierCode = CodeValidator.normalizeCode(requested.getSupplierSerialCode());
        if (supplierCode != null && !supplierCode.isBlank()) {
            return supplierCode;
        }
        return CodeValidator.normalizeCode(requested.getSerialCode());
    }

    private void putRequestedAlias(
            Map<String, Serial> result,
            Set<String> requestedCodes,
            String rawCode,
            Serial serial
    ) {
        String code = CodeValidator.normalizeCode(rawCode);
        if (code == null || !requestedCodes.contains(code)) {
            return;
        }
        Serial previous = result.putIfAbsent(code, serial);
        if (previous != null && !Objects.equals(previous.getId(), serial.getId())) {
            throw new BusinessException(
                    ValidationCode.serial_validate_selection_serial_code_duplicate, code);
        }
    }

    private Long resolveRequestedTransaction(
            SerialDTO requested,
            Serial serial,
            SerialInventory inventory,
            Map<Long, InvTransaction> transactionById,
            Map<Long, ItemDTO> itemById,
            Map<Long, Map<SerialPosition, Integer>> remainingByTransaction
    ) {
        String requestedCode = requestedCode(requested);
        String itemCode = CodeValidator.normalizeCode(requested.getItemCode());
        if (itemCode != null && !itemCode.isBlank()) {
            ItemDTO inventoryItem = itemById.get(inventory.getItemId());
            if (inventoryItem == null || !itemCode.equals(CodeValidator.normalizeCode(
                    inventoryItem.getCode()))) {
                throw new BusinessException(
                        ValidationCode.serial_validate_selection_item_mismatch,
                        requestedCode, itemCode);
            }
            requested.setItemCode(itemCode);
        }
        if (!Objects.equals(serial.getItemId(), inventory.getItemId())) {
            throw new BusinessException(
                    ValidationCode.serial_validate_selection_item_mismatch,
                    requestedCode, itemCode);
        }
        SerialPosition position = position(inventory);
        if (requested.getTransactionCheckId() != null) {
            InvTransaction transaction = transactionById.get(requested.getTransactionCheckId());
            Integer remaining = remainingByTransaction
                    .getOrDefault(requested.getTransactionCheckId(), Map.of()).get(position);
            if (transaction == null || !Objects.equals(transaction.getItemId(), inventory.getItemId())
                    || remaining == null || remaining == 0) {
                throw new BusinessException(
                        ValidationCode.serial_validate_selection_transaction_mismatch,
                        requestedCode, requested.getTransactionCheckId());
            }
            return transaction.getId();
        }
        return transactionById.values().stream()
                .filter(transaction -> Objects.equals(transaction.getItemId(), inventory.getItemId()))
                .map(InvTransaction::getId)
                .filter(id -> remainingByTransaction.get(id).getOrDefault(position, 0) > 0)
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.serial_validate_selection_position_mismatch,
                        requestedCode));
    }

    /**
     * Chon ton cho create GI/GI-RET theo tat ca lot cua cac transaction.
     * Ket qua duoc nhom theo transaction ID de handler tao history DRAFT.
     */
    public Map<Long, List<SerialInventory>> selectByTransactions(
            RequestContext context,
            List<InvTransaction> transactions,
            Map<Long, ItemDTO> itemById
    ) {
        // Vi du mot GI co hai lot cung vi tri: gom quantity truoc khi query ton.
        Set<Long> trackedTransactionIds = transactions.stream()
                .filter(transaction -> SerialItemPolicy.requiresSerial(
                        transactionSupport.requireItem(transaction, itemById)))
                .map(InvTransaction::getId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (trackedTransactionIds.isEmpty()) {
            return Map.of();
        }

        Map<Long, List<LotTransaction>> lotsByTransaction = loadLotsByTransaction(
                context.getCompanyId(), trackedTransactionIds);
        List<LotTransaction> lots = lotsByTransaction.values().stream()
                .flatMap(List::stream)
                .sorted(Comparator.comparing(LotTransaction::getId))
                .toList();

        Map<Long, List<SerialInventory>> inventoriesByLot = allocate(context, lots);
        Map<Long, List<SerialInventory>> result = new HashMap<>();
        for (InvTransaction transaction : transactions) {
            if (!trackedTransactionIds.contains(transaction.getId())) {
                continue;
            }
            List<SerialInventory> selected = lotsByTransaction.get(transaction.getId()).stream()
                    .flatMap(lot -> inventoriesByLot.getOrDefault(lot.getId(), List.of()).stream())
                    .toList();
            int expected = transactionSupport.requireQuantity(transaction.getQuantity());
            if (selected.size() != expected) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_enough_inventory,
                        expected, selected.size());
            }
            result.put(transaction.getId(), selected);
        }
        return result;
    }

    /**
     * Kiem tra lai reservation khi approve ma khong chon serial moi.
     * Tat ca serial phai con dung item/lot/site/kho/location da giu luc create.
     */
    public Map<Long, List<SerialInventory>> selectReservedByTransactions(
            RequestContext context,
            List<InvTransaction> transactions,
            Map<Long, ItemDTO> itemById,
            List<SerialTransaction> reservations,
            List<SerialInventory> inventories
    ) {
        // Approve chi doi chieu serial da giu, tuyet doi khong tu chon serial khac.
        Map<Long, List<SerialTransaction>> reservationsByTransaction = new HashMap<>();
        for (SerialTransaction reservation : reservations) {
            if (reservation == null || reservation.getTransactionId() == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_issue_reservation_mismatch);
            }
            reservationsByTransaction.computeIfAbsent(
                    reservation.getTransactionId(), ignored -> new ArrayList<>()).add(reservation);
        }
        Map<Long, InvTransaction> trackedTransactionById = transactions.stream()
                .filter(transaction -> SerialItemPolicy.requiresSerialForExecution(
                        transaction, reservationsByTransaction.containsKey(transaction.getId())))
                .peek(transaction -> transactionSupport.requireItem(transaction, itemById))
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        if (trackedTransactionById.isEmpty()) {
            if (!reservations.isEmpty()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_issue_reservation_mismatch);
            }
            return Map.of();
        }

        Map<Long, List<LotTransaction>> lotsByTransaction = loadLotsByTransaction(
                context.getCompanyId(), trackedTransactionById.keySet());
        if (reservationsByTransaction.keySet().stream()
                .anyMatch(id -> !trackedTransactionById.containsKey(id))) {
            throw new BusinessException(
                    ValidationCode.serial_validate_issue_reservation_mismatch);
        }

        Map<Long, SerialInventory> inventoryBySerialId = new HashMap<>();
        for (SerialInventory inventory : inventories) {
            if (inventory.getSerialId() == null
                    || inventoryBySerialId.put(inventory.getSerialId(), inventory) != null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_issue_reservation_mismatch);
            }
        }

        Set<Long> usedSerialIds = new HashSet<>();
        Map<Long, List<SerialInventory>> result = new HashMap<>();
        for (InvTransaction transaction : trackedTransactionById.values()) {
            int expected = transactionSupport.requireQuantity(transaction.getQuantity());
            List<SerialTransaction> transactionReservations = reservationsByTransaction
                    .getOrDefault(transaction.getId(), List.of());
            if (transactionReservations.size() != expected) {
                throw new BusinessException(
                        ValidationCode.serial_validate_issue_reservation_mismatch,
                        transaction.getId(), expected, transactionReservations.size());
            }

            Map<SerialPosition, Integer> expectedByPosition = new HashMap<>();
            for (LotTransaction lot : lotsByTransaction.get(transaction.getId())) {
                expectedByPosition.merge(
                        position(lot), transactionSupport.requireQuantity(lot.getQuantity()),
                        Integer::sum);
            }
            List<SerialInventory> selected = new ArrayList<>(expected);
            for (SerialTransaction reservation : transactionReservations) {
                Long serialId = reservation.getSerialId();
                SerialInventory inventory = inventoryBySerialId.get(serialId);
                if (serialId == null || !usedSerialIds.add(serialId)
                        || inventory == null || !matchesReservation(
                        context.getCompanyId(), transaction, reservation, inventory)) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_inventory_position_changed,
                            serialId);
                }
                SerialPosition reservedPosition = position(reservation);
                Integer remaining = expectedByPosition.get(reservedPosition);
                if (remaining == null || remaining == 0) {
                    throw new BusinessException(
                            ValidationCode.serial_validate_issue_reservation_mismatch,
                            transaction.getId(), expected, transactionReservations.size());
                }
                expectedByPosition.put(reservedPosition, remaining - 1);
                selected.add(inventory);
            }
            if (expectedByPosition.values().stream().anyMatch(remaining -> remaining != 0)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_issue_reservation_mismatch,
                        transaction.getId(), expected, transactionReservations.size());
            }
            result.put(transaction.getId(), selected);
        }
        return result;
    }

    /**
     * Chon ton theo tung source lot cho TRANSFER co mot hoac nhieu cap lot.
     */
    public Map<Long, List<SerialInventory>> selectByLots(
            RequestContext context,
            List<LotTransaction> lots
    ) {
        // TRANSFER nhieu cap lot nhan ket qua theo source lot ID.
        return allocate(context, lots);
    }

    private Map<Long, List<SerialInventory>> allocate(
            RequestContext context,
            List<LotTransaction> lots
    ) {
        // Gom cac lot trung vi tri thanh mot nhu cau de chi query DB mot lan.
        Map<SerialPosition, Integer> quantityByPosition = new LinkedHashMap<>();
        for (LotTransaction lot : lots) {
            quantityByPosition.merge(
                    position(lot), transactionSupport.requireQuantity(lot.getQuantity()),
                    Integer::sum);
        }
        List<AvailabilityRequest> requests = quantityByPosition.entrySet().stream()
                .map(entry -> new AvailabilityRequest(
                        entry.getKey().itemId(), entry.getKey().lotId(),
                        entry.getKey().siteId(), entry.getKey().warehouseId(),
                        entry.getKey().locationId(), entry.getValue()))
                .toList();
        Map<SerialPosition, ArrayDeque<SerialInventory>> availableByPosition =
                serialInventoryCustomRepository.findAvailableInventories(context, requests)
                        .stream()
                        .sorted(Comparator.comparing(SerialInventory::getId))
                        .collect(Collectors.groupingBy(
                                this::position,
                                Collectors.toCollection(ArrayDeque::new)));

        // Phan bo tu queue trong bo nho; khong query them cho tung lot.
        Map<Long, List<SerialInventory>> result = new HashMap<>();
        for (LotTransaction lot : lots) {
            int expected = transactionSupport.requireQuantity(lot.getQuantity());
            Deque<SerialInventory> available = availableByPosition
                    .getOrDefault(position(lot), new ArrayDeque<>());
            List<SerialInventory> selected = new ArrayList<>(expected);
            while (selected.size() < expected && !available.isEmpty()) {
                selected.add(available.removeFirst());
            }
            if (selected.size() != expected) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_enough_inventory,
                        expected, selected.size());
            }
            result.put(lot.getId(), selected);
        }
        return result;
    }

    private Map<Long, List<LotTransaction>> loadLotsByTransaction(
            Long companyId,
            Set<Long> transactionIds
    ) {
        Map<Long, List<LotTransaction>> result = lotTransactionRepository
                .findAllByCompanyIdAndInvTransactionIdIn(companyId, transactionIds)
                .stream()
                .collect(Collectors.groupingBy(LotTransaction::getInvTransactionId));
        for (Long transactionId : transactionIds) {
            if (result.getOrDefault(transactionId, List.of()).isEmpty()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_not_found_lot_transaction,
                        transactionId);
            }
        }
        return result;
    }

    private boolean matchesReservation(
            Long companyId,
            InvTransaction transaction,
            SerialTransaction reservation,
            SerialInventory inventory
    ) {
        return Objects.equals(companyId, inventory.getCompanyId())
                && Objects.equals(transaction.getId(), reservation.getTransactionId())
                && Objects.equals(transaction.getItemId(), reservation.getItemId())
                && Objects.equals(transaction.getItemId(), inventory.getItemId())
                && Objects.equals(position(reservation), position(inventory))
                && SerialInventoryState.AVAILABLE.getValue().equals(inventory.getState())
                && inventory.getQuantity() != null
                && inventory.getQuantity().compareTo(BigDecimal.ONE) == 0;
    }

    private SerialPosition position(LotTransaction lot) {
        return new SerialPosition(
                lot.getItemId(), transactionSupport.normalizeLotId(lot.getLotId()), lot.getSiteId(),
                lot.getWarehouseId(), lot.getLocationId());
    }

    private SerialPosition position(SerialInventory inventory) {
        return new SerialPosition(
                inventory.getItemId(), transactionSupport.normalizeLotId(inventory.getLotId()),
                inventory.getSiteId(),
                inventory.getWarehouseId(), inventory.getLocationId());
    }

    private SerialPosition position(SerialTransaction history) {
        return new SerialPosition(
                history.getItemId(), transactionSupport.normalizeLotId(history.getLotId()),
                history.getSiteId(),
                history.getWarehouseId(), history.getLocationId());
    }

}
