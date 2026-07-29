package com.xdp.inv.wms.request.service.outbound;

import com.xdp.inv.wms.request.service.allocation.WmsRequestAllocationService;

import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.request.dto.WmsOutboundCloseRequest;
import com.xdp.inv.wms.request.dto.WmsOutboundSummaryDTO;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsEnrichmentService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Đóng phần còn lại và đối soát toàn bộ vòng đời REQ-GI.
 */
@Service
@RequiredArgsConstructor
public class WmsOutboundLifecycleService {

    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final WmsRequestFulfillmentRepo fulfillmentRepo;
    private final ItemWarehouseAllocationRepo allocationRepo;
    private final WmsRequestAllocationService allocationService;
    private final WmsConfigService configService;
    private final WmsEnrichmentService enrichmentService;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;

    public WmsRequestHeaderDTO closePartial(
            RequestContext context,
            Long requestId,
            WmsOutboundCloseRequest request
    ) {
        if (request == null
                || request.getReason() == null
                || request.getReason().isBlank()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_required_reason
            );
        }
        return redisLockService.executeMultiLock(
                buildCloseLockKeys(context, requestId),
                () -> transactionTemplate.execute(status ->
                        closePartialLocked(context, requestId, request)
                ),
                2,
                100L
        );
    }

    @Transactional(readOnly = true)
    public WmsOutboundSummaryDTO getSummary(
            RequestContext context,
            Long requestId
    ) {
        WmsRequestHeader header = findOutboundRequest(context, requestId);
        List<WmsRequestLine> lines = loadLines(context, requestId);
        Set<Long> lineIds = lines.stream()
                .map(WmsRequestLine::getId)
                .collect(Collectors.toSet());

        List<WmsRequestFulfillment> fulfillments;
        try (Stream<WmsRequestFulfillment> stream = lineIds.isEmpty()
                ? Stream.empty()
                : fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(
                        context.getCompanyId(),
                        lineIds
                )) {
            fulfillments = stream.toList();
        }

        List<ItemWarehouseAllocation> allocations;
        try (Stream<ItemWarehouseAllocation> stream = allocationRepo
                .streamAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                        context.getCompanyId(),
                        ApplicationConstants.AllocationType.REQ_GI.getValue(),
                        requestId,
                        ApplicationConstants.STATUS_ACTIVE
                )) {
            allocations = stream.toList();
        }

        Map<Long, List<WmsRequestFulfillment>> fulfillmentByLine =
                fulfillments.stream().collect(Collectors.groupingBy(
                        WmsRequestFulfillment::getRequestLineId
                ));
        Map<Long, BigDecimal> reservedByLine = allocations.stream()
                .collect(Collectors.groupingBy(
                        ItemWarehouseAllocation::getTransactionId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                allocation -> safe(allocation.getReservedQuantity()),
                                BigDecimal::add
                        )
                ));

        List<WmsOutboundSummaryDTO.Line> lineSummaries = lines.stream()
                .map(line -> buildLineSummary(
                        line,
                        reservedByLine.getOrDefault(line.getId(), BigDecimal.ZERO),
                        fulfillmentByLine.getOrDefault(line.getId(), List.of())
                ))
                .toList();

        enrichmentService.enrichMasterDataCodes(context, lineSummaries);

        return WmsOutboundSummaryDTO.builder()
                .requestId(header.getId())
                .requestCode(header.getCode())
                .requestState(header.getState())
                .requestedQuantity(sumLines(
                        lineSummaries,
                        WmsOutboundSummaryDTO.Line::getRequestedQuantity
                ))
                .reservedQuantity(sumLines(
                        lineSummaries,
                        WmsOutboundSummaryDTO.Line::getReservedQuantity
                ))
                .claimedQuantity(sumLines(
                        lineSummaries,
                        WmsOutboundSummaryDTO.Line::getClaimedQuantity
                ))
                .pickedQuantity(sumLines(
                        lineSummaries,
                        WmsOutboundSummaryDTO.Line::getPickedQuantity
                ))
                .issuedQuantity(sumLines(
                        lineSummaries,
                        WmsOutboundSummaryDTO.Line::getIssuedQuantity
                ))
                .remainingToClaim(sumLines(
                        lineSummaries,
                        WmsOutboundSummaryDTO.Line::getRemainingToClaim
                ))
                .remainingToIssue(sumLines(
                        lineSummaries,
                        WmsOutboundSummaryDTO.Line::getRemainingToIssue
                ))
                .varianceQuantity(sumLines(
                        lineSummaries,
                        WmsOutboundSummaryDTO.Line::getVarianceQuantity
                ))
                .lines(lineSummaries)
                .build();
    }

    private WmsRequestHeaderDTO closePartialLocked(
            RequestContext context,
            Long requestId,
            WmsOutboundCloseRequest request
    ) {
        WmsRequestHeader header = findOutboundRequest(context, requestId);
        com.xdp.scm_inv.sdk.dto.TenantWmsConfig config = header.getWmsConfigData() != null
                && header.getWmsConfigData().containsKey(WmsConfigService.SNAPSHOT_KEY)
                ? configService.getWmsConfig(
                        context,
                        header.getWmsConfigData(),
                        header.getExpectedDate()
                )
                : configService.getWmsConfig(context);
        if (!config.isAllowPartialRequestClose()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_partial_close_disabled
            );
        }
        if (!Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                || !ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equals(header.getState())) {
            throw invalidRequest(requestId);
        }

        boolean active = fulfillmentRepo
                .existsByCompanyIdAndRequestHeaderIdAndStateIn(
                        context.getCompanyId(),
                        requestId,
                        Set.of(
                                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                                ApplicationConstants.WmsFulfillmentState.PICKING_PLANNED.name(),
                                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                                ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()
                        )
                );
        if (active) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_active_fulfillment
            );
        }

        List<WmsRequestLine> lines = loadLines(context, requestId);
        allocationService.releaseRemaining(context, header);

        BigDecimal requested = lines.stream()
                .map(WmsRequestLine::getReqQuantity)
                .map(this::safe)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal issued = lines.stream()
                .map(WmsRequestLine::getExecutedQuantity)
                .map(this::safe)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        header.closeRemaining(
                context,
                issued.compareTo(requested.subtract(ApplicationConstants.EPSILON)) >= 0,
                request.getReason()
        );
        return requestHeaderRepo.save(header).toDTO();
    }

    private WmsOutboundSummaryDTO.Line buildLineSummary(
            WmsRequestLine line,
            BigDecimal reserved,
            List<WmsRequestFulfillment> allFulfillments
    ) {
        List<WmsRequestFulfillment> effective = allFulfillments.stream()
                .filter(this::isEffective)
                .toList();
        List<WmsRequestFulfillment> giFulfillments = effective.stream()
                .filter(fulfillment -> ApplicationConstants.TransactionType.GI.getValue()
                        .equals(fulfillment.getDocumentType()))
                .toList();
        List<WmsRequestFulfillment> pickingFulfillments = effective.stream()
                .filter(fulfillment -> ApplicationConstants.WmsTaskType.PICKING.getCode()
                        .equals(fulfillment.getDocumentType()))
                .toList();
        BigDecimal requested = safe(line.getReqQuantity());
        BigDecimal claimed = sumFulfillments(
                giFulfillments,
                WmsRequestFulfillment::getClaimedQuantity
        );
        BigDecimal picked = sumFulfillments(
                pickingFulfillments.isEmpty() ? giFulfillments : pickingFulfillments,
                WmsRequestFulfillment::getPickedQuantity
        );
        BigDecimal issued = sumFulfillments(
                giFulfillments,
                WmsRequestFulfillment::getIssuedQuantity
        );
        BigDecimal variance = sumFulfillments(
                giFulfillments,
                WmsRequestFulfillment::getVarianceQuantity
        );

        return WmsOutboundSummaryDTO.Line.builder()
                .requestLineId(line.getId())
                .itemId(line.getItemId())
                .siteId(line.getSiteId())
                .warehouseId(line.getWarehouseId())
                .locationId(line.getLocationId())
                .lotId(line.getLotId())
                .unit(line.getUnit())
                .requestedQuantity(requested)
                .reservedQuantity(reserved)
                .claimedQuantity(claimed)
                .pickedQuantity(picked)
                .issuedQuantity(issued)
                .remainingToClaim(requested.subtract(claimed).max(BigDecimal.ZERO))
                .remainingToIssue(requested.subtract(issued).max(BigDecimal.ZERO))
                .varianceQuantity(variance)
                .fulfillments(effective.stream()
                        .map(this::buildFulfillmentSummary)
                        .toList())
                .build();
    }

    private WmsOutboundSummaryDTO.Fulfillment buildFulfillmentSummary(
            WmsRequestFulfillment fulfillment
    ) {
        return WmsOutboundSummaryDTO.Fulfillment.builder()
                .fulfillmentId(fulfillment.getId())
                .giHeaderId(fulfillment.getInvHeaderId())
                .giTransactionId(fulfillment.getInvTransactionId())
                .claimedQuantity(safe(fulfillment.getClaimedQuantity()))
                .pickedQuantity(safe(fulfillment.getPickedQuantity()))
                .issuedQuantity(safe(fulfillment.getIssuedQuantity()))
                .varianceQuantity(safe(fulfillment.getVarianceQuantity()))
                .varianceState(fulfillment.getVarianceState())
                .varianceReason(fulfillment.getVarianceReason())
                .state(fulfillment.getState())
                .build();
    }

    private List<String> buildCloseLockKeys(
            RequestContext context,
            Long requestId
    ) {
        Set<String> keys = new LinkedHashSet<>();
        keys.add(RedisLockService.LockKeyBuilder.wmsRequest(
                context.getCompanyId(),
                requestId
        ));
        loadLines(context, requestId).forEach(line -> keys.add(
                RedisLockService.LockKeyBuilder.itemWarehouse(
                        context.getCompanyId(),
                        line.getItemId(),
                        line.getSiteId(),
                        line.getWarehouseId(),
                        line.getLocationId()
                )
        ));
        return new ArrayList<>(keys);
    }

    private WmsRequestHeader findOutboundRequest(
            RequestContext context,
            Long requestId
    ) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(
                        context.getCompanyId(),
                        requestId
                )
                .orElseThrow(() -> invalidRequest(requestId));
        if (!ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(header.getType())) {
            throw invalidRequest(requestId);
        }
        return header;
    }

    private List<WmsRequestLine> loadLines(
            RequestContext context,
            Long requestId
    ) {
        try (Stream<WmsRequestLine> stream = requestLineRepo
                .streamAllByCompanyIdAndHeaderId(
                        context.getCompanyId(),
                        requestId
                )) {
            return stream.toList();
        }
    }

    private boolean isEffective(WmsRequestFulfillment fulfillment) {
        return !Set.of(
                ApplicationConstants.WmsFulfillmentState.CANCELLED.name(),
                ApplicationConstants.WmsFulfillmentState.RELEASED.name()
        ).contains(fulfillment.getState());
    }

    private BigDecimal sumLines(
            List<WmsOutboundSummaryDTO.Line> lines,
            Function<WmsOutboundSummaryDTO.Line, BigDecimal> getter
    ) {
        return lines.stream()
                .map(getter)
                .map(this::safe)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal sumFulfillments(
            List<WmsRequestFulfillment> fulfillments,
            Function<WmsRequestFulfillment, BigDecimal> getter
    ) {
        return fulfillments.stream()
                .map(getter)
                .map(this::safe)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BusinessException invalidRequest(Long requestId) {
        return new BusinessException(
                ApplicationConstants.ValidationCode
                        .wms_outbound_validate_invalid_request,
                requestId
        );
    }

    private BigDecimal safe(BigDecimal quantity) {
        return quantity == null ? BigDecimal.ZERO : quantity;
    }
}
