package com.xdp.inv.serial.handler.transfer;

import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.custom.InventoryMove;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.AbstractSerialLifecycleHandler;
import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.inv.serial.support.SerialInventorySelectionSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.SerialDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialInventoryState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Handler quan ly tron ven vong doi serial cua TRANSFER.
 *
 * <p>Mot transaction co the co nhieu cap lot. Planner kiem tra va ghep cac cap
 * lot theo tap; handler giu serial, kiem tra snapshot va di chuyen inventory
 * bang batch trong cung transaction nghiep vu.</p>
 */
@Component
@RequiredArgsConstructor
public class TransferSerialHandler extends AbstractSerialLifecycleHandler {

    private final TransferSerialPlanner planner;
    private final SerialInventorySelectionSupport selectionSupport;
    private final SerialTransactionSupport transactionSupport;
    private final SerialReservationSupport reservationSupport;
    private final SerialTransactionRepo serialTransactionRepository;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;
    private final EntityManager entityManager;

    @Override
    public SerialOperation operation() {
        return SerialOperation.TRANSFER;
    }

    @Override
    protected void create(RequestContext context, Long headerId) {
        create(context, headerId, List.of());
    }

    /** Import/API co the gui danh sach serial dich danh; neu rong thi tu chon theo bucket nguon. */
    @Override
    protected void create(SerialCommand command) {
        create(command.context(), command.header().getId(), command.header().getSerials());
    }

    private void create(
            RequestContext context,
            Long headerId,
            List<SerialDTO> requestedSerials
    ) {
        // Vi du mot transaction quantity=2 co hai cap lot quantity=1:
        // LOT-A -> LOT-B giu SN001, LOT-C -> LOT-D giu SN002.
        // History DRAFT luu ca vi tri nguon va dich; inventory van nam tai nguon.
        reservationSupport.release(context, headerId);
        TransferPlan plan = planner.load(context, headerId);
        List<LotTransaction> sourceLots = plan.pairs().stream()
                .map(TransferPair::source).toList();
        Map<Long, List<SerialInventory>> inventoriesBySourceLot = requestedSerials == null
                || requestedSerials.isEmpty()
                ? selectionSupport.selectByLots(context, sourceLots)
                : selectionSupport.selectRequestedByTransferLots(
                        context, sourceLots, requestedSerials);
        List<SerialTransaction> reservations = new ArrayList<>();
        for (TransferPair pair : plan.pairs()) {
            for (SerialInventory inventory : inventoriesBySourceLot
                    .getOrDefault(pair.source().getId(), List.of())) {
                reservations.add(SerialTransaction.ofTransfer(
                        inventory, pair.source(), pair.target(), headerId,
                        SerialState.DRAFT.getValue()));
            }
        }
        reservationSupport.reserveOutbound(context, reservations);
    }

    @Override
    protected void update(RequestContext context, Long headerId) {
        // Vi du doi dich LOT-B sang LOT-E: tao lai reservation de toLotId la LOT-E.
        // Ke hoach dich co the doi nen can tao lai toan bo reservation cua header.
        create(context, headerId);
    }

    @Override
    protected void update(SerialCommand command) {
        create(command);
    }

    @Override
    protected void cancel(RequestContext context, Long headerId) {
        // Vi du dang giu SN001 tai LOT-A: cancel chi xoa DRAFT, SN001 van o LOT-A.
        // TRANSFER khong co DOCUMENT-CANCEL trong nghiep vu hien tai.
        reservationSupport.release(context, headerId);
    }

    @Override
    protected void approve(RequestContext context, Long headerId) {
        // Approve vi du tren se move SN001 A->B va SN002 C->D bang mot batch,
        // sau do activate toan bo history. History ACTIVE chan callback lap.
        List<SerialTransaction> activeHistories = serialTransactionRepository
                .findByCompanyIdAndHeaderIdAndState(
                        context.getCompanyId(), headerId, SerialState.ACTIVE.getValue());
        if (!activeHistories.isEmpty()) {
            return;
        }

        List<SerialTransaction> reservations = reservationSupport.loadDrafts(
                context.getCompanyId(), headerId);
        Set<Long> reservedTransactionIds = reservations.stream()
                .map(SerialTransaction::getTransactionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        TransferPlan plan = planner.loadForExecution(
                context, headerId, reservedTransactionIds);
        Set<Long> serialIds = reservations.stream()
                .map(SerialTransaction::getSerialId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<SerialInventory> inventories = serialIds.isEmpty()
                ? List.of()
                : serialInventoryRepository.findByCompanyIdAndSerialIdIn(
                        context.getCompanyId(), serialIds);
        reservations.forEach(entityManager::detach);
        inventories.forEach(entityManager::detach);

        // Hoan tat validation truoc khi batch dau tien thay doi inventory.
        List<InventoryMove> moves = validateAndBuildMoves(
                context, headerId, plan, reservations, inventories);
        if (!moves.isEmpty()) {
            // Mot dong move thieu nghia la serial da bi request khac doi vi tri.
            int moved = serialInventoryCustomRepository.moveAvailableInventories(context, moves);
            if (moved != moves.size()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_inventory_position_changed,
                        moves.getFirst().serialId());
            }
        }
        int activated = serialInventoryCustomRepository.activateSerialTransactions(
                context, reservations);
        if (activated != reservations.size()) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transfer_reservation_mismatch,
                    headerId);
        }
    }

    private List<InventoryMove> validateAndBuildMoves(
            RequestContext context,
            Long headerId,
            TransferPlan plan,
            List<SerialTransaction> reservations,
            List<SerialInventory> inventories
    ) {
        // Gom quantity theo route de ho tro mot transaction co nhieu cap lot.
        Map<TransferRoute, Integer> expectedByRoute = new HashMap<>();
        for (TransferPair pair : plan.pairs()) {
            expectedByRoute.merge(route(pair), pair.quantity(), Integer::sum);
        }
        int expectedQuantity = expectedByRoute.values().stream()
                .mapToInt(Integer::intValue)
                .sum();
        if (reservations.size() != expectedQuantity) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transfer_reservation_mismatch,
                    headerId);
        }

        Map<Long, SerialInventory> inventoryBySerialId = inventories.stream()
                .collect(Collectors.toMap(SerialInventory::getSerialId, Function.identity()));
        Set<Long> usedSerialIds = new HashSet<>();
        List<InventoryMove> moves = new ArrayList<>(reservations.size());
        for (SerialTransaction reservation : reservations) {
            Long serialId = reservation.getSerialId();
            TransferRoute route = route(reservation);
            Integer remaining = expectedByRoute.get(route);
            SerialInventory inventory = inventoryBySerialId.get(serialId);
            if (!Objects.equals(context.getCompanyId(), reservation.getCompanyId())
                    || !Objects.equals(headerId, reservation.getHeaderId())
                    || serialId == null
                    || !usedSerialIds.add(serialId)
                    || remaining == null
                    || remaining == 0
                    || !matchesInventory(context.getCompanyId(), route, inventory)) {
                throw new BusinessException(
                        ValidationCode.serial_validate_transfer_reservation_mismatch,
                        headerId);
            }
            expectedByRoute.put(route, remaining - 1);
            moves.add(new InventoryMove(
                    inventory.getId(), serialId, inventory.getItemId(),
                    transactionSupport.normalizeLotId(inventory.getLotId()),
                    inventory.getSiteId(), inventory.getWarehouseId(), inventory.getLocationId(),
                    route.targetLotId(), route.targetSiteId(), route.targetWarehouseId(),
                    route.targetLocationId()));
        }
        if (expectedByRoute.values().stream().anyMatch(remaining -> remaining != 0)) {
            throw new BusinessException(
                    ValidationCode.serial_validate_transfer_reservation_mismatch,
                    headerId);
        }
        return moves;
    }

    private boolean matchesInventory(Long companyId, TransferRoute route, SerialInventory inventory) {
        return inventory != null
                && Objects.equals(companyId, inventory.getCompanyId())
                && Objects.equals(route.itemId(), inventory.getItemId())
                && Objects.equals(route.sourceLotId(),
                        transactionSupport.normalizeLotId(inventory.getLotId()))
                && Objects.equals(route.sourceSiteId(), inventory.getSiteId())
                && Objects.equals(route.sourceWarehouseId(), inventory.getWarehouseId())
                && Objects.equals(route.sourceLocationId(), inventory.getLocationId())
                && SerialInventoryState.AVAILABLE.getValue().equals(inventory.getState())
                && inventory.getQuantity() != null
                && inventory.getQuantity().compareTo(BigDecimal.ONE) == 0;
    }

    private TransferRoute route(TransferPair pair) {
        return new TransferRoute(
                pair.source().getInvTransactionId(), pair.source().getItemId(),
                transactionSupport.normalizeLotId(pair.source().getLotId()),
                pair.source().getSiteId(), pair.source().getWarehouseId(),
                pair.source().getLocationId(),
                transactionSupport.normalizeLotId(pair.target().getLotId()),
                pair.target().getSiteId(), pair.target().getWarehouseId(),
                pair.target().getLocationId());
    }

    private TransferRoute route(SerialTransaction history) {
        return new TransferRoute(
                history.getTransactionId(), history.getItemId(),
                transactionSupport.normalizeLotId(history.getLotId()),
                history.getSiteId(), history.getWarehouseId(), history.getLocationId(),
                transactionSupport.normalizeLotId(history.getToLotId()),
                history.getToSiteId(), history.getToWarehouseId(), history.getToLocationId());
    }

}
