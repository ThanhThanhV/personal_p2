package com.xdp.inv.wms.request.service.outbound;

import com.xdp.inv.wms.request.service.allocation.WmsRequestAllocationService;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.request.dto.WmsOutboundDecisionRequest;
import com.xdp.inv.wms.request.dto.WmsOutboundVarianceDTO;
import com.xdp.inv.wms.request.dto.WmsOutboundVarianceRequest;
import com.xdp.inv.wms.request.model.WmsOutboundVariance;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsOutboundVarianceRepo;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Điều phối yêu cầu xuất thiếu/xuất vượt của một dòng GI tham chiếu REQ-GI.
 */
@Service
@RequiredArgsConstructor
public class WmsOutboundVarianceService {

    private final WmsRequestFulfillmentRepo fulfillmentRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final WmsOutboundVarianceRepo varianceRepo;
    private final InvHeaderRepo invHeaderRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final WmsTaskRepo taskRepo;
    private final WmsRequestAllocationService allocationService;
    private final WmsConfigService configService;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;

    public WmsOutboundVarianceDTO create(
            RequestContext context,
            Long fulfillmentId,
            WmsOutboundVarianceRequest request
    ) {
        validatePayload(request);
        WmsRequestFulfillment fulfillment = findFulfillment(context, fulfillmentId);

        return redisLockService.executeMultiLock(
                buildLockKeys(context, fulfillment),
                () -> transactionTemplate.execute(status ->
                        createLocked(context, fulfillmentId, request)
                ),
                2,
                100L
        );
    }

    public WmsOutboundVarianceDTO decide(
            RequestContext context,
            Long varianceId,
            WmsOutboundDecisionRequest request
    ) {
        if (request == null || request.getApproved() == null) {
            throw invalidVariance();
        }

        WmsOutboundVariance variance = findVariance(context, varianceId);
        WmsRequestFulfillment fulfillment = findFulfillment(
                context,
                variance.getFulfillmentId()
        );

        return redisLockService.executeMultiLock(
                buildLockKeys(context, fulfillment),
                () -> transactionTemplate.execute(status ->
                        decideLocked(context, varianceId, request)
                ),
                2,
                100L
        );
    }

    @Transactional(readOnly = true)
    public List<WmsOutboundVarianceDTO> list(
            RequestContext context,
            Long requestId
    ) {
        try (Stream<WmsOutboundVariance> stream = varianceRepo
                .streamAllByCompanyIdAndRequestHeaderIdOrderByCreateDateDesc(
                        context.getCompanyId(),
                        requestId
                )) {
            return stream.map(WmsOutboundVarianceDTO::from).toList();
        }
    }

    private WmsOutboundVarianceDTO createLocked(
            RequestContext context,
            Long fulfillmentId,
            WmsOutboundVarianceRequest request
    ) {
        WmsRequestFulfillment fulfillment = findFulfillment(context, fulfillmentId);
        validateMutableFulfillment(context, fulfillment);

        if (varianceRepo.existsByCompanyIdAndFulfillmentIdAndState(
                context.getCompanyId(),
                fulfillmentId,
                ApplicationConstants.WmsOutboundDecisionState.PENDING.getCode()
        )) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_pending_variance
            );
        }

        BigDecimal requestedQuantity = request.getRequestedIssueQuantity();
        BigDecimal claimedQuantity = safe(fulfillment.getClaimedQuantity());
        BigDecimal pickedQuantity = safe(fulfillment.getPickedQuantity());
        InvHeader giHeader = invHeaderRepo.findByCompanyIdAndId(
                        context.getCompanyId(),
                        fulfillment.getInvHeaderId()
                )
                .orElse(null);
        TenantWmsConfig config = giHeader != null
                && giHeader.getData() != null
                && giHeader.getData().containsKey(WmsConfigService.SNAPSHOT_KEY)
                ? configService.getWmsConfig(
                        context,
                        giHeader.getData(),
                        giHeader.getDocumentDate()
                )
                : configService.getWmsConfig(context);

        if (requestedQuantity.subtract(claimedQuantity).abs()
                .compareTo(ApplicationConstants.EPSILON) < 0) {
            throw invalidVariance();
        }

        if (requestedQuantity.compareTo(claimedQuantity) > 0
                && !ApplicationConstants.WmsOverIssuePolicy.ALLOW_WITH_APPROVAL
                .getCode()
                .equalsIgnoreCase(config.getOverIssuePolicy())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_over_issue_disabled
            );
        }

        if (requestedQuantity.compareTo(claimedQuantity) < 0
                && !config.isAllowPartialIssue()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_partial_issue_disabled
            );
        }

        if (requestedQuantity.compareTo(
                pickedQuantity.subtract(ApplicationConstants.EPSILON)
        ) < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_quantity_below_picked,
                    pickedQuantity
            );
        }

        WmsOutboundVariance variance = varianceRepo.save(
                WmsOutboundVariance.pending(
                        context,
                        fulfillment,
                        requestedQuantity,
                        request.getReason()
                )
        );
        return WmsOutboundVarianceDTO.from(variance);
    }

    private WmsOutboundVarianceDTO decideLocked(
            RequestContext context,
            Long varianceId,
            WmsOutboundDecisionRequest request
    ) {
        WmsOutboundVariance variance = findVariance(context, varianceId);
        if (!ApplicationConstants.WmsOutboundDecisionState.PENDING.getCode()
                .equals(variance.getState())) {
            throw invalidVariance();
        }

        if (!Boolean.TRUE.equals(request.getApproved())) {
            variance.decide(
                    context,
                    ApplicationConstants.WmsOutboundDecisionState.REJECTED,
                    request.getReason()
            );
            return WmsOutboundVarianceDTO.from(varianceRepo.save(variance));
        }

        WmsRequestFulfillment fulfillment = findFulfillment(
                context,
                variance.getFulfillmentId()
        );
        validateMutableFulfillment(context, fulfillment);

        BigDecimal requestedQuantity = variance.getRequestedIssueQuantity();
        if (requestedQuantity.compareTo(
                safe(fulfillment.getPickedQuantity())
                        .subtract(ApplicationConstants.EPSILON)
        ) < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_quantity_below_picked,
                    fulfillment.getPickedQuantity()
            );
        }

        allocationService.adjustVarianceClaim(
                context,
                fulfillment,
                requestedQuantity
        );
        adjustTransactionAndPicking(context, fulfillment, requestedQuantity);

        fulfillment.approveVariance(
                context,
                requestedQuantity,
                variance.getVarianceQuantity(),
                variance.getReason()
        );
        fulfillmentRepo.save(fulfillment);

        variance.decide(
                context,
                ApplicationConstants.WmsOutboundDecisionState.APPROVED,
                request.getReason()
        );
        return WmsOutboundVarianceDTO.from(varianceRepo.save(variance));
    }

    private void adjustTransactionAndPicking(
            RequestContext context,
            WmsRequestFulfillment fulfillment,
            BigDecimal requestedQuantity
    ) {
        InvTransaction transaction = invTransactionRepo.findByCompanyIdAndId(
                        context.getCompanyId(),
                        fulfillment.getInvTransactionId()
                )
                .orElseThrow(this::invalidVariance);
        transaction.adjustPendingQuantity(context, requestedQuantity);
        invTransactionRepo.save(transaction);

        List<WmsTaskLine> taskLines;
        try (Stream<WmsTaskLine> stream = taskLineRepo
                .streamAllByCompanyIdAndRefIdIn(
                        context.getCompanyId(),
                        Set.of(fulfillment.getInvTransactionId())
                )) {
            taskLines = new ArrayList<>(stream
                    .filter(line -> !ApplicationConstants.WmsTaskState.CANCELLED
                            .getCode()
                            .equals(line.getState()))
                    .toList());
        }

        if (taskLines.isEmpty()) {
            return;
        }

        BigDecimal executed = taskLines.stream()
                .map(WmsTaskLine::getExecutedQuantity)
                .map(this::safe)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (requestedQuantity.compareTo(
                executed.subtract(ApplicationConstants.EPSILON)
        ) < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_quantity_below_picked,
                    executed
            );
        }

        // Mỗi GI transaction chỉ có một picking line hiệu lực theo hợp đồng Phase 3.
        WmsTaskLine taskLine = taskLines.get(0);
        taskLine.adjustPlannedQuantity(context, requestedQuantity);
        taskLineRepo.save(taskLine);
        refreshTaskState(context, taskLines);
    }

    private void refreshTaskState(
            RequestContext context,
            List<WmsTaskLine> affectedLines
    ) {
        Set<Long> taskIds = affectedLines.stream()
                .map(WmsTaskLine::getTaskId)
                .collect(java.util.stream.Collectors.toSet());
        List<WmsTask> tasks;
        try (Stream<WmsTask> stream = taskRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(),
                taskIds
        )) {
            tasks = stream.toList();
        }

        for (WmsTask task : tasks) {
            List<WmsTaskLine> allLines;
            try (Stream<WmsTaskLine> stream = taskLineRepo
                    .streamAllByCompanyIdAndTaskId(
                            context.getCompanyId(),
                            task.getId()
                    )) {
                allLines = stream.toList();
            }
            boolean completed = allLines.stream().allMatch(line ->
                    ApplicationConstants.WmsTaskState.COMPLETED.getCode()
                            .equals(line.getState())
            );
            task.setState(completed
                    ? ApplicationConstants.WmsTaskState.COMPLETED.getCode()
                    : ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
            task.setUpdateBy(context.getRequester());
            task.setModifiedDate(context.getRequestTime());
        }
        taskRepo.saveAll(tasks);
    }

    private void validateMutableFulfillment(
            RequestContext context,
            WmsRequestFulfillment fulfillment
    ) {
        if (!ApplicationConstants.TransactionType.GI.getValue()
                .equals(fulfillment.getDocumentType())) {
            throw invalidVariance();
        }
        if (!Set.of(
                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                ApplicationConstants.WmsFulfillmentState.PICKED.name()
        ).contains(fulfillment.getState())) {
            throw invalidVariance();
        }

        InvHeader header = invHeaderRepo.findByCompanyIdAndId(
                        context.getCompanyId(),
                        fulfillment.getInvHeaderId()
                )
                .orElseThrow(this::invalidVariance);
        if (!header.isPendingGoodsIssue() || !header.isWmsRequestSource()) {
            throw invalidVariance();
        }
    }

    private List<String> buildLockKeys(
            RequestContext context,
            WmsRequestFulfillment fulfillment
    ) {
        WmsRequestLine line = requestLineRepo.findById(fulfillment.getRequestLineId())
                .filter(value -> Objects.equals(
                        value.getCompanyId(),
                        context.getCompanyId()
                ))
                .orElseThrow(this::invalidVariance);

        Set<String> keys = new LinkedHashSet<>();
        keys.add(RedisLockService.LockKeyBuilder.wmsRequest(
                context.getCompanyId(),
                fulfillment.getRequestHeaderId()
        ));
        keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(
                context.getCompanyId(),
                line.getItemId(),
                line.getSiteId(),
                line.getWarehouseId(),
                line.getLocationId()
        ));
        return new ArrayList<>(keys);
    }

    private WmsRequestFulfillment findFulfillment(
            RequestContext context,
            Long fulfillmentId
    ) {
        return fulfillmentRepo.findByCompanyIdAndId(
                        context.getCompanyId(),
                        fulfillmentId
                )
                .orElseThrow(this::invalidVariance);
    }

    private WmsOutboundVariance findVariance(
            RequestContext context,
            Long varianceId
    ) {
        return varianceRepo.findByCompanyIdAndId(
                        context.getCompanyId(),
                        varianceId
                )
                .orElseThrow(this::invalidVariance);
    }

    private void validatePayload(WmsOutboundVarianceRequest request) {
        if (request == null
                || request.getRequestedIssueQuantity() == null
                || request.getRequestedIssueQuantity().signum() <= 0) {
            throw invalidVariance();
        }
        if (request.getReason() == null || request.getReason().isBlank()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_required_reason
            );
        }
    }

    private BusinessException invalidVariance() {
        return new BusinessException(
                ApplicationConstants.ValidationCode
                        .wms_outbound_validate_invalid_variance
        );
    }

    private BigDecimal safe(BigDecimal quantity) {
        return quantity == null ? BigDecimal.ZERO : quantity;
    }
}
