package com.xdp.inv.wms.operation.service.transfer;

import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemLocationHistory;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.ItemLocationHistoryRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTransferExecution;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Ghi chuyển động vật lý nguồn -> đích cho từng delta của TRANSFER task. */
@Service
@RequiredArgsConstructor
public class TransferLocationMovementService {

    private final ItemLocationRepo itemLocationRepo;
    private final ItemLocationHistoryRepo historyRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final LotTransactionRepo lotTransactionRepo;

    @Transactional
    public void move(
            RequestContext context,
            WmsTask task,
            List<WmsTransferExecution> executions
    ) {
        move(context, task, executions, false);
    }

    /**
     * Hoàn tác movement vật lý của TRN chưa posting.
     *
     * <p>Chỉ Phase 4 cancellation gọi hàm này dưới Redis lock của task, header
     * và cả hai khóa item_location.</p>
     */
    @Transactional
    public void putBack(
            RequestContext context,
            WmsTask task,
            List<WmsTransferExecution> executions
    ) {
        move(context, task, executions, true);
    }

    private void move(
            RequestContext context,
            WmsTask task,
            List<WmsTransferExecution> executions,
            boolean reverse
    ) {
        if (executions == null || executions.isEmpty()) {
            return;
        }

        Set<Long> siteIds = executions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getSourceSiteId(),
                        execution.getTargetSiteId()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> warehouseIds = executions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getSourceWarehouseId(),
                        execution.getTargetWarehouseId()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> locationIds = executions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getSourceLocationId(),
                        execution.getTargetLocationId()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> itemIds = executions.stream()
                .map(WmsTransferExecution::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, WarehouseLocation> locations;
        try (Stream<WarehouseLocation> stream =
                     warehouseLocationRepo.streamAllByCompanyIdAndIdIn(
                             context.getCompanyId(),
                             locationIds
                     )) {
            locations = stream.collect(Collectors.toMap(
                    WarehouseLocation::getId,
                    Function.identity()
            ));
        }

        Map<String, ItemLocation> stocks;
        try (Stream<ItemLocation> stream =
                     itemLocationRepo
                             .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                                     context.getCompanyId(),
                                     siteIds,
                                     warehouseIds,
                                     locationIds,
                                     itemIds
                             )) {
            stocks = stream.collect(Collectors.toMap(
                    this::key,
                    Function.identity(),
                    (left, ignored) -> left,
                    HashMap::new
            ));
        }

        Set<Long> lotTransactionIds = executions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getSourceLotTransactionId(),
                        execution.getTargetLotTransactionId()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, LotTransaction> lotTransactions = lotTransactionIds.isEmpty()
                ? Map.of()
                : lotTransactionRepo
                        .findAllByCompanyIdAndIdIn(context.getCompanyId(), lotTransactionIds)
                        .stream()
                        .collect(Collectors.toMap(LotTransaction::getId, Function.identity()));

        List<ItemLocationHistory> histories = new ArrayList<>();
        Set<String> touched = new LinkedHashSet<>();
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();

        for (WmsTransferExecution execution : executions) {
            validateExecutionLocations(execution, locations);
            MovementLeg movement = reverse
                    ? MovementLeg.reverse(execution)
                    : MovementLeg.forward(execution);

            String sourceKey = key(
                    movement.sourceSiteId(),
                    movement.sourceWarehouseId(),
                    movement.sourceLocationId(),
                    movement.sourceLotId(),
                    execution.getItemId()
            );
            ItemLocation source = stocks.get(sourceKey);
            BigDecimal quantity = safe(execution.getQuantity());
            if (source == null
                    || movableQuantity(source).compareTo(quantity) < 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .item_location_validate_not_enough_on_hand
                );
            }

            apply(source, quantity.negate());
            touched.add(sourceKey);
            histories.add(history(
                    context,
                    task,
                    execution,
                    source,
                    quantity,
                    ApplicationConstants.Command.DECREASE.name(),
                    now,
                    reverse,
                    lotTransactions.get(reverse
                            ? execution.getTargetLotTransactionId()
                            : execution.getSourceLotTransactionId())
            ));

            String targetKey = key(
                    movement.targetSiteId(),
                    movement.targetWarehouseId(),
                    movement.targetLocationId(),
                    movement.targetLotId(),
                    execution.getItemId()
            );
            WarehouseLocation targetLocation =
                    locations.get(movement.targetLocationId());
            ItemLocation target = stocks.computeIfAbsent(
                    targetKey,
                    ignored -> ItemLocation.builder()
                            .id(SnowflakeId.getInstance().nextId())
                            .companyId(context.getCompanyId())
                            .siteId(movement.targetSiteId())
                            .warehouseId(movement.targetWarehouseId())
                            .locationId(movement.targetLocationId())
                            .itemId(source.getItemId())
                            .lotId(movement.targetLotId())
                            .locationType(targetLocation.getType())
                            .unit(source.getUnit())
                            .onHand(BigDecimal.ZERO)
                            .allocated(BigDecimal.ZERO)
                            .available(BigDecimal.ZERO)
                            .status(ApplicationConstants.STATUS_ACTIVE)
                            .build()
            );
            apply(target, quantity);
            touched.add(targetKey);
            histories.add(history(
                    context,
                    task,
                    execution,
                    target,
                    quantity,
                    ApplicationConstants.Command.INCREASE.name(),
                    now,
                    reverse,
                    lotTransactions.get(reverse
                            ? execution.getSourceLotTransactionId()
                            : execution.getTargetLotTransactionId())
            ));
        }

        itemLocationRepo.saveAll(touched.stream().map(stocks::get).toList());
        historyRepo.saveAll(histories);
    }

    private void validateExecutionLocations(
            WmsTransferExecution execution,
            Map<Long, WarehouseLocation> locations
    ) {
        WarehouseLocation source = locations.get(execution.getSourceLocationId());
        WarehouseLocation target = locations.get(execution.getTargetLocationId());
        boolean valid = source != null
                && target != null
                && Boolean.TRUE.equals(source.getIsLeaf())
                && Boolean.TRUE.equals(target.getIsLeaf())
                && Objects.equals(
                        source.getWarehouseId(),
                        execution.getSourceWarehouseId()
                )
                && Objects.equals(
                        target.getWarehouseId(),
                        execution.getTargetWarehouseId()
                );
        if (!valid) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .warehouse_location_validate_invalid_leaf
            );
        }
    }

    private void apply(ItemLocation stock, BigDecimal delta) {
        BigDecimal onHand = safe(stock.getOnHand()).add(delta);
        if (onHand.signum() < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .item_location_validate_not_enough_on_hand
            );
        }
        stock.setOnHand(onHand);
        stock.setAvailable(onHand.subtract(safe(stock.getAllocated())));
    }

    private ItemLocationHistory history(
            RequestContext context,
            WmsTask task,
            WmsTransferExecution execution,
            ItemLocation stock,
            BigDecimal quantity,
            String command,
            Instant transDate,
            boolean cancelled,
            LotTransaction lotTransaction
    ) {
        return ItemLocationHistory.builder()
                .itemLocationId(stock.getId())
                .companyId(context.getCompanyId())
                .siteId(stock.getSiteId())
                .warehouseId(stock.getWarehouseId())
                .locationId(stock.getLocationId())
                .itemId(stock.getItemId())
                .lotId(stock.getLotId())
                .invHeaderId(execution.getInvHeaderId())
                .invTransactionId(lotTransaction != null ? lotTransaction.getInvTransactionId() : null)
                .lotTransactionId(lotTransaction != null ? lotTransaction.getId() : null)
                .transType(ApplicationConstants.WmsTaskType.TRANSFER.getCode())
                .unit(stock.getUnit())
                .transDate(transDate)
                .quantity(quantity)
                .onHand(stock.getOnHand())
                .allocated(stock.getAllocated())
                .available(stock.getAvailable())
                .command(command)
                .refHeaderCode(task.getCode())
                .refId(execution.getSourceLotTransactionId())
                .cancelled(cancelled)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .isNew(true)
                .build();
    }

    private String key(ItemLocation stock) {
        return key(
                stock.getSiteId(),
                stock.getWarehouseId(),
                stock.getLocationId(),
                stock.getLotId(),
                stock.getItemId()
        );
    }

    private String key(
            Long siteId,
            Long warehouseId,
            Long locationId,
            Long lotId,
            Long itemId
    ) {
        return String.join(
                ":",
                Objects.toString(siteId, "0"),
                Objects.toString(warehouseId, "0"),
                Objects.toString(locationId, "0"),
                Objects.toString(itemId, "0"),
                Objects.toString(lotId, "0")
        );
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private BigDecimal movableQuantity(ItemLocation stock) {
        return safe(stock.getOnHand()).subtract(safe(stock.getAllocated()));
    }

    private record MovementLeg(
            Long sourceSiteId,
            Long sourceWarehouseId,
            Long sourceLocationId,
            Long sourceLotId,
            Long targetSiteId,
            Long targetWarehouseId,
            Long targetLocationId,
            Long targetLotId
    ) {
        private static MovementLeg forward(WmsTransferExecution execution) {
            return new MovementLeg(
                    execution.getSourceSiteId(),
                    execution.getSourceWarehouseId(),
                    execution.getSourceLocationId(),
                    execution.getSourceLotId(),
                    execution.getTargetSiteId(),
                    execution.getTargetWarehouseId(),
                    execution.getTargetLocationId(),
                    execution.getTargetLotId()
            );
        }

        private static MovementLeg reverse(WmsTransferExecution execution) {
            return new MovementLeg(
                    execution.getTargetSiteId(),
                    execution.getTargetWarehouseId(),
                    execution.getTargetLocationId(),
                    execution.getTargetLotId(),
                    execution.getSourceSiteId(),
                    execution.getSourceWarehouseId(),
                    execution.getSourceLocationId(),
                    execution.getSourceLotId()
            );
        }
    }
}
