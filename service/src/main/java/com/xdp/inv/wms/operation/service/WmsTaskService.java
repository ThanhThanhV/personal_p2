package com.xdp.inv.wms.operation.service;

import com.xdp.inv.dto.projection.ReferenceQuantityProjection;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.inv.wms.operation.dto.*;
import com.xdp.inv.wms.operation.dto.projection.PutAwaySourceLineProjection;
import com.xdp.inv.wms.operation.dto.projection.WmsTaskProjection;
import com.xdp.inv.wms.operation.handler.process_save.WmsTaskProcessSaveHandler;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.model.WmsTransferExecution;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.inv.wms.operation.repository.WmsTransferExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.client.WarehouseLocationClient;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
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
    private final WarehouseRepo warehouseRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final SiteRepo siteRepo;
    private final ItemClient itemClient;
    private final SiteClient siteClient;
    private final WarehouseClient warehouseClient;
    private final WarehouseLocationClient warehouseLocationClient;
    private final WmsConfigService wmsConfigService;
    private final WmsGiExecutionPolicyService giExecutionPolicyService;
    private final WmsTaskTransitionService wmsTaskTransitionService;
    private final List<WmsTaskProcessSaveHandler> taskSaveHandlers;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;
    private final PickingLocationMovementService pickingLocationMovementService;
    private final TransferLocationMovementService transferLocationMovementService;

    @Transactional
    public WmsTaskResponse createTask(RequestContext context, WmsTaskRequest request) {
        validateWmsLogisticsEnabled(context);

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

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        Map<Long, InvTransaction> putAwaySources = synchronizePutAwaySourceLocations(
                context,
                headerDTO.getTaskType(),
                detailDTOs
        );
        TaskLineReferences refs = loadTaskLineReferences(context, detailDTOs);
        validateTaskLineInputs(context, detailDTOs, refs, Map.of());
        WmsTask task = WmsTask.of(context, headerDTO);
        WmsTask savedTask = taskRepo.save(task);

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

        List<WmsTaskLine> savedDetails = taskLineRepo.saveAll(details);
        synchronizeRequestPickingFulfillments(context, savedTask, savedDetails);
        headerDTO.setId(savedTask.getId());
        return new WmsTaskResponse().buildInfoResponse(headerDTO, infoMessages);
    }

    public WmsTaskResponse updateTask(RequestContext context, Long id, WmsTaskRequest request) {
        String taskLockKey = RedisLockService.LockKeyBuilder.wmsTask(context.getCompanyId(), id);
        return redisLockService.execute(taskLockKey,
                () -> transactionTemplate.execute(status -> updateTaskLocked(context, id, request)));
    }

    private WmsTaskResponse updateTaskLocked(RequestContext context, Long id, WmsTaskRequest request) {
        validateWmsLogisticsEnabled(context);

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
                cancelUnexecutedRequestPickingFulfillments(context, toDelete);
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
            List<WmsTaskLine> savedLines = taskLineRepo.saveAll(toSave);
            synchronizeRequestPickingFulfillments(context, savedTask, savedLines);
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
        validateWmsLogisticsEnabled(context);

        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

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
        cancelUnexecutedRequestPickingFulfillments(context, details);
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
        ensurePutAwayLotsFromSource(context, task, details);
        validatePersistedPickingSources(context, task, details);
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
        cancelUnexecutedRequestPickingFulfillments(context, details);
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
                        approveAndAutoExecutePutAway(context, rootId);
                    } else {
                        validatePickingCanBeCancelledDirectly(context, rootId);
                        wmsTaskTransitionService.reject(context, rootId);
                        cancelUnexecutedRequestPickingFulfillments(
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
                        approveAndAutoExecutePutAway(context, id)),
                0,
                0
        );
    }

    /**
     * Duyệt task và tự ghi nhận cất hàng khi kế hoạch đã có đủ vị trí đích.
     *
     * <p>PUT_AWAY được lập trước trên Web có thể mang đầy đủ vị trí nguồn - đích.
     * Khi đó callback duyệt phải thực hiện phần số lượng còn lại để ghi
     * {@code item_location} và {@code item_location_history}. Nếu còn dòng chưa có
     * vị trí đích, task chỉ chuyển sang APPROVED/IN_PROGRESS để Mobile quét và
     * gọi API execute; không tự thực hiện một phần kế hoạch.</p>
     */
    private WmsTask approveAndAutoExecutePutAway(RequestContext context, Long id) {
        WmsTask currentTask = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_id,
                        id
                ));
        List<WmsTaskLine> currentLines = taskLineRepo.findByCompanyIdAndTaskId(
                context.getCompanyId(),
                id
        );
        ensurePutAwayLotsFromSource(context, currentTask, currentLines);
        validatePersistedPickingSources(context, currentTask, currentLines);

        WmsTask approvedTask = wmsTaskTransitionService.approve(context, id);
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
                .filter(line -> remainingQuantity(line).compareTo(ApplicationConstants.EPSILON) >= 0)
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
                    cancelUnexecutedRequestPickingFulfillments(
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
                    cancelUnexecutedRequestPickingFulfillments(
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

        WmsTask completed = approveAndAutoExecutePutAway(context, task.getId());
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
        String lockKey = RedisLockService.LockKeyBuilder.wmsSourceHeader(
                context.getCompanyId(),
                ApplicationConstants.WmsRefType.GR.getCode(),
                grCode
        );
        return redisLockService.execute(
                lockKey,
                () -> transactionTemplate.execute(status -> action.get())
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
        validateWmsLogisticsEnabled(context);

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

        List<InvTransactionDTO> grTransactions;
        try (Stream<InvTransactionDTO> stream = invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), grHeader.getId(), true)) {
            grTransactions = stream.collect(Collectors.toList());
        }
        if (CollectionUtils.isEmpty(grTransactions)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines, "GR", grCode);
        }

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

        String taskCode = buildPutAwayTaskCode(grCode, !relatedTasks.isEmpty());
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

        String taskCode = buildPickingTaskCode(giCode, !relatedTasks.isEmpty());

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
        validateWmsLogisticsEnabled(context);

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
                        ApplicationConstants.WmsRefType.TRN.getCode(),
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
        String taskCode =
                ApplicationConstants.WmsTaskType.TRANSFER.getPrefix() + trnCode;
        Optional<WmsTask> existing = taskRepo.findByCompanyIdAndCode(
                context.getCompanyId(),
                taskCode
        );
        if (existing.isPresent()) {
            List<WmsTaskLine> existingLines =
                    taskLineRepo.findByCompanyIdAndTaskId(
                            context.getCompanyId(),
                            existing.get().getId()
                    );
            return mapToDTO(context, existing.get(), existingLines);
        }

        List<LotTransaction> transactions;
        try (Stream<LotTransaction> stream =
                     lotTransactionRepo.findByCompanyIdAndInvHeaderId(
                             context.getCompanyId(),
                             trnHeader.getId()
                     )) {
            transactions = stream.toList();
        }
        if (CollectionUtils.isEmpty(transactions)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines, "TRN", trnCode);
        }
        ApplicationConstants.ValidationCode pairValidation =
                com.xdp.inv.handler.transaction.transfer.TransferPairValidator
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

        validateTransferTaskReferences(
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
        return generatePickingTaskFromRequest(context, requestCode, null);
    }

    public WmsTaskDTO generatePickingTaskFromRequest(
            RequestContext context,
            String requestCode,
            WmsPickingPlanRequest payload
    ) {
        WmsRequestHeader request = requestHeaderRepo
                .findByCompanyIdAndCode(context.getCompanyId(), requestCode)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source,
                        ApplicationConstants.WmsRefType.REQ_GI.getCode(),
                        requestCode
                ));
        List<WmsRequestLine> requestLines = requestLineRepo.findByCompanyIdAndHeaderId(
                context.getCompanyId(),
                request.getId()
        );
        Set<String> lockKeys = new LinkedHashSet<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsRequestCode(
                context.getCompanyId(),
                requestCode
        ));
        requestLines.stream()
                .filter(line -> line.getSiteId() != null
                        && line.getWarehouseId() != null
                        && line.getItemId() != null)
                .map(line -> RedisLockService.LockKeyBuilder.wmsPickingPool(
                        context.getCompanyId(),
                        line.getSiteId(),
                        line.getWarehouseId(),
                        line.getItemId()
                ))
                .forEach(lockKeys::add);

        return redisLockService.executeMultiLock(
                new ArrayList<>(lockKeys),
                () -> transactionTemplate.execute(status ->
                        generatePickingTaskFromRequestLocked(context, requestCode, payload)),
                2,
                100
        );
    }

    private WmsTaskDTO generatePickingTaskFromRequestLocked(
            RequestContext context,
            String requestCode,
            WmsPickingPlanRequest payload
    ) {
        validateWmsLogisticsEnabled(context);

        WmsRequestHeader request = requestHeaderRepo
                .findByCompanyIdAndCode(context.getCompanyId(), requestCode)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source,
                        ApplicationConstants.WmsRefType.REQ_GI.getCode(),
                        requestCode
                ));

        boolean validSource = ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(request.getType())
                && Objects.equals(request.getStatus(), ApplicationConstants.STATUS_APPROVED)
                && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equals(request.getState());

        if (!validSource) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                    requestCode,
                    request.getStatus()
            );
        }

        List<WmsTask> relatedTasks = findPickingTasksForGi(context, requestCode);
        Optional<WmsTask> openTask = relatedTasks.stream()
                .filter(this::isOpenTask)
                .findFirst();

        if (openTask.isPresent()) {
            WmsTask task = openTask.get();
            return mapToDTO(
                    context,
                    task,
                    taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId())
            );
        }

        List<WmsRequestLine> requestLines = requestLineRepo.findByCompanyIdAndHeaderId(
                context.getCompanyId(),
                request.getId()
        );
        if (requestLines.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines,
                    ApplicationConstants.WmsRefType.REQ_GI.getCode(),
                    requestCode
            );
        }

        Set<Long> requestLineIds = requestLines.stream()
                .map(WmsRequestLine::getId)
                .collect(Collectors.toSet());
        List<ItemWarehouseAllocation> allocations;
        try (Stream<ItemWarehouseAllocation> stream = itemWarehouseAllocationRepo.findData(
                context.getCompanyId(),
                Set.of(request.getId()),
                requestLineIds,
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                Set.of(
                        ApplicationConstants.AllocationState.RELEASED.name(),
                        ApplicationConstants.AllocationState.CANCELLED.name()
                )
        )) {
            allocations = stream
                    .filter(allocation -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE,
                            allocation.getStatus()
                    ))
                    .toList();
        }

        Map<Long, BigDecimal> plannedByAllocation = loadPlannedRequestPickingQuantity(
                context,
                requestLineIds
        );

        String taskCode = buildPickingTaskCode(requestCode, !relatedTasks.isEmpty());
        WmsTask savedTask = taskRepo.save(WmsTask.of(
                context,
                taskCode,
                ApplicationConstants.WmsTaskType.PICKING,
                request.getOrgId(),
                request.getDescription()
        ));

        List<WmsTaskLine> plannedLines = isManualPickingPlan(payload)
                ? buildSelectedRequestPickingPlan(
                        context,
                        savedTask.getId(),
                        requestLines,
                        allocations,
                        plannedByAllocation,
                        payload.getLines()
                )
                : buildRequestPickingPlan(
                        context,
                        savedTask.getId(),
                        requestLines,
                        allocations,
                        plannedByAllocation
                );
        if (plannedLines.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines,
                    ApplicationConstants.WmsRefType.REQ_GI.getCode(),
                    requestCode
            );
        }

        List<WmsTaskLine> savedLines = taskLineRepo.saveAll(plannedLines);
        Map<Long, ItemWarehouseAllocation> allocationById = allocations.stream()
                .collect(Collectors.toMap(
                        ItemWarehouseAllocation::getId,
                        Function.identity(),
                        (first, ignored) -> first
                ));
        List<WmsRequestFulfillment> fulfillments = savedLines.stream()
                .map(line -> WmsRequestFulfillment.pickingPlanned(
                        context,
                        request.getId(),
                        line.getRefId(),
                        allocationById.get(line.getRequestAllocationId()),
                        savedTask.getId(),
                        line.getId(),
                        line.getQuantity()
                ))
                .toList();
        requestFulfillmentRepo.saveAll(fulfillments);

        return mapToDTO(context, savedTask, savedLines);
    }

    private Map<Long, BigDecimal> loadPlannedRequestPickingQuantity(
            RequestContext context,
            Set<Long> requestLineIds
    ) {
        try (Stream<WmsRequestFulfillment> stream = requestFulfillmentRepo
                .streamAllByCompanyIdAndRequestLineIdIn(
                        context.getCompanyId(),
                        requestLineIds
                )) {
            List<WmsRequestFulfillment> fulfillments = stream
                    .filter(fulfillment -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE,
                            fulfillment.getStatus()
                    ))
                    .filter(fulfillment -> !Set.of(
                            ApplicationConstants.WmsFulfillmentState.CANCELLED.name(),
                            ApplicationConstants.WmsFulfillmentState.RELEASED.name()
                    ).contains(fulfillment.getState()))
                    .toList();

            Map<Long, BigDecimal> pickingPlan = fulfillments.stream()
                    .filter(fulfillment -> ApplicationConstants.WmsTaskType.PICKING.getCode()
                            .equals(fulfillment.getDocumentType()))
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getRequestAllocationId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    fulfillment -> safe(fulfillment.getClaimedQuantity())
                                            .subtract(safe(fulfillment.getIssuedQuantity()))
                                            .max(BigDecimal.ZERO),
                                    BigDecimal::add
                            )
                    ));
            Map<Long, BigDecimal> openGiClaim = fulfillments.stream()
                    .filter(fulfillment -> ApplicationConstants.TransactionType.GI.getValue()
                            .equals(fulfillment.getDocumentType()))
                    .filter(fulfillment -> !ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                            .equals(fulfillment.getState()))
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getRequestAllocationId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    fulfillment -> safe(fulfillment.getClaimedQuantity()),
                                    BigDecimal::add
                            )
                    ));

            return pickingPlan.entrySet().stream().collect(Collectors.toMap(
                    Map.Entry::getKey,
                    entry -> entry.getValue()
                            .subtract(openGiClaim.getOrDefault(
                                    entry.getKey(),
                                    BigDecimal.ZERO
                            ))
                            .max(BigDecimal.ZERO)
            ));
        }
    }

    private void cancelUnexecutedRequestPickingFulfillments(
            RequestContext context,
            List<WmsTaskLine> lines
    ) {
        Set<Long> requestTaskLineIds = lines.stream()
                .filter(line -> ApplicationConstants.WmsRefType.REQ_GI.getCode()
                        .equals(line.getRefType()))
                .map(WmsTaskLine::getId)
                .collect(Collectors.toSet());
        if (requestTaskLineIds.isEmpty()) {
            return;
        }

        List<WmsRequestFulfillment> fulfillments;
        try (Stream<WmsRequestFulfillment> stream = requestFulfillmentRepo
                .streamAllByCompanyIdAndTaskLineIdIn(
                        context.getCompanyId(),
                        requestTaskLineIds
                )) {
            fulfillments = stream
                    .filter(fulfillment -> Set.of(
                            ApplicationConstants.WmsFulfillmentState.PICKING_PLANNED.name(),
                            ApplicationConstants.WmsFulfillmentState.PICKING.name()
                    ).contains(fulfillment.getState()))
                    .toList();
        }
        fulfillments.forEach(fulfillment -> {
            fulfillment.setState(ApplicationConstants.WmsFulfillmentState.CANCELLED.name());
            fulfillment.setUpdateBy(context.getRequester());
            fulfillment.setModifiedDate(context.getRequestTime() != null
                    ? context.getRequestTime()
                    : Instant.now());
        });
        requestFulfillmentRepo.saveAll(fulfillments);
    }

    /**
     * Giữ fulfillment của Picking nguồn REQ-GI khớp với các dòng task nháp sau khi tạo/sửa.
     * Fulfillment là dữ liệu bắt buộc được kiểm tra lại khi gửi duyệt và khi callback phê duyệt.
     */
    private void synchronizeRequestPickingFulfillments(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> lines
    ) {
        if (task == null
                || !ApplicationConstants.WmsTaskType.PICKING.getCode()
                .equals(task.getTaskType())
                || CollectionUtils.isEmpty(lines)) {
            return;
        }

        List<WmsTaskLine> requestLines = lines.stream()
                .filter(line -> ApplicationConstants.WmsRefType.REQ_GI.getCode()
                        .equalsIgnoreCase(line.getRefType()))
                .toList();
        if (requestLines.isEmpty()) {
            return;
        }

        if (requestLines.stream().anyMatch(line ->
                line.getId() == null || line.getRefId() == null)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                    "REQ_GI_PICKING_REQUIRES_REQUEST_LINE_REFERENCE"
            );
        }

        Set<Long> requestLineIds = requestLines.stream()
                .map(WmsTaskLine::getRefId)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestLine> requestLineById = requestLineRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), requestLineIds)
                .stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));
        if (requestLineById.size() != requestLineIds.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source
            );
        }

        Set<Long> requestHeaderIds = requestLineById.values().stream()
                .map(WmsRequestLine::getHeaderId)
                .collect(Collectors.toSet());
        List<ItemWarehouseAllocation> availableAllocations;
        try (Stream<ItemWarehouseAllocation> stream = itemWarehouseAllocationRepo.findData(
                context.getCompanyId(),
                requestHeaderIds,
                requestLineIds,
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                Set.of(
                        ApplicationConstants.AllocationState.CANCELLED.name(),
                        ApplicationConstants.AllocationState.RELEASED.name()
                ))) {
            availableAllocations = stream.toList();
        }
        Map<Long, ItemWarehouseAllocation> allocationById;
        allocationById = availableAllocations.stream().collect(Collectors.toMap(
                ItemWarehouseAllocation::getId,
                Function.identity()
        ));
        Map<Long, List<ItemWarehouseAllocation>> allocationsByRequestLine =
                availableAllocations.stream().collect(Collectors.groupingBy(
                        ItemWarehouseAllocation::getTransactionId,
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        List<WmsTaskLine> normalizedLines = new ArrayList<>();
        for (WmsTaskLine line : requestLines) {
            WmsRequestLine requestLine = requestLineById.get(line.getRefId());
            ItemWarehouseAllocation allocation = line.getRequestAllocationId() != null
                    ? allocationById.get(line.getRequestAllocationId())
                    : allocationsByRequestLine.getOrDefault(line.getRefId(), List.of())
                    .stream()
                    .filter(candidate -> Objects.equals(candidate.getItemId(), line.getItemId()))
                    .filter(candidate -> Objects.equals(candidate.getSiteId(), line.getSiteId()))
                    .filter(candidate -> Objects.equals(candidate.getWarehouseId(), line.getWarehouseId()))
                    .filter(candidate -> safe(candidate.getRemainingQuantity())
                            .compareTo(safe(line.getQuantity())) >= 0)
                    .findFirst()
                    .orElse(null);
            if (allocation == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                        line.getRefHeaderCode(),
                        null
                );
            }
            boolean changed = false;
            if (line.getRequestHeaderId() == null) {
                line.setRequestHeaderId(requestLine.getHeaderId());
                changed = true;
            }
            if (line.getRequestAllocationId() == null) {
                line.setRequestAllocationId(allocation.getId());
                changed = true;
            }
            if (line.getInventoryStockId() == null) {
                line.setInventoryStockId(allocation.getItemWarehouseId());
                changed = true;
            }
            if (line.getInventoryLocationId() == null
                    && allocation.getLocationId() != null) {
                line.setInventoryLocationId(allocation.getLocationId());
                changed = true;
            }
            if (changed) {
                normalizedLines.add(line);
            }
        }
        if (!normalizedLines.isEmpty()) {
            taskLineRepo.saveAll(normalizedLines);
        }

        requestLines.stream()
                .collect(Collectors.groupingBy(
                        WmsTaskLine::getRequestAllocationId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                line -> safe(line.getQuantity()),
                                BigDecimal::add
                        )
                ))
                .forEach((allocationId, planned) -> {
                    ItemWarehouseAllocation allocation = allocationById.get(allocationId);
                    if (allocation == null || planned.compareTo(
                            safe(allocation.getRemainingQuantity())
                                    .add(ApplicationConstants.EPSILON)) > 0) {
                        throw new BusinessException(
                                ApplicationConstants.ValidationCode
                                        .wms_fulfillment_validate_exceed_remaining
                        );
                    }
                });

        Set<Long> taskLineIds = requestLines.stream()
                .map(WmsTaskLine::getId)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestFulfillment> fulfillmentByTaskLineId;
        try (Stream<WmsRequestFulfillment> stream = requestFulfillmentRepo
                .streamAllByCompanyIdAndTaskLineIdIn(
                        context.getCompanyId(), taskLineIds)) {
            fulfillmentByTaskLineId = stream
                    .filter(fulfillment -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE,
                            fulfillment.getStatus()))
                    .filter(fulfillment -> ApplicationConstants.WmsTaskType.PICKING.getCode()
                            .equals(fulfillment.getDocumentType()))
                    .filter(fulfillment -> !ApplicationConstants.WmsFulfillmentState.CANCELLED.name()
                            .equals(fulfillment.getState()))
                    .collect(Collectors.toMap(
                            WmsRequestFulfillment::getTaskLineId,
                            Function.identity(),
                            (first, ignored) -> first
                    ));
        }

        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String updater = context.getRequester() != null
                ? context.getRequester()
                : "system";
        List<WmsRequestFulfillment> toSave = new ArrayList<>();
        for (WmsTaskLine line : requestLines) {
            ItemWarehouseAllocation allocation = allocationById.get(
                    line.getRequestAllocationId());
            if (allocation == null
                    || !Objects.equals(allocation.getHeaderId(), line.getRequestHeaderId())
                    || !Objects.equals(allocation.getTransactionId(), line.getRefId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                        line.getRefHeaderCode(),
                        null
                );
            }

            WmsRequestFulfillment fulfillment = fulfillmentByTaskLineId.get(line.getId());
            if (fulfillment == null) {
                fulfillment = WmsRequestFulfillment.pickingPlanned(
                        context,
                        line.getRequestHeaderId(),
                        line.getRefId(),
                        allocation,
                        task.getId(),
                        line.getId(),
                        line.getQuantity()
                );
            } else {
                boolean sameSource = Objects.equals(fulfillment.getTaskId(), task.getId())
                        && Objects.equals(fulfillment.getRequestHeaderId(),
                        line.getRequestHeaderId())
                        && Objects.equals(fulfillment.getRequestLineId(), line.getRefId())
                        && Objects.equals(fulfillment.getRequestAllocationId(),
                        line.getRequestAllocationId());
                if (!sameSource) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                            line.getId()
                    );
                }
                fulfillment.setClaimedQuantity(line.getQuantity());
                fulfillment.setUpdateBy(updater);
                fulfillment.setModifiedDate(now);
            }
            toSave.add(fulfillment);
        }
        requestFulfillmentRepo.saveAll(toSave);
    }

    private boolean isManualPickingPlan(WmsPickingPlanRequest payload) {
        return payload != null && !CollectionUtils.isEmpty(payload.getLines());
    }

    /**
     * Lập Picking theo đúng các vị trí FE đã chọn từ {@code locationOptions}.
     * FE chỉ gửi dòng yêu cầu, vị trí, lô và số lượng; các khóa allocation/tồn chính thức
     * luôn được backend tự ánh xạ để không thể lấy nhầm reservation của yêu cầu khác.
     */
    private List<WmsTaskLine> buildSelectedRequestPickingPlan(
            RequestContext context,
            Long taskId,
            List<WmsRequestLine> requestLines,
            List<ItemWarehouseAllocation> allocations,
            Map<Long, BigDecimal> plannedByAllocation,
            List<WmsPickingPlanLineRequest> selections
    ) {
        Map<Long, WmsRequestLine> lineById = requestLines.stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));
        Map<Long, List<ItemWarehouseAllocation>> allocationsByLine = allocations.stream()
                .filter(allocation -> lineById.containsKey(allocation.getTransactionId()))
                .collect(Collectors.groupingBy(
                        ItemWarehouseAllocation::getTransactionId,
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
        Set<String> selectedLocationCodes = selections.stream()
                .filter(Objects::nonNull)
                .map(WmsPickingPlanLineRequest::getFromLocationCode)
                .filter(code -> !StringUtils.isBlank(code))
                .collect(Collectors.toSet());
        Map<String, WarehouseLocation> selectedLocationByCode;
        try (Stream<WarehouseLocation> stream = selectedLocationCodes.isEmpty()
                ? Stream.empty()
                : warehouseLocationRepo.findByCompanyIdAndCodeIn(
                        context.getCompanyId(),
                        selectedLocationCodes
                )) {
            selectedLocationByCode = stream.collect(Collectors.toMap(
                    WarehouseLocation::getCode,
                    Function.identity(),
                    (first, ignored) -> first
            ));
        }
        Map<Long, BigDecimal> remainingByAllocation = allocations.stream()
                .collect(Collectors.toMap(
                        ItemWarehouseAllocation::getId,
                        allocation -> safe(allocation.getRemainingQuantity())
                                .subtract(plannedByAllocation.getOrDefault(
                                        allocation.getId(),
                                        BigDecimal.ZERO
                                ))
                                .max(BigDecimal.ZERO)
                ));

        Set<Long> siteIds = requestLines.stream()
                .map(WmsRequestLine::getSiteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> warehouseIds = requestLines.stream()
                .map(WmsRequestLine::getWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> itemIds = requestLines.stream()
                .map(WmsRequestLine::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        List<ItemLocation> physicalStocks;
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

        Map<PickingPlanStockKey, ItemLocation> stockByKey = physicalStocks.stream()
                .collect(Collectors.toMap(
                        this::toPickingPlanStockKey,
                        Function.identity(),
                        (first, ignored) -> first,
                        LinkedHashMap::new
                ));
        Map<PickingPlanStockKey, BigDecimal> remainingPhysical = physicalStocks.stream()
                .collect(Collectors.toMap(
                        this::toPickingPlanStockKey,
                        stock -> safe(stock.getAvailable()),
                        BigDecimal::add,
                        LinkedHashMap::new
                ));
        subtractOpenPhysicalPlans(context, siteIds, warehouseIds, itemIds, remainingPhysical);
        subtractPickedNotIssued(context, itemIds, remainingPhysical);

        List<WmsTaskLine> result = new ArrayList<>();
        for (WmsPickingPlanLineRequest selection : selections) {
            validatePickingSelection(selection);

            WmsRequestLine requestLine = lineById.get(selection.getRequestLineId());
            if (requestLine == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source,
                        selection.getRequestLineId()
                );
            }
            resolvePickingSelectionLocation(
                    selection,
                    requestLine,
                    selectedLocationByCode
            );
            if (requestLine.getLotId() != null
                    && !Objects.equals(requestLine.getLotId(), selection.getLotId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id
                );
            }

            PickingPlanStockKey stockKey = new PickingPlanStockKey(
                    requestLine.getSiteId(),
                    requestLine.getWarehouseId(),
                    selection.getFromLocationId(),
                    requestLine.getItemId(),
                    selection.getLotId()
            );
            ItemLocation physicalStock = stockByKey.get(stockKey);
            BigDecimal physicalAvailable = remainingPhysical.getOrDefault(
                    stockKey,
                    BigDecimal.ZERO
            );
            if (physicalStock == null
                    || physicalAvailable.compareTo(selection.getQuantity()) < 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand
                );
            }

            BigDecimal quantityToAllocate = selection.getQuantity();
            for (ItemWarehouseAllocation allocation : allocationsByLine.getOrDefault(
                    requestLine.getId(),
                    List.of()
            )) {
                BigDecimal allocationAvailable = remainingByAllocation.getOrDefault(
                        allocation.getId(),
                        BigDecimal.ZERO
                );
                if (allocationAvailable.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    continue;
                }

                BigDecimal planned = quantityToAllocate.min(allocationAvailable);
                result.add(WmsTaskLine.requestPickingPlan(
                        context,
                        taskId,
                        requestLine,
                        allocation,
                        physicalStock,
                        planned
                ));
                remainingByAllocation.put(
                        allocation.getId(),
                        allocationAvailable.subtract(planned)
                );
                quantityToAllocate = quantityToAllocate.subtract(planned);

                if (quantityToAllocate.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    break;
                }
            }

            if (quantityToAllocate.compareTo(ApplicationConstants.EPSILON) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_remaining_quantity
                );
            }
            remainingPhysical.put(stockKey, physicalAvailable.subtract(selection.getQuantity()));
        }
        return result;
    }

    private void validatePickingSelection(WmsPickingPlanLineRequest selection) {
        if (selection == null || selection.getRequestLineId() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_ref_id
            );
        }
        if (selection.getFromLocationId() == null
                && StringUtils.isBlank(selection.getFromLocationCode())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id
            );
        }
        if (selection.getLotId() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id
            );
        }
        if (selection.getQuantity() == null
                || selection.getQuantity().compareTo(ApplicationConstants.EPSILON) <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_quantity
            );
        }
    }

    void resolvePickingSelectionLocation(
            WmsPickingPlanLineRequest selection,
            WmsRequestLine requestLine,
            Map<String, WarehouseLocation> locationByCode
    ) {
        if (StringUtils.isBlank(selection.getFromLocationCode())) {
            return;
        }
        WarehouseLocation location = locationByCode.get(selection.getFromLocationCode());
        if (location == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found
            );
        }
        if (selection.getFromLocationId() != null
                && !Objects.equals(selection.getFromLocationId(), location.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_line_validate_not_equals_location_id
            );
        }
        if (requestLine.getWarehouseId() != null
                && location.getWarehouseId() != null
                && !Objects.equals(requestLine.getWarehouseId(), location.getWarehouseId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .warehouse_location_validate_not_belong_warehouse
            );
        }
        selection.setFromLocationId(location.getId());
    }

    private List<WmsTaskLine> buildRequestPickingPlan(
            RequestContext context,
            Long taskId,
            List<WmsRequestLine> requestLines,
            List<ItemWarehouseAllocation> allocations,
            Map<Long, BigDecimal> plannedByAllocation
    ) {
        Map<Long, WmsRequestLine> lineById = requestLines.stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));
        List<ItemWarehouseAllocation> availableAllocations = allocations.stream()
                .filter(allocation -> lineById.containsKey(allocation.getTransactionId()))
                .filter(allocation -> safe(allocation.getRemainingQuantity())
                        .subtract(plannedByAllocation.getOrDefault(
                                allocation.getId(),
                                BigDecimal.ZERO
                        )).compareTo(ApplicationConstants.EPSILON) > 0)
                .toList();

        Set<Long> siteIds = availableAllocations.stream()
                .map(ItemWarehouseAllocation::getSiteId)
                .collect(Collectors.toSet());
        Set<Long> warehouseIds = availableAllocations.stream()
                .map(ItemWarehouseAllocation::getWarehouseId)
                .collect(Collectors.toSet());
        Set<Long> itemIds = availableAllocations.stream()
                .map(ItemWarehouseAllocation::getItemId)
                .collect(Collectors.toSet());

        if (siteIds.isEmpty() || warehouseIds.isEmpty() || itemIds.isEmpty()) {
            return List.of();
        }

        List<ItemLocation> physicalStocks;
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

        Map<PickingPlanStockKey, BigDecimal> remainingPhysical = physicalStocks.stream()
                .collect(Collectors.toMap(
                        this::toPickingPlanStockKey,
                        stock -> safe(stock.getAvailable()),
                        BigDecimal::add,
                        LinkedHashMap::new
                ));
        subtractOpenPhysicalPlans(
                context,
                siteIds,
                warehouseIds,
                itemIds,
                remainingPhysical
        );
        subtractPickedNotIssued(
                context,
                itemIds,
                remainingPhysical
        );

        List<ItemLocation> orderedStocks = physicalStocks.stream()
                .sorted(Comparator.comparing(ItemLocation::getLocationId)
                        .thenComparing(ItemLocation::getLotId))
                .toList();
        List<WmsTaskLine> result = new ArrayList<>();

        for (ItemWarehouseAllocation allocation : availableAllocations) {
            WmsRequestLine requestLine = lineById.get(allocation.getTransactionId());
            BigDecimal remaining = safe(allocation.getRemainingQuantity())
                    .subtract(plannedByAllocation.getOrDefault(
                            allocation.getId(),
                            BigDecimal.ZERO
                    ));

            for (ItemLocation stock : orderedStocks) {
                boolean sameDimension = Objects.equals(stock.getSiteId(), allocation.getSiteId())
                        && Objects.equals(stock.getWarehouseId(), allocation.getWarehouseId())
                        && Objects.equals(stock.getItemId(), allocation.getItemId())
                        && (requestLine.getLotId() == null
                        || Objects.equals(stock.getLotId(), requestLine.getLotId()));
                if (!sameDimension) {
                    continue;
                }

                PickingPlanStockKey stockKey = toPickingPlanStockKey(stock);
                BigDecimal physicalAvailable = remainingPhysical.getOrDefault(
                        stockKey,
                        BigDecimal.ZERO
                );
                if (physicalAvailable.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    continue;
                }

                BigDecimal planned = remaining.min(physicalAvailable);
                result.add(WmsTaskLine.requestPickingPlan(
                        context,
                        taskId,
                        requestLine,
                        allocation,
                        stock,
                        planned
                ));
                remainingPhysical.put(stockKey, physicalAvailable.subtract(planned));
                remaining = remaining.subtract(planned);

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

    private void subtractOpenPhysicalPlans(
            RequestContext context,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> itemIds,
            Map<PickingPlanStockKey, BigDecimal> remainingPhysical
    ) {
        Set<Integer> excludedStatuses = Set.of(
                ApplicationConstants.STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED
        );
        try (Stream<WmsTaskLine> stream = taskLineRepo.streamActivePhysicalPlans(
                context.getCompanyId(),
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                excludedStatuses,
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                siteIds,
                warehouseIds,
                itemIds
        )) {
            stream.forEach(line -> {
                PickingPlanStockKey key = new PickingPlanStockKey(
                        line.getSiteId(),
                        line.getWarehouseId(),
                        line.getFromLocationId(),
                        line.getItemId(),
                        line.getLotId()
                );
                BigDecimal outstanding = safe(line.getQuantity())
                        .subtract(safe(line.getExecutedQuantity()))
                        .max(BigDecimal.ZERO);
                remainingPhysical.computeIfPresent(
                        key,
                        (ignored, available) -> available.subtract(outstanding)
                                .max(BigDecimal.ZERO)
                );
            });
        }
    }

    private void subtractPickedNotIssued(
            RequestContext context,
            Set<Long> itemIds,
            Map<PickingPlanStockKey, BigDecimal> remainingPhysical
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
                PickingPlanStockKey key = new PickingPlanStockKey(
                        execution.getSiteId(),
                        execution.getWarehouseId(),
                        physicalLocationId,
                        execution.getItemId(),
                        execution.getLotId()
                );
                BigDecimal outstanding = safe(execution.getQuantity())
                        .subtract(safe(execution.getIssuedQuantity()))
                        .max(BigDecimal.ZERO);
                remainingPhysical.computeIfPresent(
                        key,
                        (ignored, available) -> available.subtract(outstanding)
                                .max(BigDecimal.ZERO)
                );
            });
        }
    }

    /**
     * TRANSFER task di chuyển tồn vị trí trước khi Core posting.
     *
     * <p>Vì vậy cả hai vị trí lá và lô đích phải được xác định từ lúc tạo task.
     * Không cho ghi tạm {@code lotId=0/null}, tránh Core sinh một lô đích khác
     * khi posting và làm lệch {@code item_location}.</p>
     */
    private void validateTransferTaskReferences(
            RequestContext context,
            List<LotTransaction> sources,
            Map<String, LotTransaction> targetsByRefCode
    ) {
        List<LotTransaction> targets = sources.stream()
                .map(source -> targetsByRefCode.get(source.getRefCode()))
                .filter(Objects::nonNull)
                .toList();
        Set<Long> lotIds = Stream.concat(
                        sources.stream(),
                        targets.stream()
                )
                .map(LotTransaction::getLotId)
                .filter(Objects::nonNull)
                .filter(id -> id > 0)
                .collect(Collectors.toSet());
        Set<Long> locationIds = Stream.concat(
                        sources.stream(),
                        targets.stream()
                )
                .map(LotTransaction::getLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, LotMaster> lots;
        try (Stream<LotMaster> stream = lotIds.isEmpty()
                ? Stream.empty()
                : lotMasterRepo.streamAllByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        lotIds
                )) {
            lots = stream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity()
            ));
        }

        Map<Long, WarehouseLocation> locations;
        try (Stream<WarehouseLocation> stream = locationIds.isEmpty()
                ? Stream.empty()
                : warehouseLocationRepo.streamAllByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        locationIds
                )) {
            locations = stream.collect(Collectors.toMap(
                    WarehouseLocation::getId,
                    Function.identity()
            ));
        }

        boolean invalid = targets.size() != sources.size()
                || sources.stream().anyMatch(source -> {
            LotTransaction target = targetsByRefCode.get(source.getRefCode());
            LotMaster sourceLot = lots.get(source.getLotId());
            LotMaster targetLot = target != null
                    ? lots.get(target.getLotId())
                    : null;
            WarehouseLocation sourceLocation =
                    locations.get(source.getLocationId());
            WarehouseLocation targetLocation = target != null
                    ? locations.get(target.getLocationId())
                    : null;

            return target == null
                    || sourceLot == null
                    || targetLot == null
                    || sourceLocation == null
                    || targetLocation == null
                    || !Boolean.TRUE.equals(sourceLocation.getIsLeaf())
                    || !Boolean.TRUE.equals(targetLocation.getIsLeaf())
                    || !Objects.equals(
                    sourceLocation.getWarehouseId(),
                    source.getWarehouseId()
            )
                    || !Objects.equals(
                    targetLocation.getWarehouseId(),
                    target.getWarehouseId()
            )
                    || !matchesLotStorage(sourceLot, source)
                    || !matchesLotStorage(targetLot, target)
                    || !Objects.equals(source.getItemId(), target.getItemId());
        });

        if (invalid) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .lot_transaction_validate_invalid_transfer_pair
            );
        }
    }

    private boolean matchesLotStorage(
            LotMaster lot,
            LotTransaction transaction
    ) {
        return Objects.equals(lot.getItemId(), transaction.getItemId())
                && Objects.equals(lot.getSiteId(), transaction.getSiteId())
                && Objects.equals(
                lot.getWarehouseId(),
                transaction.getWarehouseId()
        )
                && Objects.equals(lot.getLocationId(), transaction.getLocationId());
    }

    public WmsTaskDTO assignTask(RequestContext context, Long id, String operatorId) {
        String taskLockKey = RedisLockService.LockKeyBuilder.wmsTask(context.getCompanyId(), id);
        return redisLockService.execute(taskLockKey,
                () -> transactionTemplate.execute(status -> assignTaskLocked(context, id, operatorId)));
    }

    private WmsTaskDTO assignTaskLocked(RequestContext context, Long id, String operatorId) {
        validateWmsLogisticsEnabled(context);

        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

        boolean assignableState = ApplicationConstants.WmsTaskState.NEW.getCode().equals(task.getState())
                || ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode().equals(task.getState());
        if (!assignableState) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_invalid_state, task.getState());
        }

        // Gán người thực hiện không đồng nghĩa với bắt đầu task/workflow.
        task.setOperatorId(operatorId);
        task.setUpdateBy(context.getRequester() != null ? context.getRequester() : "system");
        task.setModifiedDate(Instant.now());
        WmsTask saved = taskRepo.save(task);

        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), saved.getId());
        return mapToDTO(context, saved, details);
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
                .filter(line -> ApplicationConstants.WmsRefType.TRN.getCode()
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
                .filter(line -> ApplicationConstants.WmsRefType.TRN.getCode()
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
        validateWmsLogisticsEnabled(context);

        WmsTask task = taskRepo.findFirstByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));

        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        Map<Long, WmsTaskLine> detailMap = CollectionUtils.isEmpty(details) ? Map.of() :
                details.stream().collect(Collectors.toMap(WmsTaskLine::getId, Function.identity(), (a, b) -> a));

        // Resolve Handler
        WmsTaskProcessSaveHandler handler = taskSaveHandlers.stream()
                .filter(h -> h.supports(task))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_handler,
                        task.getId(), task.getTaskType()));

        List<WmsTaskExecutionDTO> normalizedExecutions =
                handler.normalizeExecutions(context, task, details, executions);
        if (normalizedExecutions.isEmpty()) {
            return mapToDTO(context, task, details);
        }

        if (!ApplicationConstants.STATUS_APPROVED.equals(task.getStatus())
                || !ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode()
                .equals(task.getState())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_validate_invalid_state,
                    task.getState()
            );
        }

        handler.validate(context, task, details, normalizedExecutions);
        handler.preProcess(context, task, details, normalizedExecutions);

        Set<String> locCodes = normalizedExecutions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getActualLocationCode(),
                        execution.getToLocationCode()
                ))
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

        Set<String> lotCodes = normalizedExecutions.stream()
                .map(WmsTaskExecutionDTO::getActualLotCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, LotMaster> actualLotMap;

        if (lotCodes.isEmpty()) {
            actualLotMap = Map.of();
        } else {
            try (Stream<LotMaster> stream = lotMasterRepo.findByCompanyIdAndCodeIn(
                    context.getCompanyId(),
                    lotCodes
            )) {
                actualLotMap = stream.collect(Collectors.toMap(
                        LotMaster::getCode,
                        Function.identity(),
                        (first, ignored) -> first
                ));
            }
        }

        List<WmsTaskLine> executedDetails = new ArrayList<>();
        List<WmsTaskLine> movementDetails = new ArrayList<>();
        Instant now = Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        for (WmsTaskExecutionDTO exec : normalizedExecutions) {
            WmsTaskLine dtl = detailMap.get(exec.getTaskLineId());
            if (dtl == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_id, exec.getTaskLineId());
            }

            Long actualLocationId = null;
            if (exec.getActualLocationCode() != null) {
                if (handler == null) {
                    validateLocationIsLeaf(context, exec.getActualLocationCode());
                }
                WarehouseLocation loc = actualLocMap.get(exec.getActualLocationCode());
                if (loc != null) actualLocationId = loc.getId();
            }

            if (actualLocationId != null) {
                if (ApplicationConstants.WmsTaskType.PUT_AWAY.getCode().equals(task.getTaskType())) {
                    dtl.setToLocationId(actualLocationId);
                } else if (ApplicationConstants.WmsTaskType.PICKING.getCode().equals(task.getTaskType())) {
                    dtl.setFromLocationId(actualLocationId);
                } else if (ApplicationConstants.WmsTaskType.TRANSFER.getCode().equals(task.getTaskType())) {
                    dtl.setFromLocationId(actualLocationId);
                }
            }

            if (ApplicationConstants.WmsTaskType.PICKING.getCode().equals(task.getTaskType())
                    && exec.getActualLotCode() != null) {
                LotMaster actualLot = actualLotMap.get(exec.getActualLotCode());

                if (actualLot == null) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.lot_master_validate_not_found
                    );
                }

                dtl.setLotId(actualLot.getId());
            }

            if (ApplicationConstants.WmsTaskType.PICKING.getCode().equals(task.getTaskType())
                    && exec.getToLocationCode() != null) {
                WarehouseLocation targetLocation = actualLocMap.get(exec.getToLocationCode());

                if (targetLocation == null) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.warehouse_location_validate_not_found
                    );
                }
                dtl.setToLocationId(targetLocation.getId());
            }
            if (ApplicationConstants.WmsTaskType.TRANSFER.getCode()
                    .equals(task.getTaskType())
                    && exec.getToLocationCode() != null) {
                WarehouseLocation targetLocation =
                        actualLocMap.get(exec.getToLocationCode());
                if (targetLocation == null) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode
                                    .warehouse_location_validate_not_found
                    );
                }
                dtl.setToLocationId(targetLocation.getId());
            }

            BigDecimal previousExecuted = dtl.getExecutedQuantity() != null
                    ? dtl.getExecutedQuantity() : BigDecimal.ZERO;
            BigDecimal cumulativeExecuted = previousExecuted.add(exec.getActualQuantity());
            dtl.setExecutedQuantity(cumulativeExecuted);
            boolean lineCompleted = cumulativeExecuted.compareTo(dtl.getQuantity()) >= 0;
            dtl.setState(lineCompleted
                    ? ApplicationConstants.WmsTaskState.COMPLETED.getCode()
                    : ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
            dtl.setUpdateBy(updater);
            dtl.setModifiedDate(now);
            executedDetails.add(dtl);
            movementDetails.add(WmsTaskLine.executedDelta(dtl, exec.getActualQuantity()));
        }

        taskLineRepo.saveAll(executedDetails);

        boolean taskCompleted = details.stream().allMatch(line ->
                ApplicationConstants.WmsTaskState.COMPLETED.getCode().equals(line.getState())
                        || ApplicationConstants.WmsTaskState.CANCELLED.getCode().equals(line.getState()));
        task.setState(taskCompleted
                ? ApplicationConstants.WmsTaskState.COMPLETED.getCode()
                : ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
        task.setUpdateBy(updater);
        task.setModifiedDate(now);
        WmsTask savedTask = taskRepo.save(task);

        // Post-process only the delta of this execution, never the cumulative quantity.
        handler.postProcess(context, savedTask, movementDetails);

        return mapToDTO(context, savedTask, details);
    }

    @Transactional(readOnly = true)
    public Page<WmsTaskDTO> searchTasks(RequestContext context, WmsTaskSearch search, Pageable pageable) {
        WmsTaskSearch reqSearch = search != null ? search : new WmsTaskSearch();
        Integer statusWork = reqSearch.getSafeStatusWork();

        Page<WmsTaskProjection> page;
        if (statusWork == -1) {
            page = taskRepo.searchAll(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTaskTypes(), reqSearch.getStates(), reqSearch.getStatuses(),
                    pageable
            );
        } else {
            page = taskRepo.searchWithTask(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTaskTypes(), reqSearch.getStates(), reqSearch.getStatuses(),
                    statusWork, pageable
            );
        }

        return page.map(WmsTaskProjection::toDTO);
    }

    @Transactional(readOnly = true)
    public Page<WmsPutAwaySourceHeaderDTO> searchAvailablePutAwaySources(
            RequestContext context,
            WmsTaskSearch search,
            Pageable pageable
    ) {
        WmsTaskSearch criteria = search != null ? search : new WmsTaskSearch();
        Set<Integer> excludedStatuses = Set.of(
                ApplicationConstants.STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED
        );

        Page<InvHeader> page = invHeaderRepo.searchAvailablePutAwaySources(
                context.getCompanyId(),
                criteria.getSafeKeyword(),
                ApplicationConstants.TransactionType.GR.getValue(),
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsTaskType.PUT_AWAY.getCode(),
                excludedStatuses,
                excludedStatuses,
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                ApplicationConstants.EPSILON,
                pageable
        );

        Set<Long> headerIds = page.getContent().stream()
                .map(InvHeader::getId)
                .collect(Collectors.toSet());

        List<PutAwaySourceLineProjection> sourceLines = loadPutAwaySourceLines(
                context,
                headerIds
        );
        Map<Long, BigDecimal> allocatedByTransaction = loadAllocatedPutAwayQuantity(
                context,
                sourceLines
        );

        Map<Long, PutAwayHeaderQuantity> quantityByHeader = sourceLines.stream()
                .collect(Collectors.groupingBy(
                        PutAwaySourceLineProjection::getHeaderId,
                        Collectors.collectingAndThen(
                                Collectors.toList(),
                                lines -> summarizePutAwayHeader(lines, allocatedByTransaction)
                        )
                ));

        List<WmsPutAwaySourceHeaderDTO> result = page.getContent().stream()
                .map(header -> {
                    PutAwayHeaderQuantity quantity = quantityByHeader.getOrDefault(
                            header.getId(),
                            PutAwayHeaderQuantity.empty()
                    );

                    return WmsPutAwaySourceHeaderDTO.from(
                            header,
                            quantity.availableLineCount(),
                            quantity.received(),
                            quantity.allocated(),
                            quantity.available()
                    );
                })
                .toList();

        return new PageImpl<>(result, pageable, page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public List<WmsPutAwaySourceLineDTO> getAvailablePutAwaySourceLines(
            RequestContext context,
            Long headerId
    ) {
        InvHeader header = invHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), headerId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source,
                        ApplicationConstants.TransactionType.GR.getValue(),
                        headerId
                ));

        if (!ApplicationConstants.TransactionType.GR.getValue().equalsIgnoreCase(header.getTransaction())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                    header.getCode()
            );
        }
        if (!ApplicationConstants.STATUS_APPROVED.equals(header.getStatus())) {
            return List.of();
        }
        if (invHeaderRepo.existsByCompanyIdAndRefCodeAndRefTypeAndStatusNotIn(
                context.getCompanyId(),
                header.getCode(),
                ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue(),
                Set.of(ApplicationConstants.STATUS_REJECTED, ApplicationConstants.STATUS_CANCELLED)
        )) {
            return List.of();
        }

        List<PutAwaySourceLineProjection> sourceLines = loadPutAwaySourceLines(
                context,
                Set.of(headerId)
        );
        Map<Long, BigDecimal> allocatedByTransaction = loadAllocatedPutAwayQuantity(
                context,
                sourceLines
        );

        return sourceLines.stream()
                .map(line -> toPutAwaySourceLineDTO(line, allocatedByTransaction))
                .filter(dto -> dto.getAvailableQuantity().compareTo(ApplicationConstants.EPSILON) > 0)
                .toList();
    }

    /*@Transactional(readOnly = true)
    public Page<WmsPickingSourceHeaderDTO> searchAvailablePickingSources(
            RequestContext context,
            WmsTaskSearch search,
            Pageable pageable
    ) {
        Set<Integer> excludedStatuses = Set.of(
                ApplicationConstants.STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED
        );
        Page<InvHeader> candidates = invHeaderRepo.searchAvailablePutAwaySources(
                context.getCompanyId(),
                search != null ? search.getSafeKeyword() : "#",
                ApplicationConstants.TransactionType.GI.getValue(),
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                excludedStatuses,
                excludedStatuses,
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                ApplicationConstants.EPSILON,
                pageable
        );
        List<InvHeader> headers = candidates.getContent().stream()
                .filter(InvHeader::isReleasedGoodsIssue)
                .filter(header -> !header.isWmsRequestSource())
                .toList();
        Set<Long> headerIds = headers.stream().map(InvHeader::getId).collect(Collectors.toSet());
        List<PutAwaySourceLineProjection> sourceLines = loadPutAwaySourceLines(context, headerIds);
        Map<Long, BigDecimal> planned = loadAllocatedPickingQuantity(context, sourceLines);
        Map<Long, BigDecimal> picked = loadPickedQuantity(context, sourceLines);
        Map<Long, List<PutAwaySourceLineProjection>> linesByHeader = sourceLines.stream()
                .collect(Collectors.groupingBy(PutAwaySourceLineProjection::getHeaderId));

        List<WmsPickingSourceHeaderDTO> content = headers.stream()
                .map(header -> summarizePickingHeader(
                        header,
                        linesByHeader.getOrDefault(header.getId(), List.of()),
                        planned,
                        picked
                ))
                .filter(dto -> dto.getRemainingToPlan().compareTo(ApplicationConstants.EPSILON) > 0)
                .toList();
        return new PageImpl<>(content, pageable, content.size());
    }*/

    /*@Transactional(readOnly = true)
    public List<WmsPickingSourceLineDTO> getAvailablePickingSourceLines(
            RequestContext context,
            Long headerId
    ) {
        InvHeader header = invHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), headerId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source,
                        ApplicationConstants.WmsRefType.GI.getCode(), headerId));
        if (header.isWmsRequestSource() || !header.isReleasedGoodsIssue()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                    header.getCode(), header.getStatus());
        }
        List<PutAwaySourceLineProjection> sourceLines = loadPutAwaySourceLines(
                context, Set.of(headerId));
        Map<Long, BigDecimal> planned = loadAllocatedPickingQuantity(context, sourceLines);
        Map<Long, BigDecimal> picked = loadPickedQuantity(context, sourceLines);
        return sourceLines.stream()
                .map(line -> WmsPickingSourceLineDTO.from(
                        line,
                        planned.getOrDefault(line.getId(), BigDecimal.ZERO),
                        picked.getOrDefault(line.getId(), BigDecimal.ZERO)
                ))
                .filter(line -> line.getRemainingToPlan().compareTo(ApplicationConstants.EPSILON) > 0)
                .toList();
    }*/

    @Transactional(readOnly = true)
    public TaskCountResponse countTaskSummary(RequestContext context, String taskType) {
        Set<String> taskTypes = StringUtils.isNotEmpty(taskType) ? Set.of(taskType.trim()) : Set.of("#");
        return taskRepo.countTaskSummary(context.getCompanyId(), context.getRequester(), taskTypes);
    }

    @Transactional(readOnly = true)
    public List<WmsTaskDTO> exportTasks(RequestContext context, WmsTaskSearch search) {
        WmsTaskSearch reqSearch = search != null ? search : new WmsTaskSearch();
        Integer statusWork = reqSearch.getSafeStatusWork();

        List<WmsTaskProjection> projections;
        if (statusWork == -1) {
            projections = taskRepo.searchAll(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTaskTypes(), reqSearch.getStates(), reqSearch.getStatuses()
            );
        } else {
            projections = taskRepo.searchWithTask(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTaskTypes(), reqSearch.getStates(), reqSearch.getStatuses(),
                    statusWork
            );
        }

        if (CollectionUtils.isEmpty(projections)) {
            return Collections.emptyList();
        }

        return projections.stream().map(WmsTaskProjection::toDTO).collect(Collectors.toList());
    }

    private Page<WmsTaskDTO> mapTasksToDTOPage(RequestContext context, Page<WmsTask> page) {
        if (page.isEmpty()) {
            return page.map(task -> mapToDTO(task, List.of(), TaskReadReferences.empty()));
        }

        Set<Long> taskIds = page.getContent().stream().map(WmsTask::getId).collect(Collectors.toSet());
        List<WmsTaskLine> allLines = taskLineRepo.findByCompanyIdAndTaskIdIn(context.getCompanyId(), taskIds);
        Map<Long, List<WmsTaskLine>> linesByTaskId = allLines.stream()
                .collect(Collectors.groupingBy(WmsTaskLine::getTaskId));
        TaskReadReferences references = loadTaskReadReferences(context, allLines);

        return page.map(task -> mapToDTO(
                task,
                linesByTaskId.getOrDefault(task.getId(), List.of()),
                references
        ));
    }

    @Transactional(readOnly = true)
    public WmsTaskDTO getTaskDetails(RequestContext context, Long id) {
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));
        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(
                context.getCompanyId(), task.getId());
        return mapToDTO(context, task, details);
    }

    @Transactional(readOnly = true)
    public WmsTaskDTO getTaskHeader(RequestContext context, Long id) {
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));
        return mapToDTO(task, List.of(), TaskReadReferences.empty());
    }

    @Transactional(readOnly = true)
    public List<WmsTaskLineDTO> getTaskLines(RequestContext context, Long id) {
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));
        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(
                context.getCompanyId(), task.getId());
        return mapToDTO(context, task, details).getLines();
    }

    private WmsTaskDTO mapToDTO(RequestContext context, WmsTask task, List<WmsTaskLine> details) {
        WmsTaskDTO dto = mapToDTO(task, details, loadTaskReadReferences(context, details));
        enrichRequestPickingIssueQuantity(context, details, dto);
        return dto;
    }

    private void enrichRequestPickingIssueQuantity(
            RequestContext context,
            List<WmsTaskLine> details,
            WmsTaskDTO dto
    ) {
        Set<Long> requestPickingLineIds = details.stream()
                .filter(line -> ApplicationConstants.WmsRefType.REQ_GI.getCode()
                        .equals(line.getRefType()))
                .map(WmsTaskLine::getId)
                .collect(Collectors.toSet());
        if (requestPickingLineIds.isEmpty() || dto.getLines() == null) {
            return;
        }

        Map<Long, WmsRequestFulfillment> fulfillmentByTaskLine;
        try (Stream<WmsRequestFulfillment> stream = requestFulfillmentRepo
                .streamAllByCompanyIdAndTaskLineIdIn(
                        context.getCompanyId(),
                        requestPickingLineIds
                )) {
            fulfillmentByTaskLine = stream
                    .filter(fulfillment -> ApplicationConstants.WmsTaskType.PICKING.getCode()
                            .equals(fulfillment.getDocumentType()))
                    .filter(fulfillment -> !ApplicationConstants.WmsFulfillmentState.CANCELLED.name()
                            .equals(fulfillment.getState()))
                    .collect(Collectors.toMap(
                            WmsRequestFulfillment::getTaskLineId,
                            Function.identity(),
                            (first, ignored) -> first
                    ));
        }
        dto.getLines().forEach(line -> {
            WmsRequestFulfillment fulfillment = fulfillmentByTaskLine.get(line.getId());
            BigDecimal picked = fulfillment != null
                    ? safe(fulfillment.getPickedQuantity())
                    : BigDecimal.ZERO;
            BigDecimal issued = fulfillment != null
                    ? safe(fulfillment.getIssuedQuantity())
                    : BigDecimal.ZERO;
            line.setIssuedQuantity(issued);
            line.setAvailableToIssue(picked.subtract(issued).max(BigDecimal.ZERO));
        });
    }

    private TaskReadReferences loadTaskReadReferences(RequestContext context, List<WmsTaskLine> details) {
        Set<Long> itemIds = details.stream().map(WmsTaskLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> siteIds = details.stream()
                .flatMap(line -> Stream.of(line.getSiteId(), line.getToSiteId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> warehouseIds = details.stream()
                .flatMap(line -> Stream.of(
                        line.getWarehouseId(),
                        line.getToWarehouseId()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> locationIds = details.stream()
                .flatMap(line -> Stream.of(
                        line.getFromLocationId(),
                        line.getToLocationId(),
                        line.getInventoryLocationId()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> lotIds = details.stream()
                .flatMap(line -> Stream.of(line.getLotId(), line.getToLotId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemDTO> items = itemIds.isEmpty() ? Map.of() : itemClient.getMapByID(context, itemIds);
        Map<Long, SiteDTO> sites = siteIds.isEmpty() ? Map.of() : siteClient.getMapByID(context, siteIds);
        Map<Long, WarehouseDTO> warehouses = warehouseIds.isEmpty()
                ? Map.of()
                : warehouseClient.getMapByID(context, warehouseIds);
        Map<Long, WarehouseLocationDTO> locations = locationIds.isEmpty()
                ? Map.of()
                : warehouseLocationClient.getMapByID(context, locationIds);
        Map<Long, LotMaster> lots;
        try (Stream<LotMaster> stream = lotIds.isEmpty()
                ? Stream.empty()
                : lotMasterRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            lots = stream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity(),
                    (left, right) -> left
            ));
        }

        return new TaskReadReferences(items, sites, warehouses, locations, lots);
    }

    private WmsTaskDTO mapToDTO(WmsTask task, List<WmsTaskLine> details, TaskReadReferences references) {
        List<WmsTaskLineDTO> detailDTOs = details.stream().map(d -> {
            ItemDTO item = getReadReference(references.items(), d.getItemId());
            SiteDTO site = getReadReference(references.sites(), d.getSiteId());
            SiteDTO toSite = getReadReference(references.sites(), d.getToSiteId());
            WarehouseDTO warehouse = getReadReference(references.warehouses(), d.getWarehouseId());
            WarehouseDTO toWarehouse = getReadReference(
                    references.warehouses(),
                    d.getToWarehouseId()
            );
            LotMaster lot = getReadReference(references.lots(), d.getLotId());
            LotMaster toLot = getReadReference(references.lots(), d.getToLotId());
            WarehouseLocationDTO fromLocation = getReadReference(references.locations(), d.getFromLocationId());
            WarehouseLocationDTO toLocation = getReadReference(references.locations(), d.getToLocationId());

            WmsTaskLineDTO dto = d.toDTO(
                    item,
                    site,
                    warehouse,
                    lot,
                    fromLocation,
                    toLocation,
                    toSite,
                    toWarehouse,
                    toLot
            );
            WarehouseLocationDTO inventoryLocation = getReadReference(
                    references.locations(),
                    d.getInventoryLocationId()
            );
            dto.setInventoryLocationCode(
                    inventoryLocation != null ? inventoryLocation.getCode() : null
            );
            dto.setInventoryLocationName(
                    inventoryLocation != null ? inventoryLocation.getName() : null
            );
            return dto;
        }).collect(Collectors.toList());

        return task.toDTO(detailDTOs);
    }

    private record TaskReadReferences(
            Map<Long, ItemDTO> items,
            Map<Long, SiteDTO> sites,
            Map<Long, WarehouseDTO> warehouses,
            Map<Long, WarehouseLocationDTO> locations,
            Map<Long, LotMaster> lots
    ) {
        private static TaskReadReferences empty() {
            return new TaskReadReferences(Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
        }
    }

    private static <T> T getReadReference(Map<Long, T> references, Long id) {
        return id != null ? references.get(id) : null;
    }

    private record TaskLineReferences(Map<String, Item> items, Map<String, LotMaster> lots,
                                      Map<String, Warehouse> warehouses, Map<String, WarehouseLocation> locations) {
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
        InvTransaction source = sources.get(dto.getRefId());
        if (source != null) {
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

    private TaskLineReferences loadTaskLineReferences(RequestContext context, List<WmsTaskLineDTO> lines) {
        Set<String> itemCodes = lines.stream().map(WmsTaskLineDTO::getItemCode).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> lotCodes = lines.stream().map(WmsTaskLineDTO::getLotCode).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> warehouseCodes = lines.stream().map(WmsTaskLineDTO::getWarehouseCode).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<String> locationCodes = lines.stream()
                .flatMap(line -> Stream.of(line.getFromLocationCode(), line.getToLocationCode()))
                .filter(Objects::nonNull).collect(Collectors.toSet());

        Map<String, Item> items;
        try (Stream<Item> stream = itemCodes.isEmpty()
                ? Stream.empty()
                : itemRepo.streamAllByCompanyIdAndCodeIn(context.getCompanyId(), itemCodes)) {
            items = stream.collect(Collectors.toMap(Item::getCode, item -> item));
        }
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

    private void validateTaskLineInputs(RequestContext context,
                                        List<WmsTaskLineDTO> lines,
                                        TaskLineReferences refs,
                                        Map<Long, WmsTaskLine> existingById) {
        Set<Long> dtoIds = lines.stream().map(WmsTaskLineDTO::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        List<WmsTaskLine> existingLines = existingById.values().stream()
                .filter(line -> dtoIds.contains(line.getId())).toList();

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
        if (locationCode != null) {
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

    private List<PutAwaySourceLineProjection> loadPutAwaySourceLines(
            RequestContext context,
            Set<Long> headerIds
    ) {
        if (headerIds.isEmpty()) {
            return List.of();
        }

        try (Stream<PutAwaySourceLineProjection> stream =
                     invTransactionRepo.findPutAwaySourceLinesByHeaderIds(
                             context.getCompanyId(),
                             headerIds
                     )) {
            return stream.toList();
        }
    }

    private Map<Long, BigDecimal> loadAllocatedPutAwayQuantity(
            RequestContext context,
            List<PutAwaySourceLineProjection> sourceLines
    ) {
        Set<Long> transactionIds = sourceLines.stream()
                .map(PutAwaySourceLineProjection::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        return loadAllocatedPutAwayQuantityByIds(context, transactionIds);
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

    private PutAwayHeaderQuantity summarizePutAwayHeader(
            List<PutAwaySourceLineProjection> lines,
            Map<Long, BigDecimal> allocatedByTransaction
    ) {
        BigDecimal received = BigDecimal.ZERO;
        BigDecimal allocated = BigDecimal.ZERO;
        BigDecimal available = BigDecimal.ZERO;
        int availableLineCount = 0;

        for (PutAwaySourceLineProjection line : lines) {
            BigDecimal lineReceived = ObjectUtils.defaultIfNull(
                    line.getQuantity(),
                    BigDecimal.ZERO
            );
            BigDecimal lineAllocated = allocatedByTransaction.getOrDefault(
                    line.getId(),
                    BigDecimal.ZERO
            );
            BigDecimal lineAvailable = lineReceived.subtract(lineAllocated).max(BigDecimal.ZERO);

            received = received.add(lineReceived);
            allocated = allocated.add(lineAllocated);
            available = available.add(lineAvailable);

            if (lineAvailable.compareTo(ApplicationConstants.EPSILON) > 0) {
                availableLineCount++;
            }
        }

        return new PutAwayHeaderQuantity(
                received,
                allocated,
                available,
                availableLineCount
        );
    }

    private WmsPutAwaySourceLineDTO toPutAwaySourceLineDTO(
            PutAwaySourceLineProjection line,
            Map<Long, BigDecimal> allocatedByTransaction
    ) {
        BigDecimal allocated = allocatedByTransaction.getOrDefault(
                line.getId(),
                BigDecimal.ZERO
        );

        return WmsPutAwaySourceLineDTO.from(line, allocated);
    }

    private record PutAwayHeaderQuantity(
            BigDecimal received,
            BigDecimal allocated,
            BigDecimal available,
            int availableLineCount
    ) {

        private static PutAwayHeaderQuantity empty() {
            return new PutAwayHeaderQuantity(
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    0
            );
        }
    }

    private void validateWmsLogisticsEnabled(RequestContext context) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        if (config == null || !config.isEnableWarehouseLogistics()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_config_validate_not_equals_enable_warehouse_logistics);
        }
    }

    /** Kế thừa đúng lô GR cho mọi dòng Put-away trước khi gửi/phê duyệt. */
    private void ensurePutAwayLotsFromSource(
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
                : invTransactionRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(), sourceIds)) {
            sourceById = stream.collect(Collectors.toMap(
                    InvTransaction::getId,
                    Function.identity()
            ));
        }
        if (sourceById.size() != sourceIds.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source
            );
        }

        Set<Long> lotIds = sourceById.values().stream()
                .map(InvTransaction::getLotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, LotMaster> lotById;
        try (Stream<LotMaster> stream = lotIds.isEmpty()
                ? Stream.empty()
                : lotMasterRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(), lotIds)) {
            lotById = stream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity()
            ));
        }
        Set<Long> targetLocationIds = lines.stream()
                .map(WmsTaskLine::getToLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WarehouseLocation> targetLocationById;
        try (Stream<WarehouseLocation> stream = targetLocationIds.isEmpty()
                ? Stream.empty()
                : warehouseLocationRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(), targetLocationIds)) {
            targetLocationById = stream.collect(Collectors.toMap(
                    WarehouseLocation::getId,
                    Function.identity()
            ));
        }

        List<WmsTaskLine> changed = new ArrayList<>();
        for (WmsTaskLine line : lines) {
            InvTransaction source = sourceById.get(line.getRefId());
            if (source == null || source.getLotId() == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id,
                        line.getId()
                );
            }
            if (line.getLotId() == null) {
                line.setLotId(source.getLotId());
                line.setUpdateBy(context.getRequester() != null
                        ? context.getRequester()
                        : "system");
                line.setModifiedDate(context.getRequestTime() != null
                        ? context.getRequestTime()
                        : Instant.now());
                changed.add(line);
            } else if (!Objects.equals(line.getLotId(), source.getLotId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id,
                        line.getId()
                );
            }
            if (line.getToLocationId() != null && line.getLocationLotCode() == null) {
                LotMaster officialLot = lotById.get(source.getLotId());
                WarehouseLocation targetLocation = targetLocationById.get(
                        line.getToLocationId());
                if (officialLot == null || targetLocation == null) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                            "PUT_AWAY_LOCATION_LOT_SOURCE_NOT_FOUND"
                    );
                }
                line.setLocationLotCode(buildLocationLotCode(
                        officialLot,
                        targetLocation
                ));
                line.setUpdateBy(context.getRequester() != null
                        ? context.getRequester()
                        : "system");
                line.setModifiedDate(context.getRequestTime() != null
                        ? context.getRequestTime()
                        : Instant.now());
                if (!changed.contains(line)) {
                    changed.add(line);
                }
            }
        }
        if (!changed.isEmpty()) {
            taskLineRepo.saveAll(changed);
        }
    }

    private String buildLocationLotCode(
            LotMaster officialLot,
            WarehouseLocation location
    ) {
        String lotPart = Optional.ofNullable(officialLot.getCode())
                .orElse(String.valueOf(officialLot.getId()));
        String locationPart = Optional.ofNullable(location.getCode())
                .orElse(String.valueOf(location.getId()));
        String code = ("PL-" + lotPart + "-" + locationPart)
                .replaceAll("[^A-Za-z0-9_-]", "_");
        return code.length() <= 120 ? code : code.substring(0, 120);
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

        throw new BusinessException(
                ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                sourceType
        );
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
                    && ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                    .equalsIgnoreCase(header.getType())
                    && Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                    && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                    .equals(header.getState())
                    && allocation != null
                    && Objects.equals(allocation.getTransactionId(), requestLine.getId())
                    && Objects.equals(allocation.getHeaderId(), header.getId())
                    && Objects.equals(allocation.getItemWarehouseId(), line.getInventoryStockId())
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

    private Map<Long, BigDecimal> loadAllocatedPickingQuantity(
            RequestContext context,
            List<PutAwaySourceLineProjection> sourceLines
    ) {
        Set<Long> transactionIds = sourceLines.stream()
                .map(PutAwaySourceLineProjection::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (transactionIds.isEmpty()) {
            return Map.of();
        }
        try (Stream<ReferenceQuantityProjection> stream =
                     taskLineRepo.sumAllocatedQuantityByReferenceIds(
                             context.getCompanyId(),
                             ApplicationConstants.WmsTaskType.PICKING.getCode(),
                             Set.of(ApplicationConstants.STATUS_REJECTED,
                                     ApplicationConstants.STATUS_CANCELLED),
                             ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                             transactionIds
                     )) {
            return stream.collect(Collectors.toMap(
                    ReferenceQuantityProjection::getRefId,
                    projection -> ObjectUtils.defaultIfNull(
                            projection.getQuantity(), BigDecimal.ZERO)
            ));
        }
    }

    private Map<Long, BigDecimal> loadPickedQuantity(
            RequestContext context,
            List<PutAwaySourceLineProjection> sourceLines
    ) {
        Set<Long> transactionIds = sourceLines.stream()
                .map(PutAwaySourceLineProjection::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (transactionIds.isEmpty()) {
            return Map.of();
        }
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndInvTransactionIdInAndStateIn(
                        context.getCompanyId(),
                        transactionIds,
                        Set.of(
                                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                                ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                        ))) {
            return stream.collect(Collectors.groupingBy(
                    WmsPickingExecution::getInvTransactionId,
                    Collectors.reducing(
                            BigDecimal.ZERO,
                            execution -> ObjectUtils.defaultIfNull(
                                    execution.getQuantity(), BigDecimal.ZERO),
                            BigDecimal::add
                    )
            ));
        }
    }

    private WmsPickingSourceHeaderDTO summarizePickingHeader(
            InvHeader header,
            List<PutAwaySourceLineProjection> lines,
            Map<Long, BigDecimal> plannedByTransaction,
            Map<Long, BigDecimal> pickedByTransaction
    ) {
        BigDecimal issue = BigDecimal.ZERO;
        BigDecimal planned = BigDecimal.ZERO;
        BigDecimal picked = BigDecimal.ZERO;
        int availableLineCount = 0;
        for (PutAwaySourceLineProjection line : lines) {
            BigDecimal lineIssue = ObjectUtils.defaultIfNull(line.getQuantity(), BigDecimal.ZERO);
            BigDecimal linePlanned = plannedByTransaction.getOrDefault(line.getId(), BigDecimal.ZERO);
            BigDecimal linePicked = pickedByTransaction.getOrDefault(line.getId(), BigDecimal.ZERO);
            issue = issue.add(lineIssue);
            planned = planned.add(linePlanned);
            picked = picked.add(linePicked);
            if (lineIssue.subtract(linePlanned).compareTo(ApplicationConstants.EPSILON) > 0) {
                availableLineCount++;
            }
        }
        return WmsPickingSourceHeaderDTO.from(
                header, availableLineCount, issue, planned, picked);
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

    /** Kiểm tra toàn bộ SOURCE LotTransaction của TRN đã được Mobile thực hiện đủ. */
    @Transactional(readOnly = true)
    public boolean isTransferCompletedForTrn(
            RequestContext context,
            String trnCode
    ) {
        InvHeader header = invHeaderRepo.findByCompanyIdAndCode(
                        context.getCompanyId(),
                        trnCode
                )
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_validate_not_found_source,
                        ApplicationConstants.WmsTaskType.TRANSFER.getCode(),
                        trnCode
                ));
        List<LotTransaction> sources;
        try (Stream<LotTransaction> stream =
                     lotTransactionRepo.findByCompanyIdAndInvHeaderId(
                             context.getCompanyId(),
                             header.getId()
                     )) {
            sources = stream
                    .filter(transaction ->
                            ApplicationConstants.TransferType.SOURCE
                                    .getValue()
                                    .equals(transaction.getRefType()))
                    .toList();
        }
        if (sources.isEmpty()) {
            return false;
        }

        Map<Long, BigDecimal> executedBySource;
        try (Stream<WmsTransferExecution> stream =
                     transferExecutionRepo
                             .streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                                     context.getCompanyId(),
                                     header.getId(),
                                     Set.of(ApplicationConstants
                                             .WmsTransferExecutionState
                                             .COMPLETED.name())
                             )) {
            executedBySource = stream.collect(Collectors.groupingBy(
                    WmsTransferExecution::getSourceLotTransactionId,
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

        return sources.stream().allMatch(source ->
                executedBySource.getOrDefault(
                        source.getId(),
                        BigDecimal.ZERO
                ).subtract(ObjectUtils.defaultIfNull(
                        source.getQuantity(),
                        BigDecimal.ZERO
                )).abs().compareTo(ApplicationConstants.EPSILON) <= 0
        );
    }

    /**
     * Gom khóa cần thiết trước khi hủy TRN đã release.
     *
     * <p>Chỉ đọc theo batch; caller thêm các khóa này vào cùng multi-lock của
     * chứng từ để cancel và put-back chạy nguyên tử.</p>
     */
    @Transactional(readOnly = true)
    public List<String> buildTransferCancellationLockKeys(
            RequestContext context,
            String trnCode
    ) {
        List<WmsTaskLine> lines = taskLineRepo
                .findByCompanyIdAndRefHeaderCode(
                        context.getCompanyId(),
                        trnCode
                );
        Set<String> lockKeys = new LinkedHashSet<>();

        lines.stream()
                .map(WmsTaskLine::getTaskId)
                .filter(Objects::nonNull)
                .map(taskId -> RedisLockService.LockKeyBuilder.wmsTask(
                        context.getCompanyId(),
                        taskId
                ))
                .forEach(lockKeys::add);

        for (WmsTaskLine line : lines) {
            addItemLocationLockKey(
                    lockKeys,
                    context.getCompanyId(),
                    line,
                    line.getFromLocationId(),
                    line.getLotId()
            );
            addItemLocationLockKey(
                    lockKeys,
                    context.getCompanyId(),
                    line.getToSiteId(),
                    line.getToWarehouseId(),
                    line.getToLocationId(),
                    line.getItemId(),
                    line.getToLotId()
            );
        }
        return new ArrayList<>(lockKeys);
    }

    /**
     * Hoàn tác movement và đóng task khi TRN RELEASED bị hủy trước posting.
     */
    @Transactional
    public void cancelTransferForTrn(
            RequestContext context,
            Long invHeaderId,
            String trnCode
    ) {
        InvHeader header = invHeaderRepo.findByCompanyIdAndId(
                        context.getCompanyId(),
                        invHeaderId
                )
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_validate_not_found_source,
                        ApplicationConstants.WmsRefType.TRN.getCode(),
                        trnCode
                ));
        if (header.isPostedTransfer()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_validate_invalid_source_status,
                    trnCode,
                    header.getWmsTransferExecutionState()
            );
        }

        List<WmsTransferExecution> executions;
        try (Stream<WmsTransferExecution> stream = transferExecutionRepo
                .streamAllByCompanyIdAndInvHeaderId(
                        context.getCompanyId(),
                        invHeaderId
                )) {
            executions = stream.toList();
        }
        if (executions.stream().anyMatch(WmsTransferExecution::isPosted)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_validate_invalid_source_status,
                    trnCode,
                    ApplicationConstants.WmsTransferExecutionState.POSTED.name()
            );
        }

        List<WmsTransferExecution> completed = executions.stream()
                .filter(WmsTransferExecution::isCompleted)
                .toList();
        if (!completed.isEmpty()) {
            WmsTask movementReference = WmsTask.builder()
                    .id(0L)
                    .companyId(context.getCompanyId())
                    .code(trnCode)
                    .taskType(ApplicationConstants.WmsTaskType.TRANSFER.getCode())
                    .build();
            transferLocationMovementService.putBack(
                    context,
                    movementReference,
                    completed
            );
            completed.forEach(execution -> execution.markCancelled(context));
            transferExecutionRepo.saveAll(completed);
        }

        List<WmsTaskLine> lines = taskLineRepo
                .findByCompanyIdAndRefHeaderCode(
                        context.getCompanyId(),
                        trnCode
                );
        Set<Long> taskIds = lines.stream()
                .map(WmsTaskLine::getTaskId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<WmsTask> tasks = taskIds.isEmpty()
                ? List.of()
                : taskRepo.findAllByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        taskIds
                );
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";

        lines.forEach(line -> {
            line.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
            line.setStatus(ApplicationConstants.STATUS_CANCELLED);
            line.setUpdateBy(requester);
            line.setModifiedDate(now);
        });
        tasks.forEach(task -> {
            task.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
            task.setStatus(ApplicationConstants.STATUS_CANCELLED);
            task.setUpdateBy(requester);
            task.setModifiedDate(now);
        });
        taskLineRepo.saveAll(lines);
        taskRepo.saveAll(tasks);
    }

    /** Đồng bộ ledger sang POSTED trong cùng transaction ghi sổ TRN. */
    @Transactional
    public void markTransferPosted(
            RequestContext context,
            Long invHeaderId
    ) {
        List<WmsTransferExecution> executions;
        try (Stream<WmsTransferExecution> stream = transferExecutionRepo
                .streamAllByCompanyIdAndInvHeaderId(
                        context.getCompanyId(),
                        invHeaderId
                )) {
            executions = stream.toList();
        }
        if (executions.stream().anyMatch(execution ->
                ApplicationConstants.WmsTransferExecutionState.CANCELLED.name()
                        .equals(execution.getState()))) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_validate_invalid_state,
                    ApplicationConstants.WmsTransferExecutionState.CANCELLED.name()
            );
        }

        List<WmsTransferExecution> updates = executions.stream()
                .filter(WmsTransferExecution::isCompleted)
                .toList();
        updates.forEach(execution -> execution.markPosted(context));
        if (!updates.isEmpty()) {
            transferExecutionRepo.saveAll(updates);
        }
    }

    /**
     * Retry an toàn khi task đã đủ nhưng callback posting trước đó bị lỗi.
     */
    public boolean reconcileTransfer(
            RequestContext context,
            String trnCode
    ) {
        validateWmsLogisticsEnabled(context);
        InvHeader header = invHeaderRepo.findByCompanyIdAndCode(
                        context.getCompanyId(),
                        trnCode
                )
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_validate_not_found_source,
                        ApplicationConstants.WmsRefType.TRN.getCode(),
                        trnCode
                ));

        if (header.isPostedTransfer()) {
            markTransferPosted(context, header.getId());
            return true;
        }
        if (!header.isReleasedTransfer()) {
            return false;
        }

        InvHeaderService invHeaderService =
                StaticContextAccessor.getBean(InvHeaderService.class);
        return invHeaderService.postReleasedTransferIfReady(
                context,
                header.getId()
        );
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

    private boolean isOpenTask(WmsTask task) {
        return isActiveTask(task)
                && Set.of(
                ApplicationConstants.WmsTaskState.NEW.getCode(),
                ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode()
        ).contains(task.getState());
    }

    private String buildPickingTaskCode(String giCode, boolean retry) {
        String baseCode = ApplicationConstants.WmsTaskType.PICKING.getPrefix() + giCode;

        if (!retry) {
            return baseCode;
        }

        String suffix = "-R" + SnowflakeId.getInstance().nextId();
        int maxBaseLength = Math.max(0, 50 - suffix.length());
        return baseCode.substring(0, Math.min(baseCode.length(), maxBaseLength)) + suffix;
    }

    private String buildPutAwayTaskCode(String grCode, boolean retry) {
        String baseCode = ApplicationConstants.WmsTaskType.PUT_AWAY.getPrefix() + grCode;
        if (!retry) {
            return baseCode;
        }

        String suffix = "-R" + SnowflakeId.getInstance().nextId();
        int maxBaseLength = Math.max(0, 50 - suffix.length());
        return baseCode.substring(0, Math.min(baseCode.length(), maxBaseLength)) + suffix;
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
