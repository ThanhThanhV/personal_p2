package com.xdp.inv.serial.service.transfer;

import com.xdp.inv.model.InvTransactionSerial;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo.InventoryMove;
import com.xdp.inv.serial.service.support.SerialReservationSupport;
import com.xdp.inv.serial.service.support.SerialTransactionSupport;
import com.xdp.inv.serial.service.transfer.TransferSerialPlanningService.TransferPair;
import com.xdp.inv.serial.service.transfer.TransferSerialPlanningService.TransferPlan;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialInventoryState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Duyet serial TRANSFER bang reservation DRAFT hien tai.
 *
 * <p>Khong xoa reservation roi chon lai. Service kiem tra route nguon-dich va
 * snapshot inventory, sau do move inventory va activate history bang hai batch.
 * Callback lap duoc bo qua neu header da co history ACTIVE.</p>
 *
 * <p>Neu mot batch cap nhat thieu dong do race condition, exception duoc nem ra
 * de Spring rollback ca move inventory, posting lot va trang thai chung tu.</p>
 */
@Service
@RequiredArgsConstructor
public class TransferSerialApprovalService {

    private final TransferSerialPlanningService planningService;
    private final SerialTransactionSupport transactionSupport;
    private final SerialReservationSupport reservationSupport;
    private final InvTransactionSerialRepo transactionSerialRepository;
    private final SerialInventoryRepo serialInventoryRepository;
    private final SerialInventoryCustomRepo serialInventoryCustomRepository;
    private final EntityManager entityManager;

    public void approve(RequestContext context, Long headerId) {
        // ACTIVE ton tai nghia la callback nay da duoc xu ly thanh cong truoc do.
        List<InvTransactionSerial> activeHistories = transactionSerialRepository
                .findByCompanyIdAndHeaderIdAndState(
                        context.getCompanyId(), headerId, SerialState.ACTIVE.getValue());
        if (!activeHistories.isEmpty()) {
            return;
        }

        TransferPlan plan = planningService.load(context, headerId);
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
        reservations.forEach(entityManager::detach);
        inventories.forEach(entityManager::detach);

        // Validation hoan tat truoc khi batch dau tien thay doi inventory.
        List<InventoryMove> moves = validateAndBuildMoves(
                context, headerId, plan, reservations, inventories);
        if (!moves.isEmpty()) {
            int moved = serialInventoryCustomRepository.moveAvailableInventories(context, moves);
            if (moved != moves.size()) {
                throw new BusinessException(
                        ValidationCode.serial_validate_inventory_position_changed,
                        moves.getFirst().serialId());
            }
        }
        int activated = serialInventoryCustomRepository.activateTransactionSerials(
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
            List<InvTransactionSerial> reservations,
            List<SerialInventory> inventories
    ) {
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
        for (InvTransactionSerial reservation : reservations) {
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

    private boolean matchesInventory(
            Long companyId,
            TransferRoute route,
            SerialInventory inventory
    ) {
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

    private TransferRoute route(InvTransactionSerial history) {
        return new TransferRoute(
                history.getTransactionId(), history.getItemId(),
                transactionSupport.normalizeLotId(history.getLotId()),
                history.getSiteId(), history.getWarehouseId(), history.getLocationId(),
                transactionSupport.normalizeLotId(history.getToLotId()),
                history.getToSiteId(), history.getToWarehouseId(), history.getToLocationId());
    }

    private record TransferRoute(
            Long transactionId,
            Long itemId,
            Long sourceLotId,
            Long sourceSiteId,
            Long sourceWarehouseId,
            Long sourceLocationId,
            Long targetLotId,
            Long targetSiteId,
            Long targetWarehouseId,
            Long targetLocationId
    ) {
    }
}
