package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.model.WmsTransferExecution;
import com.xdp.inv.wms.operation.repository.WmsTransferExecutionRepo;
import com.xdp.inv.wms.operation.service.transfer.TransferLocationMovementService;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Thực thi từng phần một TRANSFER task và ghi ledger chống retry trùng. */
@Component
@RequiredArgsConstructor
public class TransferTaskProcessSaveHandler
        extends AbstractWmsTaskProcessSaveHandler {

    private final InvHeaderRepo invHeaderRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final LotMasterRepo lotMasterRepo;
    private final WmsTransferExecutionRepo executionRepo;
    private final WmsRequestFulfillmentRepo fulfillmentRepo;
    private final TransferLocationMovementService locationMovementService;

    @Override
    public boolean supports(WmsTask task) {
        return task != null
                && ApplicationConstants.WmsTaskType.TRANSFER.getCode()
                .equals(task.getTaskType());
    }

    @Override
    public List<WmsTaskExecutionDTO> normalizeExecutions(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> details,
            List<WmsTaskExecutionDTO> executions
    ) {
        if (executions == null || executions.isEmpty()) {
            return List.of();
        }

        Set<String> payloadKeys = new HashSet<>();
        for (WmsTaskExecutionDTO execution : executions) {
            String key = normalizeKey(execution.getIdempotencyKey());
            if (key == null || !payloadKeys.add(key)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_picking_validate_required_idempotency_key
                );
            }
        }

        Map<String, WmsTransferExecution> existing;
        try (Stream<WmsTransferExecution> stream =
                     executionRepo.streamAllByCompanyIdAndIdempotencyKeyIn(
                             context.getCompanyId(),
                             payloadKeys
                     )) {
            existing = stream.collect(Collectors.toMap(
                    WmsTransferExecution::getIdempotencyKey,
                    Function.identity()
            ));
        }

        Set<String> locationCodes = executions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getActualLocationCode(),
                        execution.getToLocationCode()
                ))
                .map(this::normalizeKey)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Long> locationIdByCode;
        try (Stream<WarehouseLocation> stream = locationCodes.isEmpty()
                ? Stream.empty()
                : warehouseLocationRepo.findByCompanyIdAndCodeIn(
                        context.getCompanyId(),
                        locationCodes
                )) {
            locationIdByCode = stream.collect(Collectors.toMap(
                    WarehouseLocation::getCode,
                    WarehouseLocation::getId,
                    (first, ignored) -> first
            ));
        }

        Set<String> lotCodes = executions.stream()
                .map(WmsTaskExecutionDTO::getActualLotCode)
                .map(this::normalizeKey)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Long> lotIdByCode;
        try (Stream<LotMaster> stream = lotCodes.isEmpty()
                ? Stream.empty()
                : lotMasterRepo.findByCompanyIdAndCodeIn(
                        context.getCompanyId(),
                        lotCodes
                )) {
            lotIdByCode = stream.collect(Collectors.toMap(
                    LotMaster::getCode,
                    LotMaster::getId,
                    (first, ignored) -> first
            ));
        }

        List<WmsTaskExecutionDTO> result = new ArrayList<>();
        for (WmsTaskExecutionDTO execution : executions) {
            String key = normalizeKey(execution.getIdempotencyKey());
            WmsTransferExecution recorded = existing.get(key);
            if (recorded == null) {
                execution.setIdempotencyKey(key);
                result.add(execution);
                continue;
            }
            if (ApplicationConstants.WmsTransferExecutionState.CANCELLED.name()
                    .equals(recorded.getState())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_validate_invalid_state,
                        recorded.getState()
                );
            }
            boolean sameRequest = Objects.equals(recorded.getTaskId(), task.getId())
                    && Objects.equals(
                    recorded.getTaskLineId(),
                    execution.getTaskLineId()
            )
                    && Objects.equals(
                    recorded.getSourceLocationId(),
                    locationIdByCode.get(normalizeKey(
                            execution.getActualLocationCode()
                    ))
            )
                    && Objects.equals(
                    recorded.getTargetLocationId(),
                    locationIdByCode.get(normalizeKey(
                            execution.getToLocationCode()
                    ))
            )
                    && Objects.equals(
                    recorded.getSourceLotId(),
                    lotIdByCode.get(normalizeKey(
                            execution.getActualLotCode()
                    ))
            )
                    && safe(recorded.getQuantity()).compareTo(
                    safe(execution.getActualQuantity())
            ) == 0;
            if (!sameRequest) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.invalid_request
                );
            }
        }
        return result;
    }

    @Override
    protected void validateLineCustom(
            RequestContext context,
            WmsTask task,
            WmsTaskLine line,
            WmsTaskExecutionDTO execution,
            Map<String, WarehouseLocation> locationMap
    ) {
        if (!ApplicationConstants.WmsRefType.TRANSFER.getCode()
                .equals(line.getRefType())
                || line.getRefId() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_line_validate_not_equals_ref_type,
                    line.getId()
            );
        }
        if (execution.getActualLocationCode() == null
                || execution.getToLocationCode() == null
                || execution.getActualLotCode() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.invalid_request
            );
        }

        WarehouseLocation source =
                locationMap.get(execution.getActualLocationCode());
        WarehouseLocation target =
                locationMap.get(execution.getToLocationCode());
        boolean validLocations = source != null
                && target != null
                && Objects.equals(source.getId(), line.getFromLocationId())
                && Objects.equals(target.getId(), line.getToLocationId())
                && Objects.equals(source.getWarehouseId(), line.getWarehouseId())
                && Objects.equals(
                target.getWarehouseId(),
                line.getToWarehouseId()
        );
        if (!validLocations) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .item_warehouse_allocation_validate_invalid_parent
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
        Set<Long> sourceIds = executions.stream()
                .map(WmsTaskExecutionDTO::getTaskLineId)
                .map(lineMap::get)
                .filter(Objects::nonNull)
                .map(WmsTaskLine::getRefId)
                .collect(Collectors.toSet());
        Map<Long, LotTransaction> sources = loadTransactions(context, sourceIds);
        Set<Long> headerIds = sources.values().stream()
                .map(LotTransaction::getInvHeaderId)
                .collect(Collectors.toSet());
        Map<Long, InvHeader> headers;
        try (Stream<InvHeader> stream = invHeaderRepo.findByCompanyIdAndIdIn(
                context.getCompanyId(),
                headerIds
        )) {
            headers = stream.collect(Collectors.toMap(
                    InvHeader::getId,
                    Function.identity()
            ));
        }

        Set<Long> sourceLotIds = executions.stream()
                .map(WmsTaskExecutionDTO::getTaskLineId)
                .map(lineMap::get)
                .filter(Objects::nonNull)
                .map(WmsTaskLine::getLotId)
                .collect(Collectors.toSet());
        Set<Long> targetLotIds = executions.stream()
                .map(WmsTaskExecutionDTO::getTaskLineId)
                .map(lineMap::get)
                .filter(Objects::nonNull)
                .map(WmsTaskLine::getToLotId)
                .collect(Collectors.toSet());
        Set<Long> lotIds = Stream.concat(
                        sourceLotIds.stream(),
                        targetLotIds.stream()
                )
                .filter(Objects::nonNull)
                .filter(id -> id > 0)
                .collect(Collectors.toSet());
        Map<Long, LotMaster> lots;
        try (Stream<LotMaster> stream =
                     lotMasterRepo.streamAllByCompanyIdAndIdIn(
                             context.getCompanyId(),
                             lotIds
                     )) {
            lots = stream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity()
            ));
        }

        for (WmsTaskExecutionDTO execution : executions) {
            WmsTaskLine line = lineMap.get(execution.getTaskLineId());
            LotTransaction source = sources.get(line.getRefId());
            InvHeader header = source != null
                    ? headers.get(source.getInvHeaderId())
                    : null;
            LotMaster sourceLot = lots.get(line.getLotId());
            LotMaster targetLot = lots.get(line.getToLotId());
            boolean valid = header != null
                    && header.isReleasedTransfer()
                    && source != null
                    && ApplicationConstants.TransferType.SOURCE.getValue()
                    .equals(source.getRefType())
                    && Objects.equals(source.getItemId(), line.getItemId())
                    && Objects.equals(source.getLotId(), line.getLotId())
                    && Objects.equals(source.getSiteId(), line.getSiteId())
                    && Objects.equals(
                    source.getWarehouseId(),
                    line.getWarehouseId()
            )
                    && sourceLot != null
                    && targetLot != null
                    && line.getFromLocationId() != null
                    && line.getToLocationId() != null
                    && Objects.equals(
                    targetLot.getItemId(),
                    line.getItemId()
            )
                    && Objects.equals(
                    targetLot.getSiteId(),
                    line.getToSiteId()
            )
                    && Objects.equals(
                    targetLot.getWarehouseId(),
                    line.getToWarehouseId()
            )
                    && Objects.equals(
                    targetLot.getLocationId(),
                    line.getToLocationId()
            )
                    && Objects.equals(
                    sourceLot.getCode(),
                    execution.getActualLotCode()
            );
            if (!valid) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_task_validate_invalid_source_status,
                        line.getRefHeaderCode(),
                        header != null ? header.getStatus() : null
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
                .collect(Collectors.toMap(
                        WmsTaskLine::getId,
                        Function.identity()
                ));
        Set<Long> sourceIds = executions.stream()
                .map(WmsTaskExecutionDTO::getTaskLineId)
                .map(lineMap::get)
                .map(WmsTaskLine::getRefId)
                .collect(Collectors.toSet());
        Map<Long, LotTransaction> sources = loadTransactions(context, sourceIds);
        Set<Long> headerIds = sources.values().stream()
                .map(LotTransaction::getInvHeaderId)
                .collect(Collectors.toSet());
        Map<Long, List<LotTransaction>> transactionsByHeader =
                loadTransactionsByHeaders(context, headerIds).stream()
                        .collect(Collectors.groupingBy(
                                LotTransaction::getInvHeaderId
                        ));

        Set<String> locationCodes = executions.stream()
                .flatMap(execution -> Stream.of(
                        execution.getActualLocationCode(),
                        execution.getToLocationCode()
                ))
                .collect(Collectors.toSet());
        Map<String, WarehouseLocation> locations;
        try (Stream<WarehouseLocation> stream =
                     warehouseLocationRepo.findByCompanyIdAndCodeIn(
                             context.getCompanyId(),
                             locationCodes
                     )) {
            locations = stream.collect(Collectors.toMap(
                    WarehouseLocation::getCode,
                    Function.identity()
            ));
        }

        List<WmsTransferExecution> ledger = new ArrayList<>();
        for (WmsTaskExecutionDTO execution : executions) {
            WmsTaskLine line = lineMap.get(execution.getTaskLineId());
            LotTransaction source = sources.get(line.getRefId());
            LotTransaction target = findTarget(
                    transactionsByHeader.getOrDefault(
                            source.getInvHeaderId(),
                            List.of()
                    ),
                    source.getRefCode()
            );
            if (target == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .lot_transaction_validate_invalid_transfer_pair
                );
            }
            ledger.add(WmsTransferExecution.completed(
                    context,
                    task,
                    line,
                    source.getInvHeaderId(),
                    target.getId(),
                    locations.get(execution.getActualLocationCode()).getId(),
                    locations.get(execution.getToLocationCode()).getId(),
                    execution.getActualQuantity(),
                    execution.getIdempotencyKey(),
                    execution.getComments()
            ));
        }

        executionRepo.saveAll(ledger);
        locationMovementService.move(context, task, ledger);
    }

    @Override
    public void postProcess(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> executedDeltas
    ) {
        Set<Long> sourceIds = executedDeltas.stream()
                .map(WmsTaskLine::getRefId)
                .collect(Collectors.toSet());
        Map<Long, List<WmsRequestFulfillment>> bySource;
        try (Stream<WmsRequestFulfillment> stream =
                     fulfillmentRepo.streamAllByCompanyIdAndLotTransactionIdIn(
                             context.getCompanyId(),
                             sourceIds
                     )) {
            bySource = stream
                    .filter(this::isExecutable)
                    .sorted(Comparator.comparing(WmsRequestFulfillment::getId))
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getLotTransactionId
                    ));
        }

        List<WmsRequestFulfillment> updates = new ArrayList<>();
        for (WmsTaskLine delta : executedDeltas) {
            BigDecimal remaining = safe(delta.getExecutedQuantity());
            for (WmsRequestFulfillment fulfillment :
                    bySource.getOrDefault(delta.getRefId(), List.of())) {
                BigDecimal available = safe(fulfillment.getClaimedQuantity())
                        .subtract(safe(fulfillment.getPickedQuantity()))
                        .max(BigDecimal.ZERO);
                BigDecimal executed = remaining.min(available);
                if (executed.compareTo(ApplicationConstants.EPSILON) < 0) {
                    continue;
                }
                fulfillment.setPickedQuantity(
                        safe(fulfillment.getPickedQuantity()).add(executed)
                );
                boolean completed = fulfillment.getPickedQuantity().compareTo(
                        safe(fulfillment.getClaimedQuantity())
                                .subtract(ApplicationConstants.EPSILON)
                ) >= 0;
                fulfillment.setState(completed
                        ? ApplicationConstants.WmsFulfillmentState.PICKED.name()
                        : ApplicationConstants.WmsFulfillmentState.PICKING.name());
                updates.add(fulfillment);
                remaining = remaining.subtract(executed);
            }
            if (remaining.compareTo(ApplicationConstants.EPSILON) >= 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_fulfillment_validate_exceed_remaining
                );
            }
        }
        fulfillmentRepo.saveAll(updates);
    }

    private Map<Long, LotTransaction> loadTransactions(
            RequestContext context,
            Collection<Long> ids
    ) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return lotTransactionRepo.findAllByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        Set.copyOf(ids)
                ).stream()
                .collect(Collectors.toMap(
                        LotTransaction::getId,
                        Function.identity()
                ));
    }

    private List<LotTransaction> loadTransactionsByHeaders(
            RequestContext context,
            Set<Long> headerIds
    ) {
        if (headerIds.isEmpty()) {
            return List.of();
        }
        try (Stream<LotTransaction> stream = lotTransactionRepo
                .streamAllByCompanyIdAndInvHeaderIdIn(
                        context.getCompanyId(),
                        headerIds
                )) {
            return stream.toList();
        }
    }

    private LotTransaction findTarget(
            List<LotTransaction> transactions,
            String refCode
    ) {
        return transactions.stream()
                .filter(transaction -> ApplicationConstants.TransferType.TARGET
                        .getValue().equals(transaction.getRefType()))
                .filter(transaction -> Objects.equals(
                        transaction.getRefCode(),
                        refCode
                ))
                .findFirst()
                .orElse(null);
    }

    private boolean isExecutable(WmsRequestFulfillment fulfillment) {
        return ApplicationConstants.TransactionType.TRN.getValue()
                .equals(fulfillment.getDocumentType())
                && Set.of(
                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                ApplicationConstants.WmsFulfillmentState.PICKED.name()
        ).contains(fulfillment.getState());
    }

    private String normalizeKey(String value) {
        return value != null && !value.isBlank() ? value.trim() : null;
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
