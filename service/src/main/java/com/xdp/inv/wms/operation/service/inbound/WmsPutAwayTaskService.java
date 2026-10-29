package com.xdp.inv.wms.operation.service.inbound;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Chuẩn hóa lô GR và sinh mã lô vật lý theo vị trí cho Put-away. */
@Service
@RequiredArgsConstructor
public class WmsPutAwayTaskService {

    private final InvTransactionRepo transactionRepo;
    private final LotMasterRepo lotRepo;
    private final WarehouseLocationRepo locationRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final ItemLocationRepo itemLocationRepo;
    private final WmsPickingExecutionRepo pickingExecutionRepo;

    /**
     * Chi cat phan lo con chua co vi tri va chua duoc Picking truc tiep giu/lay.
     * Dung delta thuc hien lan nay, khong dung tong executedQuantity tich luy cua task.
     */
    public void validateRemainingStock(RequestContext context, List<WmsTaskLine> deltas) {
        if (CollectionUtils.isEmpty(deltas)) {
            return;
        }
        if (deltas.stream().anyMatch(line -> line.getLotId() == null)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found);
        }

        Set<Long> lotIds = deltas.stream().map(WmsTaskLine::getLotId).collect(Collectors.toSet());
        Set<Long> sites = deltas.stream().map(WmsTaskLine::getSiteId).collect(Collectors.toSet());
        Set<Long> warehouses = deltas.stream().map(WmsTaskLine::getWarehouseId).collect(Collectors.toSet());
        Set<Long> items = deltas.stream().map(WmsTaskLine::getItemId).collect(Collectors.toSet());
        Map<Long, LotMaster> lots;
        try (Stream<LotMaster> stream = lotRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            lots = stream.collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        }
        Map<Long, BigDecimal> remaining = new HashMap<>();
        lots.forEach((id, lot) -> remaining.put(id, safe(lot.getAvailable())));

        // Doc tat ca vi tri cua lo, ke ca staging va row khong con available.
        try (Stream<ItemLocation> stream = itemLocationRepo
                .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                        context.getCompanyId(), sites, warehouses, items)) {
            stream.forEach(stock -> remaining.computeIfPresent(stock.getLotId(),
                    (id, quantity) -> quantity.subtract(safe(stock.getOnHand()))));
        }

        // CONFIRM_ONLY chua co row vat ly; MOVE_TO_STAGING da nam trong tong vi tri o tren.
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo.streamAllByCompanyIdAndLotIdInAndStateIn(
                context.getCompanyId(), lotIds,
                Set.of(ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                        ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()))) {
            stream.filter(execution -> Objects.equals(ApplicationConstants.STATUS_ACTIVE, execution.getStatus())
                            && PickingStockSource.isOfficial(execution.getStockSource())
                            && !ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                                    .equals(execution.getLocationMode()))
                    .forEach(execution -> remaining.computeIfPresent(execution.getLotId(),
                            (id, quantity) -> quantity.subtract(safe(execution.getQuantity())
                                    .subtract(safe(execution.getIssuedQuantity())).max(BigDecimal.ZERO))));
        }

        // Ke hoach Picking truc tiep dang mo cung giu phan chua co vi tri, tranh cat trung.
        try (Stream<WmsTaskLine> stream = taskLineRepo.streamActivePhysicalPlans(
                context.getCompanyId(), ApplicationConstants.WmsTaskType.PICKING.getCode(),
                Set.of(ApplicationConstants.STATUS_REJECTED, ApplicationConstants.STATUS_CANCELLED),
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(), sites, warehouses, items)) {
            stream.filter(line -> PickingStockSource.isOfficial(line.getStockSource()))
                    .forEach(line -> remaining.computeIfPresent(line.getLotId(),
                            (id, quantity) -> quantity.subtract(safe(line.getQuantity())
                                    .subtract(safe(line.getExecutedQuantity())).max(BigDecimal.ZERO))));
        }

        // Cac dong cung lo trong mot lan cat phai dung chung so du con lai.
        for (WmsTaskLine delta : deltas) {
            LotMaster lot = lots.get(delta.getLotId());
            BigDecimal quantity = safe(delta.getExecutedQuantity());
            if (lot == null
                    || !Objects.equals(lot.getItemId(), delta.getItemId())
                    || !Objects.equals(lot.getSiteId(), delta.getSiteId())
                    || !Objects.equals(lot.getWarehouseId(), delta.getWarehouseId())
                    || quantity.signum() <= 0
                    || quantity.compareTo(remaining.getOrDefault(delta.getLotId(), BigDecimal.ZERO)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
            }
            remaining.computeIfPresent(delta.getLotId(), (id, value) -> value.subtract(quantity));
        }
    }

    private BigDecimal safe(BigDecimal quantity) {
        return quantity == null ? BigDecimal.ZERO : quantity;
    }

    public void ensureFromSource(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> lines
    ) {
        if (task == null
                || !ApplicationConstants.WmsTaskType.PUT_AWAY.getCode()
                .equals(task.getTaskType())
                || CollectionUtils.isEmpty(lines)) {
            return;
        }

        Set<Long> sourceIds = lines.stream()
                .map(WmsTaskLine::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, InvTransaction> sourceById;
        try (Stream<InvTransaction> stream = sourceIds.isEmpty()
                ? Stream.empty()
                : transactionRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(), sourceIds)) {
            sourceById = stream.collect(Collectors.toMap(
                    InvTransaction::getId, Function.identity()));
        }
        if (sourceById.size() != sourceIds.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source);
        }

        Set<Long> lotIds = sourceById.values().stream()
                .map(InvTransaction::getLotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, LotMaster> lotById;
        try (Stream<LotMaster> stream = lotIds.isEmpty()
                ? Stream.empty()
                : lotRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            lotById = stream.collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        }

        Set<Long> locationIds = lines.stream()
                .map(WmsTaskLine::getToLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WarehouseLocation> locationById;
        try (Stream<WarehouseLocation> stream = locationIds.isEmpty()
                ? Stream.empty()
                : locationRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(), locationIds)) {
            locationById = stream.collect(Collectors.toMap(
                    WarehouseLocation::getId, Function.identity()));
        }

        List<WmsTaskLine> changed = new ArrayList<>();
        for (WmsTaskLine line : lines) {
            InvTransaction source = sourceById.get(line.getRefId());
            if (source == null || source.getLotId() == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id,
                        line.getId());
            }
            if (line.getLotId() == null) {
                line.setLotId(source.getLotId());
                touch(context, line);
                changed.add(line);
            } else if (!Objects.equals(line.getLotId(), source.getLotId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id,
                        line.getId());
            }

            if (line.getToLocationId() != null && line.getLocationLotCode() == null) {
                LotMaster lot = lotById.get(source.getLotId());
                WarehouseLocation location = locationById.get(line.getToLocationId());
                if (lot == null || location == null) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                            "PUT_AWAY_LOCATION_LOT_SOURCE_NOT_FOUND");
                }
                line.setLocationLotCode(buildLocationLotCode(lot, location));
                touch(context, line);
                if (!changed.contains(line)) {
                    changed.add(line);
                }
            }
        }
        if (!changed.isEmpty()) {
            taskLineRepo.saveAll(changed);
        }
    }

    private void touch(RequestContext context, WmsTaskLine line) {
        line.setUpdateBy(context.getRequester() != null
                ? context.getRequester() : "system");
        line.setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime() : Instant.now());
    }

    private String buildLocationLotCode(LotMaster lot, WarehouseLocation location) {
        String lotPart = Optional.ofNullable(lot.getCode())
                .orElse(String.valueOf(lot.getId()));
        String locationPart = Optional.ofNullable(location.getCode())
                .orElse(String.valueOf(location.getId()));
        String code = ("PL-" + lotPart + "-" + locationPart)
                .replaceAll("[^A-Za-z0-9_-]", "_");
        return code.length() <= 120 ? code : code.substring(0, 120);
    }
}
