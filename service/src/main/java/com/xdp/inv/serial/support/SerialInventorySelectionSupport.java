package com.xdp.inv.serial.support;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo.AvailabilityRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialInventoryState;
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
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;

    /**
     * Chon ton cho create GI/GI-RET theo tat ca lot cua cac transaction.
     * Ket qua duoc nhom theo transaction ID de handler tao history DRAFT.
     */
    public Map<Long, List<SerialInventory>> selectByTransactions(
            RequestContext context,
            List<InvTransaction> transactions,
            Map<Long, Item> itemById
    ) {
        // Vi du mot GI co hai lot cung vi tri: gom quantity truoc khi query ton.
        Set<Long> trackedTransactionIds = transactions.stream()
                .filter(transaction -> Boolean.TRUE.equals(
                        transactionSupport.requireItem(transaction, itemById).getSerialRequired()))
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
            Map<Long, Item> itemById,
            List<InvTransactionSerial> reservations,
            List<SerialInventory> inventories
    ) {
        // Approve chi doi chieu serial da giu, tuyet doi khong tu chon serial khac.
        Map<Long, InvTransaction> trackedTransactionById = transactions.stream()
                .filter(transaction -> Boolean.TRUE.equals(
                        transactionSupport.requireItem(transaction, itemById).getSerialRequired()))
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
        Map<Long, List<InvTransactionSerial>> reservationsByTransaction = new HashMap<>();
        for (InvTransactionSerial reservation : reservations) {
            if (reservation == null || reservation.getTransactionId() == null) {
                throw new BusinessException(
                        ValidationCode.serial_validate_issue_reservation_mismatch);
            }
            reservationsByTransaction.computeIfAbsent(
                    reservation.getTransactionId(), ignored -> new ArrayList<>()).add(reservation);
        }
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
            List<InvTransactionSerial> transactionReservations = reservationsByTransaction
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
            for (InvTransactionSerial reservation : transactionReservations) {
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

    /** Chon ton theo tung source lot cho TRANSFER co mot hoac nhieu cap lot. */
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
            InvTransactionSerial reservation,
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

    private SerialPosition position(InvTransactionSerial history) {
        return new SerialPosition(
                history.getItemId(), transactionSupport.normalizeLotId(history.getLotId()),
                history.getSiteId(),
                history.getWarehouseId(), history.getLocationId());
    }

    private record SerialPosition(
            Long itemId,
            Long lotId,
            Long siteId,
            Long warehouseId,
            Long locationId
    ) {
    }
}
