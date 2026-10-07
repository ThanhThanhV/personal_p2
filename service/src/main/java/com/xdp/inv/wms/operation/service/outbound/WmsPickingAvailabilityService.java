package com.xdp.inv.wms.operation.service.outbound;

import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.request.dto.WmsPickingLocationOptionDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineRefDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tính nguồn hàng vật lý còn có thể phân bổ cho Picking.
 *
 * <p>Service này chỉ đọc {@code item_location} và các kế hoạch/execution Picking.
 * Nó không thay đổi reservation chính thức của REQ-GI trong
 * {@code item_warehouse}.</p>
 */
@Service
@RequiredArgsConstructor
public class WmsPickingAvailabilityService {

    private final ItemLocationRepo itemLocationRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final LotMasterRepo lotMasterRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final WmsPickingExecutionRepo pickingExecutionRepo;

    @Transactional(readOnly = true)
    public void applyLocationOptions(
            RequestContext context,
            List<WmsRequestLineRefDTO> lines
    ) {
        Set<Long> siteIds = lines.stream()
                .map(WmsRequestLineRefDTO::getSiteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> warehouseIds = lines.stream()
                .map(WmsRequestLineRefDTO::getWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> itemIds = lines.stream()
                .map(WmsRequestLineRefDTO::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (siteIds.isEmpty() || warehouseIds.isEmpty() || itemIds.isEmpty()) {
            lines.forEach(line -> line.setLocationOptions(List.of()));
            return;
        }

        List<PhysicalStockCandidate> physicalStocks = aggregatePhysicalStocks(loadPhysicalStocks(
                context,
                siteIds,
                warehouseIds,
                itemIds
        ));
        Map<PickingLocationKey, BigDecimal> remainingPhysical = physicalStocks.stream()
                .collect(Collectors.toMap(
                        PhysicalStockCandidate::key,
                        PhysicalStockCandidate::available,
                        BigDecimal::add,
                        LinkedHashMap::new
                ));

        subtractOpenPlans(
                context,
                siteIds,
                warehouseIds,
                itemIds,
                remainingPhysical
        );
        subtractPickedNotIssued(context, itemIds, remainingPhysical);

        // Ngân sách gợi ý được tách khỏi tồn khả dụng thực tế. Việc dựng response
        // không được làm physicalAvailable của các dòng phía sau bị giảm giả.
        Map<PickingLocationKey, BigDecimal> remainingSuggestion =
                new LinkedHashMap<>(remainingPhysical);

        Map<Long, WarehouseLocation> locationById = loadLocations(
                context,
                physicalStocks
        );
        Map<Long, LotMaster> lotById = loadLots(context, physicalStocks);

        for (WmsRequestLineRefDTO line : lines) {
            BigDecimal remainingToPlan = BigDecimal.valueOf(
                    Optional.ofNullable(line.getRemainingToPlan()).orElse(0D)
            );
            List<WmsPickingLocationOptionDTO> options = new ArrayList<>();

            for (PhysicalStockCandidate stock : physicalStocks) {
                if (!matches(line, stock)) {
                    continue;
                }

                PickingLocationKey key = stock.key();
                BigDecimal physicalAvailable = remainingPhysical.getOrDefault(
                        key,
                        BigDecimal.ZERO
                );
                if (physicalAvailable.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    continue;
                }

                BigDecimal suggestionAvailable = remainingSuggestion.getOrDefault(
                        key,
                        BigDecimal.ZERO
                );
                BigDecimal suggested = remainingToPlan
                        .min(suggestionAvailable)
                        .max(BigDecimal.ZERO);
                options.add(WmsPickingLocationOptionDTO.from(
                        stock.key().locationId(),
                        stock.locationType(),
                        stock.key().lotId(),
                        stock.locationLotCode(),
                        stock.onHand(),
                        stock.key().locationId() != null ? locationById.get(stock.key().locationId()) : null,
                        stock.key().lotId() != null ? lotById.get(stock.key().lotId()) : null,
                        physicalAvailable,
                        suggested
                ));

                remainingSuggestion.put(
                        key,
                        suggestionAvailable.subtract(suggested).max(BigDecimal.ZERO)
                );
                remainingToPlan = remainingToPlan.subtract(suggested);
            }

            line.setLocationOptions(options);
        }
    }

    private List<ItemLocation> loadPhysicalStocks(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> itemIds
    ) {
        try (Stream<ItemLocation> stream = itemLocationRepo
                .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                        context.getCompanyId(),
                        siteIds,
                        warehouseIds,
                        itemIds
                )) {
            return stream
                    .filter(stock -> stock.getLocationId() != null
                            && safe(stock.getAvailable())
                            .compareTo(ApplicationConstants.EPSILON) > 0)
                    .sorted(Comparator.comparing(ItemLocation::getLocationId)
                            .thenComparing(ItemLocation::getLotId, Comparator.nullsFirst(Comparator.naturalOrder())))
                    .toList();
        }
    }

    private List<PhysicalStockCandidate> aggregatePhysicalStocks(
            List<ItemLocation> physicalStocks
    ) {
        Map<PickingLocationKey, PhysicalStockCandidate> result = new LinkedHashMap<>();

        for (ItemLocation stock : physicalStocks) {
            PickingLocationKey key = toKey(stock);
            PhysicalStockCandidate current = result.get(key);
            if (current == null) {
                result.put(key, new PhysicalStockCandidate(
                        key,
                        stock.getLocationType(),
                        stock.getLocationLotCode(),
                        safe(stock.getOnHand()),
                        safe(stock.getAvailable())
                ));
                continue;
            }

            result.put(key, new PhysicalStockCandidate(
                    key,
                    current.locationType() != null
                            ? current.locationType()
                            : stock.getLocationType(),
                    current.locationLotCode() != null
                            ? current.locationLotCode()
                            : stock.getLocationLotCode(),
                    current.onHand().add(safe(stock.getOnHand())),
                    current.available().add(safe(stock.getAvailable()))
            ));
        }

        return result.values().stream()
                .sorted(Comparator.comparing(
                                (PhysicalStockCandidate stock) -> stock.key().locationId()
                        )
                        .thenComparing(stock -> stock.key().lotId(), Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
    }

    private void subtractOpenPlans(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> itemIds,
            Map<PickingLocationKey, BigDecimal> remainingPhysical
    ) {
        try (Stream<WmsTaskLine> stream = taskLineRepo.streamActivePhysicalPlans(
                context.getCompanyId(),
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                Set.of(
                        ApplicationConstants.STATUS_REJECTED,
                        ApplicationConstants.STATUS_CANCELLED
                ),
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                siteIds,
                warehouseIds,
                itemIds
        )) {
            stream.forEach(line -> subtract(
                    remainingPhysical,
                    new PickingLocationKey(
                            line.getSiteId(),
                            line.getWarehouseId(),
                            line.getFromLocationId(),
                            line.getItemId(),
                            line.getLotId()
                    ),
                    safe(line.getQuantity())
                            .subtract(safe(line.getExecutedQuantity()))
                            .max(BigDecimal.ZERO)
            ));
        }
    }

    private void subtractPickedNotIssued(
            RequestContext context,
            Set<Long> itemIds,
            Map<PickingLocationKey, BigDecimal> remainingPhysical
    ) {
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndItemIdInAndStateIn(
                        context.getCompanyId(),
                        itemIds,
                        Set.of(
                                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                                ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()
                        )
                )) {
            stream.forEach(execution -> {
                Long physicalLocationId = ApplicationConstants.PickingLocationMode
                        .MOVE_TO_STAGING.getCode().equals(execution.getLocationMode())
                        ? execution.getTargetLocationId()
                        : execution.getSourceLocationId();
                subtract(
                        remainingPhysical,
                        new PickingLocationKey(
                                execution.getSiteId(),
                                execution.getWarehouseId(),
                                physicalLocationId,
                                execution.getItemId(),
                                execution.getLotId()
                        ),
                        safe(execution.getQuantity())
                                .subtract(safe(execution.getIssuedQuantity()))
                                .max(BigDecimal.ZERO)
                );
            });
        }
    }

    private void subtract(
            Map<PickingLocationKey, BigDecimal> remainingPhysical,
            PickingLocationKey key,
            BigDecimal quantity
    ) {
        remainingPhysical.computeIfPresent(
                key,
                (ignored, available) -> available.subtract(quantity).max(BigDecimal.ZERO)
        );
    }

    private Map<Long, WarehouseLocation> loadLocations(
            RequestContext context,
            List<PhysicalStockCandidate> physicalStocks
    ) {
        Set<Long> ids = physicalStocks.stream()
                .map(stock -> stock.key().locationId())
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return new HashMap<>();
        }

        try (Stream<WarehouseLocation> stream = warehouseLocationRepo
                .findByCompanyIdAndIdIn(context.getCompanyId(), ids)) {
            return stream.collect(Collectors.toMap(
                    WarehouseLocation::getId,
                    Function.identity(),
                    (first, ignored) -> first
            ));
        }
    }

    private Map<Long, LotMaster> loadLots(
            RequestContext context,
            List<PhysicalStockCandidate> physicalStocks
    ) {
        Set<Long> ids = physicalStocks.stream()
                .map(stock -> stock.key().lotId())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return new HashMap<>();
        }

        try (Stream<LotMaster> stream = lotMasterRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(),
                ids
        )) {
            return stream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity(),
                    (first, ignored) -> first
            ));
        }
    }

    private boolean matches(WmsRequestLineRefDTO line, PhysicalStockCandidate stock) {
        boolean lineHasNoLot = line.getLotId() == null || Objects.equals(0L, line.getLotId());
        boolean stockHasNoLot = stock.key().lotId() == null || Objects.equals(0L, stock.key().lotId());
        boolean lotMatches = lineHasNoLot || stockHasNoLot || Objects.equals(stock.key().lotId(), line.getLotId());

        return Objects.equals(stock.key().siteId(), line.getSiteId())
                && Objects.equals(stock.key().warehouseId(), line.getWarehouseId())
                && Objects.equals(stock.key().itemId(), line.getItemId())
                && lotMatches;
    }

    private PickingLocationKey toKey(ItemLocation stock) {
        return new PickingLocationKey(
                stock.getSiteId(),
                stock.getWarehouseId(),
                stock.getLocationId(),
                stock.getItemId(),
                stock.getLotId()
        );
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private record PickingLocationKey(
            Long siteId,
            Long warehouseId,
            Long locationId,
            Long itemId,
            Long lotId
    ) {
    }

    private record PhysicalStockCandidate(
            PickingLocationKey key,
            String locationType,
            String locationLotCode,
            BigDecimal onHand,
            BigDecimal available
    ) {
    }
}
