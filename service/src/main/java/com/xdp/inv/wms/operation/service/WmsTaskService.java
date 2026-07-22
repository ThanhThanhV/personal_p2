package com.xdp.inv.wms.operation.service;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.WmsConfigService;
import com.xdp.inv.wms.operation.dto.*;
import com.xdp.inv.wms.operation.handler.process_save.WmsTaskProcessSaveHandler;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.CollectionUtils;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsTaskService {

    private final WmsTaskRepo taskRepo;
    private final WmsTaskLineRepo taskLineRepo;

    // Layer 1 components & Master Data Repositories
    private final InvHeaderRepo invHeaderRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final LotMasterRepo lotMasterRepo;
    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final SiteRepo siteRepo;
    private final WmsConfigService wmsConfigService;
    private final WmsTaskTransitionService wmsTaskTransitionService;
    private final List<WmsTaskProcessSaveHandler> taskSaveHandlers;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;

    @Transactional
    public WmsTaskResponse createTask(RequestContext context, WmsTaskRequest request) {
        validateWmsLogisticsEnabled(context);

        if (request == null || request.getHeader() == null) {
            throw new BusinessException("Task header is required");
        }
        WmsTaskDTO headerDTO = request.getHeader();
        List<WmsTaskLineDTO> detailDTOs = request.getLines();

        if (CollectionUtils.isEmpty(detailDTOs)) {
            throw new BusinessException("Task detail lines are required");
        }

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        WmsTask task = WmsTask.of(context, headerDTO);
        WmsTask savedTask = taskRepo.save(task);

        TaskLineReferences refs = loadTaskLineReferences(context, detailDTOs);
        List<WmsTaskLine> details = new ArrayList<>();
        for (WmsTaskLineDTO dto : detailDTOs) {
            Item item = refs.items().get(dto.getItemCode());
            LotMaster lot = refs.lots().get(dto.getLotCode());
            WarehouseLocation fromLoc = refs.locations().get(dto.getFromLocationCode());
            WarehouseLocation toLoc = refs.locations().get(dto.getToLocationCode());
            Warehouse warehouse = refs.warehouses().get(dto.getWarehouseCode());
            if (warehouse != null) {
                dto.setWarehouseId(warehouse.getId());
                dto.setSiteId(warehouse.getSiteId());
            }

            details.add(WmsTaskLine.of(context, savedTask.getId(), dto, item, lot, fromLoc, toLoc));
        }

        taskLineRepo.saveAll(details);
        headerDTO.setId(savedTask.getId());
        return new WmsTaskResponse().buildInfoResponse(headerDTO, infoMessages);
    }

    @Transactional
    public WmsTaskResponse updateTask(RequestContext context, Long id, WmsTaskRequest request) {
        validateWmsLogisticsEnabled(context);

        if (request == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
        }
        WmsTaskDTO headerDTO = request.getHeader();
        List<WmsTaskLineDTO> detailDTOs = request.getLines();
        Set<Long> deleteIds = request.getDeleteIds();

        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("WMS Task ID %s not found", id)));

        if (!ApplicationConstants.STATUS_NEW.equals(task.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(task.getStatus())) {
            throw new BusinessException(String.format("Cannot edit WMS Task in status %s", task.getStatus()));
        }

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        Instant now = Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        if (headerDTO != null) {
            if (headerDTO.getOperatorId() != null) task.setOperatorId(headerDTO.getOperatorId());
        }
        task.setUpdateBy(updater);
        task.setModifiedDate(now);
        WmsTask savedTask = taskRepo.save(task);

        if (!CollectionUtils.isEmpty(deleteIds)) {
            List<WmsTaskLine> existingDetails = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), savedTask.getId());
            List<WmsTaskLine> toDelete = existingDetails.stream()
                    .filter(d -> deleteIds.contains(d.getId()))
                    .collect(Collectors.toList());
            if (!toDelete.isEmpty()) {
                taskLineRepo.deleteAll(toDelete);
            }
        }

        if (!CollectionUtils.isEmpty(detailDTOs)) {
            TaskLineReferences refs = loadTaskLineReferences(context, detailDTOs);
            List<WmsTaskLine> existingDetails = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), savedTask.getId());
            Map<Long, WmsTaskLine> existingMap = existingDetails.stream().collect(Collectors.toMap(WmsTaskLine::getId, f -> f, (a, b) -> a));

            List<WmsTaskLine> toSave = new ArrayList<>();
            for (WmsTaskLineDTO dto : detailDTOs) {
                WmsTaskLine dtl = dto.getId() != null ? existingMap.get(dto.getId()) : null;
                Item item = refs.items().get(dto.getItemCode());
                LotMaster lot = refs.lots().get(dto.getLotCode());
                WarehouseLocation fromLoc = refs.locations().get(dto.getFromLocationCode());
                WarehouseLocation toLoc = refs.locations().get(dto.getToLocationCode());
                Warehouse warehouse = refs.warehouses().get(dto.getWarehouseCode());
                if (warehouse != null) {
                    dto.setWarehouseId(warehouse.getId());
                    dto.setSiteId(warehouse.getSiteId());
                }

                if (dtl == null) {
                    dtl = WmsTaskLine.of(context, savedTask.getId(), dto, item, lot, fromLoc, toLoc);
                } else {
                    if (item != null) dtl.setItemId(item.getId());
                    if (dto.getSiteId() != null) dtl.setSiteId(dto.getSiteId());
                    if (dto.getWarehouseId() != null) dtl.setWarehouseId(dto.getWarehouseId());
                    if (lot != null) dtl.setLotId(lot.getId());
                    if (fromLoc != null) dtl.setFromLocationId(fromLoc.getId());
                    if (toLoc != null) dtl.setToLocationId(toLoc.getId());
                    if (dto.getQuantity() != null) dtl.setQuantity(dto.getQuantity());
                    if (dto.getUnit() != null) dtl.setUnit(dto.getUnit());
                    if (dto.getRefType() != null) dtl.setRefType(dto.getRefType());
                    if (dto.getRefHeaderCode() != null) dtl.setRefHeaderCode(dto.getRefHeaderCode());
                    if (dto.getRefId() != null) dtl.setRefId(dto.getRefId());
                    dtl.setUpdateBy(updater);
                    dtl.setModifiedDate(now);
                }
                toSave.add(dtl);
            }
            taskLineRepo.saveAll(toSave);
        }

        headerDTO.setId(savedTask.getId());
        return new WmsTaskResponse().buildInfoResponse(headerDTO, infoMessages);
    }

    @Transactional
    public void deleteTask(RequestContext context, Long id) {
        validateWmsLogisticsEnabled(context);

        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("WMS Task ID %s not found", id)));

        if (!ApplicationConstants.STATUS_NEW.equals(task.getStatus())) {
            throw new BusinessException(String.format("Cannot delete WMS Task in status %s", task.getStatus()));
        }

        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        if (!details.isEmpty()) {
            taskLineRepo.deleteAll(details);
        }
        taskRepo.delete(task);
    }

    @Transactional
    public WmsTaskDTO startRequest(RequestContext context, Long id) {
        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.data_not_found));
        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        WmsTaskProcessSaveHandler handler = taskSaveHandlers.stream()
                .filter(candidate -> candidate.supports(task))
                .findFirst()
                .orElse(null);
        if (handler != null && !details.isEmpty()) {
            List<WmsTaskExecutionDTO> plannedExecutions = details.stream()
                    .map(line -> WmsTaskExecutionDTO.builder()
                            .taskLineId(line.getId())
                            .actualQuantity(line.getQuantity())
                            .build())
                    .toList();
            handler.preProcess(context, task, details, plannedExecutions);
        }
        WmsTask startedTask = wmsTaskTransitionService.startTask(context, id);
        return mapToDTO(startedTask, details);
    }

    @Transactional
    public WmsTaskDTO cancelRequest(RequestContext context, Integer status, com.xdp.scm_inv.sdk.dto.request.WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        WmsTask task = wmsTaskTransitionService.reject(context, rootId);
        task.setStatus(Optional.ofNullable(status).orElse(ApplicationConstants.STATUS_CANCELLED));
        task.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
        WmsTask saved = taskRepo.save(task);
        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), saved.getId());
        return mapToDTO(saved, details);
    }

    @Transactional
    public void finishRequest(RequestContext context, Integer status, com.xdp.scm_inv.sdk.dto.request.WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        if (ApplicationConstants.STATUS_APPROVED.equals(status)) {
            wmsTaskTransitionService.approve(context, rootId);
        } else {
            wmsTaskTransitionService.reject(context, rootId);
        }
    }

    @Transactional
    public WmsTaskDTO generatePutAwayTask(RequestContext context, String grCode) {
        validateWmsLogisticsEnabled(context);

        InvHeader grHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), grCode)
                .orElseThrow(() -> new BusinessException(String.format("Goods Receipt %s not found", grCode)));

        Optional<WmsTask> existing = taskRepo.findByCompanyIdAndCode(context.getCompanyId(),
                ApplicationConstants.WmsTaskType.PUT_AWAY.getPrefix() + grCode);
        if (existing.isPresent()) {
            return mapToDTO(existing.get(), taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), existing.get().getId()));
        }

        List<InvTransactionDTO> grTransactions;
        try (Stream<InvTransactionDTO> stream = invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), grHeader.getId(), true)) {
            grTransactions = stream.collect(Collectors.toList());
        }
        if (CollectionUtils.isEmpty(grTransactions)) {
            throw new BusinessException(String.format("Goods Receipt %s has no transactions", grCode));
        }

        String taskCode = ApplicationConstants.WmsTaskType.PUT_AWAY.getPrefix() + grCode;
        Long warehouseId = grTransactions.get(0).getWarehouseId();
        Warehouse wh = warehouseId != null ? warehouseRepo.findById(warehouseId).orElse(null) : null;
        Long siteId = wh != null ? wh.getSiteId() : null;

        WmsTask task = WmsTask.of(context, taskCode, ApplicationConstants.WmsTaskType.PUT_AWAY);
        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskLine> details = grTransactions.stream()
                .map(transaction -> WmsTaskLine.of(context, savedTask.getId(), transaction,
                        ApplicationConstants.WmsRefType.GR, grCode))
                .toList();

        List<WmsTaskLine> savedDetails = taskLineRepo.saveAll(details);
        return mapToDTO(savedTask, savedDetails);
    }

    @Transactional
    public WmsTaskDTO generatePickingTask(RequestContext context, String giCode) {
        validateWmsLogisticsEnabled(context);

        InvHeader giHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), giCode)
                .orElseThrow(() -> new BusinessException(String.format("Goods Issue %s not found", giCode)));

        Optional<WmsTask> existing = taskRepo.findByCompanyIdAndCode(context.getCompanyId(),
                ApplicationConstants.WmsTaskType.PICKING.getPrefix() + giCode);
        if (existing.isPresent()) {
            return mapToDTO(existing.get(), taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), existing.get().getId()));
        }

        List<InvTransactionDTO> giTransactions;
        try (Stream<InvTransactionDTO> stream = invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), giHeader.getId(), true)) {
            giTransactions = stream.collect(Collectors.toList());
        }
        if (CollectionUtils.isEmpty(giTransactions)) {
            throw new BusinessException(String.format("Goods Issue %s has no transactions", giCode));
        }

        String taskCode = ApplicationConstants.WmsTaskType.PICKING.getPrefix() + giCode;
        Long warehouseId = giTransactions.get(0).getWarehouseId();
        Warehouse wh = warehouseId != null ? warehouseRepo.findById(warehouseId).orElse(null) : null;
        Long siteId = wh != null ? wh.getSiteId() : null;

        WmsTask task = WmsTask.of(context, taskCode, ApplicationConstants.WmsTaskType.PICKING);
        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskLine> details = giTransactions.stream()
                .map(transaction -> WmsTaskLine.of(context, savedTask.getId(), transaction,
                        ApplicationConstants.WmsRefType.GI, giCode))
                .toList();

        List<WmsTaskLine> savedDetails = taskLineRepo.saveAll(details);
        return mapToDTO(savedTask, savedDetails);
    }

    @Transactional
    public WmsTaskDTO generateTransferTask(RequestContext context, String trnCode) {
        validateWmsLogisticsEnabled(context);

        InvHeader trnHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), trnCode)
                .orElseThrow(() -> new BusinessException(String.format("Transfer %s not found", trnCode)));

        Optional<WmsTask> existing = taskRepo.findByCompanyIdAndCode(context.getCompanyId(),
                ApplicationConstants.WmsTaskType.TRANSFER.getPrefix() + trnCode);
        if (existing.isPresent()) {
            return mapToDTO(existing.get(), taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), existing.get().getId()));
        }

        List<InvTransactionDTO> transactions;
        try (Stream<InvTransactionDTO> stream = invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), trnHeader.getId(), true)) {
            transactions = stream.collect(Collectors.toList());
        }
        if (CollectionUtils.isEmpty(transactions)) {
            throw new BusinessException(String.format("Transfer %s has no transactions", trnCode));
        }

        String taskCode = ApplicationConstants.WmsTaskType.TRANSFER.getPrefix() + trnCode;
        Long warehouseId = transactions.get(0).getWarehouseId();
        Warehouse wh = warehouseId != null ? warehouseRepo.findById(warehouseId).orElse(null) : null;
        Long siteId = wh != null ? wh.getSiteId() : null;

        WmsTask task = WmsTask.of(context, taskCode, ApplicationConstants.WmsTaskType.TRANSFER);
        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskLine> details = transactions.stream()
                .map(transaction -> WmsTaskLine.of(context, savedTask.getId(), transaction,
                        ApplicationConstants.WmsRefType.TRN, trnCode))
                .toList();

        List<WmsTaskLine> savedDetails = taskLineRepo.saveAll(details);
        return mapToDTO(savedTask, savedDetails);
    }

    @Transactional
    public WmsTaskDTO assignTask(RequestContext context, Long id, String operatorId) {
        validateWmsLogisticsEnabled(context);

        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("WMS Task ID %s not found", id)));

        if (!ApplicationConstants.WmsTaskState.NEW.getCode().equals(task.getState())) {
            throw new BusinessException(String.format("Cannot assign task in state %s", task.getState()));
        }

        task.setOperatorId(operatorId);
        task.setState(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
        task.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        task.setModifiedDate(Instant.now());
        WmsTask saved = taskRepo.save(task);

        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), saved.getId());
        return mapToDTO(saved, details);
    }

    public WmsTaskDTO executeTask(RequestContext context, Long id, List<WmsTaskExecutionDTO> executions) {
        List<WmsTaskLine> lockLines = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), id);
        List<String> lockKeys = new ArrayList<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsTask(context.getCompanyId(), id));
        lockLines.stream()
                .filter(line -> line.getRefId() != null && line.getRefType() != null)
                .map(line -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                        context.getCompanyId(), line.getRefType(), line.getRefId()))
                .distinct()
                .forEach(lockKeys::add);
        return redisLockService.executeMultiLock(lockKeys,
                () -> transactionTemplate.execute(status -> executeTaskLocked(context, id, executions)),
                0, 0);
    }

    private WmsTaskDTO executeTaskLocked(RequestContext context, Long id, List<WmsTaskExecutionDTO> executions) {
        validateWmsLogisticsEnabled(context);

        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("WMS Task ID %s not found", id)));

        if (!ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode().equals(task.getState())) {
            throw new BusinessException(String.format("Cannot execute task in state %s", task.getState()));
        }

        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        Map<Long, WmsTaskLine> detailMap = CollectionUtils.isEmpty(details) ? Map.of() :
                details.stream().collect(Collectors.toMap(WmsTaskLine::getId, Function.identity(), (a, b) -> a));

        // Resolve Handler
        WmsTaskProcessSaveHandler handler = taskSaveHandlers.stream()
                .filter(h -> h.supports(task))
                .findFirst()
                .orElse(null);

        if (handler != null) {
            handler.validate(context, task, details, executions);
            handler.preProcess(context, task, details, executions);
        }

        Set<String> locCodes = executions.stream()
                .map(WmsTaskExecutionDTO::getActualLocationCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, WarehouseLocation> actualLocMap;
        if (locCodes.isEmpty()) {
            actualLocMap = Map.of();
        } else {
            try (Stream<WarehouseLocation> stream = warehouseLocationRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), locCodes)) {
                actualLocMap = stream.collect(Collectors.toMap(WarehouseLocation::getCode, Function.identity(), (a, b) -> a));
            }
        }

        List<WmsTaskLine> executedDetails = new ArrayList<>();
        Instant now = Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        for (WmsTaskExecutionDTO exec : executions) {
            WmsTaskLine dtl = detailMap.get(exec.getTaskLineId());
            if (dtl == null) {
                throw new BusinessException(String.format("Task Line ID %s not found", exec.getTaskLineId()));
            }

            Long actualLocationId = null;
            if (exec.getActualLocationCode() != null) {
                if (handler == null) {
                    validateLocationIsLeaf(context, exec.getActualLocationCode());
                }
                WarehouseLocation loc = actualLocMap.get(exec.getActualLocationCode());
                if (loc != null) actualLocationId = loc.getId();
            }

            dtl.setExecutedQuantity(exec.getActualQuantity());
            if (actualLocationId != null) {
                if (ApplicationConstants.WmsTaskType.PUT_AWAY.getCode().equals(task.getTaskType())) {
                    dtl.setToLocationId(actualLocationId);
                } else if (ApplicationConstants.WmsTaskType.PICKING.getCode().equals(task.getTaskType())) {
                    dtl.setFromLocationId(actualLocationId);
                } else if (ApplicationConstants.WmsTaskType.TRANSFER.getCode().equals(task.getTaskType())) {
                    dtl.setToLocationId(actualLocationId);
                }
            }

            dtl.setState(ApplicationConstants.WmsTaskState.COMPLETED.getCode());
            dtl.setUpdateBy(updater);
            dtl.setModifiedDate(now);
            executedDetails.add(dtl);
        }

        taskLineRepo.saveAll(executedDetails);

        task.setState(ApplicationConstants.WmsTaskState.COMPLETED.getCode());
        task.setUpdateBy(updater);
        task.setModifiedDate(now);
        WmsTask savedTask = taskRepo.save(task);

        // Execute Post Process
        if (handler != null) {
            handler.postProcess(context, savedTask, executedDetails);
        }

        return mapToDTO(savedTask, executedDetails);
    }

    public Page<WmsTaskDTO> searchTasks(RequestContext context, String taskType, String state, String keyword, Pageable pageable) {
        Page<WmsTask> page = taskRepo.searchTasks(context.getCompanyId(), taskType, state, keyword, pageable);
        Set<Long> taskIds = page.getContent().stream().map(WmsTask::getId).collect(Collectors.toSet());
        List<WmsTaskLine> allLines = taskIds.isEmpty() ? List.of()
                : taskLineRepo.findByCompanyIdAndTaskIdIn(context.getCompanyId(), taskIds);
        Map<Long, List<WmsTaskLine>> linesByTaskId = allLines.stream()
                .collect(Collectors.groupingBy(WmsTaskLine::getTaskId));
        Set<Long> itemIds = allLines.stream().map(WmsTaskLine::getItemId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> locationIds = allLines.stream()
                .flatMap(line -> Stream.of(line.getFromLocationId(), line.getToLocationId()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> lotIds = allLines.stream().map(WmsTaskLine::getLotId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Item> itemMap = itemIds.isEmpty() ? Map.of()
                : itemRepo.findAllById(itemIds).stream()
                .filter(item -> Objects.equals(context.getCompanyId(), item.getCompanyId()))
                .collect(Collectors.toMap(Item::getId, Function.identity()));
        Map<Long, WarehouseLocation> locationMap = locationIds.isEmpty() ? Map.of()
                : warehouseLocationRepo.findAllById(locationIds).stream()
                .filter(location -> Objects.equals(context.getCompanyId(), location.getCompanyId()))
                .collect(Collectors.toMap(WarehouseLocation::getId, Function.identity()));
        Map<Long, LotMaster> lotMap = lotIds.isEmpty() ? Map.of()
                : lotMasterRepo.findAllById(lotIds).stream()
                .filter(lot -> Objects.equals(context.getCompanyId(), lot.getCompanyId()))
                .collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        List<WmsTaskDTO> dtos = page.getContent().stream()
                .map(task -> mapToDTO(task, linesByTaskId.getOrDefault(task.getId(), List.of()),
                        itemMap, locationMap, lotMap))
                .collect(Collectors.toList());
        return new PageImpl<>(dtos, pageable, page.getTotalElements());
    }

    public WmsTaskDTO getTaskDetails(RequestContext context, Long id) {
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("WMS Task ID %s not found", id)));
        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        return mapToDTO(task, details);
    }

    private WmsTaskDTO mapToDTO(WmsTask task, List<WmsTaskLine> details) {
        Set<Long> itemIds = details.stream().map(WmsTaskLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> locationIds = details.stream().flatMap(d -> Stream.of(d.getFromLocationId(), d.getToLocationId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> lotIds = details.stream().map(WmsTaskLine::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, Item> itemMap = itemIds.isEmpty() ? Map.of() : itemRepo.findAllById(itemIds).stream().collect(Collectors.toMap(Item::getId, Function.identity()));
        Map<Long, WarehouseLocation> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationRepo.findAllById(locationIds).stream().collect(Collectors.toMap(WarehouseLocation::getId, Function.identity()));
        Map<Long, LotMaster> lotMap = lotIds.isEmpty() ? Map.of() : lotMasterRepo.findAllById(lotIds).stream().collect(Collectors.toMap(LotMaster::getId, Function.identity()));

        return mapToDTO(task, details, itemMap, locationMap, lotMap);
    }

    private WmsTaskDTO mapToDTO(WmsTask task, List<WmsTaskLine> details,
                                Map<Long, Item> itemMap,
                                Map<Long, WarehouseLocation> locationMap,
                                Map<Long, LotMaster> lotMap) {
        List<WmsTaskLineDTO> detailDTOs = details.stream().map(d -> {
            Item item = d.getItemId() != null ? itemMap.get(d.getItemId()) : null;
            LotMaster lot = d.getLotId() != null ? lotMap.get(d.getLotId()) : null;
            WarehouseLocation fromLoc = d.getFromLocationId() != null ? locationMap.get(d.getFromLocationId()) : null;
            WarehouseLocation toLoc = d.getToLocationId() != null ? locationMap.get(d.getToLocationId()) : null;

            return WmsTaskLineDTO.builder()
                    .id(d.getId())
                    .siteId(d.getSiteId())
                    .warehouseId(d.getWarehouseId())
                    .taskId(d.getTaskId())
                    .itemCode(item != null ? item.getCode() : null)
                    .itemName(item != null ? item.getName() : null)
                    .lotCode(lot != null ? lot.getCode() : null)
                    .fromLocationCode(fromLoc != null ? fromLoc.getCode() : null)
                    .toLocationCode(toLoc != null ? toLoc.getCode() : null)
                    .quantity(d.getQuantity())
                    .executedQuantity(d.getExecutedQuantity())
                    .unit(d.getUnit())
                    .refType(d.getRefType())
                    .refHeaderCode(d.getRefHeaderCode())
                    .refId(d.getRefId())
                    .state(d.getState())
                    .build();
        }).collect(Collectors.toList());

        return WmsTaskDTO.builder()
                .id(task.getId())
                .companyId(task.getCompanyId())
                .code(task.getCode())
                .taskType(task.getTaskType())
                .operatorId(task.getOperatorId())
                .state(task.getState())
                .createBy(task.getCreateBy())
                .createDate(task.getCreateDate())
                .updateBy(task.getUpdateBy())
                .modifiedDate(task.getModifiedDate())
                .lines(detailDTOs)
                .build();
    }

    private TaskLineReferences loadTaskLineReferences(RequestContext context, List<WmsTaskLineDTO> lines) {
        Set<String> itemCodes = lines.stream().map(WmsTaskLineDTO::getItemCode).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> lotCodes = lines.stream().map(WmsTaskLineDTO::getLotCode).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> warehouseCodes = lines.stream().map(WmsTaskLineDTO::getWarehouseCode).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> locationCodes = lines.stream()
                .flatMap(line -> Stream.of(line.getFromLocationCode(), line.getToLocationCode()))
                .filter(Objects::nonNull).collect(Collectors.toSet());

        Map<String, Item> items = itemCodes.isEmpty() ? Map.of() : itemRepo.findAllByCompanyIdAndCodeIn(context.getCompanyId(), itemCodes).stream()
                .collect(Collectors.toMap(Item::getCode, item -> item));
        Map<String, LotMaster> lots;
        try (Stream<LotMaster> stream = lotCodes.isEmpty() ? Stream.empty() : lotMasterRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), lotCodes)) {
            lots = stream.collect(Collectors.toMap(LotMaster::getCode, lot -> lot));
        }
        Map<String, Warehouse> warehouses;
        try (Stream<Warehouse> stream = warehouseCodes.isEmpty() ? Stream.empty() : warehouseRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), warehouseCodes)) {
            warehouses = stream.collect(Collectors.toMap(Warehouse::getCode, warehouse -> warehouse));
        }
        Map<String, WarehouseLocation> locations;
        try (Stream<WarehouseLocation> stream = locationCodes.isEmpty() ? Stream.empty() : warehouseLocationRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), locationCodes)) {
            locations = stream.collect(Collectors.toMap(WarehouseLocation::getCode, location -> location));
        }
        return new TaskLineReferences(items, lots, warehouses, locations);
    }

    private record TaskLineReferences(Map<String, Item> items, Map<String, LotMaster> lots,
                                      Map<String, Warehouse> warehouses, Map<String, WarehouseLocation> locations) {
    }

    private void validateWmsLogisticsEnabled(RequestContext context) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        if (config == null || !config.isEnableWarehouseLogistics()) {
            throw new BusinessException("WMS Warehouse Logistics (Layer 2) is not enabled for this company");
        }
    }

    private void validateLocationIsLeaf(RequestContext context, String locationCode) {
        if (locationCode == null || locationCode.isBlank()) return;

        WarehouseLocation location = warehouseLocationRepo.findByCompanyIdAndCode(context.getCompanyId(), locationCode)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_found));

        if (location.getWarehouseId() != null) {
            Warehouse wh = warehouseRepo.findByCompanyIdAndId(context.getCompanyId(), location.getWarehouseId()).orElse(null);
            if (wh != null && wh.getSiteId() != null) {
                Site site = siteRepo.findByCompanyIdAndId(context.getCompanyId(), wh.getSiteId()).orElse(null);
                if (site != null && !Boolean.TRUE.equals(site.getIsLocation())) {
                    throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
                }
            }

            if (wh != null && ObjectUtils.isNotEmpty(wh.getMaxLocationType()) && ObjectUtils.isNotEmpty(location.getType())) {
                try {
                    ApplicationConstants.WarehouseType maxTypeEnum = ApplicationConstants.WarehouseType.fromValue(wh.getMaxLocationType());
                    ApplicationConstants.WarehouseType locTypeEnum = ApplicationConstants.WarehouseType.fromValue(location.getType());
                    if (!maxTypeEnum.allowType(locTypeEnum)) {
                        throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_type_exceeding_level);
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
        }

        if (location.getIsLeaf() != null && !location.getIsLeaf()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
        }
    }
}
