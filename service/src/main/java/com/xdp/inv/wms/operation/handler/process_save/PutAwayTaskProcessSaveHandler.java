package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.handler.sync_calculation.common.ItemLocationCalculationProcessor;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Strategy/Handler implementation for processing WMS PUT_AWAY tasks.
 */
@Component
@Slf4j
public class PutAwayTaskProcessSaveHandler extends AbstractWmsTaskProcessSaveHandler {

    @Autowired
    private InvHeaderRepo invHeaderRepo;

    @Autowired
    private InvTransactionRepo invTransactionRepo;

    @Autowired
    private LotTransactionRepo lotTransactionRepo;

    @Autowired
    private ItemRepo itemRepo;

    @Autowired
    private LotMasterRepo lotMasterRepo;

    @Autowired
    private InvHeaderService invHeaderService;

    @Autowired
    private WmsTaskLineRepo taskLineRepo;

    @Autowired
    private WmsTaskRepo taskRepo;

    @Override
    public boolean supports(WmsTask task) {
        return task != null && ApplicationConstants.WmsTaskType.PUT_AWAY.getCode().equals(task.getTaskType());
    }

    @Override
    protected void validateLineCustom(RequestContext context, WmsTask task, WmsTaskLine detail,
                                      WmsTaskExecutionDTO execution, Map<String, WarehouseLocation> locMap) {
        log.info("Validating Put Away custom rules for task detail line: {}", detail.getId());

        if (detail.getFromLocationId() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id,
                    detail.getId());
        }
        WarehouseLocation actualTarget = execution.getActualLocationCode() != null
                ? locMap.get(execution.getActualLocationCode()) : null;
        if (detail.getToLocationId() == null && actualTarget == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_to_location_id,
                    detail.getId());
        }
        Long targetLocationId = actualTarget != null
                ? actualTarget.getId() : detail.getToLocationId();
        if (detail.getToLocationId() != null && actualTarget != null
                && !Objects.equals(detail.getToLocationId(), actualTarget.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_location_id,
                    detail.getId());
        }
        if (Objects.equals(detail.getFromLocationId(), targetLocationId)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_location_id,
                    detail.getId());
        }
    }

    @Autowired
    private ItemLocationCalculationProcessor itemLocationCalculationProcessor;

    @Override
    public void preProcess(RequestContext context, WmsTask task, List<WmsTaskLine> lines,
                           List<WmsTaskExecutionDTO> executions) {
        Map<Long, WmsTaskLine> lineById = lines.stream()
                .collect(java.util.stream.Collectors.toMap(WmsTaskLine::getId, line -> line));
        Map<Long, BigDecimal> incomingByRefId = new HashMap<>();
        Set<Long> participatingLineIds = new HashSet<>();
        for (WmsTaskExecutionDTO execution : executions) {
            WmsTaskLine line = lineById.get(execution.getTaskLineId());
            if (line == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_id,
                        execution.getTaskLineId());
            }
            if (line.getRefId() == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_ref_id,
                        line.getId());
            }
            participatingLineIds.add(line.getId());
            incomingByRefId.merge(line.getRefId(), execution.getActualQuantity(), BigDecimal::add);
        }

        List<InvTransaction> sourceLines;
        try (Stream<InvTransaction> stream = invTransactionRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(), incomingByRefId.keySet())) {
            sourceLines = stream.toList();
        }
        Map<Long, InvTransaction> sourceById = sourceLines.stream()
                .collect(java.util.stream.Collectors.toMap(InvTransaction::getId, source -> source));
        if (sourceById.size() != incomingByRefId.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source);
        }
        Set<Long> sourceHeaderIds = sourceLines.stream()
                .map(InvTransaction::getInvHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, InvHeader> sourceHeaderById;
        try (java.util.stream.Stream<InvHeader> stream = invHeaderRepo.findByCompanyIdAndIdIn(
                context.getCompanyId(), sourceHeaderIds)) {
            sourceHeaderById = stream.collect(Collectors.toMap(InvHeader::getId, header -> header));
        }
        if (sourceHeaderById.size() != sourceHeaderIds.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source);
        }
        // Khi thực hiện một phần, chỉ kiểm tra các dòng có mặt trong request lần này.
        for (WmsTaskLine taskLine : lines) {
            if (!participatingLineIds.contains(taskLine.getId())) {
                continue;
            }
            InvTransaction source = sourceById.get(taskLine.getRefId());
            if (source == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source,
                        taskLine.getId());
            }
            InvHeader sourceHeader = sourceHeaderById.get(source.getInvHeaderId());
            validateSourceLine(sourceHeader, source, taskLine);
        }

        List<WmsTaskLine> referencedLines = taskLineRepo.findByCompanyIdAndRefIdIn(
                context.getCompanyId(), incomingByRefId.keySet());
        Set<Long> relatedTaskIds = referencedLines.stream().map(WmsTaskLine::getTaskId)
                .filter(id -> !Objects.equals(id, task.getId())).collect(Collectors.toSet());
        Map<Long, WmsTask> relatedTasks;
        try (Stream<WmsTask> stream = relatedTaskIds.isEmpty()
                ? Stream.empty()
                : taskRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), relatedTaskIds)) {
            relatedTasks = stream.collect(Collectors.toMap(WmsTask::getId, related -> related));
        }
        Map<Long, BigDecimal> reservedByRefId = new HashMap<>();
        for (WmsTaskLine referenced : referencedLines) {
            if (Objects.equals(referenced.getTaskId(), task.getId())) continue;
            WmsTask related = relatedTasks.get(referenced.getTaskId());
            if (related == null
                    || ApplicationConstants.STATUS_REJECTED.equals(related.getStatus())
                    || ApplicationConstants.STATUS_CANCELLED.equals(related.getStatus())) continue;
            // An active task reserves its full planned quantity. Using only the
            // partially executed quantity would allow another task to overbook
            // the unexecuted remainder of the same GR line.
            BigDecimal quantity = referenced.getQuantity();
            reservedByRefId.merge(referenced.getRefId(), quantity, BigDecimal::add);
        }

        for (Map.Entry<Long, BigDecimal> entry : incomingByRefId.entrySet()) {
            BigDecimal sourceQuantity = sourceById.get(entry.getKey()).getQuantity();
            BigDecimal reserved = reservedByRefId.getOrDefault(entry.getKey(), BigDecimal.ZERO);
            BigDecimal total = reserved.add(entry.getValue());
            if (sourceQuantity == null || total.compareTo(sourceQuantity) > 0) {
                WmsTaskLine offendingLine = lines.stream()
                        .filter(line -> Objects.equals(line.getRefId(), entry.getKey()))
                        .findFirst()
                        .orElse(null);
                BigDecimal remaining = sourceQuantity == null
                        ? BigDecimal.ZERO
                        : sourceQuantity.subtract(reserved).max(BigDecimal.ZERO);
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_remaining_quantity,
                        offendingLine != null ? offendingLine.getId() : null,
                        entry.getKey(),
                        offendingLine != null ? offendingLine.getRefHeaderCode() : null,
                        sourceQuantity,
                        reserved,
                        entry.getValue(),
                        remaining);
            }
        }
    }

    private void validateSourceLine(InvHeader sourceHeader,
                                    InvTransaction source,
                                    WmsTaskLine taskLine) {
        if (taskLine == null || !ApplicationConstants.WmsRefType.GR.getCode()
                .equalsIgnoreCase(taskLine.getRefType())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_ref_type,
                    taskLine != null ? taskLine.getId() : null);
        }
        if (sourceHeader == null || !ApplicationConstants.TransactionType.GR.getValue()
                .equalsIgnoreCase(sourceHeader.getTransaction())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                    taskLine != null ? taskLine.getRefHeaderCode() : null);
        }
        if (!ApplicationConstants.STATUS_APPROVED.equals(sourceHeader.getStatus())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                    sourceHeader.getCode(), sourceHeader.getStatus());
        }
        if (taskLine == null || taskLine.getRefHeaderCode() == null
                || !sourceHeader.getCode().equalsIgnoreCase(taskLine.getRefHeaderCode())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_ref_header_code,
                    taskLine != null ? taskLine.getId() : null);
        }
        requireSourceEquals(taskLine.getItemId(), source.getItemId(),
                ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_item_id, taskLine.getId());
        requireSourceEquals(taskLine.getSiteId(), source.getSiteId(),
                ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_site_id, taskLine.getId());
        requireSourceEquals(taskLine.getWarehouseId(), source.getWarehouseId(),
                ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_warehouse_id, taskLine.getId());
        requireSourceEquals(taskLine.getLotId(), source.getLotId(),
                ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id, taskLine.getId());
        requireSourceEquals(taskLine.getFromLocationId(), source.getLocationId(),
                ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_from_location_id, taskLine.getId());
    }

    private void requireSourceEquals(Object taskValue, Object sourceValue,
                                     ApplicationConstants.ValidationCode code,
                                     Long taskLineId) {
        if (!Objects.equals(taskValue, sourceValue)) {
            throw new BusinessException(code, taskLineId);
        }
    }

    @Override
    public void postProcess(RequestContext context, WmsTask task, List<WmsTaskLine> completedDetails) {
        log.info("Executing post-process for PUT_AWAY task: {}", task.getCode());
        itemLocationCalculationProcessor.processTaskLocationStock(context, task, completedDetails);
        createLocationTransferVoucher(context, task, completedDetails);
    }

    private void createLocationTransferVoucher(RequestContext context, WmsTask task, List<WmsTaskLine> completedDetails) {
        if (org.springframework.util.CollectionUtils.isEmpty(completedDetails)) return;

        InvHeader header = InvHeader.locationTransfer(context, task.getCode());

        invHeaderRepo.save(header);

        Set<Long> itemIds = completedDetails.stream().map(WmsTaskLine::getItemId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        Set<Long> locIds = completedDetails.stream().flatMap(d -> java.util.stream.Stream.of(d.getFromLocationId(), d.getToLocationId())).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        Set<Long> lotIds = completedDetails.stream().map(WmsTaskLine::getLotId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());

        Map<Long, Item> itemMap;
        try (Stream<Item> stream = itemIds.isEmpty()
                ? Stream.empty()
                : itemRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), itemIds)) {
            itemMap = stream.collect(Collectors.toMap(Item::getId, Function.identity(), (a, b) -> a));
        }

        Map<Long, WarehouseLocation> locMap;
        try (Stream<WarehouseLocation> stream = locIds.isEmpty()
                ? Stream.empty()
                : warehouseLocationRepo.streamAllByCompanyIdAndIdIn(
                        context.getCompanyId(), locIds)) {
            locMap = stream.collect(Collectors.toMap(
                    WarehouseLocation::getId, Function.identity(), (a, b) -> a));
        }

        Map<Long, LotMaster> lotMap;
        try (Stream<LotMaster> stream = lotIds.isEmpty()
                ? Stream.empty()
                : lotMasterRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            lotMap = stream.collect(Collectors.toMap(
                    LotMaster::getId, Function.identity(), (a, b) -> a));
        }

        List<InvTransaction> transactions = new ArrayList<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        for (WmsTaskLine dtl : completedDetails) {
            if (dtl.getExecutedQuantity().compareTo(BigDecimal.ZERO) <= 0) continue;

            Item item = dtl.getItemId() != null ? itemMap.get(dtl.getItemId()) : null;
            WarehouseLocation srcLoc = dtl.getFromLocationId() != null ? locMap.get(dtl.getFromLocationId()) : null;
            WarehouseLocation tgtLoc = dtl.getToLocationId() != null ? locMap.get(dtl.getToLocationId()) : null;
            LotMaster lot = dtl.getLotId() != null ? lotMap.get(dtl.getLotId()) : null;

            Long itemId = item != null ? item.getId() : 0L;
            Long lotId = lot != null ? lot.getId() : null;
            Long siteId = dtl.getSiteId() != null ? dtl.getSiteId() : 0L;
            Long whId = dtl.getWarehouseId() != null ? dtl.getWarehouseId() : 0L;

            InvTransaction tx = InvTransaction.locationTransfer(
                    context,
                    header,
                    itemId,
                    siteId,
                    whId,
                    srcLoc != null ? srcLoc.getId() : null,
                    lotId,
                    dtl.getExecutedQuantity(),
                    dtl.getUnit() != null ? dtl.getUnit() : "KG"
            );

            transactions.add(tx);

            LotTransaction srcLotTx = LotTransaction.locationTransfer(
                    context,
                    header,
                    tx,
                    srcLoc != null ? srcLoc.getId() : null,
                    lotId,
                    ApplicationConstants.RefTypeLot.SOURCE.key()
            );

            LotTransaction tgtLotTx = LotTransaction.locationTransfer(
                    context,
                    header,
                    tx,
                    tgtLoc != null ? tgtLoc.getId() : null,
                    lotId,
                    ApplicationConstants.RefTypeLot.TARGET.key()
            );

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
}
