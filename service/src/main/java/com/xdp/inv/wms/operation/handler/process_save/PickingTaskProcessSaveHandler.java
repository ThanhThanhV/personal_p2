package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.LotService;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingExecutionCode;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionCodeRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.service.outbound.PickingLocationMovementService;
import com.xdp.inv.wms.operation.service.outbound.PickingLotTransactionService;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingStockService;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.function.Function;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
public class PickingTaskProcessSaveHandler extends AbstractWmsTaskProcessSaveHandler {

    private final InvHeaderRepo invHeaderRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final WmsRequestFulfillmentRepo fulfillmentRepo;
    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final LotMasterRepo lotMasterRepo;
    private final ItemLocationRepo itemLocationRepo;
    private final WmsPickingExecutionRepo pickingExecutionRepo;
    private final WmsPickingExecutionCodeRepo pickingExecutionCodeRepo;
    private final WmsConfigService wmsConfigService;
    private final PickingLocationMovementService locationMovementService;
    private final PickingLotTransactionService pickingLotTransactionService;
    private final WmsPickingStockService stockService;

    @Override
    public boolean supports(WmsTask task) {
        return task != null
                && ApplicationConstants.WmsTaskType.PICKING.getCode()
                .equals(task.getTaskType());
    }

    @Override
    public List<WmsTaskExecutionDTO> normalizeExecutions(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> details,
            List<WmsTaskExecutionDTO> executions
    ) {
        // Dich rong nghia la khong chon. MOVE_TO_STAGING van bi bat buoc dich o buoc validate.
        for (WmsTaskExecutionDTO execution : executions) {
            if (execution.getToLocationCode() != null && execution.getToLocationCode().isBlank()) {
                execution.setToLocationCode(null);
            }
        }
        return executions;
    }

    @Override
    protected void validateLineCustom(
            RequestContext context,
            WmsTask task,
            WmsTaskLine detail,
            WmsTaskExecutionDTO execution,
            Map<String, WarehouseLocation> locationMap
    ) {
        boolean supportedSource = ApplicationConstants.WmsRefType.GI.getCode()
                .equals(detail.getRefType())
                || ApplicationConstants.WmsRefType.REQ_GI.getCode()
                .equals(detail.getRefType())
                || "DO".equalsIgnoreCase(detail.getRefType())
                || ApplicationConstants.TransactionType.DO.getValue().equalsIgnoreCase(detail.getRefType());
        if (!supportedSource) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_ref_type,
                    detail.getId()
            );
        }

        if (detail.getRefId() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_ref_id,
                    detail.getId()
            );
        }

        if (detail.getFromLocationId() == null
                || execution.getActualLocationCode() == null
                || execution.getActualLocationCode().isBlank()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id,
                    detail.getId()
            );
        }

        if (execution.getActualLotCode() == null || execution.getActualLotCode().isBlank()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_master_validate_not_found
            );
        }

        if (execution.getIdempotencyKey() == null
                || execution.getIdempotencyKey().isBlank()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_picking_validate_required_idempotency_key
            );
        }

    }

    @Override
    protected void validateBatchCustom(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> lines,
            List<WmsTaskExecutionDTO> executions,
            Map<Long, WmsTaskLine> lineMap
    ) {
        Set<Long> executionLineIds = executions.stream()
                .map(WmsTaskExecutionDTO::getTaskLineId)
                .collect(Collectors.toSet());
        List<WmsTaskLine> executionLines = lines.stream()
                .filter(line -> executionLineIds.contains(line.getId()))
                .toList();

        ApplicationConstants.PickingLocationMode mode = getPickingLocationMode(
                context, executionLines);
        if (mode == ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING) {
            executions.stream()
                    .filter(execution -> execution.getToLocationCode() == null
                            || execution.getToLocationCode().isBlank())
                    .findFirst()
                    .ifPresent(execution -> {
                        throw new BusinessException(
                                ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_to_location_id,
                                execution.getTaskLineId()
                        );
                    });
        }

        validateIdempotency(context, executions);
        validateUniqueExecutionCodes(context, executions);
        validateActualLots(context, executions, lineMap);

        Set<String> sourceTypes = executionLines.stream()
                .map(WmsTaskLine::getRefType)
                .collect(Collectors.toSet());
        if (sourceTypes.size() != 1) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_ref_type,
                    task.getId()
            );
        }
        if (sourceTypes.contains(ApplicationConstants.WmsRefType.REQ_GI.getCode())) {
            validateRequestPickingBatch(context, executionLines, executions, lineMap);
            return;
        }
        if (sourceTypes.stream().anyMatch(type -> "DO".equalsIgnoreCase(type)
                || ApplicationConstants.TransactionType.DO.getValue().equalsIgnoreCase(type))) {
            validateDoPickingBatch(context, executionLines, executions, lineMap);
            return;
        }

        Set<Long> transactionIds = executionLines.stream()
                .map(WmsTaskLine::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, InvTransaction> transactionMap;
        try (Stream<InvTransaction> stream = invTransactionRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(),
                transactionIds
        )) {
            transactionMap = stream.collect(Collectors.toMap(
                    InvTransaction::getId,
                    Function.identity()
            ));
        }

        Set<Long> headerIds = transactionMap.values().stream()
                .map(InvTransaction::getInvHeaderId)
                .collect(Collectors.toSet());

        Map<Long, InvHeader> headerMap;

        try (Stream<InvHeader> stream = invHeaderRepo.findByCompanyIdAndIdIn(
                context.getCompanyId(),
                headerIds
        )) {
            headerMap = stream.collect(Collectors.toMap(
                    InvHeader::getId,
                    Function.identity()
            ));
        }

        for (WmsTaskLine line : executionLines) {
            InvTransaction transaction = transactionMap.get(line.getRefId());
            InvHeader header = transaction == null
                    ? null
                    : headerMap.get(transaction.getInvHeaderId());

            boolean validSource = header != null
                    && header.isReleasedGoodsIssue();

            if (!validSource) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                        line.getRefHeaderCode(),
                        header != null ? header.getStatus() : null
                );
            }
        }

        Map<Long, BigDecimal> incomingByTransaction = executions.stream()
                .collect(Collectors.groupingBy(
                        execution -> lineMap.get(execution.getTaskLineId()).getRefId(),
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                WmsTaskExecutionDTO::getActualQuantity,
                                BigDecimal::add
                        )
                ));

        Map<Long, BigDecimal> remainingPickByTransaction = loadRemainingPickByTransaction(
                context,
                transactionMap,
                headerMap
        );

        incomingByTransaction.forEach((transactionId, incoming) -> {
            BigDecimal remainingPick = remainingPickByTransaction.getOrDefault(
                    transactionId,
                    BigDecimal.ZERO
            );

            if (incoming.compareTo(remainingPick.add(ApplicationConstants.EPSILON)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_fulfillment_validate_exceed_remaining
                );
            }
        });
    }

    private void validateRequestPickingBatch(
            RequestContext context,
            List<WmsTaskLine> executionLines,
            List<WmsTaskExecutionDTO> executions,
            Map<Long, WmsTaskLine> lineMap
    ) {
        Set<Long> requestHeaderIds = executionLines.stream()
                .map(WmsTaskLine::getRequestHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestHeader> headerById;
        try (Stream<WmsRequestHeader> stream = requestHeaderRepo
                .streamAllByCompanyIdAndIdIn(context.getCompanyId(), requestHeaderIds)) {
            headerById = stream.collect(Collectors.toMap(
                    WmsRequestHeader::getId,
                    Function.identity()
            ));
        }

        for (WmsTaskLine line : executionLines) {
            WmsRequestHeader header = headerById.get(line.getRequestHeaderId());
            boolean valid = header != null
                    && ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                    .equalsIgnoreCase(header.getType())
                    && Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                    && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                    .equals(header.getState())
                    && line.getRequestAllocationId() != null
                    && line.getInventoryStockId() != null;
            if (!valid) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                        line.getRefHeaderCode(),
                        header != null ? header.getStatus() : null
                );
            }
        }

        Set<Long> taskLineIds = executionLines.stream()
                .map(WmsTaskLine::getId)
                .collect(Collectors.toSet());
        Map<Long, BigDecimal> remainingByTaskLine;
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndTaskLineIdIn(
                        context.getCompanyId(),
                        taskLineIds
                )) {
            remainingByTaskLine = stream
                    .filter(this::isRequestPickingFulfillment)
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getTaskLineId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    fulfillment -> safe(fulfillment.getClaimedQuantity())
                                            .subtract(safe(fulfillment.getPickedQuantity()))
                                            .max(BigDecimal.ZERO),
                                    BigDecimal::add
                            )
                    ));
        }

        Map<Long, BigDecimal> incomingByTaskLine = executions.stream()
                .collect(Collectors.groupingBy(
                        WmsTaskExecutionDTO::getTaskLineId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                WmsTaskExecutionDTO::getActualQuantity,
                                BigDecimal::add
                        )
                ));
        incomingByTaskLine.forEach((taskLineId, incoming) -> {
            if (incoming.compareTo(remainingByTaskLine.getOrDefault(
                    taskLineId,
                    BigDecimal.ZERO
            ).add(ApplicationConstants.EPSILON)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_fulfillment_validate_exceed_remaining
                );
            }
        });
    }

    private void validateDoPickingBatch(
            RequestContext context,
            List<WmsTaskLine> executionLines,
            List<WmsTaskExecutionDTO> executions,
            Map<Long, WmsTaskLine> lineMap
    ) {
        for (WmsTaskLine line : executionLines) {
            if (line.getRefId() == null && line.getRefLineId() == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_ref_id,
                        line.getId()
                );
            }
        }

        Map<Long, BigDecimal> incomingByTaskLine = executions.stream()
                .collect(Collectors.groupingBy(
                        WmsTaskExecutionDTO::getTaskLineId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                WmsTaskExecutionDTO::getActualQuantity,
                                BigDecimal::add
                        )
                ));

        for (WmsTaskLine line : executionLines) {
            BigDecimal incoming = incomingByTaskLine.getOrDefault(line.getId(), BigDecimal.ZERO);
            BigDecimal currentExecuted = line.getExecutedQuantity() != null ? line.getExecutedQuantity() : BigDecimal.ZERO;
            BigDecimal lineQty = line.getQuantity() != null ? line.getQuantity() : BigDecimal.ZERO;
            if (currentExecuted.add(incoming).compareTo(lineQty.add(ApplicationConstants.EPSILON)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_fulfillment_validate_exceed_remaining
                );
            }
        }
    }

    @Override
    public void preProcess(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> lines,
            List<WmsTaskExecutionDTO> executions
    ) {
        Map<Long, WmsTaskLine> lineMap = lines.stream()
                .collect(Collectors.toMap(WmsTaskLine::getId, Function.identity()));
        Set<Long> executionLineIds = executions.stream()
                .map(WmsTaskExecutionDTO::getTaskLineId)
                .collect(Collectors.toSet());
        List<WmsTaskLine> executionLines = lines.stream()
                .filter(line -> executionLineIds.contains(line.getId()))
                .toList();

        Set<String> lotCodes = executions.stream()
                .map(WmsTaskExecutionDTO::getActualLotCode)
                .collect(Collectors.toSet());
        Set<String> locationCodes = executions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getActualLocationCode(),
                        execution.getToLocationCode()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, LotMaster> lotMap;
        try (Stream<LotMaster> stream = lotMasterRepo.findByCompanyIdAndCodeIn(
                context.getCompanyId(),
                lotCodes
        )) {
            lotMap = stream.collect(Collectors.toMap(
                    LotMaster::getCode,
                    Function.identity(),
                    (first, ignored) -> first
            ));
        }

        Map<String, WarehouseLocation> locationMap;
        try (Stream<WarehouseLocation> stream = warehouseLocationRepo.findByCompanyIdAndCodeIn(
                context.getCompanyId(),
                locationCodes
        )) {
            locationMap = stream.collect(Collectors.toMap(
                    WarehouseLocation::getCode,
                    Function.identity(),
                    (first, ignored) -> first
            ));
        }

        Set<Long> transactionIds = executionLines.stream()
                .filter(line -> ApplicationConstants.WmsRefType.GI.getCode()
                        .equals(line.getRefType()))
                .map(WmsTaskLine::getRefId)
                .collect(Collectors.toSet());
        Map<Long, InvTransaction> transactionMap;
        try (Stream<InvTransaction> stream = invTransactionRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(),
                transactionIds
        )) {
            transactionMap = stream.collect(Collectors.toMap(
                    InvTransaction::getId,
                    Function.identity()
            ));
        }

        ApplicationConstants.PickingLocationMode mode = getPickingLocationMode(
                context, executionLines);
        List<WmsPickingExecution> ledgerEntries = new ArrayList<>();
        List<WmsPickingExecutionCode> executionCodes = new ArrayList<>();
        List<WmsTaskLine> stagingMovements = new ArrayList<>();

        for (WmsTaskExecutionDTO execution : executions) {
            WmsTaskLine line = lineMap.get(execution.getTaskLineId());
            LotMaster lot = lotMap.get(execution.getActualLotCode());
            WarehouseLocation source = locationMap.get(execution.getActualLocationCode());
            WarehouseLocation target = execution.getToLocationCode() != null
                    ? locationMap.get(execution.getToLocationCode())
                    : null;
            boolean requestBased = ApplicationConstants.WmsRefType.REQ_GI.getCode()
                    .equals(line.getRefType());
            boolean doBased = "DO".equalsIgnoreCase(line.getRefType())
                    || ApplicationConstants.TransactionType.DO.getValue().equalsIgnoreCase(line.getRefType());
            InvTransaction transaction = (requestBased || doBased)
                    ? null
                    : transactionMap.get(line.getRefId());

            WmsPickingExecution ledgerEntry;
            if (requestBased) {
                ledgerEntry = WmsPickingExecution.pickedFromRequest(
                        context,
                        task,
                        line,
                        lot.getId(),
                        source != null ? source.getId() : null,
                        target != null ? target.getId() : null,
                        execution.getActualQuantity(),
                        mode.getCode(),
                        execution.getIdempotencyKey().trim(),
                        execution.getSerialNumbers(),
                        execution.getHandlingUnitCodes()
                );
            } else if (doBased) {
                ledgerEntry = WmsPickingExecution.builder()
                        .id(com.xdp.lib.utils.SnowflakeId.getInstance().nextId())
                        .companyId(context.getCompanyId())
                        .taskId(task.getId())
                        .taskLineId(line.getId())
                        .itemId(line.getItemId())
                        .siteId(line.getSiteId())
                        .warehouseId(line.getWarehouseId())
                        .lotId(lot.getId())
                        .stockSource(line.getStockSource())
                        .sourceLocationId(source != null ? source.getId() : null)
                        .targetLocationId(target != null ? target.getId() : null)
                        .quantity(execution.getActualQuantity())
                        .issuedQuantity(BigDecimal.ZERO)
                        .unit(line.getUnit())
                        .locationMode(mode.getCode())
                        .idempotencyKey(execution.getIdempotencyKey().trim())
                        .serialNumbers(execution.getSerialNumbers() == null || execution.getSerialNumbers().isEmpty() ? null : String.join(",", execution.getSerialNumbers()))
                        .handlingUnitCodes(execution.getHandlingUnitCodes() == null || execution.getHandlingUnitCodes().isEmpty() ? null : String.join(",", execution.getHandlingUnitCodes()))
                        .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                        .status(ApplicationConstants.STATUS_ACTIVE)
                        .createBy(context.getRequester())
                        .updateBy(context.getRequester())
                        .createDate(context.getRequestTime())
                        .modifiedDate(context.getRequestTime())
                        .build();
            } else {
                ledgerEntry = WmsPickingExecution.picked(
                        context,
                        task,
                        line,
                        transaction.getInvHeaderId(),
                        lot.getId(),
                        source != null ? source.getId() : null,
                        target != null ? target.getId() : null,
                        execution.getActualQuantity(),
                        mode.getCode(),
                        execution.getIdempotencyKey().trim(),
                        execution.getSerialNumbers(),
                        execution.getHandlingUnitCodes()
                );
            }
            ledgerEntries.add(ledgerEntry);
            executionCodes.addAll(buildExecutionCodes(context, ledgerEntry, execution));

            if (mode == ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING) {
                stagingMovements.add(WmsTaskLine.pickingMovement(
                        line,
                        lot.getId(),
                        source != null ? source.getId() : null,
                        target.getId(),
                        execution.getActualQuantity()
                ));
            }
        }

        pickingExecutionRepo.saveAll(ledgerEntries);
        pickingExecutionCodeRepo.saveAll(executionCodes);

        if (!stagingMovements.isEmpty()) {
            locationMovementService.moveToStaging(context, task, stagingMovements);
        }
    }

    @Override
    public void postProcess(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> executedDeltas
    ) {
        boolean requestBased = executedDeltas.stream().allMatch(line ->
                ApplicationConstants.WmsRefType.REQ_GI.getCode().equals(line.getRefType()));
        if (requestBased) {
            updateRequestPickingProgress(context, executedDeltas);
            return;
        }

        boolean doBased = executedDeltas.stream().allMatch(line ->
                "DO".equalsIgnoreCase(line.getRefType())
                        || ApplicationConstants.TransactionType.DO.getValue().equalsIgnoreCase(line.getRefType()));
        if (doBased) {
            return;
        }

        Set<Long> transactionIds = executedDeltas.stream()
                .map(WmsTaskLine::getRefId)
                .collect(Collectors.toSet());

        Map<Long, List<WmsRequestFulfillment>> fulfillmentByTransaction;

        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndInvTransactionIdIn(
                        context.getCompanyId(),
                        transactionIds
                )) {
            fulfillmentByTransaction = stream
                    .filter(this::isPickable)
                    .sorted(Comparator.comparing(WmsRequestFulfillment::getId))
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getInvTransactionId
                    ));
        }

        List<WmsRequestFulfillment> updates = new ArrayList<>();

        for (WmsTaskLine delta : executedDeltas) {
            BigDecimal remainingPick = delta.getExecutedQuantity();

            for (WmsRequestFulfillment fulfillment : fulfillmentByTransaction.getOrDefault(
                    delta.getRefId(),
                    List.of()
            )) {
                BigDecimal available = fulfillment.getClaimedQuantity()
                        .subtract(fulfillment.getPickedQuantity())
                        .max(BigDecimal.ZERO);

                BigDecimal picked = remainingPick.min(available);

                if (picked.compareTo(ApplicationConstants.EPSILON) < 0) {
                    continue;
                }

                fulfillment.setPickedQuantity(
                        fulfillment.getPickedQuantity().add(picked)
                );

                fulfillment.setState(
                        fulfillment.getPickedQuantity().compareTo(
                                fulfillment.getClaimedQuantity().subtract(ApplicationConstants.EPSILON)
                        ) >= 0
                                ? ApplicationConstants.WmsFulfillmentState.PICKED.name()
                                : ApplicationConstants.WmsFulfillmentState.PICKING.name()
                );

                updates.add(fulfillment);
                remainingPick = remainingPick.subtract(picked);

                if (remainingPick.compareTo(ApplicationConstants.EPSILON) < 0) {
                    break;
                }
            }
        }

        fulfillmentRepo.saveAll(updates);
        pickingLotTransactionService.synchronize(context, transactionIds);
    }

    private void updateRequestPickingProgress(
            RequestContext context,
            List<WmsTaskLine> executedDeltas
    ) {
        Set<Long> taskLineIds = executedDeltas.stream()
                .map(WmsTaskLine::getId)
                .collect(Collectors.toSet());
        Map<Long, List<WmsRequestFulfillment>> fulfillmentByTaskLine;
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndTaskLineIdIn(
                        context.getCompanyId(),
                        taskLineIds
                )) {
            fulfillmentByTaskLine = stream
                    .filter(this::isRequestPickingFulfillment)
                    .collect(Collectors.groupingBy(WmsRequestFulfillment::getTaskLineId));
        }

        List<WmsRequestFulfillment> updates = new ArrayList<>();
        for (WmsTaskLine delta : executedDeltas) {
            BigDecimal remaining = safe(delta.getExecutedQuantity());
            for (WmsRequestFulfillment fulfillment : fulfillmentByTaskLine.getOrDefault(
                    delta.getId(),
                    List.of()
            )) {
                BigDecimal available = safe(fulfillment.getClaimedQuantity())
                        .subtract(safe(fulfillment.getPickedQuantity()))
                        .max(BigDecimal.ZERO);
                BigDecimal picked = remaining.min(available);
                if (picked.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    continue;
                }

                BigDecimal totalPicked = safe(fulfillment.getPickedQuantity()).add(picked);
                fulfillment.setPickedQuantity(totalPicked);
                fulfillment.setState(totalPicked.compareTo(
                        safe(fulfillment.getClaimedQuantity())
                                .subtract(ApplicationConstants.EPSILON)
                ) >= 0
                        ? ApplicationConstants.WmsFulfillmentState.PICKED.name()
                        : ApplicationConstants.WmsFulfillmentState.PICKING.name());
                updates.add(fulfillment);
                remaining = remaining.subtract(picked);
            }
        }
        fulfillmentRepo.saveAll(updates);
    }

    private Map<Long, BigDecimal> loadRemainingPickByTransaction(
            RequestContext context,
            Map<Long, InvTransaction> transactionMap,
            Map<Long, InvHeader> headerMap
    ) {
        Set<Long> transactionIds = transactionMap.keySet();
        Map<Long, BigDecimal> pickedByTransaction;

        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndInvTransactionIdInAndStateIn(
                        context.getCompanyId(),
                        transactionIds,
                        Set.of(
                                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                                ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                        )
                )) {
            pickedByTransaction = stream.collect(Collectors.groupingBy(
                    WmsPickingExecution::getInvTransactionId,
                    Collectors.reducing(
                            BigDecimal.ZERO,
                            WmsPickingExecution::getQuantity,
                            BigDecimal::add
                    )
            ));
        }

        Map<Long, BigDecimal> remainingClaimByTransaction;
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndInvTransactionIdIn(
                        context.getCompanyId(),
                        transactionIds
                )) {
            remainingClaimByTransaction = stream
                    .filter(this::isPickable)
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getInvTransactionId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    fulfillment -> fulfillment.getClaimedQuantity()
                                            .subtract(fulfillment.getPickedQuantity())
                                            .max(BigDecimal.ZERO),
                                    BigDecimal::add
                            )
                    ));
        }

        return transactionMap.values().stream().collect(Collectors.toMap(
                InvTransaction::getId,
                transaction -> {
                    BigDecimal remainingTransaction = safe(transaction.getQuantity())
                            .subtract(pickedByTransaction.getOrDefault(
                                    transaction.getId(),
                                    BigDecimal.ZERO
                            ))
                            .max(BigDecimal.ZERO);
                    InvHeader header = headerMap.get(transaction.getInvHeaderId());

                    if (header == null || !header.isWmsRequestSource()) {
                        return remainingTransaction;
                    }

                    return remainingTransaction.min(
                            remainingClaimByTransaction.getOrDefault(
                                    transaction.getId(),
                                    BigDecimal.ZERO
                            )
                    );
                }
        ));
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private void validateActualLots(
            RequestContext context,
            List<WmsTaskExecutionDTO> executions,
            Map<Long, WmsTaskLine> lineMap
    ) {
        Set<String> lotCodes = executions.stream()
                .map(WmsTaskExecutionDTO::getActualLotCode)
                .collect(Collectors.toSet());

        Set<String> locationCodes = executions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getActualLocationCode(),
                        execution.getToLocationCode()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, LotMaster> lotMap;

        try (Stream<LotMaster> stream = lotMasterRepo.findByCompanyIdAndCodeIn(
                context.getCompanyId(),
                lotCodes
        )) {
            lotMap = stream.collect(Collectors.toMap(
                    LotMaster::getCode,
                    Function.identity()
            ));
        }

        Map<String, WarehouseLocation> locationMap;

        try (Stream<WarehouseLocation> stream = warehouseLocationRepo.findByCompanyIdAndCodeIn(
                context.getCompanyId(),
                locationCodes
        )) {
            locationMap = stream.collect(Collectors.toMap(
                    WarehouseLocation::getCode,
                    Function.identity()
            ));
        }

        ApplicationConstants.PickingLocationMode mode = getPickingLocationMode(
                context,
                new ArrayList<>(lineMap.values())
        );
        Map<PickingStockKey, BigDecimal> incomingByStock = new HashMap<>();
        Map<Long, BigDecimal> incomingByLot = new HashMap<>();

        for (WmsTaskExecutionDTO execution : executions) {
            WmsTaskLine line = lineMap.get(execution.getTaskLineId());
            LotMaster lot = lotMap.get(execution.getActualLotCode());
            WarehouseLocation location = locationMap.get(execution.getActualLocationCode());
            WarehouseLocation target = execution.getToLocationCode() != null
                    ? locationMap.get(execution.getToLocationCode())
                    : null;

            if ((location != null && !Objects.equals(location.getStatus(), ApplicationConstants.STATUS_ACTIVE))
                    || (execution.getToLocationCode() != null
                    && (target == null || !Objects.equals(target.getStatus(), ApplicationConstants.STATUS_ACTIVE)))) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
            }

            if (line != null
                    && line.getFromLocationId() != null
                    && location != null
                    && !Objects.equals(location.getId(), line.getFromLocationId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_line_validate_not_equals_from_location_id,
                        line.getId()
                );
            }

            if (line != null
                    && line.getLotId() != null
                    && lot != null
                    && !Objects.equals(lot.getId(), line.getLotId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_line_validate_not_equals_lot_id,
                        line.getId()
                );
            }

            boolean validLot = line != null
                    && lot != null
                    && location != null
                    && Objects.equals(lot.getStatus(), ApplicationConstants.STATUS_ACTIVE)
                    && LotService.isNotExpired(lot.getExpiredDate(), context.getRequestTime() != null
                            ? context.getRequestTime() : Instant.now())
                    && Objects.equals(lot.getItemId(), line.getItemId())
                    && Objects.equals(lot.getSiteId(), line.getSiteId())
                    && Objects.equals(lot.getWarehouseId(), line.getWarehouseId())
                    && lot.getAvailable() != null;

            if (!validLot) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity
                );
            }

            if (PickingStockSource.isOfficial(line.getStockSource())
                    && (!Objects.equals(lot.getLocationId(), line.getInventoryLocationId())
                    || !Objects.equals(lot.getLocationId(), location != null ? location.getId() : null)
                    || line.getInventoryStockId() == null || line.getRequestAllocationId() == null)) {
                throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id);
            }

            // Dich tuy chon van duoc luu vao task line, nen phai hop le o ca CONFIRM_ONLY.
            if (target != null && !Objects.equals(target.getWarehouseId(), line.getWarehouseId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse);
            }
            if (target != null && !Boolean.TRUE.equals(target.getIsLeaf())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
            }

            if (mode == ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING) {
                boolean validTarget = target != null
                        && !Objects.equals(target.getId(), location != null ? location.getId() : null)
                        && (line.getToLocationId() == null
                            || Objects.equals(line.getToLocationId(), target.getId()));

                if (!validTarget) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf
                    );
                }
            }

            PickingStockKey stockKey = new PickingStockKey(
                    line.getSiteId(),
                    line.getWarehouseId(),
                    location != null ? location.getId() : null,
                    line.getItemId(),
                    lot.getId()
            );
            if (!PickingStockSource.isOfficial(line.getStockSource())) {
                incomingByStock.merge(stockKey, execution.getActualQuantity(), BigDecimal::add);
            }
            incomingByLot.merge(
                    lot.getId(),
                    execution.getActualQuantity(),
                    BigDecimal::add
            );
        }

        validateOfficialAvailability(context, executions, lineMap, lotMap, locationMap);

        validatePhysicalAvailability(
                context,
                mode,
                lotMap,
                incomingByStock,
                incomingByLot
        );
    }

    private void validateOfficialAvailability(
            RequestContext context,
            List<WmsTaskExecutionDTO> executions,
            Map<Long, WmsTaskLine> lineMap,
            Map<String, LotMaster> lots,
            Map<String, WarehouseLocation> locations
    ) {
        if (executions.stream().noneMatch(execution -> PickingStockSource.isOfficial(
                lineMap.get(execution.getTaskLineId()).getStockSource()))) {
            return;
        }
        List<WmsTaskLine> lines = executions.stream().map(e -> lineMap.get(e.getTaskLineId())).toList();
        WmsPickingStockService.Snapshot snapshot = stockService.load(
                context,
                lines.stream().map(WmsTaskLine::getSiteId).collect(Collectors.toSet()),
                lines.stream().map(WmsTaskLine::getWarehouseId).collect(Collectors.toSet()),
                lines.stream().map(WmsTaskLine::getItemId).collect(Collectors.toSet()),
                lines.stream().map(WmsTaskLine::getId).collect(Collectors.toSet())
        );
        for (WmsTaskExecutionDTO execution : executions) {
            WmsTaskLine line = lineMap.get(execution.getTaskLineId());
            LotMaster lot = lots.get(execution.getActualLotCode());
            WarehouseLocation location = locations.get(execution.getActualLocationCode());
            WmsPickingStockService.Candidate candidate = snapshot.candidates().stream()
                    .filter(c -> Objects.equals(c.lot().getId(), lot.getId())
                            && Objects.equals(c.key().locationId(), location == null ? null : location.getId())
                            && Objects.equals(c.key().source(), WmsPickingStockService.source(line.getStockSource())))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity));
            snapshot.take(candidate, execution.getActualQuantity());
        }
    }

    private void validatePhysicalAvailability(
            RequestContext context,
            ApplicationConstants.PickingLocationMode mode,
            Map<String, LotMaster> lotMap,
            Map<PickingStockKey, BigDecimal> incomingByStock,
            Map<Long, BigDecimal> incomingByLot
    ) {
        Set<Long> siteIds = incomingByStock.keySet().stream()
                .map(PickingStockKey::siteId).collect(Collectors.toSet());
        Set<Long> warehouseIds = incomingByStock.keySet().stream()
                .map(PickingStockKey::warehouseId).collect(Collectors.toSet());
        Set<Long> locationIds = incomingByStock.keySet().stream()
                .map(PickingStockKey::locationId).collect(Collectors.toSet());
        Set<Long> itemIds = incomingByStock.keySet().stream()
                .map(PickingStockKey::itemId).collect(Collectors.toSet());

        Map<PickingStockKey, BigDecimal> stockMap;
        try (Stream<ItemLocation> stream = itemLocationRepo
                .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                        context.getCompanyId(),
                        siteIds,
                        warehouseIds,
                        locationIds,
                        itemIds
                )) {
            stockMap = stream.collect(Collectors.toMap(
                        stock -> new PickingStockKey(
                                stock.getSiteId(),
                                stock.getWarehouseId(),
                                stock.getLocationId(),
                                stock.getItemId(),
                                stock.getLotId()
                        ),
                        stock -> safe(stock.getOnHand()),
                        BigDecimal::add
                ));
        }

        Map<PickingStockKey, BigDecimal> pickedByStock = new HashMap<>();
        Map<Long, BigDecimal> pickedByLot = new HashMap<>();

        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndLotIdInAndStateIn(
                        context.getCompanyId(),
                        incomingByLot.keySet(),
                        Set.of(ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                                ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name())
                )) {
            stream.forEach(execution -> {
                if (!mode.getCode().equals(execution.getLocationMode())) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.wms_config_validate_invalid_picking_location_mode,
                            execution.getLocationMode()
                    );
                }

                PickingStockKey key = new PickingStockKey(
                        execution.getSiteId(),
                        execution.getWarehouseId(),
                        execution.getSourceLocationId(),
                        execution.getItemId(),
                        execution.getLotId()
                );
                BigDecimal unissued = safe(execution.getQuantity())
                        .subtract(safe(execution.getIssuedQuantity()))
                        .max(BigDecimal.ZERO);
                if (!PickingStockSource.isOfficial(execution.getStockSource())) {
                    pickedByStock.merge(key, unissued, BigDecimal::add);
                }
                pickedByLot.merge(execution.getLotId(), unissued, BigDecimal::add);
            });
        }

        for (Map.Entry<PickingStockKey, BigDecimal> entry : incomingByStock.entrySet()) {
            BigDecimal onHand = stockMap.getOrDefault(entry.getKey(), BigDecimal.ZERO);
            BigDecimal alreadyPicked = mode == ApplicationConstants.PickingLocationMode.CONFIRM_ONLY
                    ? pickedByStock.getOrDefault(entry.getKey(), BigDecimal.ZERO)
                    : BigDecimal.ZERO;

            if (alreadyPicked.add(entry.getValue()).compareTo(onHand) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand
                );
            }
        }

        Map<Long, LotMaster> lotById = lotMap.values().stream()
                .collect(Collectors.toMap(LotMaster::getId, Function.identity()));
        incomingByLot.forEach((lotId, incoming) -> {
            LotMaster lot = lotById.get(lotId);
            BigDecimal available = lot != null && lot.getAvailable() != null
                    ? lot.getAvailable()
                    : BigDecimal.ZERO;
            BigDecimal totalPicked = pickedByLot.getOrDefault(lotId, BigDecimal.ZERO)
                    .add(incoming);

            if (totalPicked.compareTo(available) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity
                );
            }
        });
    }

    private void validateIdempotency(
            RequestContext context,
            List<WmsTaskExecutionDTO> executions
    ) {
        Set<String> keys = executions.stream()
                .map(WmsTaskExecutionDTO::getIdempotencyKey)
                .filter(Objects::nonNull)
                .map(String::trim)
                .collect(Collectors.toSet());

        if (keys.size() != executions.size()
                || pickingExecutionRepo.existsByCompanyIdAndIdempotencyKeyIn(
                context.getCompanyId(),
                keys
        )) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_picking_validate_duplicate_idempotency_key
            );
        }
    }

    private void validateUniqueExecutionCodes(
            RequestContext context,
            List<WmsTaskExecutionDTO> executions
    ) {
        long serialCount = executions.stream()
                .flatMap(execution -> execution.getSerialNumbers() == null
                        ? Stream.empty()
                        : execution.getSerialNumbers().stream())
                .filter(Objects::nonNull)
                .count();
        long uniqueSerialCount = executions.stream()
                .flatMap(execution -> execution.getSerialNumbers() == null
                        ? Stream.empty()
                        : execution.getSerialNumbers().stream())
                .filter(Objects::nonNull)
                .map(String::trim)
                .distinct()
                .count();

        long handlingUnitCount = executions.stream()
                .flatMap(execution -> execution.getHandlingUnitCodes() == null
                        ? Stream.empty()
                        : execution.getHandlingUnitCodes().stream())
                .filter(Objects::nonNull)
                .count();
        long uniqueHandlingUnitCount = executions.stream()
                .flatMap(execution -> execution.getHandlingUnitCodes() == null
                        ? Stream.empty()
                        : execution.getHandlingUnitCodes().stream())
                .filter(Objects::nonNull)
                .map(String::trim)
                .distinct()
                .count();

        boolean containsBlankCode = executions.stream()
                .flatMap(execution -> Stream.concat(
                        execution.getSerialNumbers() == null
                                ? Stream.empty()
                                : execution.getSerialNumbers().stream(),
                        execution.getHandlingUnitCodes() == null
                                ? Stream.empty()
                                : execution.getHandlingUnitCodes().stream()
                ))
                .anyMatch(code -> code == null || code.isBlank());

        Set<String> serialNumbers = normalizeCodes(
                executions,
                true
        );
        Set<String> handlingUnitCodes = normalizeCodes(
                executions,
                false
        );
        boolean serialAlreadyUsed = !serialNumbers.isEmpty()
                && pickingExecutionCodeRepo.existsByCompanyIdAndCodeTypeAndCodeInAndStateIn(
                context.getCompanyId(),
                ApplicationConstants.PickingExecutionCodeType.SERIAL.getCode(),
                serialNumbers,
                activeExecutionStates()
        );
        boolean handlingUnitAlreadyUsed = !handlingUnitCodes.isEmpty()
                && pickingExecutionCodeRepo.existsByCompanyIdAndCodeTypeAndCodeInAndStateIn(
                context.getCompanyId(),
                ApplicationConstants.PickingExecutionCodeType.HANDLING_UNIT.getCode(),
                handlingUnitCodes,
                activeExecutionStates()
        );

        if (containsBlankCode) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_picking_validate_required_execution_code
            );
        }

        if (serialCount != uniqueSerialCount
                || handlingUnitCount != uniqueHandlingUnitCount
                || serialAlreadyUsed
                || handlingUnitAlreadyUsed) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_picking_validate_duplicate_execution_code
            );
        }
    }

    private Set<String> activeExecutionStates() {
        return Set.of(
                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                ApplicationConstants.WmsFulfillmentState.ISSUED.name()
        );
    }

    private Set<String> normalizeCodes(
            List<WmsTaskExecutionDTO> executions,
            boolean serial
    ) {
        return executions.stream()
                .flatMap(execution -> {
                    List<String> codes = serial
                            ? execution.getSerialNumbers()
                            : execution.getHandlingUnitCodes();
                    return codes == null ? Stream.empty() : codes.stream();
                })
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(code -> !code.isEmpty())
                .collect(Collectors.toSet());
    }

    private List<WmsPickingExecutionCode> buildExecutionCodes(
            RequestContext context,
            WmsPickingExecution execution,
            WmsTaskExecutionDTO dto
    ) {
        List<WmsPickingExecutionCode> codes = new ArrayList<>();

        if (dto.getSerialNumbers() != null) {
            dto.getSerialNumbers().forEach(code -> codes.add(
                    WmsPickingExecutionCode.of(
                            context,
                            execution,
                            ApplicationConstants.PickingExecutionCodeType.SERIAL,
                            code
                    )
            ));
        }

        if (dto.getHandlingUnitCodes() != null) {
            dto.getHandlingUnitCodes().forEach(code -> codes.add(
                    WmsPickingExecutionCode.of(
                            context,
                            execution,
                            ApplicationConstants.PickingExecutionCodeType.HANDLING_UNIT,
                            code
                    )
            ));
        }

        return codes;
    }

    private ApplicationConstants.PickingLocationMode getPickingLocationMode(
            RequestContext context,
            List<WmsTaskLine> lines
    ) {
        String giCode = lines.stream()
                .map(WmsTaskLine::getRefHeaderCode)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
        InvHeader header = giCode != null
                ? invHeaderRepo.findByCompanyIdAndCode(context.getCompanyId(), giCode).orElse(null)
                : null;
        TenantWmsConfig config = header != null
                && header.getData() != null
                && header.getData().containsKey(WmsConfigService.SNAPSHOT_KEY)
                ? wmsConfigService.getWmsConfig(context, header.getData(), header.getDocumentDate())
                : wmsConfigService.getWmsConfig(context);
        ApplicationConstants.PickingLocationMode mode =
                ApplicationConstants.PickingLocationMode.fromCode(
                        config.getPickingLocationMode()
                );

        if (mode == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_config_validate_invalid_picking_location_mode
            );
        }
        return mode;
    }

    private boolean isPickable(WmsRequestFulfillment fulfillment) {
        return Set.of(
                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                ApplicationConstants.WmsFulfillmentState.PICKED.name()
        ).contains(fulfillment.getState());
    }

    private boolean isRequestPickingFulfillment(WmsRequestFulfillment fulfillment) {
        return ApplicationConstants.WmsTaskType.PICKING.getCode()
                .equals(fulfillment.getDocumentType())
                && Set.of(
                ApplicationConstants.WmsFulfillmentState.PICKING_PLANNED.name(),
                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()
        ).contains(fulfillment.getState());
    }

    private record PickingStockKey(
            Long siteId,
            Long warehouseId,
            Long locationId,
            Long itemId,
            Long lotId
    ) {
    }

}
