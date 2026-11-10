package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.handler.sync_calculation.common.ItemLocationCalculationProcessor;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.LotLocationBindingService;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.operation.service.inbound.WmsPutAwayTaskService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Strategy/Handler implementation for processing WMS PUT_AWAY tasks.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class PutAwayTaskProcessSaveHandler extends AbstractWmsTaskProcessSaveHandler {

    private final WmsPutAwayTaskService putAwayTaskService;

    @Autowired
    private InvHeaderRepo invHeaderRepo;

    @Autowired
    private InvTransactionRepo invTransactionRepo;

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
                                      WmsTaskExecutionDTO execution, Map<String, WarehouseLocationDTO> locMap) {
        log.info("Validating Put Away custom rules for task detail line: {}", detail.getId());

        String targetLocationCode = execution.getToLocationCode() != null
                ? execution.getToLocationCode()
                : execution.getActualLocationCode();
        WarehouseLocationDTO actualTarget = targetLocationCode != null
                ? locMap.get(targetLocationCode) : null;
        if (detail.getToLocationId() == null && actualTarget == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_to_location_id,
                    detail.getId());
        }
        if (detail.getToLocationId() != null && actualTarget != null
                && !Objects.equals(detail.getToLocationId(), actualTarget.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_location_id,
                    detail.getId());
        }

        // Cất tại chỗ là nghiệp vụ hợp lệ: hàng đã nằm ở đúng ô đích.
        // Processor hoàn thành task mà không trừ/cộng item_location hai lần.
    }

    @Autowired
    private ItemLocationCalculationProcessor itemLocationCalculationProcessor;

    @Autowired
    private LotLocationBindingService lotLocationBindingService;

    @Override
    public void preProcess(RequestContext context, WmsTask task, List<WmsTaskLine> lines,
                           List<WmsTaskExecutionDTO> executions) {
        // Dữ liệu PUT_AWAY cũ có thể chưa lưu refType. Chuẩn hóa trước
        // validateSourceLine để có thể duyệt lại và lưu GR khi execution thành công.
        lines.forEach(line -> line.normalizeReferenceType(task.getTaskType()));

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

        /*
         * PUT_AWAY chỉ phân bố tồn vật lý trong item_location.
         * GR/GI mới được thay đổi tồn chính thức trong item_warehouse; vì vậy không tạo
         * chứng từ TRN và không chạy TransferCalculationHandler tại đây.
         */
        putAwayTaskService.validateRemainingStock(context, completedDetails);
        itemLocationCalculationProcessor.processTaskLocationStock(context, task, completedDetails);
        lotLocationBindingService.recordPutAwayBindings(context, completedDetails);
    }
}
