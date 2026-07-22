package com.xdp.inv.wms.operation.service;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.WmsConfigService;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskDetailDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskRequest;
import com.xdp.inv.wms.operation.factory.WmsTaskFactory;
import com.xdp.inv.wms.operation.handler.process_save.WmsTaskProcessSaveHandler;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskDetail;
import com.xdp.inv.wms.operation.repository.WmsTaskDetailRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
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
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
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
    private final WmsTaskDetailRepo taskDetailRepo;
    private final WmsTaskFactory taskFactory;

    // Layer 1 components & Master Data Repositories
    private final InvHeaderRepo invHeaderRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final LotMasterRepo lotMasterRepo;
    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final SiteRepo siteRepo;
    private final ItemWarehouseRepo itemWarehouseRepo;
    private final InvHeaderService invHeaderService;
    private final WmsConfigService wmsConfigService;
    private final WmsTaskTransitionService wmsTaskTransitionService;
    private final List<WmsTaskProcessSaveHandler> taskSaveHandlers;

    @Transactional
    public Map<Long, List<InfoMessageDTO>> createTask(RequestContext context, WmsTaskRequest request) {
        validateWmsLogisticsEnabled(context);

        if (request == null || request.getHeader() == null) {
            throw new BusinessException("Task header is required");
        }
        WmsTaskDTO headerDTO = request.getHeader();
        List<WmsTaskDetailDTO> detailDTOs = request.getDetails();

        if (CollectionUtils.isEmpty(detailDTOs)) {
            throw new BusinessException("Task detail lines are required");
        }

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        Warehouse wh = headerDTO.getWarehouseId() != null ? warehouseRepo.findById(headerDTO.getWarehouseId()).orElse(null)
                : (headerDTO.getWarehouseCode() != null ? warehouseRepo.findByCompanyIdAndCode(context.getCompanyId(), headerDTO.getWarehouseCode()).orElse(null) : null);
        Long whId = wh != null ? wh.getId() : headerDTO.getWarehouseId();
        Long siteId = wh != null ? wh.getSiteId() : null;

        WmsTask task = WmsTask.of(context, headerDTO, siteId, whId);
        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskDetail> details = new ArrayList<>();
        for (WmsTaskDetailDTO dto : detailDTOs) {
            Item item = dto.getItemCode() != null ? itemRepo.findByCompanyIdAndCode(context.getCompanyId(), dto.getItemCode()).orElse(null) : null;
            LotMaster lot = dto.getLotCode() != null ? lotMasterRepo.findByCompanyIdAndCode(context.getCompanyId(), dto.getLotCode()).orElse(null) : null;
            WarehouseLocation fromLoc = dto.getFromLocationCode() != null ? warehouseLocationRepo.findByCompanyIdAndCode(context.getCompanyId(), dto.getFromLocationCode()).orElse(null) : null;
            WarehouseLocation toLoc = dto.getToLocationCode() != null ? warehouseLocationRepo.findByCompanyIdAndCode(context.getCompanyId(), dto.getToLocationCode()).orElse(null) : null;

            details.add(WmsTaskDetail.of(context, savedTask.getId(), dto, item, lot, fromLoc, toLoc, savedTask.getRefType(), savedTask.getRefCode()));
        }

        taskDetailRepo.saveAll(details);
        return infoMessages;
    }

    @Transactional
    public Map<Long, List<InfoMessageDTO>> updateTask(RequestContext context, Long id, WmsTaskRequest request) {
        validateWmsLogisticsEnabled(context);

        if (request == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
        }
        WmsTaskDTO headerDTO = request.getHeader();
        List<WmsTaskDetailDTO> detailDTOs = request.getDetails();
        Set<Long> deleteIds = request.getDeleteIds();

        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("WMS Task ID %s not found", id)));

        if (!ApplicationConstants.STATUS_NEW.equals(task.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(task.getStatus())) {
            throw new BusinessException(String.format("Cannot edit WMS Task in status %s", task.getStatus()));
        }

        Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

        Instant now = Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        if (headerDTO != null) {
            if (headerDTO.getOperatorId() != null) task.setOperatorId(headerDTO.getOperatorId());
            if (headerDTO.getRefCode() != null) task.setRefCode(headerDTO.getRefCode());
        }
        task.setUpdateBy(updater);
        task.setModifiedDate(now);
        WmsTask savedTask = taskRepo.save(task);

        if (!CollectionUtils.isEmpty(deleteIds)) {
            List<WmsTaskDetail> existingDetails = taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), savedTask.getId());
            List<WmsTaskDetail> toDelete = existingDetails.stream()
                    .filter(d -> deleteIds.contains(d.getId()))
                    .collect(Collectors.toList());
            if (!toDelete.isEmpty()) {
                taskDetailRepo.deleteAll(toDelete);
            }
        }

        if (!CollectionUtils.isEmpty(detailDTOs)) {
            List<WmsTaskDetail> existingDetails = taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), savedTask.getId());
            Map<Long, WmsTaskDetail> existingMap = existingDetails.stream().collect(Collectors.toMap(WmsTaskDetail::getId, f -> f, (a, b) -> a));

            List<WmsTaskDetail> toSave = new ArrayList<>();
            for (WmsTaskDetailDTO dto : detailDTOs) {
                WmsTaskDetail dtl = dto.getId() != null ? existingMap.get(dto.getId()) : null;
                Item item = dto.getItemCode() != null ? itemRepo.findByCompanyIdAndCode(context.getCompanyId(), dto.getItemCode()).orElse(null) : null;
                LotMaster lot = dto.getLotCode() != null ? lotMasterRepo.findByCompanyIdAndCode(context.getCompanyId(), dto.getLotCode()).orElse(null) : null;
                WarehouseLocation fromLoc = dto.getFromLocationCode() != null ? warehouseLocationRepo.findByCompanyIdAndCode(context.getCompanyId(), dto.getFromLocationCode()).orElse(null) : null;
                WarehouseLocation toLoc = dto.getToLocationCode() != null ? warehouseLocationRepo.findByCompanyIdAndCode(context.getCompanyId(), dto.getToLocationCode()).orElse(null) : null;

                if (dtl == null) {
                    dtl = WmsTaskDetail.of(context, savedTask.getId(), dto, item, lot, fromLoc, toLoc, savedTask.getRefType(), savedTask.getRefCode());
                } else {
                    if (item != null) dtl.setItemId(item.getId());
                    if (lot != null) dtl.setLotId(lot.getId());
                    if (fromLoc != null) dtl.setFromLocationId(fromLoc.getId());
                    if (toLoc != null) dtl.setToLocationId(toLoc.getId());
                    if (dto.getQuantity() != null) dtl.setQuantity(dto.getQuantity());
                    if (dto.getUnit() != null) dtl.setUnit(dto.getUnit());
                    if (dto.getRefType() != null) dtl.setRefType(dto.getRefType());
                    if (dto.getRefCode() != null) dtl.setRefCode(dto.getRefCode());
                    if (dto.getRefHeaderCode() != null) dtl.setRefHeaderCode(dto.getRefHeaderCode());
                    if (dto.getRefLineId() != null) dtl.setRefLineId(dto.getRefLineId());
                    dtl.setUpdateBy(updater);
                    dtl.setModifiedDate(now);
                }
                toSave.add(dtl);
            }
            taskDetailRepo.saveAll(toSave);
        }

        return infoMessages;
    }

    @Transactional
    public void deleteTask(RequestContext context, Long id) {
        validateWmsLogisticsEnabled(context);

        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("WMS Task ID %s not found", id)));

        if (!ApplicationConstants.STATUS_NEW.equals(task.getStatus())) {
            throw new BusinessException(String.format("Cannot delete WMS Task in status %s", task.getStatus()));
        }

        List<WmsTaskDetail> details = taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        if (!details.isEmpty()) {
            taskDetailRepo.deleteAll(details);
        }
        taskRepo.delete(task);
    }

    @Transactional
    public WmsTaskDTO startRequest(RequestContext context, Long id) {
        WmsTask task = wmsTaskTransitionService.startTask(context, id);
        List<WmsTaskDetail> details = taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        return mapToDTO(task, details);
    }

    @Transactional
    public WmsTaskDTO cancelRequest(RequestContext context, Integer status, com.xdp.scm_inv.sdk.dto.request.WorkflowRequest request) {
        Long rootId = Optional.ofNullable(request.getRootId()).orElse(0L);
        WmsTask task = wmsTaskTransitionService.reject(context, rootId);
        task.setStatus(Optional.ofNullable(status).orElse(ApplicationConstants.STATUS_CANCELLED));
        task.setState(ApplicationConstants.WmsTaskState.CANCELLED.getCode());
        WmsTask saved = taskRepo.save(task);
        List<WmsTaskDetail> details = taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), saved.getId());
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

        List<WmsTask> existing = taskRepo.findByCompanyIdAndRefTypeAndRefCode(context.getCompanyId(), ApplicationConstants.WmsRefType.GR.getCode(), grCode);
        if (!existing.isEmpty()) {
            return mapToDTO(existing.get(0), taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), existing.get(0).getId()));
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

        WmsTask task = taskFactory.createHeader(
                context, taskCode, ApplicationConstants.WmsTaskType.PUT_AWAY,
                ApplicationConstants.WmsRefType.GR, grCode, siteId, warehouseId
        );
        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskDetail> details = taskFactory.createDetails(
                context, savedTask.getId(), ApplicationConstants.WmsTaskType.PUT_AWAY, grTransactions
        );

        List<WmsTaskDetail> savedDetails = taskDetailRepo.saveAll(details);
        return mapToDTO(savedTask, savedDetails);
    }

    @Transactional
    public WmsTaskDTO generatePickingTask(RequestContext context, String giCode) {
        validateWmsLogisticsEnabled(context);

        InvHeader giHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), giCode)
                .orElseThrow(() -> new BusinessException(String.format("Goods Issue %s not found", giCode)));

        List<WmsTask> existing = taskRepo.findByCompanyIdAndRefTypeAndRefCode(context.getCompanyId(), ApplicationConstants.WmsRefType.GI.getCode(), giCode);
        if (!existing.isEmpty()) {
            return mapToDTO(existing.get(0), taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), existing.get(0).getId()));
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

        WmsTask task = taskFactory.createHeader(
                context, taskCode, ApplicationConstants.WmsTaskType.PICKING,
                ApplicationConstants.WmsRefType.GI, giCode, siteId, warehouseId
        );
        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskDetail> details = taskFactory.createDetails(
                context, savedTask.getId(), ApplicationConstants.WmsTaskType.PICKING, giTransactions
        );

        List<WmsTaskDetail> savedDetails = taskDetailRepo.saveAll(details);
        return mapToDTO(savedTask, savedDetails);
    }

    @Transactional
    public WmsTaskDTO generateTransferTask(RequestContext context, String trnCode) {
        validateWmsLogisticsEnabled(context);

        InvHeader trnHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), trnCode)
                .orElseThrow(() -> new BusinessException(String.format("Transfer %s not found", trnCode)));

        List<WmsTask> existing = taskRepo.findByCompanyIdAndRefTypeAndRefCode(context.getCompanyId(), ApplicationConstants.WmsRefType.TRN.getCode(), trnCode);
        if (!existing.isEmpty()) {
            return mapToDTO(existing.get(0), taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), existing.get(0).getId()));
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

        WmsTask task = taskFactory.createHeader(
                context, taskCode, ApplicationConstants.WmsTaskType.TRANSFER,
                ApplicationConstants.WmsRefType.TRN, trnCode, siteId, warehouseId
        );
        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskDetail> details = taskFactory.createDetails(
                context, savedTask.getId(), ApplicationConstants.WmsTaskType.TRANSFER, transactions
        );

        List<WmsTaskDetail> savedDetails = taskDetailRepo.saveAll(details);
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

        List<WmsTaskDetail> details = taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), saved.getId());
        return mapToDTO(saved, details);
    }

    @Transactional
    public WmsTaskDTO executeTask(RequestContext context, Long id, List<WmsTaskExecutionDTO> executions) {
        validateWmsLogisticsEnabled(context);

        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("WMS Task ID %s not found", id)));

        if (!ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode().equals(task.getState())) {
            throw new BusinessException(String.format("Cannot execute task in state %s", task.getState()));
        }

        List<WmsTaskDetail> details = taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        Map<Long, WmsTaskDetail> detailMap = CollectionUtils.isEmpty(details) ? Map.of() :
                details.stream().collect(Collectors.toMap(WmsTaskDetail::getId, Function.identity(), (a, b) -> a));

        // Resolve Handler
        com.xdp.inv.wms.operation.handler.process_save.WmsTaskProcessSaveHandler handler = taskSaveHandlers.stream()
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

        List<WmsTaskDetail> executedDetails = new ArrayList<>();
        Instant now = Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        for (WmsTaskExecutionDTO exec : executions) {
            WmsTaskDetail dtl = detailMap.get(exec.getTaskDetailId());
            if (dtl == null) {
                throw new BusinessException(String.format("Task Detail ID %s not found", exec.getTaskDetailId()));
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
            if (ApplicationConstants.WmsTaskType.PUT_AWAY.getCode().equals(task.getTaskType())) {
                dtl.setToLocationId(actualLocationId);
            } else if (ApplicationConstants.WmsTaskType.PICKING.getCode().equals(task.getTaskType())) {
                dtl.setFromLocationId(actualLocationId);
            } else if (ApplicationConstants.WmsTaskType.TRANSFER.getCode().equals(task.getTaskType())) {
                dtl.setToLocationId(actualLocationId);
            }

            dtl.setState(ApplicationConstants.WmsTaskState.COMPLETED.getCode());
            dtl.setUpdateBy(updater);
            dtl.setModifiedDate(now);
            executedDetails.add(dtl);
        }

        taskDetailRepo.saveAll(executedDetails);

        task.setState(ApplicationConstants.WmsTaskState.COMPLETED.getCode());
        task.setUpdateBy(updater);
        task.setModifiedDate(now);
        WmsTask savedTask = taskRepo.save(task);

        // Execute Post Process
        if (handler != null) {
            handler.postProcess(context, savedTask, executedDetails);
        } else {
            createLocationTransferVoucher(context, savedTask, executedDetails);
        }

        return mapToDTO(savedTask, executedDetails);
    }

    private void createLocationTransferVoucher(RequestContext context, WmsTask task, List<WmsTaskDetail> completedDetails) {
        if (CollectionUtils.isEmpty(completedDetails)) return;

        Instant now = Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        String trnCode = "TRN-" + task.getCode();
        String trnType = ApplicationConstants.TransactionType.TRN.name();

        InvHeader header = InvHeader.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(trnCode)
                .transaction(trnType)
                .transType(trnType)
                .documentDate(now)
                .transDate(now)
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();

        invHeaderRepo.save(header);

        Warehouse wh = task.getWarehouseId() != null ? warehouseRepo.findById(task.getWarehouseId()).orElse(null) : null;
        Long siteId = wh != null ? wh.getSiteId() : 0L;
        Long whId = wh != null ? wh.getId() : 0L;

        Set<Long> itemIds = completedDetails.stream().map(WmsTaskDetail::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> locIds = completedDetails.stream().flatMap(d -> Stream.of(d.getFromLocationId(), d.getToLocationId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> lotIds = completedDetails.stream().map(WmsTaskDetail::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, Item> itemMap = itemIds.isEmpty() ? Map.of() : itemRepo.findAllById(itemIds).stream().collect(Collectors.toMap(Item::getId, Function.identity(), (a, b) -> a));
        Map<Long, WarehouseLocation> locMap = locIds.isEmpty() ? Map.of() : warehouseLocationRepo.findAllById(locIds).stream().collect(Collectors.toMap(WarehouseLocation::getId, Function.identity(), (a, b) -> a));
        Map<Long, LotMaster> lotMap = lotIds.isEmpty() ? Map.of() : lotMasterRepo.findAllById(lotIds).stream().collect(Collectors.toMap(LotMaster::getId, Function.identity(), (a, b) -> a));

        List<InvTransaction> transactions = new ArrayList<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        for (WmsTaskDetail dtl : completedDetails) {
            if (dtl.getExecutedQuantity().compareTo(BigDecimal.ZERO) <= 0) continue;

            Item item = dtl.getItemId() != null ? itemMap.get(dtl.getItemId()) : null;
            WarehouseLocation srcLoc = dtl.getFromLocationId() != null ? locMap.get(dtl.getFromLocationId()) : null;
            WarehouseLocation tgtLoc = dtl.getToLocationId() != null ? locMap.get(dtl.getToLocationId()) : null;
            LotMaster lot = dtl.getLotId() != null ? lotMap.get(dtl.getLotId()) : null;

            Long itemId = item != null ? item.getId() : 0L;
            Long lotId = lot != null ? lot.getId() : null;

            InvTransaction tx = InvTransaction.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .invHeaderId(header.getId())
                    .itemId(itemId)
                    .siteId(siteId)
                    .warehouseId(whId)
                    .locationId(srcLoc != null ? srcLoc.getId() : null)
                    .quantity(dtl.getExecutedQuantity())
                    .unit(dtl.getUnit() != null ? dtl.getUnit() : "KG")
                    .lotId(lotId)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    .version(0L)
                    .build();

            transactions.add(tx);

            LotTransaction srcLotTx = LotTransaction.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .invHeaderId(header.getId())
                    .invTransactionId(tx.getId())
                    .itemId(itemId)
                    .siteId(siteId)
                    .warehouseId(whId)
                    .locationId(srcLoc != null ? srcLoc.getId() : null)
                    .lotId(lotId)
                    .refType(ApplicationConstants.RefTypeLot.SOURCE.key())
                    .quantity(dtl.getExecutedQuantity())
                    .unit(dtl.getUnit() != null ? dtl.getUnit() : "KG")
                    .action(ApplicationConstants.LotAction.TRANSFER.name())
                    .status(ApplicationConstants.STATUS_NEW)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    .version(0L)
                    .build();

            LotTransaction tgtLotTx = LotTransaction.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .invHeaderId(header.getId())
                    .invTransactionId(tx.getId())
                    .itemId(itemId)
                    .siteId(siteId)
                    .warehouseId(whId)
                    .locationId(tgtLoc != null ? tgtLoc.getId() : null)
                    .lotId(lotId)
                    .refType(ApplicationConstants.RefTypeLot.TARGET.key())
                    .quantity(dtl.getExecutedQuantity())
                    .unit(dtl.getUnit() != null ? dtl.getUnit() : "KG")
                    .action(ApplicationConstants.LotAction.TRANSFER.name())
                    .status(ApplicationConstants.STATUS_NEW)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    .version(0L)
                    .build();

            lotTransactions.add(srcLotTx);
            lotTransactions.add(tgtLotTx);
        }

        if (!transactions.isEmpty()) {
            invTransactionRepo.saveAll(transactions);
            lotTransactionRepo.saveAll(lotTransactions);
        }

        InvHeaderDTO headerDTO = invHeaderService.getById(context, header.getId());
        invHeaderService.processSyncForPos(context, headerDTO, ApplicationConstants.STATUS_NEW);
    }

    public Page<WmsTaskDTO> searchTasks(RequestContext context, String taskType, String state, String keyword, Pageable pageable) {
        Page<WmsTask> page = taskRepo.searchTasks(context.getCompanyId(), taskType, state, keyword, pageable);
        List<WmsTaskDTO> dtos = page.getContent().stream()
                .map(t -> mapToDTO(t, taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), t.getId())))
                .collect(Collectors.toList());
        return new PageImpl<>(dtos, pageable, page.getTotalElements());
    }

    public WmsTaskDTO getTaskDetails(RequestContext context, Long id) {
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("WMS Task ID %s not found", id)));
        List<WmsTaskDetail> details = taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        return mapToDTO(task, details);
    }

    private WmsTaskDTO mapToDTO(WmsTask task, List<WmsTaskDetail> details) {
        Warehouse wh = task.getWarehouseId() != null ? warehouseRepo.findById(task.getWarehouseId()).orElse(null) : null;
        String warehouseCode = wh != null ? wh.getCode() : null;

        Set<Long> itemIds = details.stream().map(WmsTaskDetail::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> locationIds = details.stream().flatMap(d -> Stream.of(d.getFromLocationId(), d.getToLocationId())).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> lotIds = details.stream().map(WmsTaskDetail::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, Item> itemMap = itemIds.isEmpty() ? Map.of() : itemRepo.findAllById(itemIds).stream().collect(Collectors.toMap(Item::getId, Function.identity()));
        Map<Long, WarehouseLocation> locationMap = locationIds.isEmpty() ? Map.of() : warehouseLocationRepo.findAllById(locationIds).stream().collect(Collectors.toMap(WarehouseLocation::getId, Function.identity()));
        Map<Long, LotMaster> lotMap = lotIds.isEmpty() ? Map.of() : lotMasterRepo.findAllById(lotIds).stream().collect(Collectors.toMap(LotMaster::getId, Function.identity()));

        List<WmsTaskDetailDTO> detailDTOs = details.stream().map(d -> {
            Item item = d.getItemId() != null ? itemMap.get(d.getItemId()) : null;
            LotMaster lot = d.getLotId() != null ? lotMap.get(d.getLotId()) : null;
            WarehouseLocation fromLoc = d.getFromLocationId() != null ? locationMap.get(d.getFromLocationId()) : null;
            WarehouseLocation toLoc = d.getToLocationId() != null ? locationMap.get(d.getToLocationId()) : null;

            return WmsTaskDetailDTO.builder()
                    .id(d.getId())
                    .taskId(d.getTaskId())
                    .itemCode(item != null ? item.getCode() : null)
                    .itemName(item != null ? item.getName() : null)
                    .lotCode(lot != null ? lot.getCode() : null)
                    .fromLocationCode(fromLoc != null ? fromLoc.getCode() : null)
                    .toLocationCode(toLoc != null ? toLoc.getCode() : null)
                    .quantity(d.getQuantity())
                    .executedQuantity(d.getExecutedQuantity())
                    .unit(d.getUnit())
                    .refType(d.getRefType() != null ? d.getRefType() : task.getRefType())
                    .refCode(d.getRefCode() != null ? d.getRefCode() : task.getRefCode())
                    .refHeaderCode(d.getRefHeaderCode() != null ? d.getRefHeaderCode() : d.getRefCode())
                    .refLineId(d.getRefLineId())
                    .state(d.getState())
                    .build();
        }).collect(Collectors.toList());

        return WmsTaskDTO.builder()
                .id(task.getId())
                .companyId(task.getCompanyId())
                .code(task.getCode())
                .taskType(task.getTaskType())
                .refType(task.getRefType())
                .refCode(task.getRefCode())
                .warehouseId(task.getWarehouseId())
                .warehouseCode(warehouseCode)
                .operatorId(task.getOperatorId())
                .state(task.getState())
                .createBy(task.getCreateBy())
                .createDate(task.getCreateDate())
                .updateBy(task.getUpdateBy())
                .modifiedDate(task.getModifiedDate())
                .details(detailDTOs)
                .build();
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
