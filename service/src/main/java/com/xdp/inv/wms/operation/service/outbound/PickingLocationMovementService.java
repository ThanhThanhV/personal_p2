package com.xdp.inv.wms.operation.service.outbound;

import com.xdp.inv.handler.sync_calculation.common.ItemLocationCalculationProcessor;
import com.xdp.inv.service.LotExpiryValidationService;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingExecutionCode;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionCodeRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.function.Function;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Di chuyển tồn vật lý từ Picking sang staging và ghi nhận dispatch GI.
 * Dispatch kiểm tra lại HSD của lô execution trước khi trừ tồn; put-back/recovery
 * giữ luồng hoàn hàng hiện hữu để xử lý được cả lô đã hết hạn sau khi Picking.
 */
@Service
@RequiredArgsConstructor
public class PickingLocationMovementService {

    private final WmsPickingExecutionRepo executionRepo;
    private final WmsPickingExecutionCodeRepo executionCodeRepo;
    private final WmsPickingIssueLinkRepo issueLinkRepo;
    private final ItemLocationCalculationProcessor itemLocationCalculationProcessor;
    private final LotExpiryValidationService expiryValidation;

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
                .filter(this::usesPhysicalDispatch)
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

        // Kiem tra ca nguon chinh thuc CONFIRM_ONLY du khong co movement vi tri.
        expiryValidation.requireUsable(context, executions.stream()
                .map(WmsPickingExecution::getLotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        if (!dispatchLines.isEmpty()) {
            itemLocationCalculationProcessor.decreaseTaskLocationStock(context, dispatchTask, dispatchLines);
        }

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
                    if (execution == null || !usesPhysicalDispatch(execution)) {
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

        // Guard lo tren execution da claim, bao gom nguon khong ghi item_location.
        expiryValidation.requireUsable(context, executionById.values().stream()
                .map(WmsPickingExecution::getLotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        if (!dispatchLines.isEmpty()) {
            itemLocationCalculationProcessor.decreaseTaskLocationStock(context, dispatchTask, dispatchLines);
        }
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
                .filter(execution -> !PickingStockSource.isOfficial(execution.getStockSource()))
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

        List<WmsTaskLine> officialStaging = executions.stream()
                .filter(execution -> PickingStockSource.isOfficial(execution.getStockSource()))
                .filter(execution -> ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                        .equals(execution.getLocationMode()))
                .map(execution -> WmsTaskLine.pickingMovement(execution, execution.getTargetLocationId(), null))
                .toList();
        if (!officialStaging.isEmpty()) {
            itemLocationCalculationProcessor.decreaseTaskLocationStock(context, putBackTask, officialStaging);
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

    private boolean usesPhysicalDispatch(WmsPickingExecution execution) {
        return !PickingStockSource.isOfficial(execution.getStockSource())
                || ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                        .equals(execution.getLocationMode());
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

    private void updateExecutionCodeState(
            RequestContext context,
            List<WmsPickingExecution> executions,
            String state,
            Instant now
    ) {
        Set<Long> executionIds = executions.stream()
                .map(WmsPickingExecution::getId)
                .collect(Collectors.toSet());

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
