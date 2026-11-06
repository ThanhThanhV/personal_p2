package com.xdp.inv.wms.operation.service;

import com.xdp.inv.dto.projection.ReferenceQuantityProjection;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.handler.transaction.transfer.TransferPairValidator;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.LotService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.inv.wms.operation.dto.*;
import com.xdp.inv.wms.operation.handler.process_save.WmsTaskProcessSaveHandler;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.*;
import com.xdp.inv.wms.operation.service.command.WmsTaskCommandService;
import com.xdp.inv.wms.operation.service.execution.WmsTaskExecutionService;
import com.xdp.inv.wms.operation.service.inbound.WmsPutAwayTaskService;
import com.xdp.inv.wms.operation.service.outbound.PickingLocationMovementService;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingFulfillmentService;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingStockService;
import com.xdp.inv.service.GiDoReferenceService;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingTaskService;
import com.xdp.inv.wms.operation.service.query.WmsTaskQueryService;
import com.xdp.inv.wms.operation.service.transfer.TransferLocationMovementService;
import com.xdp.inv.wms.operation.service.transfer.WmsTransferReferenceValidator;
import com.xdp.inv.wms.operation.service.transfer.WmsTransferTaskService;
import com.xdp.inv.wms.operation.service.workflow.WmsTaskWorkflowService;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.inv.wms.validation.WmsDocumentCodeValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsTaskService {

    private final WmsTaskRepo taskRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final WmsPickingExecutionRepo pickingExecutionRepo;
    private final WmsPickingIssueLinkRepo pickingIssueLinkRepo;
    private final WmsTransferExecutionRepo transferExecutionRepo;
    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final WmsRequestFulfillmentRepo requestFulfillmentRepo;
    private final ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;

    // Layer 1 components & Master Data Repositories
    private final InvHeaderRepo invHeaderRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final LotMasterRepo lotMasterRepo;
    private final ItemLocationRepo itemLocationRepo;
    private final ItemRepo itemRepo;
    private final ItemService itemService;
    private final WarehouseRepo warehouseRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final SiteRepo siteRepo;
    private final WmsConfigService wmsConfigService;
    private final WmsGiExecutionPolicyService giExecutionPolicyService;
    private final WmsTaskWorkflowService wmsTaskTransitionService;
    private final List<WmsTaskProcessSaveHandler> taskSaveHandlers;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;
    private final PickingLocationMovementService pickingLocationMovementService;
    private final TransferLocationMovementService transferLocationMovementService;
    private final WmsPickingFulfillmentService pickingFulfillmentService;
    private final WmsPutAwayTaskService putAwayLotService;
    private final WmsTransferTaskService transferLifecycleService;
    private final WmsPickingTaskService requestPickingPlanningService;
    private final WmsTaskQueryService taskQueryService;
    private final WmsTaskExecutionService taskExecutionService;
    private final WmsTaskCommandService taskCommandService;
    private final WmsTransferReferenceValidator transferReferenceValidator;
    private final WmsPickingStockService pickingStockService;
    private final GiDoReferenceService giDoReferenceService;

    public WmsTaskResponse createTask(RequestContext context, WmsTaskRequest request) {
        List<String> lockKeys = transactionTemplate.execute(status -> buildTaskSaveLockKeys(context, null, request));
        return redisLockService.executeMultiLock(lockKeys,
                () -> transactionTemplate.execute(status -> createTaskLocked(context, request)), 0, 0);
    }

    private WmsTaskResponse createTaskLocked(RequestContext context, WmsTaskRequest request) {
        String reqTaskType = request != null && request.getHeader() != null ? request.getHeader().getTaskType() : null;
        validateWmsLogisticsEnabled(context, reqTaskType);

        if (request == null || request.getHeader() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_blank_header);
        }
        WmsTaskDTO headerDTO = request.getHeader();
        List<WmsTaskLineDTO> detailDTOs = request.getLines();

        if (ApplicationConstants.WmsTaskType.fromCode(headerDTO.getTaskType()) == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_type,
                    headerDTO.getTaskType());
        }
        if (CollectionUtils.isEmpty(detailDTOs)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_blank_lines);
        }

        if (ApplicationConstants.WmsTaskType.TRANSFER.getCode()
                .equals(headerDTO.getTaskType())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_validate_invalid_source_status,
                    headerDTO.getCode(),
                    headerDTO.getStatus()
            );
        }

        WmsTask task = WmsTask.of(context, headerDTO);
        if (taskRepo.existsByCompanyIdAndCodeIgnoreCase(context.getCompanyId(), task.getCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.exists_code, task.getCode());
        }

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        Map<Long, InvTransaction> putAwaySources = synchronizePutAwaySourceLocations(
                context,
                headerDTO.getTaskType(),
                detailDTOs
        );
        TaskLineReferences refs = loadTaskLineReferences(context, detailDTOs);
        validateTaskLineInputs(context, detailDTOs, refs, Map.of());
        validatePickingProgressInputs(headerDTO.getTaskType(), detailDTOs, Map.of());
        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskLine> details = new ArrayList<>();
        for (WmsTaskLineDTO dto : detailDTOs) {
            ItemDTO item = refs.items().get(dto.getItemCode());
            LotMaster lot = resolveTaskLot(dto, refs);
            WarehouseLocation fromLoc = refs.locations().get(dto.getFromLocationCode());
            WarehouseLocation toLoc = refs.locations().get(dto.getToLocationCode());
            Warehouse warehouse = refs.warehouses().get(dto.getWarehouseCode());
            if (warehouse != null) {
                dto.setWarehouseId(warehouse.getId());
                dto.setSiteId(warehouse.getSiteId());
            }

            WmsTaskLine detail = WmsTaskLine.of(
                    context,
                    savedTask.getId(),
                    dto,
                    item,
                    lot,
                    fromLoc,
                    toLoc
            );
            validateAndApplyPutAwaySource(detail, dto, putAwaySources);
            detail.normalizeReferenceType(savedTask.getTaskType());
            details.add(detail);
        }

        validatePickingPlan(context, savedTask.getTaskType(), details, true);
        List<WmsTaskLine> savedDetails = taskLineRepo.saveAll(details);
        pickingFulfillmentService.synchronize(context, savedTask, savedDetails);
        giDoReferenceService.recordDoPickingUsage(context, savedTask, savedDetails);
        validatePersistedPickingSources(context, savedTask, savedDetails);
        headerDTO.setId(savedTask.getId());
        headerDTO.setCode(savedTask.getCode());
        return new WmsTaskResponse().buildInfoResponse(headerDTO, infoMessages);
    }

    public WmsTaskResponse updateTask(RequestContext context, Long id, WmsTaskRequest request) {
        List<String> lockKeys = transactionTemplate.execute(status -> buildTaskSaveLockKeys(context, id, request));
        return redisLockService.executeMultiLock(lockKeys,
                () -> transactionTemplate.execute(status -> updateTaskLocked(context, id, request)), 0, 0);
    }

    /**
     * Chot tap khoa tu ca dong cu va payload truoc transaction ghi.
     * Cung pool voi generate/execute/Put-away de hai phieu khong cung lap ke hoach tren mot luong ton.
     */
    private List<String> buildTaskSaveLockKeys(RequestContext context, Long taskId, WmsTaskRequest request) {
        Set<String> lockKeys = taskId == null
                ? new LinkedHashSet<>()
                : new LinkedHashSet<>(buildTaskAndSourceLockKeys(context, taskId));
        if (taskId == null && request != null && request.getHeader() != null
                && !StringUtils.isBlank(request.getHeader().getCode())) {
            String code = WmsDocumentCodeValidator.normalize(request.getHeader().getCode());
            request.getHeader().setCode(code);
            lockKeys.add(RedisLockService.LockKeyBuilder.wmsTaskCode(context.getCompanyId(), code));
        }
        String taskType = taskId == null
                ? request != null && request.getHeader() != null ? request.getHeader().getTaskType() : null
                : taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), taskId)
                        .map(WmsTask::getTaskType).orElse(null);
        if (!ApplicationConstants.WmsTaskType.PICKING.getCode().equals(taskType)
                || request == null || CollectionUtils.isEmpty(request.getLines())) {
            return new ArrayList<>(lockKeys);
        }

        List<WmsTaskLine> existingLines = taskId == null ? List.of()
                : taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), taskId);
        Map<Long, WmsTaskLine> existingById = existingLines.stream()
                .collect(Collectors.toMap(WmsTaskLine::getId, Function.identity()));
        Set<String> itemCodes = request.getLines().stream().map(WmsTaskLineDTO::getItemCode)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, ItemDTO> items = itemService.findMapByCodes(context, itemCodes);
        Set<String> warehouseCodes = request.getLines().stream().map(WmsTaskLineDTO::getWarehouseCode)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, Warehouse> warehouseByCode;
        try (Stream<Warehouse> stream = warehouseCodes.isEmpty() ? Stream.empty()
                : warehouseRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), warehouseCodes)) {
            warehouseByCode = stream.collect(Collectors.toMap(Warehouse::getCode, Function.identity()));
        }
        Set<Long> warehouseIds = request.getLines().stream().map(WmsTaskLineDTO::getWarehouseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        existingLines.stream().map(WmsTaskLine::getWarehouseId).filter(Objects::nonNull)
                .forEach(warehouseIds::add);
        Map<Long, Warehouse> warehouses = warehouseIds.isEmpty() ? Collections.emptyMap()
                : warehouseRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), warehouseIds).stream()
                        .collect(Collectors.toMap(Warehouse::getId, Function.identity()));

        for (WmsTaskLineDTO dto : request.getLines()) {
            WmsTaskLine existing = existingById.get(dto.getId());
            ItemDTO item = dto.getItemCode() == null ? null : items.get(dto.getItemCode());
            Warehouse warehouse = dto.getWarehouseCode() != null
                    ? warehouseByCode.get(dto.getWarehouseCode())
                    : warehouses.get(dto.getWarehouseId() != null ? dto.getWarehouseId()
                            : existing != null ? existing.getWarehouseId() : null);
            Long itemId = item != null ? item.getId() : existing != null ? existing.getItemId() : null;
            Long siteId = warehouse != null ? warehouse.getSiteId() : dto.getSiteId() != null
                    ? dto.getSiteId() : existing != null ? existing.getSiteId() : null;
            Long warehouseId = warehouse != null ? warehouse.getId() : dto.getWarehouseId() != null
                    ? dto.getWarehouseId() : existing != null ? existing.getWarehouseId() : null;
            Long inventoryLocationId = dto.getInventoryLocationId() != null ? dto.getInventoryLocationId()
                    : existing != null ? existing.getInventoryLocationId() : null;
            addPickingPoolLockKey(lockKeys, context.getCompanyId(), siteId, warehouseId, itemId);
            addOfficialStockLockKey(lockKeys, context.getCompanyId(), siteId, warehouseId, itemId,
                    inventoryLocationId);
            if (dto.getRefType() != null && dto.getRefId() != null) {
                lockKeys.add(RedisLockService.LockKeyBuilder.wmsSourceLine(
                        context.getCompanyId(), dto.getRefType(), dto.getRefId()));
            }
            if (dto.getRequestHeaderId() != null) {
                lockKeys.add(RedisLockService.LockKeyBuilder.wmsRequest(
                        context.getCompanyId(), dto.getRequestHeaderId()));
            }
        }
        return new ArrayList<>(lockKeys);
    }

    private WmsTaskResponse updateTaskLocked(RequestContext context, Long id, WmsTaskRequest request) {
        String reqTaskType = request != null && request.getHeader() != null ? request.getHeader().getTaskType() : null;
        validateWmsLogisticsEnabled(context, reqTaskType);

        if (request == null || request.getHeader() == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_blank_header);
        }
        WmsTaskDTO headerDTO = request.getHeader();
        List<WmsTaskLineDTO> detailDTOs = request.getLines();
        Set<Long> deleteIds = request.getDeleteIds();

        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

        if (!ApplicationConstants.STATUS_NEW.equals(task.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_invalid_status, task.getStatus());
        }
        if (!ApplicationConstants.WmsTaskState.NEW.getCode().equals(task.getState())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_invalid_state, task.getState());
        }

        WmsDocumentCodeValidator.validateUnchanged(task.getCode(), headerDTO.getCode());
        headerDTO.setCode(task.getCode());

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        Instant now = Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        if (headerDTO != null) {
            if (headerDTO.getOrgId() != null) {
                task.setOrgId(headerDTO.getOrgId());
            }
            if (headerDTO.getOperatorId() != null) {
                task.setOperatorId(headerDTO.getOperatorId());
            }
            if (headerDTO.getDescription() != null) {
                task.setDescription(headerDTO.getDescription());
            }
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
                pickingFulfillmentService.cancelUnexecuted(context, toDelete);
                taskLineRepo.deleteAll(toDelete);
            }
        }

        if (!CollectionUtils.isEmpty(detailDTOs)) {
            Map<Long, InvTransaction> putAwaySources = synchronizePutAwaySourceLocations(
                    context,
                    task.getTaskType(),
                    detailDTOs
            );
            TaskLineReferences refs = loadTaskLineReferences(context, detailDTOs);
            List<WmsTaskLine> existingDetails = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), savedTask.getId());
            Map<Long, WmsTaskLine> existingMap = existingDetails.stream().collect(Collectors.toMap(WmsTaskLine::getId, f -> f, (a, b) -> a));
            validateTaskLineInputs(context, detailDTOs, refs, existingMap);
            validatePickingProgressInputs(task.getTaskType(), detailDTOs, existingMap);

            List<WmsTaskLine> toSave = new ArrayList<>();
            for (WmsTaskLineDTO dto : detailDTOs) {
                WmsTaskLine dtl = dto.getId() != null ? existingMap.get(dto.getId()) : null;
                ItemDTO item = refs.items().get(dto.getItemCode());
                LotMaster lot = resolveTaskLot(dto, refs);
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
                    dtl.updateFromDTO(context, dto);
                    if (item != null) dtl.setItemId(item.getId());
                    if (dto.getSiteId() != null) dtl.setSiteId(dto.getSiteId());
                    if (dto.getWarehouseId() != null) dtl.setWarehouseId(dto.getWarehouseId());
                    if (lot != null) dtl.setLotId(lot.getId());
                    if (fromLoc != null) {
                        dtl.setFromLocationId(fromLoc.getId());
                    } else if (dto.getFromLocationId() != null) {
                        dtl.setFromLocationId(dto.getFromLocationId());
                    }
                    if (toLoc != null) {
                        dtl.setToLocationId(toLoc.getId());
                    } else if (dto.getToLocationId() != null) {
                        dtl.setToLocationId(dto.getToLocationId());
                    }
                    if (dto.getQuantity() != null) dtl.setQuantity(dto.getQuantity());
                    if (dto.getUnit() != null) dtl.setUnit(dto.getUnit());
                    if (dto.getRefType() != null) dtl.setRefType(dto.getRefType());
                    if (dto.getRefHeaderCode() != null) dtl.setRefHeaderCode(dto.getRefHeaderCode());
                    if (dto.getRefLineId() != null) dtl.setRefLineId(dto.getRefLineId());
                    if (dto.getRefId() != null) dtl.setRefId(dto.getRefId());
                    if (dto.getDescription() != null) dtl.setDescription(dto.getDescription());
                    dtl.setUpdateBy(updater);
                    dtl.setModifiedDate(now);
                }
                validateAndApplyPutAwaySource(dtl, dto, putAwaySources);
                dtl.normalizeReferenceType(savedTask.getTaskType());
                toSave.add(dtl);
            }
            List<WmsTaskLine> effectiveLines = new ArrayList<>(existingDetails);
            toSave.stream().filter(line -> !existingMap.containsKey(line.getId()))
                    .forEach(effectiveLines::add);
            validatePickingPlan(context, savedTask.getTaskType(), effectiveLines, true);
            taskLineRepo.saveAll(toSave);
            pickingFulfillmentService.synchronize(context, savedTask, effectiveLines);
            giDoReferenceService.cancelDoPickingUsage(context, savedTask.getCode());
            giDoReferenceService.recordDoPickingUsage(context, savedTask, effectiveLines);
            validatePersistedPickingSources(context, savedTask, effectiveLines);
        } else {
            List<WmsTaskLine> existingDetails = taskLineRepo.findByCompanyIdAndTaskId(
                    context.getCompanyId(), savedTask.getId());
            itemService.validateActiveItems(context, existingDetails.stream()
                    .map(WmsTaskLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet()));
            validatePickingPlan(context, savedTask.getTaskType(), existingDetails);
            validatePersistedPickingSources(context, savedTask, existingDetails);
        }

        headerDTO.setId(savedTask.getId());
        return new WmsTaskResponse().buildInfoResponse(headerDTO, infoMessages);
    }

    public void deleteTask(RequestContext context, Long id) {
        String taskLockKey = RedisLockService.LockKeyBuilder.wmsTask(context.getCompanyId(), id);
        redisLockService.execute(taskLockKey, () -> transactionTemplate.execute(status -> {
            deleteTaskLocked(context, id);
            return null;
        }));
    }

    private void deleteTaskLocked(RequestContext context, Long id) {
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

        validateWmsLogisticsEnabled(context, task.getTaskType());

        if (!ApplicationConstants.STATUS_NEW.equals(task.getStatus())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_invalid_status, task.getStatus());
        }
        if (!ApplicationConstants.WmsTaskState.NEW.getCode().equals(task.getState())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_invalid_state, task.getState());
        }

        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        boolean hasExecutedQuantity = details.stream()
                .map(WmsTaskLine::getExecutedQuantity)
                .filter(Objects::nonNull)
                .anyMatch(quantity -> quantity.compareTo(BigDecimal.ZERO) > 0);
        if (hasExecutedQuantity) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_state,
                    task.getState());
        }
        pickingFulfillmentService.cancelUnexecuted(context, details);
        giDoReferenceService.cancelDoPickingUsage(context, task.getCode());
        if (!details.isEmpty()) {
            taskLineRepo.deleteAll(details);
        }
        taskRepo.delete(task);
    }

    public WmsTaskDTO startRequest(RequestContext context, Long id) {
        List<String> lockKeys = buildTaskAndSourceLockKeys(context, id);
        return redisLockService.executeMultiLock(lockKeys,
                () -> transactionTemplate.execute(status -> startRequestLocked(context, id)),
                0, 0);
    }

    private WmsTaskDTO startRequestLocked(RequestContext context, Long id) {
        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));
        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        itemService.validateActiveItems(context, details.stream().map(WmsTaskLine::getItemId)
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        putAwayLotService.ensureFromSource(context, task, details);
        validatePersistedPickingSources(context, task, details);
        validatePickingPlan(context, task.getTaskType(), details);
        // Gửi workflow không được ghi nhận execution hay di chuyển tồn vật lý.
        // Tác nghiệp chỉ bắt đầu sau callback APPROVED của workflow lib.
        WmsTask startedTask = wmsTaskTransitionService.startTask(context, id);
        return mapToDTO(context, startedTask, details);
    }

    public WmsTaskDTO cancelRequest(RequestContext context, Integer status, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        List<String> lockKeys = buildTaskAndSourceLockKeys(context, rootId);
        return redisLockService.executeMultiLock(
                lockKeys,
                () -> transactionTemplate.execute(transactionStatus ->
                        cancelRequestLocked(context, status, rootId)),
                0,
                0
        );
    }

    private WmsTaskDTO cancelRequestLocked(RequestContext context, Integer status, Long rootId) {
        validatePickingCanBeCancelledDirectly(context, rootId);

        WmsTask task = wmsTaskTransitionService.reject(context, rootId);
        task.setStatus(Optional.ofNullable(status).orElse(ApplicationConstants.STATUS_CANCELLED));
        task.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
        WmsTask saved = taskRepo.save(task);
        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), saved.getId());
        pickingFulfillmentService.cancelUnexecuted(context, details);
        giDoReferenceService.cancelDoPickingUsage(context, saved.getCode());
        return mapToDTO(context, saved, details);
    }

    public void finishRequest(RequestContext context, Integer status, WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request)
                .map(WorkflowRequest::getRootId)
                .orElse(0L);
        getLogSyncDataService().logProcessVoid(
                context,
                String.valueOf(rootId),
                "WmsTaskService.finishRequest() ---> Status: " + status,
                "WMS_TASK",
                () -> finishRequestLogged(context, status, rootId),
                true
        );
    }

    private void finishRequestLogged(
            RequestContext context,
            Integer status,
            Long rootId
    ) {
        List<String> lockKeys = buildTaskAndSourceLockKeys(context, rootId);
        redisLockService.executeMultiLock(lockKeys,
                () -> transactionTemplate.execute(transactionStatus -> {
                    if (ApplicationConstants.STATUS_APPROVED.equals(status)) {
                        approveAndAutoExecutePlannedTask(context, rootId);
                    } else {
                        validatePickingCanBeCancelledDirectly(context, rootId);
                        wmsTaskTransitionService.reject(context, rootId);
                        pickingFulfillmentService.cancelUnexecuted(
                                context,
                                taskLineRepo.findByCompanyIdAndTaskId(
                                        context.getCompanyId(),
                                        rootId
                                )
                        );
                    }
                    return null;
                }), 0, 0);
    }

    private LogSyncDataService getLogSyncDataService() {
        return StaticContextAccessor.getBean(LogSyncDataService.class);
    }

    public WmsTask approveTask(RequestContext context, Long id) {
        List<String> lockKeys = buildTaskAndSourceLockKeys(context, id);
        return redisLockService.executeMultiLock(
                lockKeys,
                () -> transactionTemplate.execute(status ->
                        approveAndAutoExecutePlannedTask(context, id)),
                0,
                0
        );
    }

    /**
     * Duyệt task và tự ghi nhận kế hoạch Web đã có đủ dữ liệu vật lý.
     *
     * <p>PUT_AWAY cần vị trí đích; PICKING cần lot và vị trí nguồn. Khi dữ liệu kế hoạch
     * đã đầy đủ, callback workflow chính là xác nhận thực thi và đi qua cùng pipeline
     * {@code executeTaskLocked}. PICKING thieu lo/vi tri nguon phai bi tu choi truoc khi
     * chuyen trang thai; PUT_AWAY thieu vi tri dich van cho phan bo.</p>
     */
    private WmsTask approveAndAutoExecutePlannedTask(RequestContext context, Long id) {
        WmsTask currentTask = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_id,
                        id
                ));
        List<WmsTaskLine> currentLines = taskLineRepo.findByCompanyIdAndTaskId(
                context.getCompanyId(),
                id
        );
        itemService.validateActiveItems(context, currentLines.stream().map(WmsTaskLine::getItemId)
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        putAwayLotService.ensureFromSource(context, currentTask, currentLines);
        validatePersistedPickingSources(context, currentTask, currentLines);
        validatePickingPlan(context, currentTask.getTaskType(), currentLines);

        WmsTask approvedTask = wmsTaskTransitionService.approve(context, id);
        if (ApplicationConstants.WmsTaskType.PICKING.getCode()
                .equals(approvedTask.getTaskType())) {
            return autoExecutePlannedPicking(context, approvedTask);
        }
        if (!ApplicationConstants.WmsTaskType.PUT_AWAY.getCode()
                .equals(approvedTask.getTaskType())) {
            return approvedTask;
        }

        List<WmsTaskLine> lines = taskLineRepo.findByCompanyIdAndTaskId(
                context.getCompanyId(),
                approvedTask.getId()
        );
        List<WmsTaskLine> remainingLines = lines.stream()
                .filter(line -> !ApplicationConstants.WmsTaskState.CANCELLED.getCode()
                        .equals(line.getState()))
                .filter(line -> remainingQuantity(line)
                        .compareTo(ApplicationConstants.EPSILON) > 0)
                .toList();

        if (remainingLines.isEmpty()
                || remainingLines.stream().anyMatch(line -> line.getToLocationId() == null)) {
            return approvedTask;
        }

        List<WmsTaskExecutionDTO> executions = remainingLines.stream()
                .map(line -> WmsTaskExecutionDTO.builder()
                        .taskLineId(line.getId())
                        .actualQuantity(remainingQuantity(line))
                        .build())
                .toList();

        executeTaskLocked(context, approvedTask.getId(), executions);
        return taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), approvedTask.getId())
                .orElse(approvedTask);
    }

    /**
     * Web Picking is fully planned before workflow submission. The workflow callback is therefore
     * the confirmation point and must write the execution ledger; the UI has no second execute call.
     */
    private WmsTask autoExecutePlannedPicking(
            RequestContext context,
            WmsTask approvedTask
    ) {
        List<WmsTaskLine> lines = taskLineRepo.findByCompanyIdAndTaskId(
                context.getCompanyId(),
                approvedTask.getId()
        );
        List<WmsTaskLine> remainingLines = lines.stream()
                .filter(line -> !ApplicationConstants.WmsTaskState.CANCELLED.getCode()
                        .equals(line.getState()))
                .filter(line -> remainingQuantity(line)
                        .compareTo(ApplicationConstants.EPSILON) > 0)
                .toList();
        if (remainingLines.isEmpty()) {
            return approvedTask;
        }
        Map<Long, LotMaster> lotById = loadPickingLots(context, remainingLines);
        Map<Long, WarehouseLocation> locationById = loadPickingLocations(
                context, remainingLines);
        List<WmsTaskExecutionDTO> executions = remainingLines.stream()
                .map(line -> buildWorkflowPickingExecution(
                        approvedTask, line, lotById, locationById))
                .toList();

        executeTaskLocked(context, approvedTask.getId(), executions);
        return reloadTask(context, approvedTask);
    }

    private Map<Long, LotMaster> loadPickingLots(
            RequestContext context,
            List<WmsTaskLine> lines
    ) {
        Set<Long> lotIds = lines.stream()
                .map(WmsTaskLine::getLotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return lotMasterRepo.findAllByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        lotIds
                ).stream()
                .collect(Collectors.toMap(LotMaster::getId, Function.identity()));
    }

    /** REQ-GI chi giu bucket ton; Picking phai xac dinh lo va nguon thuc lay. */
    private void validatePickingPlan(
            RequestContext context,
            String taskType,
            List<WmsTaskLine> lines
    ) {
        validatePickingPlan(context, taskType, lines, false);
    }

    private void validatePickingPlan(
            RequestContext context,
            String taskType,
            List<WmsTaskLine> lines,
            boolean resolveNewSources
    ) {
        if (!ApplicationConstants.WmsTaskType.PICKING.getCode().equals(taskType)) {
            return;
        }
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        if (config == null || !config.isEnableWarehouseLogistics()) {
            return;
        }
        List<WmsTaskLine> activeLines = lines.stream()
                .filter(line -> !ApplicationConstants.WmsTaskState.CANCELLED.getCode()
                        .equals(line.getState()))
                .filter(line -> !"DO".equalsIgnoreCase(line.getRefType())
                        && !ApplicationConstants.TransactionType.DO.getValue().equalsIgnoreCase(line.getRefType()))
                .toList();
        for (WmsTaskLine line : activeLines) {
            if (line.getLotId() == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_found);
            }
            if (line.getFromLocationId() == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id,
                        line.getId());
            }
        }
        if (activeLines.isEmpty()) {
            return;
        }
        Map<Long, LotMaster> lots = loadPickingLots(context, activeLines);
        Map<Long, WarehouseLocation> locations = loadPickingLocations(context, activeLines);
        boolean moveToStaging = ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                .equals(config.getPickingLocationMode());
        for (WmsTaskLine line : activeLines) {
            LotMaster lot = lots.get(line.getLotId());
            if (lot == null || !Objects.equals(ApplicationConstants.STATUS_ACTIVE, lot.getStatus())
                    || StringUtils.isBlank(lot.getCode())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_found);
            }
            if (!LotService.isNotExpired(lot.getExpiredDate(), context.getRequestTime() != null
                    ? context.getRequestTime() : Instant.now())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
            }
            if (!Objects.equals(lot.getItemId(), line.getItemId())
                    || !Objects.equals(lot.getSiteId(), line.getSiteId())
                    || !Objects.equals(lot.getWarehouseId(), line.getWarehouseId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id,
                        line.getId());
            }
            if (PickingStockSource.isOfficial(line.getStockSource())) {
                if (!Objects.equals(lot.getLocationId(), line.getInventoryLocationId())
                        || !Objects.equals(lot.getLocationId(), line.getFromLocationId())) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id,
                            line.getId());
                }
            }
            // Vi tri vat ly sau Put-away co the khac vi tri ton chinh thuc cua LotMaster.
            WarehouseLocation location = locations.get(line.getFromLocationId());
            if (location == null || StringUtils.isBlank(location.getCode())
                    || !Objects.equals(location.getStatus(), ApplicationConstants.STATUS_ACTIVE)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
            }
            if (!Objects.equals(location.getWarehouseId(), line.getWarehouseId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse);
            }
            if (!Boolean.TRUE.equals(location.getIsLeaf())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
            }
            validatePickingDestination(line, locations, moveToStaging);
        }
        if (resolveNewSources) {
            pickingStockService.resolveAndValidateNewPlanSources(context, activeLines);
        } else {
            pickingStockService.validatePlan(context, activeLines);
        }
    }

    private void validatePickingDestination(
            WmsTaskLine line,
            Map<Long, WarehouseLocation> locations,
            boolean moveToStaging
    ) {
        // Duyet Web tu execute ke hoach, nen phai chan thieu/sai staging ngay luc luu va gui duyet.
        if (line.getToLocationId() == null) {
            if (moveToStaging) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_to_location_id,
                        line.getId());
            }
            return;
        }
        WarehouseLocation target = locations.get(line.getToLocationId());
        if (target == null || StringUtils.isBlank(target.getCode())
                || !Objects.equals(target.getStatus(), ApplicationConstants.STATUS_ACTIVE)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
        }
        if (!Objects.equals(target.getWarehouseId(), line.getWarehouseId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse);
        }
        if (!Boolean.TRUE.equals(target.getIsLeaf())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
        }
        if (moveToStaging && Objects.equals(target.getId(), line.getFromLocationId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_location_id,
                    line.getId());
        }
    }

    /** CRUD khong duoc gia lap execution hoac huy dong de bo qua kiem tra ton. */
    private void validatePickingProgressInputs(
            String taskType,
            List<WmsTaskLineDTO> lines,
            Map<Long, WmsTaskLine> existingById
    ) {
        if (!ApplicationConstants.WmsTaskType.PICKING.getCode().equals(taskType)) {
            return;
        }
        for (WmsTaskLineDTO dto : lines) {
            WmsTaskLine existing = dto.getId() == null ? null : existingById.get(dto.getId());
            BigDecimal executed = existing == null ? BigDecimal.ZERO : safe(existing.getExecutedQuantity());
            if (dto.getExecutedQuantity() != null && dto.getExecutedQuantity().compareTo(executed) != 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_quantity,
                        dto.getId());
            }
            String state = existing == null ? ApplicationConstants.WmsTaskState.NEW.getCode() : existing.getState();
            if (dto.getState() != null && !Objects.equals(dto.getState(), state)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_invalid_state,
                        dto.getState());
            }
        }
    }

    private Map<Long, WarehouseLocation> loadPickingLocations(
            RequestContext context,
            List<WmsTaskLine> lines
    ) {
        Set<Long> locationIds = lines.stream()
                .flatMap(line -> Stream.of(
                        line.getFromLocationId(),
                        line.getToLocationId()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return warehouseLocationRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), locationIds)
                .stream()
                .collect(Collectors.toMap(
                        WarehouseLocation::getId,
                        Function.identity()
                ));

    }
    private WmsTaskExecutionDTO buildWorkflowPickingExecution(
            WmsTask task,
            WmsTaskLine line,
            Map<Long, LotMaster> lotById,
            Map<Long, WarehouseLocation> locationById
    ) {
        return WmsTaskExecutionDTO.builder()
                        .taskLineId(line.getId())
                        .actualLocationCode(Optional.ofNullable(
                                        locationById.get(line.getFromLocationId()))
                                .map(WarehouseLocation::getCode)
                                .orElse(null))
                        .actualLotCode(Optional.ofNullable(lotById.get(line.getLotId()))
                                .map(LotMaster::getCode)
                                .orElse(null))
                        .toLocationCode(Optional.ofNullable(
                                        locationById.get(line.getToLocationId()))
                                .map(WarehouseLocation::getCode)
                                .orElse(null))
                        .actualQuantity(remainingQuantity(line))
                        .idempotencyKey(String.format(
                                "WORKFLOW-PICK-%d-%d-%s",
                                task.getId(),
                                line.getId(),
                                Optional.ofNullable(line.getExecutedQuantity())
                                        .orElse(BigDecimal.ZERO)
                                        .stripTrailingZeros()
                                        .toPlainString()
                        ))
                        .build();
    }

    private WmsTask reloadTask(RequestContext context, WmsTask fallback) {
        return taskRepo.findFirstByCompanyIdAndId(
                        context.getCompanyId(),
                        fallback.getId()
                )
                .orElse(fallback);
    }

    private BigDecimal remainingQuantity(WmsTaskLine line) {
        BigDecimal planned = Optional.ofNullable(line.getQuantity())
                .orElse(BigDecimal.ZERO);
        BigDecimal executed = Optional.ofNullable(line.getExecutedQuantity())
                .orElse(BigDecimal.ZERO);
        return planned.subtract(executed).max(BigDecimal.ZERO);
    }

    public WmsTask rejectTask(RequestContext context, Long id) {
        List<String> lockKeys = buildTaskAndSourceLockKeys(context, id);
        return redisLockService.executeMultiLock(
                lockKeys,
                () -> transactionTemplate.execute(status -> {
                    validatePickingCanBeCancelledDirectly(context, id);
                    WmsTask rejected = wmsTaskTransitionService.reject(context, id);
                    pickingFulfillmentService.cancelUnexecuted(
                            context,
                            taskLineRepo.findByCompanyIdAndTaskId(
                                    context.getCompanyId(),
                                    id
                            )
                    );
                    return rejected;
                }),
                0,
                0
        );
    }

    public WmsTask closeTask(RequestContext context, Long id) {
        List<String> lockKeys = buildTaskAndSourceLockKeys(context, id);
        return redisLockService.executeMultiLock(
                lockKeys,
                () -> transactionTemplate.execute(status -> {
                    validatePickingCanBeCancelledDirectly(context, id);
                    WmsTask closed = wmsTaskTransitionService.close(context, id);
                    pickingFulfillmentService.cancelUnexecuted(
                            context,
                            taskLineRepo.findByCompanyIdAndTaskId(
                                    context.getCompanyId(),
                                    id
                            )
                    );
                    return closed;
                }),
                0,
                0
        );
    }

    /**
     * Picking đã phát sinh execution chỉ được hoàn tác qua hủy GI/put-back.
     * Chặn reject/close trực tiếp để không để hàng tại staging và fulfillment bị treo.
     */
    private void validatePickingCanBeCancelledDirectly(
            RequestContext context,
            Long taskId
    ) {
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), taskId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_id,
                        taskId
                ));

        if (!ApplicationConstants.WmsTaskType.PICKING.getCode()
                .equals(task.getTaskType())) {
            return;
        }

        boolean hasExecution = taskLineRepo
                .findByCompanyIdAndTaskId(context.getCompanyId(), taskId)
                .stream()
                .map(WmsTaskLine::getExecutedQuantity)
                .filter(Objects::nonNull)
                .anyMatch(quantity -> quantity.compareTo(BigDecimal.ZERO) > 0);

        if (hasExecution) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_state,
                    task.getState()
            );
        }
    }

    private List<String> buildTaskAndSourceLockKeys(RequestContext context, Long taskId) {
        List<WmsTaskLine> lines = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), taskId);
        Set<String> lockKeys = new LinkedHashSet<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsTask(context.getCompanyId(), taskId));
        addPickingPoolLockKeys(lockKeys, context.getCompanyId(), lines);
        lines.stream()
                .filter(line -> line.getRefId() != null && line.getRefType() != null)
                .map(line -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                        context.getCompanyId(), line.getRefType(), line.getRefId()))
                .forEach(lockKeys::add);
        lines.stream()
                .filter(line -> ApplicationConstants.WmsRefType.REQ_GI.getCode()
                        .equalsIgnoreCase(line.getRefType()))
                .map(WmsTaskLine::getRequestHeaderId)
                .filter(Objects::nonNull)
                .map(requestHeaderId -> RedisLockService.LockKeyBuilder.wmsRequest(
                        context.getCompanyId(),
                        requestHeaderId
                ))
                .forEach(lockKeys::add);
        return new ArrayList<>(lockKeys);
    }

    /** Khoa chung ton chua co vi tri cho lap ke hoach, Picking va Put-away. */
    private void addPickingPoolLockKeys(
            Set<String> lockKeys,
            Long companyId,
            List<WmsTaskLine> lines
    ) {
        lines.forEach(line -> {
            addPickingPoolLockKey(
                    lockKeys, companyId, line.getSiteId(), line.getWarehouseId(), line.getItemId()
            );
            Long inventoryLocationId = ApplicationConstants.WmsRefType.GR.getCode().equals(line.getRefType())
                    ? line.getFromLocationId() : line.getInventoryLocationId();
            addOfficialStockLockKey(lockKeys, companyId, line.getSiteId(), line.getWarehouseId(),
                    line.getItemId(), inventoryLocationId);
        });
    }

    private void addPickingPoolLockKey(
            Set<String> lockKeys,
            Long companyId,
            Long siteId,
            Long warehouseId,
            Long itemId
    ) {
        if (siteId != null && warehouseId != null && itemId != null) {
            lockKeys.add(RedisLockService.LockKeyBuilder.wmsPickingPool(
                    companyId, siteId, warehouseId, itemId
            ));
        }
    }

    /** Dung cung khoa bucket voi Core GI de doc lo va execution tren cung mot snapshot. */
    private void addOfficialStockLockKey(
            Set<String> lockKeys,
            Long companyId,
            Long siteId,
            Long warehouseId,
            Long itemId,
            Long inventoryLocationId
    ) {
        if (siteId != null && warehouseId != null && itemId != null) {
            lockKeys.add(RedisLockService.LockKeyBuilder.itemWarehouse(
                    companyId, itemId, siteId, warehouseId, inventoryLocationId
            ));
        }
    }

    public WmsTaskDTO generatePutAwayTask(RequestContext context, String grCode) {
        return executePutAwayGenerationLocked(
                context,
                grCode,
                () -> generatePutAwayTaskLocked(context, grCode, true)
        );
    }

    public WmsTaskDTO generatePutAwayTaskAfterApproval(RequestContext context, String grCode) {
        return executePutAwayGenerationLocked(
                context,
                grCode,
                () -> generatePutAwayTaskLocked(context, grCode, false)
        );
    }

    public WmsTaskDTO autoCompletePutAwayAfterGrApproval(
            RequestContext context,
            String grCode
    ) {
        return executePutAwayGenerationLocked(
                context,
                grCode,
                () -> autoCompletePutAwayAfterGrApprovalLocked(context, grCode)
        );
    }

    private WmsTaskDTO autoCompletePutAwayAfterGrApprovalLocked(
            RequestContext context,
            String grCode
    ) {
        WmsTaskDTO generated = generatePutAwayTaskLocked(context, grCode, true);
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), generated.getId())
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source,
                        ApplicationConstants.WmsTaskType.PUT_AWAY.getCode(),
                        grCode
                ));
        List<WmsTaskLine> lines = taskLineRepo.findByCompanyIdAndTaskId(
                context.getCompanyId(), task.getId());
        if (ApplicationConstants.WmsTaskState.COMPLETED.getCode().equals(task.getState())) {
            return mapToDTO(context, task, lines);
        }

        // AUTO_CREATE dùng vị trí trên GR làm vị trí đích mặc định và tự hoàn tất cất hàng.
        // Nếu GR không có vị trí thì không được đoán đích; giữ task NEW để người dùng phân bổ thủ công.
        if (lines.stream().anyMatch(line -> line.getFromLocationId() == null)) {
            log.warn("Cannot auto-complete Put Away Task {} because a GR line has no location", task.getCode());
            return generated;
        }
        lines.forEach(line -> line.setToLocationId(line.getFromLocationId()));
        taskLineRepo.saveAll(lines);

        if (ApplicationConstants.STATUS_NEW.equals(task.getStatus())) {
            task.setStatus(ApplicationConstants.STATUS_PENDING);
            task.setState(ApplicationConstants.WmsTaskState.NEW.getCode());
            task.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
            task.setModifiedDate(context.getRequestTime() != null
                    ? context.getRequestTime() : Instant.now());
            taskRepo.save(task);
        }

        WmsTask completed = approveAndAutoExecutePlannedTask(context, task.getId());
        return mapToDTO(
                context,
                completed,
                taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId())
        );
    }

    private WmsTaskDTO executePutAwayGenerationLocked(
            RequestContext context,
            String grCode,
            Supplier<WmsTaskDTO> action
    ) {
        Set<String> lockKeys = new LinkedHashSet<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsSourceHeader(
                context.getCompanyId(),
                ApplicationConstants.WmsRefType.GR.getCode(),
                grCode
        ));

        // AUTO_CREATE co the cat ngay trong cung transaction; khoa pool truoc khi doc so du.
        InvHeader source = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), grCode)
                .orElse(null);
        if (source != null && source.getId() != null) {
            List<InvTransaction> sourceLines = invTransactionRepo.findByCompanyIdAndInvHeaderIdIn(
                    context.getCompanyId(), Set.of(source.getId())
            );
            sourceLines.forEach(line -> {
                addPickingPoolLockKey(lockKeys, context.getCompanyId(), line.getSiteId(),
                        line.getWarehouseId(), line.getItemId());
                addOfficialStockLockKey(lockKeys, context.getCompanyId(), line.getSiteId(),
                        line.getWarehouseId(), line.getItemId(), line.getLocationId());
            });
        }

        return redisLockService.executeMultiLock(
                new ArrayList<>(lockKeys),
                () -> transactionTemplate.execute(status -> action.get()),
                0,
                0
        );
    }

    /**
     * Chuẩn bị hủy GR ở Layer 2: chỉ cho hủy khi hàng chưa được cất và đóng task
     * PUT_AWAY chưa thực hiện để không còn workflow/task mồ côi.
     */
    public void cancelUnexecutedPutAwayForGr(RequestContext context, String grCode) {
        Set<Long> taskIds = taskLineRepo.findByCompanyIdAndRefHeaderCode(
                        context.getCompanyId(), grCode)
                .stream()
                .map(WmsTaskLine::getTaskId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (taskIds.isEmpty()) {
            return;
        }

        List<String> taskLockKeys = taskIds.stream()
                .map(taskId -> RedisLockService.LockKeyBuilder.wmsTask(
                        context.getCompanyId(), taskId))
                .toList();
        redisLockService.executeMultiLock(taskLockKeys, () -> transactionTemplate.execute(status -> {
            List<WmsTaskLine> referencedLines;
            try (Stream<WmsTaskLine> stream = taskLineRepo.streamAllByCompanyIdAndRefHeaderCode(
                    context.getCompanyId(), grCode)) {
                referencedLines = stream.toList();
            }

            Set<Long> referencedTaskIds = referencedLines.stream()
                    .map(WmsTaskLine::getTaskId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            Map<Long, WmsTask> taskById;
            try (Stream<WmsTask> stream = taskRepo.streamAllByCompanyIdAndIdIn(
                    context.getCompanyId(), referencedTaskIds)) {
                taskById = stream.collect(Collectors.toMap(WmsTask::getId, Function.identity()));
            }

            List<WmsTask> activePutAwayTasks = taskById.values().stream()
                    .filter(task -> ApplicationConstants.WmsTaskType.PUT_AWAY.getCode()
                            .equals(task.getTaskType()))
                    .filter(task -> !ApplicationConstants.STATUS_REJECTED.equals(task.getStatus())
                            && !ApplicationConstants.STATUS_CANCELLED.equals(task.getStatus()))
                    .toList();
            Set<Long> activeTaskIds = activePutAwayTasks.stream()
                    .map(WmsTask::getId)
                    .collect(Collectors.toSet());
            boolean hasExecution = referencedLines.stream()
                    .filter(line -> activeTaskIds.contains(line.getTaskId()))
                    .map(WmsTaskLine::getExecutedQuantity)
                    .filter(Objects::nonNull)
                    .anyMatch(quantity -> quantity.compareTo(BigDecimal.ZERO) > 0);
            if (hasExecution) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_state,
                        ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
            }

            for (WmsTask task : activePutAwayTasks) {
                wmsTaskTransitionService.close(context, task.getId());
            }
            referencedLines.stream()
                    .filter(line -> activeTaskIds.contains(line.getTaskId()))
                    .forEach(line -> {
                        line.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
                        line.setStatus(ApplicationConstants.STATUS_CANCELLED);
                        line.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
                        line.setModifiedDate(context.getRequestTime() != null
                                ? context.getRequestTime() : Instant.now());
                    });
            taskLineRepo.saveAll(referencedLines.stream()
                    .filter(line -> activeTaskIds.contains(line.getTaskId()))
                    .toList());
            return null;
        }), 2, 100);
    }

    private WmsTaskDTO generatePutAwayTaskLocked(RequestContext context, String grCode,
                                                 boolean requirePersistedApprovedStatus) {
        validateWmsLogisticsEnabled(context, ApplicationConstants.WmsTaskType.PUT_AWAY.getCode());

        InvHeader grHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), grCode)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source, "GR", grCode));
        if (!ApplicationConstants.TransactionType.GR.getValue().equalsIgnoreCase(grHeader.getTransaction())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                    grCode);
        }
        if (requirePersistedApprovedStatus
                && !ApplicationConstants.STATUS_APPROVED.equals(grHeader.getStatus())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                    grCode, grHeader.getStatus());
        }

        List<WmsTask> relatedTasks = findPutAwayTasksForGr(context, grCode);
        Optional<WmsTask> activeTask = relatedTasks.stream()
                .filter(this::isActiveTask)
                .findFirst();
        if (activeTask.isPresent()) {
            WmsTask existing = activeTask.get();
            return mapToDTO(context, existing, taskLineRepo.findByCompanyIdAndTaskId(
                    context.getCompanyId(), existing.getId()));
        }

        Set<Long> itemIds = new HashSet<>();
        List<InvTransactionDTO> grTransactions;
        try (Stream<InvTransactionDTO> stream = invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), grHeader.getId(), true)) {
            grTransactions = stream.peek(tx -> { if (tx.getItemId() != null) itemIds.add(tx.getItemId()); })
                    .collect(Collectors.toList());
        }
        if (CollectionUtils.isEmpty(grTransactions)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines, "GR", grCode);
        }
        itemService.validateActiveItems(context, itemIds);

        Map<Long, BigDecimal> allocatedByTransaction = loadAllocatedPutAwayQuantityByIds(
                context,
                grTransactions.stream()
                        .map(InvTransactionDTO::getId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet())
        );
        List<InvTransactionDTO> remainingTransactions = grTransactions.stream()
                .map(transaction -> {
                    BigDecimal received = ObjectUtils.defaultIfNull(
                            transaction.getQuantity(), BigDecimal.ZERO);
                    BigDecimal allocated = allocatedByTransaction.getOrDefault(
                            transaction.getId(), BigDecimal.ZERO);
                    transaction.setQuantity(received.subtract(allocated).max(BigDecimal.ZERO));
                    return transaction;
                })
                .filter(transaction -> transaction.getQuantity()
                        .compareTo(ApplicationConstants.EPSILON) > 0)
                .toList();
        if (remainingTransactions.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines,
                    ApplicationConstants.WmsRefType.GR.getCode(), grCode);
        }

        String taskCode = WmsTask.generateCodeFromSource(
                ApplicationConstants.WmsTaskType.PUT_AWAY,
                grCode,
                grHeader.getId(),
                !relatedTasks.isEmpty()
        );
        SourceTaskMetadata metadata = resolveSourceTaskMetadata(context, grHeader);
        WmsTask task = WmsTask.of(
                context,
                taskCode,
                ApplicationConstants.WmsTaskType.PUT_AWAY,
                metadata.orgId(),
                metadata.description()
        );
        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskLine> details = remainingTransactions.stream()
                .map(transaction -> WmsTaskLine.of(context, savedTask.getId(), transaction,
                        ApplicationConstants.WmsRefType.GR, grCode))
                .toList();

        List<WmsTaskLine> savedDetails = taskLineRepo.saveAll(details);
        return mapToDTO(context, savedTask, savedDetails);
    }

    @Transactional
    public WmsTaskDTO generatePickingTask(RequestContext context, String giCode) {
        InvHeader giHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), giCode)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source, "GI", giCode));
        validateWmsLogisticsEnabled(context, giHeader);

        boolean validPickingSource = !giHeader.isWmsRequestSource()
                && giHeader.isReleasedGoodsIssue()
                && giExecutionPolicyService.requiresLocalPicking(context, giHeader);

        if (!validPickingSource) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                    giCode,
                    giHeader.getStatus()
            );
        }

        List<WmsTask> relatedTasks = findPickingTasksForGi(context, giCode);
        Optional<WmsTask> activeTask = relatedTasks.stream()
                .filter(this::isActiveTask)
                .findFirst();

        if (activeTask.isPresent()) {
            WmsTask task = activeTask.get();
            return mapToDTO(
                    context,
                    task,
                    taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId())
            );
        }

        List<InvTransactionDTO> giTransactions;
        try (Stream<InvTransactionDTO> stream = invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), giHeader.getId(), true)) {
            giTransactions = stream.collect(Collectors.toList());
        }
        if (CollectionUtils.isEmpty(giTransactions)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines, "GI", giCode);
        }

        String taskCode = WmsTask.generateCodeFromSource(
                ApplicationConstants.WmsTaskType.PICKING,
                giCode,
                giHeader.getId(),
                !relatedTasks.isEmpty()
        );

        SourceTaskMetadata metadata = resolveSourceTaskMetadata(context, giHeader);
        WmsTask task = WmsTask.of(
                context,
                taskCode,
                ApplicationConstants.WmsTaskType.PICKING,
                metadata.orgId(),
                metadata.description()
        );
        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskLine> details = buildPickingPlan(
                context,
                savedTask.getId(),
                giTransactions,
                giTransactions.stream().collect(Collectors.toMap(
                        InvTransactionDTO::getId,
                        ignored -> giCode,
                        (first, ignored) -> first
                ))
        );

        List<WmsTaskLine> savedDetails = taskLineRepo.saveAll(details);
        return mapToDTO(context, savedTask, savedDetails);
    }

    /**
     * Resolve picking sources from Layer-2 physical stock. Put-away only moves
     * {@link ItemLocation}, therefore the location on the GI transaction or
     * {@link LotMaster} must not be used as the physical source of truth.
     */
    private List<WmsTaskLine> buildPickingPlan(
            RequestContext context,
            Long taskId,
            List<InvTransactionDTO> transactions,
            Map<Long, String> headerCodeByTransaction
    ) {
        Set<Long> siteIds = transactions.stream()
                .map(InvTransactionDTO::getSiteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> warehouseIds = transactions.stream()
                .map(InvTransactionDTO::getWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> itemIds = transactions.stream()
                .map(InvTransactionDTO::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        itemService.validateActiveItems(context, itemIds);

        List<ItemLocation> physicalStocks;
        if (siteIds.isEmpty() || warehouseIds.isEmpty() || itemIds.isEmpty()) {
            physicalStocks = List.of();
        } else {
            try (Stream<ItemLocation> stream = itemLocationRepo
                    .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                            context.getCompanyId(),
                            siteIds,
                            warehouseIds,
                            itemIds
                    )) {
                physicalStocks = stream
                        .filter(stock -> stock.getLocationId() != null
                                && stock.getLotId() != null
                                && safe(stock.getAvailable()).compareTo(ApplicationConstants.EPSILON) > 0)
                        .toList();
            }
        }

        Set<Long> lotIds = physicalStocks.stream()
                .map(ItemLocation::getLotId)
                .collect(Collectors.toSet());
        Map<Long, LotMaster> lotsById;
        try (Stream<LotMaster> stream = lotIds.isEmpty()
                ? Stream.empty()
                : lotMasterRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            lotsById = stream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity(),
                    (first, ignored) -> first
            ));
        }

        Comparator<ItemLocation> pickingOrder = Comparator
                .comparing(
                        (ItemLocation stock) -> Optional.ofNullable(lotsById.get(stock.getLotId()))
                                .map(LotMaster::getExpiredDate)
                                .orElse(Instant.MAX)
                )
                .thenComparing(stock -> Optional.ofNullable(lotsById.get(stock.getLotId()))
                        .map(LotMaster::getReceiverDate)
                        .orElse(Instant.MAX))
                .thenComparing(ItemLocation::getLocationId)
                .thenComparing(ItemLocation::getLotId);

        List<ItemLocation> eligibleStocks = physicalStocks.stream()
                .filter(stock -> {
                    LotMaster lot = lotsById.get(stock.getLotId());
                    return lot != null
                            && safe(lot.getAvailable()).compareTo(ApplicationConstants.EPSILON) > 0;
                })
                .toList();
        Map<PickingPlanStockKey, BigDecimal> remainingByStock = eligibleStocks.stream()
                .collect(Collectors.toMap(
                        this::toPickingPlanStockKey,
                        stock -> safe(stock.getAvailable()),
                        BigDecimal::add,
                        LinkedHashMap::new
                ));
        Map<Long, BigDecimal> remainingByLot = lotsById.values().stream()
                .collect(Collectors.toMap(
                        LotMaster::getId,
                        lot -> safe(lot.getAvailable()),
                        BigDecimal::max
                ));
        List<ItemLocation> orderedStocks = eligibleStocks.stream()
                .sorted(pickingOrder)
                .toList();
        List<WmsTaskLine> result = new ArrayList<>();

        for (InvTransactionDTO transaction : transactions) {
            BigDecimal remaining = safe(transaction.getQuantity());
            for (ItemLocation stock : orderedStocks) {
                if (!matchesPickingTransaction(stock, transaction)) {
                    continue;
                }

                PickingPlanStockKey stockKey = toPickingPlanStockKey(stock);
                BigDecimal available = remainingByStock.getOrDefault(stockKey, BigDecimal.ZERO);
                BigDecimal lotAvailable = remainingByLot.getOrDefault(stock.getLotId(), BigDecimal.ZERO);
                if (available.compareTo(ApplicationConstants.EPSILON) <= 0
                        || lotAvailable.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    continue;
                }

                BigDecimal allocated = remaining.min(available).min(lotAvailable);
                result.add(WmsTaskLine.pickingPlan(
                        context,
                        taskId,
                        transaction,
                        headerCodeByTransaction.get(transaction.getId()),
                        stock.getLotId(),
                        stock.getLocationId(),
                        allocated
                ));
                remainingByStock.put(stockKey, available.subtract(allocated));
                remainingByLot.put(stock.getLotId(), lotAvailable.subtract(allocated));
                remaining = remaining.subtract(allocated);

                if (remaining.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    break;
                }
            }

            if (remaining.compareTo(ApplicationConstants.EPSILON) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand
                );
            }
        }

        return result;
    }

    private boolean matchesPickingTransaction(ItemLocation stock, InvTransactionDTO transaction) {
        return Objects.equals(stock.getSiteId(), transaction.getSiteId())
                && Objects.equals(stock.getWarehouseId(), transaction.getWarehouseId())
                && Objects.equals(stock.getItemId(), transaction.getItemId())
                && (transaction.getLotId() == null
                || Objects.equals(stock.getLotId(), transaction.getLotId()));
    }

    private PickingPlanStockKey toPickingPlanStockKey(ItemLocation stock) {
        return new PickingPlanStockKey(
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

    private record PickingPlanStockKey(
            Long siteId,
            Long warehouseId,
            Long locationId,
            Long itemId,
            Long lotId
    ) {
    }

    public WmsTaskDTO generateTransferTask(RequestContext context, String trnCode) {
        validateWmsLogisticsEnabled(context, ApplicationConstants.WmsTaskType.TRANSFER.getCode());

        InvHeader snapshot = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), trnCode)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source, "TRN", trnCode));

        String headerLock = RedisLockService.LockKeyBuilder.wmsRequest(
                context.getCompanyId(),
                snapshot.getId()
        );
        return redisLockService.executeMultiLock(
                List.of(headerLock),
                () -> transactionTemplate.execute(status ->
                        generateTransferTaskLocked(context, snapshot.getId())),
                2,
                100
        );
    }

    private WmsTaskDTO generateTransferTaskLocked(
            RequestContext context,
            Long headerId
    ) {
        InvHeader trnHeader = invHeaderRepo.findByCompanyIdAndId(
                        context.getCompanyId(),
                        headerId
                )
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_validate_not_found_source,
                        ApplicationConstants.WmsRefType.TRANSFER.getCode(),
                        headerId
                ));

        if (!trnHeader.isReleasedTransfer()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_validate_invalid_source_status,
                    trnHeader.getCode(),
                    trnHeader.getStatus()
            );
        }

        String trnCode = trnHeader.getCode();
        String taskCode = WmsTask.generateCodeFromSource(
                ApplicationConstants.WmsTaskType.TRANSFER,
                trnCode,
                trnHeader.getId(),
                false
        );
        Optional<WmsTask> existing = taskRepo.findByCompanyIdAndCode(
                context.getCompanyId(),
                taskCode
        );
        if (existing.isEmpty()) {
            // Task cu co the mang ma chua chuan hoa; tim theo tham chieu de giu idempotency.
            try (Stream<WmsTask> stream = taskRepo.streamAllByReference(
                    context.getCompanyId(),
                    ApplicationConstants.WmsTaskType.TRANSFER.getCode(),
                    trnCode
            )) {
                existing = stream.findFirst();
            }
        }
        if (existing.isPresent()) {
            List<WmsTaskLine> existingLines =
                    taskLineRepo.findByCompanyIdAndTaskId(
                            context.getCompanyId(),
                            existing.get().getId()
                    );
            return mapToDTO(context, existing.get(), existingLines);
        }

        Set<Long> itemIds = new HashSet<>();
        List<LotTransaction> transactions;
        try (Stream<LotTransaction> stream =
                     lotTransactionRepo.findByCompanyIdAndInvHeaderId(
                             context.getCompanyId(),
                             trnHeader.getId()
                     )) {
            transactions = stream.peek(tx -> { if (tx.getItemId() != null) itemIds.add(tx.getItemId()); }).toList();
        }
        if (CollectionUtils.isEmpty(transactions)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines, "TRN", trnCode);
        }
        itemService.validateActiveItems(context, itemIds);
        ApplicationConstants.ValidationCode pairValidation =
                TransferPairValidator
                        .validateEntities(transactions);
        if (pairValidation != null) {
            throw new BusinessException(pairValidation);
        }
        Map<String, LotTransaction> targetsByRefCode = transactions.stream()
                .filter(transaction -> ApplicationConstants.TransferType.TARGET
                        .getValue().equals(transaction.getRefType()))
                .collect(Collectors.toMap(
                        LotTransaction::getRefCode,
                        Function.identity()
                ));
        List<LotTransaction> sources = transactions.stream()
                .filter(transaction -> ApplicationConstants.TransferType.SOURCE
                        .getValue().equals(transaction.getRefType()))
                .toList();

        transferReferenceValidator.validate(
                context,
                sources,
                targetsByRefCode
        );

        SourceTaskMetadata metadata = resolveSourceTaskMetadata(context, trnHeader);
        WmsTask task = WmsTask.of(
                context,
                taskCode,
                ApplicationConstants.WmsTaskType.TRANSFER,
                metadata.orgId(),
                metadata.description()
        );
        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskLine> details = sources.stream()
                .map(source -> WmsTaskLine.transferPlan(
                        context,
                        savedTask.getId(),
                        trnCode,
                        source,
                        targetsByRefCode.get(source.getRefCode())
                ))
                .toList();

        List<WmsTaskLine> savedDetails = taskLineRepo.saveAll(details);
        return mapToDTO(context, savedTask, savedDetails);
    }

    /**
     * Tạo Picking trực tiếp từ REQ-GI đã duyệt. GI chỉ được tạo/tham chiếu sau khi
     * hàng đã được lấy; vì vậy phương thức này không cần và không tạo InvHeader GI.
     */
    public WmsTaskDTO generatePickingTaskFromRequest(
            RequestContext context,
            String requestCode
    ) {
        return requestPickingPlanningService.generatePickingTaskFromRequest(
                context, requestCode);
    }

    public WmsTaskDTO generatePickingTaskFromRequest(
            RequestContext context,
            String requestCode,
            WmsPickingPlanRequest payload
    ) {
        return requestPickingPlanningService.generatePickingTaskFromRequest(
                context, requestCode, payload);
    }

    public WmsTaskDTO assignTask(RequestContext context, Long id, String operatorId) {
        return taskCommandService.assign(context, id, operatorId);
    }

    public WmsTaskDTO executeTask(RequestContext context, Long id, List<WmsTaskExecutionDTO> executions) {
        List<WmsTaskLine> lockLines = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), id);
        List<WmsTaskExecutionDTO> safeExecutions = executions != null ? executions : List.of();
        Set<String> actualLocationCodes = safeExecutions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getActualLocationCode(),
                        execution.getToLocationCode()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Long> actualLocationIds;
        if (actualLocationCodes.isEmpty()) {
            actualLocationIds = Map.of();
        } else {
            actualLocationIds = warehouseLocationRepo.findAllByCompanyIdAndCodeIn(
                            context.getCompanyId(), actualLocationCodes)
                    .stream()
                    .collect(Collectors.toMap(
                            WarehouseLocation::getCode,
                            WarehouseLocation::getId,
                            (left, right) -> left
                    ));
        }
        Set<String> actualLotCodes = safeExecutions.stream()
                .map(WmsTaskExecutionDTO::getActualLotCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Long> actualLotIds;
        if (actualLotCodes.isEmpty()) {
            actualLotIds = Map.of();
        } else {
            actualLotIds = lotMasterRepo.findAllByCompanyIdAndCodeIn(
                            context.getCompanyId(),
                            actualLotCodes
                    ).stream()
                    .collect(Collectors.toMap(
                            LotMaster::getCode,
                            LotMaster::getId,
                            (first, ignored) -> first
                    ));
        }
        Set<String> lockKeys = new LinkedHashSet<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsTask(context.getCompanyId(), id));
        addPickingPoolLockKeys(lockKeys, context.getCompanyId(), lockLines);
        lockLines.stream()
                .filter(line -> line.getRefId() != null && line.getRefType() != null)
                .map(line -> RedisLockService.LockKeyBuilder.wmsSourceLine(
                        context.getCompanyId(), line.getRefType(), line.getRefId()))
                .distinct()
                .forEach(lockKeys::add);
        for (WmsTaskLine line : lockLines) {
            addItemLocationLockKey(lockKeys, context.getCompanyId(), line,
                    line.getFromLocationId(), line.getLotId());
            addItemLocationLockKey(
                    lockKeys,
                    context.getCompanyId(),
                    line.getToSiteId() != null
                            ? line.getToSiteId()
                            : line.getSiteId(),
                    line.getToWarehouseId() != null
                            ? line.getToWarehouseId()
                            : line.getWarehouseId(),
                    line.getToLocationId(),
                    line.getItemId(),
                    line.getToLotId() != null
                            ? line.getToLotId()
                            : line.getLotId()
            );
        }

        Map<Long, WmsTaskLine> lockLineById = lockLines.stream()
                .collect(Collectors.toMap(
                        WmsTaskLine::getId,
                        Function.identity(),
                        (first, ignored) -> first
                ));

        /*
         * Một task line có thể được lấy từ nhiều lot/vị trí trong cùng payload.
         * Khóa trực tiếp từng execution để không làm mất các cặp sau khi map theo lineId.
         */
        for (WmsTaskExecutionDTO execution : safeExecutions) {
            WmsTaskLine line = lockLineById.get(execution.getTaskLineId());

            if (line == null) {
                continue;
            }

            Long actualLotId = execution.getActualLotCode() != null
                    ? actualLotIds.getOrDefault(execution.getActualLotCode(), line.getLotId())
                    : line.getLotId();
            Long actualLocationId = execution.getActualLocationCode() != null
                    ? actualLocationIds.get(execution.getActualLocationCode())
                    : null;
            Long targetLocationId = execution.getToLocationCode() != null
                    ? actualLocationIds.get(execution.getToLocationCode())
                    : null;

            addItemLocationLockKey(
                    lockKeys,
                    context.getCompanyId(),
                    line,
                    actualLocationId,
                    actualLotId
            );
            addItemLocationLockKey(
                    lockKeys,
                    context.getCompanyId(),
                    line.getToSiteId() != null
                            ? line.getToSiteId()
                            : line.getSiteId(),
                    line.getToWarehouseId() != null
                            ? line.getToWarehouseId()
                            : line.getWarehouseId(),
                    targetLocationId,
                    line.getItemId(),
                    line.getToLotId() != null
                            ? line.getToLotId()
                            : actualLotId
            );
        }
        Set<Long> executedTransactionIds = safeExecutions.stream()
                .map(WmsTaskExecutionDTO::getTaskLineId)
                .map(lockLineById::get)
                .filter(Objects::nonNull)
                .filter(line -> ApplicationConstants.WmsRefType.GI.getCode()
                        .equals(line.getRefType()))
                .map(WmsTaskLine::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> sourceHeaderIds = executedTransactionIds.isEmpty()
                ? Set.of()
                : invTransactionRepo.findAllByCompanyIdAndIdIn(
                            context.getCompanyId(), executedTransactionIds)
                    .stream()
                    .map(InvTransaction::getInvHeaderId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
        Set<Long> transferSourceIds = safeExecutions.stream()
                .map(WmsTaskExecutionDTO::getTaskLineId)
                .map(lockLineById::get)
                .filter(Objects::nonNull)
                .filter(line -> ApplicationConstants.WmsRefType.TRANSFER.getCode()
                        .equals(line.getRefType()))
                .map(WmsTaskLine::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> transferHeaderIds = transferSourceIds.isEmpty()
                ? Set.of()
                : lotTransactionRepo.findAllByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        transferSourceIds
                ).stream()
                .map(LotTransaction::getInvHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        transferHeaderIds.stream()
                .map(headerId -> RedisLockService.LockKeyBuilder.wmsRequest(
                        context.getCompanyId(),
                        headerId
                ))
                .forEach(lockKeys::add);
        lockLines.stream()
                .filter(line -> ApplicationConstants.WmsRefType.TRANSFER.getCode()
                        .equals(line.getRefType()))
                .flatMap(line -> Stream.of(line.getLotId(), line.getToLotId()))
                .filter(Objects::nonNull)
                .filter(lotId -> lotId > 0)
                .map(lotId -> RedisLockService.LockKeyBuilder.lot(
                        context.getCompanyId(),
                        lotId
                ))
                .forEach(lockKeys::add);

        WmsTaskDTO result = redisLockService.executeMultiLock(new ArrayList<>(lockKeys),
                () -> transactionTemplate.execute(status -> executeTaskLocked(context, id, safeExecutions)),
                0, 0);

        // Từng GI được ghi sổ độc lập ngay khi các execution của chính GI đủ,
        // không chờ những GI khác cùng nằm trong Picking task.
        if (!sourceHeaderIds.isEmpty()) {
            InvHeaderService invHeaderService = StaticContextAccessor.getBean(InvHeaderService.class);
            for (Long sourceHeaderId : sourceHeaderIds) {
                try {
                    invHeaderService.postReleasedGoodsIssueIfReady(context, sourceHeaderId);
                } catch (RuntimeException exception) {
                    // Execution đã commit; giữ GI ở RELEASED để retry an toàn thay vì báo giả rằng lần quét thất bại.
                    log.error("Cannot auto-post released GI header {} after picking execution",
                            sourceHeaderId, exception);
                }
            }
        }
        if (!transferHeaderIds.isEmpty()) {
            InvHeaderService invHeaderService =
                    StaticContextAccessor.getBean(InvHeaderService.class);
            for (Long transferHeaderId : transferHeaderIds) {
                try {
                    invHeaderService.postReleasedTransferIfReady(
                            context,
                            transferHeaderId
                    );
                } catch (RuntimeException exception) {
                    log.error(
                            "Cannot auto-post released TRN header {} after transfer execution",
                            transferHeaderId,
                            exception
                    );
                }
            }
        }
        return result;
    }

    private void addItemLocationLockKey(Set<String> lockKeys, Long companyId,
                                        WmsTaskLine line, Long locationId, Long lotId) {
        addItemLocationLockKey(
                lockKeys,
                companyId,
                line.getSiteId(),
                line.getWarehouseId(),
                locationId,
                line.getItemId(),
                lotId
        );
    }

    private void addItemLocationLockKey(
            Set<String> lockKeys,
            Long companyId,
            Long siteId,
            Long warehouseId,
            Long locationId,
            Long itemId,
            Long lotId
    ) {
        if (locationId == null || itemId == null) {
            return;
        }
        lockKeys.add(RedisLockService.LockKeyBuilder.itemLocation(
                companyId,
                siteId != null ? siteId : 0L,
                warehouseId != null ? warehouseId : 0L,
                locationId,
                itemId,
                lotId));
    }

    private WmsTaskDTO executeTaskLocked(RequestContext context, Long id, List<WmsTaskExecutionDTO> executions) {
        return taskExecutionService.execute(context, id, executions);
    }

    @Transactional(readOnly = true)
    public Page<WmsTaskDTO> searchTasks(RequestContext context, WmsTaskSearch search,
                                        Pageable pageable) {
        return taskQueryService.searchTasks(context, search, pageable);
    }

    public Page<WmsPutAwaySourceHeaderDTO> searchAvailablePutAwaySources(
            RequestContext context, WmsTaskSearch search, Pageable pageable) {
        return taskQueryService.searchAvailablePutAwaySources(context, search, pageable);
    }

    public List<WmsPutAwaySourceLineDTO> getAvailablePutAwaySourceLines(
            RequestContext context, Long headerId) {
        return taskQueryService.getAvailablePutAwaySourceLines(context, headerId);
    }

    public TaskCountResponse countTaskSummary(RequestContext context, String taskType) {
        return taskQueryService.countTaskSummary(context, taskType);
    }

    public List<WmsTaskDTO> exportTasks(RequestContext context, WmsTaskSearch search) {
        return taskQueryService.exportTasks(context, search);
    }

    public WmsTaskDTO getTaskDetails(RequestContext context, Long id) {
        return taskQueryService.getTaskDetails(context, id);
    }

    public WmsTaskDTO getTaskHeader(RequestContext context, Long id) {
        return taskQueryService.getTaskHeader(context, id);
    }

    public List<WmsTaskLineDTO> getTaskLines(RequestContext context, Long id) {
        return taskQueryService.getTaskLines(context, id);
    }

    private WmsTaskDTO mapToDTO(
            RequestContext context, WmsTask task, List<WmsTaskLine> details) {
        return taskQueryService.mapToDTO(context, task, details);
    }

    private Map<Long, InvTransaction> synchronizePutAwaySourceLocations(
            RequestContext context,
            String taskType,
            List<WmsTaskLineDTO> lines
    ) {
        if (!ApplicationConstants.WmsTaskType.PUT_AWAY.getCode().equals(taskType)) {
            return Map.of();
        }

        Set<Long> sourceIds = lines.stream()
                .map(WmsTaskLineDTO::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, InvTransaction> sources = invTransactionRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), sourceIds)
                .stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        Set<Long> headerIds = sources.values().stream()
                .map(InvTransaction::getInvHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, InvHeader> headers;
        try (Stream<InvHeader> stream = headerIds.isEmpty()
                ? Stream.empty()
                : invHeaderRepo.findByCompanyIdAndIdIn(context.getCompanyId(), headerIds)) {
            headers = stream.collect(Collectors.toMap(InvHeader::getId, Function.identity()));
        }

        for (WmsTaskLineDTO line : lines) {
            InvTransaction source = sources.get(line.getRefId());
            if (source == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source,
                        line.getId()
                );
            }
            InvHeader header = headers.get(source.getInvHeaderId());
            if (header == null
                    || !ApplicationConstants.TransactionType.GR.getValue()
                    .equalsIgnoreCase(header.getTransaction())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                        line.getRefId()
                );
            }
            if (!ApplicationConstants.STATUS_APPROVED.equals(header.getStatus())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                        header.getCode(),
                        header.getStatus()
                );
            }
            // PUT_AWAY luôn lấy nguồn vật lý từ giao dịch GR, không tin giá trị from do client gửi.
            line.setFromLocationCode(null);
            line.setFromLocationId(source.getLocationId());
            line.setRefType(ApplicationConstants.WmsRefType.GR.getCode());
            line.setRefHeaderCode(header.getCode());
            line.setRefLineId(source.getRefId());
        }
        return sources;
    }

    private void validateAndApplyPutAwaySource(
            WmsTaskLine line,
            WmsTaskLineDTO dto,
            Map<Long, InvTransaction> sources
    ) {
        if (sources.isEmpty()) {
            return;
        }
        InvTransaction source = dto.getRefId() != null ? sources.get(dto.getRefId()) : null;
        if (source == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source,
                    line.getId()
            );
        }
        line.setFromLocationId(source.getLocationId());
        validatePutAwaySourceValue(
                line.getItemId(), source.getItemId(),
                ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_item_id,
                line.getId()
        );
        validatePutAwaySourceValue(
                line.getSiteId(), source.getSiteId(),
                ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_site_id,
                line.getId()
        );
        validatePutAwaySourceValue(
                line.getWarehouseId(), source.getWarehouseId(),
                ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_warehouse_id,
                line.getId()
        );
        validatePutAwaySourceValue(
                line.getLotId(), source.getLotId(),
                ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id,
                line.getId()
        );
    }

    private void validatePutAwaySourceValue(
            Object taskValue,
            Object sourceValue,
            ApplicationConstants.ValidationCode validationCode,
            Long taskLineId
    ) {
        if (!Objects.equals(taskValue, sourceValue)) {
            throw new BusinessException(validationCode, taskLineId);
        }
    }

    private record TaskLineReferences(
            Map<String, ItemDTO> items,
            Map<String, LotMaster> lots,
            Map<Long, LotMaster> lotsById,
            Map<String, Warehouse> warehouses,
            Map<String, WarehouseLocation> locations
    ) {
    }

    private TaskLineReferences loadTaskLineReferences(RequestContext context, List<WmsTaskLineDTO> lines) {
        Set<String> itemCodes = lines.stream().map(WmsTaskLineDTO::getItemCode).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> lotCodes = lines.stream().map(WmsTaskLineDTO::getLotCode)
                .filter(StringUtils::isNotBlank).collect(Collectors.toSet());
        Set<Long> lotIds = lines.stream().map(WmsTaskLineDTO::getLotId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> warehouseCodes = lines.stream().map(WmsTaskLineDTO::getWarehouseCode).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> locationCodes = lines.stream()
                .flatMap(line -> Stream.of(line.getFromLocationCode(), line.getToLocationCode()))
                .filter(StringUtils::isNotBlank).collect(Collectors.toSet());

        Map<String, ItemDTO> items = itemService.findMapByCodes(context, itemCodes);
        Map<String, LotMaster> lots;
        try (Stream<LotMaster> stream = lotCodes.isEmpty() ? Stream.empty() : lotMasterRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), lotCodes)) {
            lots = stream.collect(Collectors.toMap(LotMaster::getCode, lot -> lot));
        }
        Map<Long, LotMaster> lotsById = lots.values().stream()
                .collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        lotIds.removeAll(lotsById.keySet());
        if (!lotIds.isEmpty()) {
            lotMasterRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)
                    .forEach(lot -> lotsById.put(lot.getId(), lot));
        }
        Map<String, Warehouse> warehouses;
        try (Stream<Warehouse> stream = warehouseCodes.isEmpty() ? Stream.empty() : warehouseRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), warehouseCodes)) {
            warehouses = stream.collect(Collectors.toMap(Warehouse::getCode, warehouse -> warehouse));
        }
        Map<String, WarehouseLocation> locations;
        try (Stream<WarehouseLocation> stream = locationCodes.isEmpty() ? Stream.empty() : warehouseLocationRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), locationCodes)) {
            locations = stream.collect(Collectors.toMap(WarehouseLocation::getCode, location -> location));
        }
        return new TaskLineReferences(items, lots, lotsById, warehouses, locations);
    }

    private LotMaster resolveTaskLot(WmsTaskLineDTO dto, TaskLineReferences refs) {
        boolean hasCode = StringUtils.isNotBlank(dto.getLotCode());
        if (!hasCode && dto.getLotId() == null) {
            return null;
        }
        LotMaster lot = hasCode ? refs.lots().get(dto.getLotCode()) : refs.lotsById().get(dto.getLotId());
        if (lot == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_found);
        }
        if (dto.getLotId() != null && !Objects.equals(dto.getLotId(), lot.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id,
                    dto.getId());
        }
        return lot;
    }

    private void validateTaskLineInputs(RequestContext context,
                                        List<WmsTaskLineDTO> lines,
                                        TaskLineReferences refs,
                                        Map<Long, WmsTaskLine> existingById) {
        Set<Long> replacedItemLineIds = new HashSet<>();
        Set<Long> dtoIds = lines.stream().peek(dto -> {
                    if (dto.getId() != null && StringUtils.isNotBlank(dto.getItemCode())) {
                        replacedItemLineIds.add(dto.getId());
                    }
                }).map(WmsTaskLineDTO::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> unchangedItemIds = new HashSet<>();
        List<WmsTaskLine> existingLines = existingById.values().stream()
                .peek(line -> {
                    if (!replacedItemLineIds.contains(line.getId()) && line.getItemId() != null) {
                        unchangedItemIds.add(line.getItemId());
                    }
                })
                .filter(line -> dtoIds.contains(line.getId())).toList();
        itemService.validateActiveItems(context, unchangedItemIds);

        Set<Long> warehouseIds = lines.stream().map(WmsTaskLineDTO::getWarehouseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        refs.warehouses().values().stream().map(Warehouse::getId)
                .filter(Objects::nonNull).forEach(warehouseIds::add);
        existingLines.stream().map(WmsTaskLine::getWarehouseId)
                .filter(Objects::nonNull).forEach(warehouseIds::add);
        Map<Long, Warehouse> warehouseById;
        try (Stream<Warehouse> stream = warehouseIds.isEmpty()
                ? Stream.empty()
                : warehouseRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), warehouseIds)) {
            warehouseById = stream.collect(Collectors.toMap(
                    Warehouse::getId,
                    Function.identity(),
                    (left, right) -> left
            ));
        }

        Set<Long> locationIds = refs.locations().values().stream().map(WarehouseLocation::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        lines.stream()
                .flatMap(line -> Stream.of(line.getFromLocationId(), line.getToLocationId()))
                .filter(Objects::nonNull)
                .forEach(locationIds::add);
        existingLines.stream().flatMap(line -> Stream.of(line.getFromLocationId(), line.getToLocationId()))
                .filter(Objects::nonNull).forEach(locationIds::add);
        Map<Long, WarehouseLocation> locationById;
        try (Stream<WarehouseLocation> stream = locationIds.isEmpty()
                ? Stream.empty()
                : warehouseLocationRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(), locationIds)) {
            locationById = stream.collect(Collectors.toMap(
                    WarehouseLocation::getId,
                    Function.identity(),
                    (left, right) -> left
            ));
        }

        Set<Long> siteIds = warehouseById.values().stream().map(Warehouse::getSiteId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Site> siteById;
        try (Stream<Site> stream = siteIds.isEmpty()
                ? Stream.empty()
                : siteRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), siteIds)) {
            siteById = stream.collect(Collectors.toMap(
                    Site::getId,
                    Function.identity(),
                    (left, right) -> left
            ));
        }

        for (WmsTaskLineDTO dto : lines) {
            WmsTaskLine existing = dto.getId() != null ? existingById.get(dto.getId()) : null;
            if (dto.getId() != null && existing == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_id, dto.getId());
            }

            BigDecimal quantity = dto.getQuantity() != null
                    ? dto.getQuantity()
                    : existing != null ? existing.getQuantity() : null;
            if (quantity == null || quantity.signum() <= 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_quantity,
                        dto.getId());
            }
            String unit = dto.getUnit() != null
                    ? dto.getUnit()
                    : existing != null ? existing.getUnit() : null;
            if (StringUtils.isBlank(unit)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_unit,
                        dto.getId());
            }
            boolean missingNewItem = existing == null && StringUtils.isBlank(dto.getItemCode());
            boolean unknownRequestedItem = !StringUtils.isBlank(dto.getItemCode())
                    && !refs.items().containsKey(dto.getItemCode());
            if (missingNewItem || unknownRequestedItem) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_item_code,
                        dto.getId(),
                        dto.getItemCode());
            }
            ItemDTO requestedItem = refs.items().get(dto.getItemCode());
            ApplicationConstants.ValidationCode itemError = ValidateUtils.inventoryItemError(requestedItem);
            if (itemError != null) {
                throw new BusinessException(itemError,
                        requestedItem.getCode());
            }

            Warehouse warehouse = dto.getWarehouseCode() != null
                    ? refs.warehouses().get(dto.getWarehouseCode())
                    : warehouseById.get(dto.getWarehouseId() != null ? dto.getWarehouseId()
                                        : existing != null ? existing.getWarehouseId() : null);
            if (warehouse == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_validate_not_found);
            }

            WarehouseLocation fromLocation = resolveTaskLocation(
                    dto.getFromLocationCode(),
                    dto.getFromLocationId() != null
                            ? dto.getFromLocationId()
                            : existing != null ? existing.getFromLocationId() : null,
                    refs.locations(), locationById);
            WarehouseLocation toLocation = resolveTaskLocation(
                    dto.getToLocationCode(),
                    dto.getToLocationId() != null
                            ? dto.getToLocationId()
                            : existing != null ? existing.getToLocationId() : null,
                    refs.locations(), locationById);
            Site site = warehouse.getSiteId() != null ? siteById.get(warehouse.getSiteId()) : null;
            if (warehouse.getSiteId() != null && site == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.site_validate_not_found_id);
            }
            validateTaskLocationForSave(fromLocation, warehouse, site);
            validateTaskLocationForSave(toLocation, warehouse, site);
        }
    }

    private WarehouseLocation resolveTaskLocation(String locationCode,
                                                  Long requestedLocationId,
                                                  Map<String, WarehouseLocation> locationByCode,
                                                  Map<Long, WarehouseLocation> locationById) {
        // Ma rong la chua chon vi tri; van resolve ID neu payload hoac dong cu da co.
        if (StringUtils.isNotBlank(locationCode)) {
            WarehouseLocation location = locationByCode.get(locationCode);
            if (location == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
            }
            if (requestedLocationId != null
                    && !Objects.equals(requestedLocationId, location.getId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_line_validate_not_equals_location_id
                );
            }
            return location;
        }
        if (requestedLocationId == null) {
            return null;
        }
        WarehouseLocation location = locationById.get(requestedLocationId);
        if (location == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found
            );
        }
        return location;
    }

    private void validateTaskLocationForSave(WarehouseLocation location, Warehouse warehouse, Site site) {
        if (location == null) return;
        if (site != null && !Boolean.TRUE.equals(site.getIsLocation())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
        }
        if (!Objects.equals(warehouse.getId(), location.getWarehouseId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse);
        }
        if (!Boolean.TRUE.equals(location.getIsLeaf())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
        }
        if (ObjectUtils.isNotEmpty(warehouse.getMaxLocationType())
                && ObjectUtils.isNotEmpty(location.getType())) {
            try {
                ApplicationConstants.WarehouseType maxType =
                        ApplicationConstants.WarehouseType.fromValue(warehouse.getMaxLocationType());
                ApplicationConstants.WarehouseType locationType =
                        ApplicationConstants.WarehouseType.fromValue(location.getType());
                if (!maxType.allowType(locationType)) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_type_exceeding_level,
                            warehouse.getMaxLocationType());
                }
            } catch (IllegalArgumentException ignored) {
                // Warehouse/location master-data validation owns unsupported type values.
            }
        }
    }

    private Map<Long, BigDecimal> loadAllocatedPutAwayQuantityByIds(
            RequestContext context,
            Set<Long> transactionIds
    ) {

        if (transactionIds.isEmpty()) {
            return Map.of();
        }

        Set<Integer> excludedStatuses = Set.of(
                ApplicationConstants.STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED
        );

        // Task mới, chờ duyệt và đã hoàn thành đều giữ phần lượng đã chọn.
        // Chỉ task bị từ chối hoặc hủy mới trả lại lượng cho giao dịch GR.
        try (Stream<ReferenceQuantityProjection> stream =
                     taskLineRepo.sumAllocatedQuantityByReferenceIds(
                             context.getCompanyId(),
                             ApplicationConstants.WmsTaskType.PUT_AWAY.getCode(),
                             excludedStatuses,
                             ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                             transactionIds
                     )) {
            return stream.collect(Collectors.toMap(
                    ReferenceQuantityProjection::getRefId,
                    projection -> ObjectUtils.defaultIfNull(
                            projection.getQuantity(),
                            BigDecimal.ZERO
                    )
            ));
        }
    }

    private void validateWmsLogisticsEnabled(RequestContext context, String taskType) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        if (config == null || !config.isEnableWarehouseLogistics()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_config_validate_not_equals_enable_warehouse_logistics);
        }
    }

    /**
     * Kiểm tra nhánh tương thích cũ: tạo Picking trực tiếp từ giao dịch GI.
     * Picking từ REQ-GI phải đi qua generate-picking/request để không lẫn namespace ID.
     */
    private PickingSourceReferences validateLegacyPersistedGiPickingSources(
            RequestContext context,
            String taskType,
            List<WmsTaskLineDTO> lines,
            Long excludeTaskId
    ) {
        if (!ApplicationConstants.WmsTaskType.PICKING.getCode().equals(taskType)) {
            return PickingSourceReferences.empty();
        }

        boolean missingSourceType = lines.stream()
                .anyMatch(line -> line.getRefType() == null
                        || line.getRefType().isBlank());

        Set<String> sourceTypes = lines.stream()
                .map(WmsTaskLineDTO::getRefType)
                .filter(type -> type != null && !type.isBlank())
                .map(type -> type.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());
        if (missingSourceType
                || sourceTypes.size() != 1
                || !sourceTypes.contains(ApplicationConstants.WmsRefType.GI.getCode())) {
            // REQ-GI sử dụng wms_request_line.id, không được tra nhầm sang inv_transaction.id.
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                    "DIRECT_GI_PICKING_REQUIRES_EXPLICIT_GI_REFERENCE"
            );
        }

        Set<Long> transactionIds = lines.stream()
                .map(WmsTaskLineDTO::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (transactionIds.isEmpty() || lines.stream().anyMatch(line -> line.getRefId() == null)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_ref_id);
        }

        Map<Long, InvTransaction> transactionById;
        try (Stream<InvTransaction> stream = invTransactionRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(), transactionIds)) {
            transactionById = stream.collect(Collectors.toMap(
                    InvTransaction::getId, Function.identity()));
        }
        if (transactionById.size() != transactionIds.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines,
                    ApplicationConstants.WmsRefType.GI.getCode(), transactionIds);
        }

        Set<Long> headerIds = transactionById.values().stream()
                .map(InvTransaction::getInvHeaderId)
                .collect(Collectors.toSet());
        Map<Long, InvHeader> headerById;
        try (Stream<InvHeader> stream = invHeaderRepo.findByCompanyIdAndIdIn(
                context.getCompanyId(), headerIds)) {
            headerById = stream.collect(Collectors.toMap(InvHeader::getId, Function.identity()));
        }
        for (InvTransaction transaction : transactionById.values()) {
            InvHeader header = headerById.get(transaction.getInvHeaderId());
            if (header == null || header.isWmsRequestSource()
                    || !header.isReleasedGoodsIssue()
                    || !giExecutionPolicyService.requiresLocalPicking(context, header)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                        header != null ? header.getCode() : transaction.getInvHeaderId(),
                        header != null ? header.getStatus() : null);
            }
        }

        long warehouseScopeCount = transactionById.values().stream()
                .map(transaction -> transaction.getSiteId() + ":" + transaction.getWarehouseId())
                .distinct()
                .count();
        if (warehouseScopeCount > 1) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                    "PICKING_REQUIRES_ONE_SITE_WAREHOUSE");
        }
        long locationModeCount = headerById.values().stream()
                .map(header -> wmsConfigService.getWmsConfig(
                        context, header.getData(), header.getDocumentDate()))
                .filter(Objects::nonNull)
                .map(TenantWmsConfig::getPickingLocationMode)
                .filter(Objects::nonNull)
                .distinct()
                .count();
        if (locationModeCount > 1) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                    "PICKING_LOCATION_MODE_MISMATCH");
        }

        List<WmsTaskLine> allocatedLines = taskLineRepo.findByCompanyIdAndRefIdIn(
                context.getCompanyId(), transactionIds);
        Set<Long> taskIds = allocatedLines.stream()
                .map(WmsTaskLine::getTaskId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WmsTask> taskById;
        try (Stream<WmsTask> stream = taskIds.isEmpty()
                ? Stream.empty()
                : taskRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), taskIds)) {
            taskById = stream.collect(Collectors.toMap(WmsTask::getId, Function.identity()));
        }
        Map<Long, BigDecimal> allocatedByTransaction = allocatedLines.stream()
                .filter(line -> ApplicationConstants.WmsRefType.GI.getCode()
                        .equals(line.getRefType()))
                .filter(line -> !Objects.equals(line.getTaskId(), excludeTaskId))
                .filter(line -> !ApplicationConstants.WmsTaskState.CANCELLED.getCode()
                        .equals(line.getState()))
                .filter(line -> isActiveTask(taskById.get(line.getTaskId())))
                .collect(Collectors.groupingBy(
                        WmsTaskLine::getRefId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                line -> ObjectUtils.defaultIfNull(line.getQuantity(), BigDecimal.ZERO),
                                BigDecimal::add
                        )
                ));
        Map<Long, BigDecimal> requestedByTransaction = lines.stream()
                .collect(Collectors.groupingBy(
                        WmsTaskLineDTO::getRefId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                line -> ObjectUtils.defaultIfNull(line.getQuantity(), BigDecimal.ZERO),
                                BigDecimal::add
                        )
                ));
        requestedByTransaction.forEach((transactionId, requested) -> {
            if (requested.compareTo(ApplicationConstants.EPSILON) < 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_quantity,
                        transactionId);
            }
            BigDecimal issue = ObjectUtils.defaultIfNull(
                    transactionById.get(transactionId).getQuantity(), BigDecimal.ZERO);
            BigDecimal allocated = allocatedByTransaction.getOrDefault(
                    transactionId, BigDecimal.ZERO);
            if (requested.add(allocated).compareTo(issue.add(ApplicationConstants.EPSILON)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_fulfillment_validate_exceed_remaining);
            }
        });

        lines.forEach(line -> {
            InvTransaction transaction = transactionById.get(line.getRefId());
            InvHeader header = headerById.get(transaction.getInvHeaderId());
            line.setRefType(ApplicationConstants.WmsRefType.GI.getCode());
            line.setRefHeaderCode(header.getCode());
            line.setRefLineId(transaction.getRefId());
        });
        return new PickingSourceReferences(transactionById, headerById);
    }

    /**
     * Kiểm tra lại nguồn Picking ngay trước khi gửi duyệt và phê duyệt.
     * GI dùng inv_transaction.id; REQ-GI dùng wms_request_line.id.
     */
    private void validatePersistedPickingSources(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> lines
    ) {
        if (task == null || !ApplicationConstants.WmsTaskType.PICKING.getCode()
                .equals(task.getTaskType())) {
            return;
        }
        if (CollectionUtils.isEmpty(lines)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines,
                    task.getCode()
            );
        }

        Set<String> sourceTypes = lines.stream()
                .map(WmsTaskLine::getRefType)
                .filter(Objects::nonNull)
                .map(type -> type.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());
        if (sourceTypes.size() != 1) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_ref_type,
                    task.getId()
            );
        }

        String sourceType = sourceTypes.iterator().next();
        if (ApplicationConstants.WmsRefType.GI.getCode().equals(sourceType)) {
            List<WmsTaskLineDTO> sourceLines = lines.stream()
                    .map(line -> {
                        WmsTaskLineDTO dto = new WmsTaskLineDTO();
                        dto.setRefType(line.getRefType());
                        dto.setRefId(line.getRefId());
                        dto.setQuantity(line.getQuantity());
                        return dto;
                    })
                    .toList();
            validateLegacyPersistedGiPickingSources(
                    context,
                    task.getTaskType(),
                    sourceLines,
                    task.getId()
            );
            return;
        }

        if (ApplicationConstants.WmsRefType.REQ_GI.getCode().equals(sourceType)) {
            validateRequestPickingSources(context, lines);
            return;
        }

        if (ApplicationConstants.TransactionType.DO.getValue().equalsIgnoreCase(sourceType)
                || "DO".equalsIgnoreCase(sourceType)) {
            validateDoPickingSources(context, lines);
            return;
        }

        throw new BusinessException(
                ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                sourceType
        );
    }

    private void validateDoPickingSources(
            RequestContext context,
            List<WmsTaskLine> lines
    ) {
        if (lines.stream().anyMatch(line -> line.getRefLineId() == null && line.getRefId() == null)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_ref_id
            );
        }
    }

    private void validateRequestPickingSources(
            RequestContext context,
            List<WmsTaskLine> lines
    ) {
        if (lines.stream().anyMatch(line -> line.getRefId() == null)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_ref_id
            );
        }

        Set<Long> requestLineIds = lines.stream()
                .map(WmsTaskLine::getRefId)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestLine> requestLineById = requestLineRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), requestLineIds)
                .stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));

        Set<Long> requestHeaderIds = lines.stream()
                .map(WmsTaskLine::getRequestHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestHeader> requestHeaderById;
        try (Stream<WmsRequestHeader> stream = requestHeaderIds.isEmpty()
                ? Stream.empty()
                : requestHeaderRepo.streamAllByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        requestHeaderIds
                )) {
            requestHeaderById = stream.collect(Collectors.toMap(
                    WmsRequestHeader::getId,
                    Function.identity()
            ));
        }

        Set<Long> allocationIds = lines.stream()
                .map(WmsTaskLine::getRequestAllocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ItemWarehouseAllocation> allocationById;
        try (Stream<ItemWarehouseAllocation> stream = allocationIds.isEmpty()
                ? Stream.empty()
                : itemWarehouseAllocationRepo.findByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        allocationIds
                )) {
            allocationById = stream.collect(Collectors.toMap(
                    ItemWarehouseAllocation::getId,
                    Function.identity()
            ));
        }

        Set<Long> taskLineIds = lines.stream()
                .map(WmsTaskLine::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, List<WmsRequestFulfillment>> fulfillmentsByTaskLineId;
        try (Stream<WmsRequestFulfillment> stream = taskLineIds.isEmpty()
                ? Stream.empty()
                : requestFulfillmentRepo.streamAllByCompanyIdAndTaskLineIdIn(
                        context.getCompanyId(),
                        taskLineIds
                )) {
            fulfillmentsByTaskLineId = stream
                    .filter(fulfillment -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE,
                            fulfillment.getStatus()
                    ))
                    .filter(fulfillment -> ApplicationConstants.WmsTaskType.PICKING.getCode()
                            .equals(fulfillment.getDocumentType()))
                    .filter(fulfillment -> !Set.of(
                            ApplicationConstants.WmsFulfillmentState.CANCELLED.name(),
                            ApplicationConstants.WmsFulfillmentState.RELEASED.name()
                    ).contains(fulfillment.getState()))
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getTaskLineId
                    ));
        }

        for (WmsTaskLine line : lines) {
            WmsRequestLine requestLine = requestLineById.get(line.getRefId());
            WmsRequestHeader header = requestHeaderById.get(line.getRequestHeaderId());
            ItemWarehouseAllocation allocation = allocationById.get(
                    line.getRequestAllocationId()
            );
            boolean validFulfillment = fulfillmentsByTaskLineId
                    .getOrDefault(line.getId(), List.of())
                    .stream()
                    .anyMatch(fulfillment ->
                            Objects.equals(fulfillment.getTaskId(), line.getTaskId())
                                    && Objects.equals(
                                            fulfillment.getRequestHeaderId(),
                                            line.getRequestHeaderId()
                                    )
                                    && Objects.equals(
                                            fulfillment.getRequestLineId(),
                                            line.getRefId()
                                    )
                                    && Objects.equals(
                                            fulfillment.getRequestAllocationId(),
                                            line.getRequestAllocationId()
                                    ));

            boolean valid = requestLine != null
                    && header != null
                    && Objects.equals(requestLine.getHeaderId(), header.getId())
                    && Objects.equals(requestLine.getItemId(), line.getItemId())
                    && Objects.equals(requestLine.getSiteId(), line.getSiteId())
                    && Objects.equals(requestLine.getWarehouseId(), line.getWarehouseId())
                    && (requestLine.getLotId() == null || Objects.equals(requestLine.getLotId(), line.getLotId()))
                    && ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                    .equalsIgnoreCase(header.getType())
                    && Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                    && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                    .equals(header.getState())
                    && allocation != null
                    && Objects.equals(allocation.getTransactionId(), requestLine.getId())
                    && Objects.equals(allocation.getHeaderId(), header.getId())
                    && Objects.equals(allocation.getItemWarehouseId(), line.getInventoryStockId())
                    && Objects.equals(allocation.getItemId(), line.getItemId())
                    && Objects.equals(allocation.getSiteId(), line.getSiteId())
                    && Objects.equals(allocation.getWarehouseId(), line.getWarehouseId())
                    && Objects.equals(allocation.getLocationId(), requestLine.getLocationId())
                    && Objects.equals(allocation.getLocationId(), line.getInventoryLocationId())
                    && ApplicationConstants.AllocationType.REQ_GI.getValue()
                    .equals(allocation.getType())
                    && Objects.equals(allocation.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                    && !Set.of(
                            ApplicationConstants.AllocationState.CANCELLED.name(),
                            ApplicationConstants.AllocationState.RELEASED.name()
                    ).contains(allocation.getState())
                    && validFulfillment;
            if (!valid) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                        line.getRefHeaderCode(),
                        header != null ? header.getStatus() : null
                );
            }
        }
    }

    private void validateWmsLogisticsEnabled(RequestContext context, InvHeader header) {
        TenantWmsConfig config = header.getData() != null
                && header.getData().containsKey(WmsConfigService.SNAPSHOT_KEY)
                ? wmsConfigService.getWmsConfig(context, header.getData(), header.getDocumentDate())
                : wmsConfigService.getWmsConfig(context);
        if (config == null || !config.isEnableWarehouseLogistics()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_config_validate_not_equals_enable_warehouse_logistics);
        }
    }

    @Transactional(readOnly = true)
    public void validatePickingCompletedForGi(
            RequestContext context,
            String giCode
    ) {
        if (!isPickingCompletedForGi(context, giCode)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_fulfillment_validate_exceed_remaining
            );
        }
    }

    /**
     * Kiểm tra theo execution ledger của riêng GI, không phụ thuộc trạng thái header
     * của một Picking task vì một task có thể chứa dòng của nhiều GI khác nhau.
     */
    @Transactional(readOnly = true)
    public boolean isPickingCompletedForGi(
            RequestContext context,
            String giCode
    ) {
        InvHeader giHeader = invHeaderRepo.findByCompanyIdAndCode(
                        context.getCompanyId(),
                        giCode
                )
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source,
                        ApplicationConstants.WmsTaskType.PICKING.getCode(),
                        giCode
                ));

        if (!giExecutionPolicyService.requiresLocalPicking(context, giHeader)) {
            return true;
        }

        List<InvTransaction> transactions;
        try (Stream<InvTransaction> stream = invTransactionRepo.findByCompanyIdAndInvHeaderId(
                context.getCompanyId(),
                giHeader.getId()
        )) {
            transactions = stream.toList();
        }

        if (transactions.isEmpty()) {
            return false;
        }

        if (giHeader.isWmsRequestSource()) {
            Map<Long, BigDecimal> linkedByTransaction;
            try (Stream<WmsPickingIssueLink> stream = pickingIssueLinkRepo
                    .streamAllByCompanyIdAndInvHeaderId(
                            context.getCompanyId(),
                            giHeader.getId()
                    )) {
                linkedByTransaction = stream
                        .filter(link -> Objects.equals(
                                ApplicationConstants.STATUS_ACTIVE,
                                link.getStatus()
                        ))
                        .collect(Collectors.groupingBy(
                                WmsPickingIssueLink::getInvTransactionId,
                                Collectors.reducing(
                                        BigDecimal.ZERO,
                                        link -> safe(link.getQuantity()),
                                        BigDecimal::add
                                )
                        ));
            }

            return transactions.stream().allMatch(transaction ->
                    linkedByTransaction.getOrDefault(
                            transaction.getId(),
                            BigDecimal.ZERO
                    ).subtract(safe(transaction.getQuantity()))
                            .abs()
                            .compareTo(ApplicationConstants.EPSILON) <= 0
            );
        }

        Map<Long, BigDecimal> pickedByTransaction;
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                        context.getCompanyId(),
                        giHeader.getId(),
                        Set.of(
                                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                                ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                        )
                )) {
            pickedByTransaction = stream.collect(Collectors.groupingBy(
                    WmsPickingExecution::getInvTransactionId,
                    Collectors.reducing(
                            BigDecimal.ZERO,
                            execution -> ObjectUtils.defaultIfNull(
                                    execution.getQuantity(),
                                    BigDecimal.ZERO
                            ),
                            BigDecimal::add
                    )
            ));
        }

        return transactions.stream().allMatch(transaction ->
                pickedByTransaction.getOrDefault(
                        transaction.getId(),
                        BigDecimal.ZERO
                ).subtract(ObjectUtils.defaultIfNull(
                        transaction.getQuantity(),
                        BigDecimal.ZERO
                )).abs().compareTo(ApplicationConstants.EPSILON) <= 0
        );
    }

    @Transactional(readOnly = true)
    public boolean isTransferCompletedForTrn(RequestContext context, String trnCode) {
        return transferLifecycleService.isTransferCompletedForTrn(context, trnCode);
    }

    @Transactional(readOnly = true)
    public List<String> buildTransferCancellationLockKeys(RequestContext context, String trnCode) {
        return transferLifecycleService.buildTransferCancellationLockKeys(context, trnCode);
    }

    @Transactional
    public void cancelTransferForTrn(RequestContext context, Long invHeaderId, String trnCode) {
        transferLifecycleService.cancelTransferForTrn(context, invHeaderId, trnCode);
    }

    @Transactional
    public void markTransferPosted(RequestContext context, Long invHeaderId) {
        transferLifecycleService.markTransferPosted(context, invHeaderId);
    }

    public boolean reconcileTransfer(RequestContext context, String trnCode) {
        return transferLifecycleService.reconcileTransfer(context, trnCode);
    }

    public void dispatchPickingForGi(
            RequestContext context,
            Long invHeaderId,
            String giCode
    ) {
        pickingLocationMovementService.dispatch(context, invHeaderId, giCode);
    }

    @Transactional
    public void cancelPickingForGi(
            RequestContext context,
            Long invHeaderId,
            String giCode
    ) {
        pickingLocationMovementService.putBack(context, invHeaderId, giCode);

        Instant cancelledAt = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        List<WmsTaskLine> giLines;
        try (Stream<WmsTaskLine> stream = taskLineRepo.streamAllByCompanyIdAndRefHeaderCode(
                context.getCompanyId(), giCode)) {
            giLines = stream.toList();
        }

        Map<Long, List<WmsTaskLine>> giLinesByTask = giLines.stream()
                .filter(line -> line.getTaskId() != null)
                .collect(Collectors.groupingBy(WmsTaskLine::getTaskId));
        for (Map.Entry<Long, List<WmsTaskLine>> entry : giLinesByTask.entrySet()) {
            List<WmsTaskLine> referencedLines = entry.getValue();
            referencedLines.stream()
                    .filter(line -> !ApplicationConstants.WmsTaskState.CANCELLED.getCode()
                            .equals(line.getState()))
                    .forEach(line -> {
                        line.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
                        line.setStatus(ApplicationConstants.STATUS_CANCELLED);
                        line.setUpdateBy(context.getRequester());
                        line.setModifiedDate(cancelledAt);
                    });
            taskLineRepo.saveAll(referencedLines);

            WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), entry.getKey())
                    .orElse(null);
            if (task == null || !isActiveTask(task)) {
                continue;
            }
            List<WmsTaskLine> allLines = taskLineRepo.findByCompanyIdAndTaskId(
                    context.getCompanyId(), task.getId());
            boolean allCancelled = allLines.stream().allMatch(line ->
                    ApplicationConstants.WmsTaskState.CANCELLED.getCode().equals(line.getState()));
            boolean allTerminal = allLines.stream().allMatch(line ->
                    ApplicationConstants.WmsTaskState.CANCELLED.getCode().equals(line.getState())
                            || ApplicationConstants.WmsTaskState.COMPLETED.getCode().equals(line.getState()));

            if (allCancelled) {
                task.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
                task.setStatus(ApplicationConstants.STATUS_CANCELLED);
            } else if (allTerminal) {
                task.setState(ApplicationConstants.WmsTaskState.COMPLETED.getCode());
            } else if (allLines.stream().anyMatch(line ->
                    ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode().equals(line.getState()))) {
                task.setState(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
            } else {
                task.setState(ApplicationConstants.WmsTaskState.NEW.getCode());
            }
            task.setUpdateBy(context.getRequester());
            task.setModifiedDate(cancelledAt);
            taskRepo.save(task);
        }
    }

    /**
     * Tìm mọi task picking của GI, kể cả task tạo lại sau khi một task cũ đã bị hủy.
     */
    private List<WmsTask> findPickingTasksForGi(
            RequestContext context,
            String giCode
    ) {
        List<WmsTask> tasks;
        try (Stream<WmsTask> stream = taskRepo.streamAllByReference(
                context.getCompanyId(),
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                giCode
        )) {
            tasks = stream.toList();
        }

        if (!CollectionUtils.isEmpty(tasks)) {
            return tasks;
        }

        String originalCode = ApplicationConstants.WmsTaskType.PICKING.getPrefix() + giCode;
        return taskRepo.findByCompanyIdAndCode(context.getCompanyId(), originalCode)
                .map(List::of)
                .orElseGet(List::of);
    }

    /**
     * Tìm mọi task Put-away của GR để giữ idempotency và cho phép sinh task retry
     * sau khi task cũ đã bị hủy hoặc từ chối.
     */
    private List<WmsTask> findPutAwayTasksForGr(
            RequestContext context,
            String grCode
    ) {
        List<WmsTask> tasks;
        try (Stream<WmsTask> stream = taskRepo.streamAllByReference(
                context.getCompanyId(),
                ApplicationConstants.WmsTaskType.PUT_AWAY.getCode(),
                grCode
        )) {
            tasks = stream.toList();
        }
        if (!CollectionUtils.isEmpty(tasks)) {
            return tasks;
        }

        String originalCode = ApplicationConstants.WmsTaskType.PUT_AWAY.getPrefix() + grCode;
        return taskRepo.findByCompanyIdAndCode(context.getCompanyId(), originalCode)
                .map(List::of)
                .orElseGet(List::of);
    }

    private boolean isActiveTask(WmsTask task) {
        return task != null
                && !ApplicationConstants.STATUS_REJECTED.equals(task.getStatus())
                && !ApplicationConstants.STATUS_CANCELLED.equals(task.getStatus())
                && !ApplicationConstants.WmsTaskState.CANCELLED.getCode()
                .equals(task.getState());
    }

    /**
     * Lấy bộ phận từ REQ-GR/REQ-GI nguồn và ưu tiên mô tả của chứng từ GR/GI.
     */
    private SourceTaskMetadata resolveSourceTaskMetadata(
            RequestContext context,
            InvHeader sourceHeader
    ) {
        String sourceDescription = sourceHeader.getDescription();
        if (!sourceHeader.isWmsRequestSource()
                || sourceHeader.getRefCode() == null
                || sourceHeader.getRefCode().isBlank()) {
            return new SourceTaskMetadata(null, sourceDescription);
        }

        WmsRequestHeader requestHeader = requestHeaderRepo.findByCompanyIdAndCode(
                        context.getCompanyId(),
                        sourceHeader.getRefCode()
                )
                .orElse(null);
        if (requestHeader == null) {
            return new SourceTaskMetadata(null, sourceDescription);
        }

        String description = sourceDescription != null
                && !sourceDescription.isBlank()
                ? sourceDescription
                : requestHeader.getDescription();
        return new SourceTaskMetadata(requestHeader.getOrgId(), description);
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

    private record SourceTaskMetadata(Long orgId, String description) {
    }

    private record PickingSourceReferences(
            Map<Long, InvTransaction> transactions,
            Map<Long, InvHeader> headers
    ) {
        private static PickingSourceReferences empty() {
            return new PickingSourceReferences(Map.of(), Map.of());
        }
    }
}
