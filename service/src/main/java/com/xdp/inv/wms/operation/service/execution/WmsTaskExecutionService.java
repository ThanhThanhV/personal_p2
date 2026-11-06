package com.xdp.inv.wms.operation.service.execution;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.LotExpiryValidationService;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.handler.process_save.WmsTaskProcessSaveHandler;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.operation.service.query.WmsTaskQueryService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Kiểm tra, chuẩn hóa và lưu execution thực tế của task WMS.
 * Picking/Transfer kiểm tra HSD của lô đã resolve từ scan dưới khóa trước khi ghi movement;
 * không tính lại HSD theo Item hoặc tin ngày của planned task.
 */
@Service
@RequiredArgsConstructor
public class WmsTaskExecutionService {

    private final WmsTaskRepo taskRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final LotMasterRepo lotMasterRepo;
    private final WmsConfigService wmsConfigService;
    private final WmsTaskQueryService taskQueryService;
    private final List<WmsTaskProcessSaveHandler> handlers;
    private final ItemService itemService;
    private final LotExpiryValidationService expiryValidation;

    @Transactional
    public WmsTaskDTO execute(RequestContext context, Long taskId,
                              List<WmsTaskExecutionDTO> requestedExecutions) {
        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), taskId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, taskId));
        validateLogistics(context, task);
        List<WmsTaskLine> lines = taskLineRepo.findByCompanyIdAndTaskId(
                context.getCompanyId(), taskId);
        Map<Long, WmsTaskLine> lineById = lines.stream().collect(Collectors.toMap(
                WmsTaskLine::getId, Function.identity(), (first, ignored) -> first));
        WmsTaskProcessSaveHandler handler = resolveHandler(task);
        List<WmsTaskExecutionDTO> executions = handler.normalizeExecutions(
                context, task, lines, requestedExecutions);
        if (executions.isEmpty()) {
            return taskQueryService.getTaskDetails(context, taskId);
        }
        validateState(task);
        itemService.validateActiveItems(context, executions.stream()
                .map(execution -> lineById.get(execution.getTaskLineId())).filter(Objects::nonNull)
                .map(WmsTaskLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet()));
        handler.validate(context, task, lines, executions);
        handler.preProcess(context, task, lines, executions);

        Map<String, WarehouseLocation> locations = loadLocations(context, executions);
        Map<String, LotMaster> lots = loadLots(context, executions);
        Instant now = Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";
        List<WmsTaskLine> changed = new ArrayList<>();
        List<WmsTaskLine> deltas = new ArrayList<>();
        Set<Long> actualLotIds = new HashSet<>();
        for (WmsTaskExecutionDTO execution : executions) {
            WmsTaskLine line = lineById.get(execution.getTaskLineId());
            if (line == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_id,
                        execution.getTaskLineId());
            }
            applyReferences(task, line, execution, locations, lots);
            if (line.getLotId() != null)
                actualLotIds.add(line.getLotId());
            applyQuantity(line, execution, updater, now);
            changed.add(line);
            deltas.add(WmsTaskLine.executedDelta(line, execution.getActualQuantity()));
        }
        if (ApplicationConstants.WmsTaskType.PICKING.getCode().equals(task.getTaskType())
                || ApplicationConstants.WmsTaskType.TRANSFER.getCode().equals(task.getTaskType())) {
            expiryValidation.requireUsable(context, actualLotIds);
        }
        taskLineRepo.saveAll(changed);
        WmsTask savedTask = saveTaskState(task, lines, updater, now);
        handler.postProcess(context, savedTask, deltas);
        return taskQueryService.getTaskDetails(context, taskId);
    }

    private WmsTaskProcessSaveHandler resolveHandler(WmsTask task) {
        return handlers.stream().filter(handler -> handler.supports(task)).findFirst()
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_handler,
                        task.getId(), task.getTaskType()));
    }

    private void validateLogistics(RequestContext context, WmsTask task) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        boolean isLogisticsEnabled = config != null && config.isEnableWarehouseLogistics();
        boolean isPicking = task != null && ApplicationConstants.WmsTaskType.PICKING.getCode().equalsIgnoreCase(task.getTaskType());
        if (isPicking ? isLogisticsEnabled : !isLogisticsEnabled) {
            throw new BusinessException(ApplicationConstants.ValidationCode
                    .wms_config_validate_not_equals_enable_warehouse_logistics);
        }
    }

    private void validateState(WmsTask task) {
        if (!ApplicationConstants.STATUS_APPROVED.equals(task.getStatus())
                || !ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode().equals(task.getState())) {
            throw new BusinessException(ApplicationConstants.ValidationCode
                    .wms_task_validate_invalid_state, task.getState());
        }
    }

    private Map<String, WarehouseLocation> loadLocations(
            RequestContext context, List<WmsTaskExecutionDTO> executions) {
        Set<String> codes = executions.stream().flatMap(value -> Stream.of(
                        value.getActualLocationCode(), value.getToLocationCode()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (codes.isEmpty()) return Map.of();
        try (Stream<WarehouseLocation> stream = warehouseLocationRepo
                .findByCompanyIdAndCodeIn(context.getCompanyId(), codes)) {
            return stream.collect(Collectors.toMap(WarehouseLocation::getCode,
                    Function.identity(), (first, ignored) -> first));
        }
    }

    private Map<String, LotMaster> loadLots(
            RequestContext context, List<WmsTaskExecutionDTO> executions) {
        Set<String> codes = executions.stream().map(WmsTaskExecutionDTO::getActualLotCode)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (codes.isEmpty()) return Map.of();
        try (Stream<LotMaster> stream = lotMasterRepo.findByCompanyIdAndCodeIn(
                context.getCompanyId(), codes)) {
            return stream.collect(Collectors.toMap(LotMaster::getCode,
                    Function.identity(), (first, ignored) -> first));
        }
    }

    private void applyReferences(WmsTask task, WmsTaskLine line,
                                 WmsTaskExecutionDTO execution,
                                 Map<String, WarehouseLocation> locations,
                                 Map<String, LotMaster> lots) {
        boolean putAway = ApplicationConstants.WmsTaskType.PUT_AWAY.getCode()
                .equals(task.getTaskType());
        if (putAway) {
            // A planned Web execution may omit the code because the target is already persisted.
            // Mobile uses toLocationCode; actualLocationCode remains a legacy-compatible fallback.
            String targetCode = execution.getToLocationCode() != null
                    ? execution.getToLocationCode()
                    : execution.getActualLocationCode();
            if (targetCode != null) {
                WarehouseLocation target = locations.get(targetCode);
                if (target == null) {
                    throw new BusinessException(ApplicationConstants.ValidationCode
                            .warehouse_location_validate_not_found);
                }
                line.setToLocationId(target.getId());
            }
        } else {
            if (execution.getActualLocationCode() != null) {
                WarehouseLocation source = locations.get(execution.getActualLocationCode());
                if (source != null) {
                    line.setFromLocationId(source.getId());
                }
            }
            if (execution.getToLocationCode() != null) {
                WarehouseLocation target = locations.get(execution.getToLocationCode());
                if (target == null) {
                    throw new BusinessException(ApplicationConstants.ValidationCode
                            .warehouse_location_validate_not_found);
                }
                line.setToLocationId(target.getId());
            }
        }
        if (ApplicationConstants.WmsTaskType.PICKING.getCode().equals(task.getTaskType())
                && execution.getActualLotCode() != null) {
            LotMaster lot = lots.get(execution.getActualLotCode());
            if (lot == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.lot_master_validate_not_found);
            }
            line.setLotId(lot.getId());
        }
    }

    private void applyQuantity(WmsTaskLine line, WmsTaskExecutionDTO execution,
                               String updater, Instant now) {
        BigDecimal cumulative = Objects.requireNonNullElse(
                line.getExecutedQuantity(), BigDecimal.ZERO).add(execution.getActualQuantity());
        line.setExecutedQuantity(cumulative);
        line.setState(cumulative.compareTo(line.getQuantity()) >= 0
                ? ApplicationConstants.WmsTaskState.COMPLETED.getCode()
                : ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
        line.setUpdateBy(updater);
        line.setModifiedDate(now);
    }

    private WmsTask saveTaskState(WmsTask task, List<WmsTaskLine> lines,
                                  String updater, Instant now) {
        boolean completed = lines.stream().allMatch(line ->
                ApplicationConstants.WmsTaskState.COMPLETED.getCode().equals(line.getState())
                        || ApplicationConstants.WmsTaskState.CANCELLED.getCode().equals(line.getState()));
        task.setState(completed ? ApplicationConstants.WmsTaskState.COMPLETED.getCode()
                : ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
        task.setUpdateBy(updater);
        task.setModifiedDate(now);
        return taskRepo.save(task);
    }
}
