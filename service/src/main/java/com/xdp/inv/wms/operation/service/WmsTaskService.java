package com.xdp.inv.wms.operation.service;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.WmsConfigService;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskDetailDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskDetail;
import com.xdp.inv.wms.operation.repository.WmsTaskDetailRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class WmsTaskService {

    private final WmsTaskRepo taskRepo;
    private final WmsTaskDetailRepo taskDetailRepo;
    
    // Layer 1 components
    private final InvHeaderRepo invHeaderRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final LotMasterRepo lotMasterRepo;
    private final ItemWarehouseRepo itemWarehouseRepo;
    private final InvHeaderService invHeaderService;
    private final WmsConfigService wmsConfigService;

    @Transactional
    public WmsTaskDTO generatePutAwayTask(RequestContext context, String grCode) {
        validateWmsLogisticsEnabled(context);
        
        InvHeader grHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), grCode)
                .orElseThrow(() -> new BusinessException(String.format("Goods Receipt %s not found", grCode)));

        // Check if task already exists
        List<WmsTask> existing = taskRepo.findByCompanyIdAndRefTypeAndRefCode(context.getCompanyId(), "GR", grCode);
        if (!existing.isEmpty()) {
            return mapToDTO(existing.get(0), taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), existing.get(0).getId()));
        }

        List<InvTransaction> grTransactions;
        try (Stream<InvTransaction> stream = invTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), grHeader.getId())) {
            grTransactions = stream.collect(Collectors.toList());
        }
        if (CollectionUtils.isEmpty(grTransactions)) {
            throw new BusinessException(String.format("Goods Receipt %s has no transactions", grCode));
        }

        String taskCode = "TSK-PUT-" + grCode;
        Instant now = Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        String warehouseCode = grTransactions.get(0).getWarehouseCode();

        WmsTask task = WmsTask.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(taskCode)
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.name())
                .refType("GR")
                .refCode(grCode)
                .warehouseCode(warehouseCode)
                .state(ApplicationConstants.WmsTaskState.NEW.name())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();

        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskDetail> details = new ArrayList<>();
        for (InvTransaction tx : grTransactions) {
            WmsTaskDetail detail = WmsTaskDetail.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .taskId(savedTask.getId())
                    .itemCode(tx.getItemCode())
                    .lotCode(tx.getLotCode())
                    .fromLocationCode(tx.getLocationCode() != null ? tx.getLocationCode() : "LOC-RECEIVING")
                    .toLocationCode(null) // operator will scan target storage location
                    .quantity(tx.getQuantity())
                    .executedQuantity(BigDecimal.ZERO)
                    .unit(tx.getUnit())
                    .state(ApplicationConstants.WmsTaskState.NEW.name())
                    .status(ApplicationConstants.STATUS_NEW)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    .version(0L)
                    .build();
            details.add(detail);
        }

        List<WmsTaskDetail> savedDetails = taskDetailRepo.saveAll(details);
        return mapToDTO(savedTask, savedDetails);
    }

    @Transactional
    public WmsTaskDTO generatePickingTask(RequestContext context, String giCode) {
        validateWmsLogisticsEnabled(context);
        
        InvHeader giHeader = invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), giCode)
                .orElseThrow(() -> new BusinessException(String.format("Goods Issue %s not found", giCode)));

        List<WmsTask> existing = taskRepo.findByCompanyIdAndRefTypeAndRefCode(context.getCompanyId(), "GI", giCode);
        if (!existing.isEmpty()) {
            return mapToDTO(existing.get(0), taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), existing.get(0).getId()));
        }

        List<InvTransaction> giTransactions;
        try (Stream<InvTransaction> stream = invTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), giHeader.getId())) {
            giTransactions = stream.collect(Collectors.toList());
        }
        if (CollectionUtils.isEmpty(giTransactions)) {
            throw new BusinessException(String.format("Goods Issue %s has no transactions", giCode));
        }

        String taskCode = "TSK-PICK-" + giCode;
        Instant now = Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        String warehouseCode = giTransactions.get(0).getWarehouseCode();

        WmsTask task = WmsTask.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(taskCode)
                .taskType(ApplicationConstants.WmsTaskType.PICKING.name())
                .refType("GI")
                .refCode(giCode)
                .warehouseCode(warehouseCode)
                .state(ApplicationConstants.WmsTaskState.NEW.name())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();

        WmsTask savedTask = taskRepo.save(task);

        List<WmsTaskDetail> details = new ArrayList<>();
        for (InvTransaction tx : giTransactions) {
            // Suggest picking fromLocationCode by looking at available stock
            String suggestFromLocation = "LOC-STORAGE";
            if (tx.getLotCode() != null) {
                Optional<LotMaster> lotOpt = lotMasterRepo.findByCompanyIdAndCode(context.getCompanyId(), tx.getLotCode());
                if (lotOpt.isPresent() && lotOpt.get().getLocationCode() != null) {
                    suggestFromLocation = lotOpt.get().getLocationCode();
                }
            } else {
                List<ItemWarehouse> stocks = itemWarehouseRepo.findByCompanyIdAndItemCodeAndWarehouseCode(
                        context.getCompanyId(), tx.getItemCode(), warehouseCode
                );
                Optional<ItemWarehouse> bestStock = stocks.stream()
                        .filter(s -> s.getAvailable() != null && s.getAvailable().compareTo(BigDecimal.ZERO) > 0)
                        .findFirst();
                if (bestStock.isPresent()) {
                    suggestFromLocation = bestStock.get().getLocationCode();
                }
            }

            WmsTaskDetail detail = WmsTaskDetail.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .taskId(savedTask.getId())
                    .itemCode(tx.getItemCode())
                    .lotCode(tx.getLotCode())
                    .fromLocationCode(suggestFromLocation)
                    .toLocationCode("LOC-SHIPPING") // pick to shipping zone
                    .quantity(tx.getQuantity())
                    .executedQuantity(BigDecimal.ZERO)
                    .unit(tx.getUnit())
                    .state(ApplicationConstants.WmsTaskState.NEW.name())
                    .status(ApplicationConstants.STATUS_NEW)
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    .version(0L)
                    .build();
            details.add(detail);
        }

        List<WmsTaskDetail> savedDetails = taskDetailRepo.saveAll(details);
        return mapToDTO(savedTask, savedDetails);
    }

    @Transactional
    public WmsTaskDTO assignTask(RequestContext context, Long id, String operatorId) {
        validateWmsLogisticsEnabled(context);
        
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(String.format("WMS Task ID %s not found", id)));

        if (!ApplicationConstants.WmsTaskState.NEW.name().equals(task.getState())) {
            throw new BusinessException(String.format("Cannot assign task in state %s", task.getState()));
        }

        task.setOperatorId(operatorId);
        task.setState(ApplicationConstants.WmsTaskState.IN_PROGRESS.name());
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

        if (!ApplicationConstants.WmsTaskState.IN_PROGRESS.name().equals(task.getState())) {
            throw new BusinessException(String.format("Cannot execute task in state %s", task.getState()));
        }

        List<WmsTaskDetail> details = taskDetailRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId());
        List<WmsTaskDetail> executedDetails = new ArrayList<>();
        Instant now = Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        for (WmsTaskExecutionDTO exec : executions) {
            WmsTaskDetail dtl = details.stream()
                    .filter(d -> d.getId().equals(exec.getTaskDetailId()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(String.format("Task Detail ID %s not found", exec.getTaskDetailId())));

            dtl.setExecutedQuantity(exec.getActualQuantity());
            if (ApplicationConstants.WmsTaskType.PUT_AWAY.name().equals(task.getTaskType())) {
                dtl.setToLocationCode(exec.getActualLocationCode());
            } else if (ApplicationConstants.WmsTaskType.PICKING.name().equals(task.getTaskType())) {
                dtl.setFromLocationCode(exec.getActualLocationCode());
            }

            dtl.setState(ApplicationConstants.WmsTaskState.COMPLETED.name());
            dtl.setUpdateBy(updater);
            dtl.setModifiedDate(now);
            executedDetails.add(taskDetailRepo.save(dtl));
        }

        task.setState(ApplicationConstants.WmsTaskState.COMPLETED.name());
        task.setUpdateBy(updater);
        task.setModifiedDate(now);
        WmsTask savedTask = taskRepo.save(task);

        // 5. Post Internal physical location transfer in Layer 1
        createLocationTransferVoucher(context, savedTask, executedDetails);

        return mapToDTO(savedTask, executedDetails);
    }

    private void createLocationTransferVoucher(RequestContext context, WmsTask task, List<WmsTaskDetail> completedDetails) {
        Instant now = Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        String trnCode = "TRN-" + task.getCode();
        String trnType = ApplicationConstants.TransactionType.TRN.name();

        // 1. Create InvHeader representing the transfer
        InvHeader header = InvHeader.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(trnCode)
                .transaction(trnType)
                .transType(trnType)
                .documentDate(now)
                .transDate(now)
                .status(ApplicationConstants.STATUS_NEW) // Start in NEW state
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();

        invHeaderRepo.save(header);

        List<InvTransaction> transactions = new ArrayList<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        for (WmsTaskDetail dtl : completedDetails) {
            if (dtl.getExecutedQuantity().compareTo(BigDecimal.ZERO) <= 0) continue;

            // Simple item transaction line
            InvTransaction tx = InvTransaction.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .invHeaderId(header.getId())
                    .itemCode(dtl.getItemCode())
                    .quantity(dtl.getExecutedQuantity())
                    .unit(dtl.getUnit() != null ? dtl.getUnit() : "KG")
                    .lotCode(dtl.getLotCode())
                    .createBy(creator)
                    .updateBy(creator)
                    .createDate(now)
                    .modifiedDate(now)
                    .version(0L)
                    .build();

            invTransactionRepo.save(tx);
            transactions.add(tx);

            // Double entries for Transfer LotTransaction (source & target)
            LotTransaction srcLotTx = LotTransaction.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(context.getCompanyId())
                    .invHeaderId(header.getId())
                    .invTransactionId(tx.getId())
                    .itemCode(dtl.getItemCode())
                    .lotCode(dtl.getLotCode())
                    .warehouseCode(task.getWarehouseCode())
                    .locationCode(dtl.getFromLocationCode())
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
                    .itemCode(dtl.getItemCode())
                    .lotCode(dtl.getLotCode())
                    .warehouseCode(task.getWarehouseCode())
                    .locationCode(dtl.getToLocationCode())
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

            lotTransactionRepo.save(srcLotTx);
            lotTransactionRepo.save(tgtLotTx);
            lotTransactions.add(srcLotTx);
            lotTransactions.add(tgtLotTx);
        }

        // 2. Fetch the DTO mapping for this voucher and call processSyncForPos to execute physical calculation handlers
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
        List<WmsTaskDetailDTO> detailDTOs = details.stream().map(d -> WmsTaskDetailDTO.builder()
                .id(d.getId())
                .taskId(d.getTaskId())
                .itemCode(d.getItemCode())
                .lotCode(d.getLotCode())
                .fromLocationCode(d.getFromLocationCode())
                .toLocationCode(d.getToLocationCode())
                .quantity(d.getQuantity())
                .executedQuantity(d.getExecutedQuantity())
                .unit(d.getUnit())
                .state(d.getState())
                .build()).collect(Collectors.toList());

        return WmsTaskDTO.builder()
                .id(task.getId())
                .companyId(task.getCompanyId())
                .code(task.getCode())
                .taskType(task.getTaskType())
                .refType(task.getRefType())
                .refCode(task.getRefCode())
                .warehouseCode(task.getWarehouseCode())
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
}
