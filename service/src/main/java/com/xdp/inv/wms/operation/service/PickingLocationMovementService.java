package com.xdp.inv.wms.operation.service;

import com.xdp.inv.handler.sync_calculation.common.ItemLocationCalculationProcessor;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingExecutionCode;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionCodeRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class PickingLocationMovementService {

    private final WmsPickingExecutionRepo executionRepo;
    private final WmsPickingExecutionCodeRepo executionCodeRepo;
    private final WmsPickingIssueLinkRepo issueLinkRepo;
    private final ItemLocationCalculationProcessor itemLocationCalculationProcessor;

    @Transactional
    public void moveToStaging(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> movementLines
    ) {
        itemLocationCalculationProcessor.processTaskLocationStock(
                context,
                task,
                movementLines
        );
    }

    @Transactional
    public void dispatch(RequestContext context, Long invHeaderId, String giCode) {
        List<WmsPickingExecution> executions = loadPickedExecutions(context, invHeaderId);

        if (executions.isEmpty()) {
            dispatchRequestPicking(context, invHeaderId, giCode);
            return;
        }

        WmsTask dispatchTask = WmsTask.movementReference(
                context.getCompanyId(),
                giCode
        );

        List<WmsTaskLine> dispatchLines = executions.stream()
                .map(execution -> {
                    WmsTaskLine line = WmsTaskLine.pickingMovement(
                            execution,
                            ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                                    .equals(execution.getLocationMode())
                                    ? execution.getTargetLocationId()
                                    : execution.getSourceLocationId(),
                            null
                    );
                    line.setRefHeaderCode(giCode);
                    return line;
                })
                .toList();

        itemLocationCalculationProcessor.decreaseTaskLocationStock(
                context,
                dispatchTask,
                dispatchLines
        );

        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        executions.forEach(execution -> {
            execution.setIssuedQuantity(execution.getQuantity());
            execution.setState(ApplicationConstants.WmsFulfillmentState.ISSUED.name());
            execution.setUpdateBy(context.getRequester());
            execution.setModifiedDate(now);
        });
        executionRepo.saveAll(executions);
        updateExecutionCodeState(
                context,
                executions,
                ApplicationConstants.WmsFulfillmentState.ISSUED.name(),
                now
        );
    }

    private void dispatchRequestPicking(
            RequestContext context,
            Long invHeaderId,
            String giCode
    ) {
        List<WmsPickingIssueLink> links;
        try (Stream<WmsPickingIssueLink> stream = issueLinkRepo
                .streamAllByCompanyIdAndInvHeaderId(
                        context.getCompanyId(),
                        invHeaderId
                )) {
            links = stream
                    .filter(link -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE,
                            link.getStatus()
                    ))
                    .toList();
        }
        Set<Long> executionIds = links.stream()
                .map(WmsPickingIssueLink::getPickingExecutionId)
                .collect(Collectors.toSet());
        if (executionIds.isEmpty()) {
            return;
        }

        Map<Long, WmsPickingExecution> executionById;
        try (Stream<WmsPickingExecution> stream = executionRepo
                .streamAllByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        executionIds
                )) {
            executionById = stream.collect(Collectors.toMap(
                    WmsPickingExecution::getId,
                    Function.identity()
            ));
        }

        WmsTask dispatchTask = WmsTask.movementReference(
                context.getCompanyId(),
                giCode
        );
        List<WmsTaskLine> dispatchLines = links.stream()
                .map(link -> {
                    WmsPickingExecution execution = executionById.get(
                            link.getPickingExecutionId()
                    );
                    if (execution == null) {
                        return null;
                    }
                    WmsTaskLine line = WmsTaskLine.pickingMovement(
                            execution,
                            ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                                    .equals(execution.getLocationMode())
                                    ? execution.getTargetLocationId()
                                    : execution.getSourceLocationId(),
                            null
                    );
                    line.setQuantity(link.getQuantity());
                    line.setExecutedQuantity(link.getQuantity());
                    line.setRefHeaderCode(giCode);
                    line.setRefId(link.getInvTransactionId());
                    return line;
                })
                .filter(Objects::nonNull)
                .toList();

        itemLocationCalculationProcessor.decreaseTaskLocationStock(
                context,
                dispatchTask,
                dispatchLines
        );

        Map<Long, BigDecimal> issuedByExecution = links.stream()
                .collect(Collectors.groupingBy(
                        WmsPickingIssueLink::getPickingExecutionId,
                        Collectors.mapping(
                                WmsPickingIssueLink::getQuantity,
                                Collectors.reducing(BigDecimal.ZERO, this::safeAdd)
                        )
                ));
        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        List<WmsPickingExecution> issuedExecutions = executionById.values().stream().toList();
        issuedExecutions.forEach(execution -> {
            BigDecimal issued = safe(execution.getIssuedQuantity())
                    .add(issuedByExecution.getOrDefault(execution.getId(), BigDecimal.ZERO));
            execution.setIssuedQuantity(issued);
            execution.setState(issued.compareTo(safe(execution.getQuantity())) >= 0
                    ? ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                    : ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name());
            execution.setUpdateBy(context.getRequester());
            execution.setModifiedDate(now);
        });
        executionRepo.saveAll(issuedExecutions);

        issuedExecutions.stream()
                .collect(Collectors.groupingBy(WmsPickingExecution::getState))
                .forEach((state, stateExecutions) -> updateExecutionCodeState(
                        context,
                        stateExecutions,
                        state,
                        now
                ));
    }

    @Transactional
    public void putBack(RequestContext context, Long invHeaderId, String giCode) {
        List<WmsPickingExecution> executions = loadPickedExecutions(context, invHeaderId);

        if (executions.isEmpty()) {
            return;
        }

        WmsTask putBackTask = WmsTask.movementReference(
                context.getCompanyId(),
                giCode
        );

        List<WmsTaskLine> stagingLines = executions.stream()
                .filter(execution -> ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                        .equals(execution.getLocationMode()))
                .map(execution -> WmsTaskLine.pickingMovement(
                        execution,
                        execution.getTargetLocationId(),
                        execution.getSourceLocationId()
                ))
                .toList();

        if (!stagingLines.isEmpty()) {
            itemLocationCalculationProcessor.processTaskLocationStock(
                    context,
                    putBackTask,
                    stagingLines
            );
        }

        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        executions.forEach(execution -> {
            execution.setState(ApplicationConstants.WmsFulfillmentState.CANCELLED.name());
            execution.setUpdateBy(context.getRequester());
            execution.setModifiedDate(now);
        });
        executionRepo.saveAll(executions);
        updateExecutionCodeState(
                context,
                executions,
                ApplicationConstants.WmsFulfillmentState.CANCELLED.name(),
                now
        );
    }

    private List<WmsPickingExecution> loadPickedExecutions(
            RequestContext context,
            Long invHeaderId
    ) {
        try (Stream<WmsPickingExecution> stream = executionRepo
                .streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                        context.getCompanyId(),
                        invHeaderId,
                        Set.of(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                )) {
            return stream.toList();
        }
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private BigDecimal safeAdd(BigDecimal left, BigDecimal right) {
        return safe(left).add(safe(right));
    }

    private void updateExecutionCodeState(
            RequestContext context,
            List<WmsPickingExecution> executions,
            String state,
            Instant now
    ) {
        Set<Long> executionIds = executions.stream()
                .map(WmsPickingExecution::getId)
                .collect(java.util.stream.Collectors.toSet());

        if (executionIds.isEmpty()) {
            return;
        }

        List<WmsPickingExecutionCode> codes;
        try (Stream<WmsPickingExecutionCode> stream = executionCodeRepo
                .streamAllByCompanyIdAndExecutionIdIn(
                        context.getCompanyId(),
                        executionIds
                )) {
            codes = stream.toList();
        }

        codes.forEach(code -> {
            code.setState(state);
            code.setUpdateBy(context.getRequester());
            code.setModifiedDate(now);
        });
        executionCodeRepo.saveAll(codes);
    }

}
