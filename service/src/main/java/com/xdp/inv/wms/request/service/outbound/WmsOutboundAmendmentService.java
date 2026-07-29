package com.xdp.inv.wms.request.service.outbound;

import com.xdp.inv.wms.request.service.allocation.WmsRequestAllocationService;

import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.service.WmsEnrichmentService;
import com.xdp.inv.wms.request.dto.WmsOutboundAmendmentDTO;
import com.xdp.inv.wms.request.dto.WmsOutboundAmendmentRequest;
import com.xdp.inv.wms.request.dto.WmsOutboundDecisionRequest;
import com.xdp.inv.wms.request.model.WmsOutboundAmendment;
import com.xdp.inv.wms.request.model.WmsOutboundAmendmentLine;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsOutboundAmendmentLineRepo;
import com.xdp.inv.wms.request.repository.WmsOutboundAmendmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Điều phối phiên bản điều chỉnh của yêu cầu xuất kho đã duyệt.
 */
@Service
@RequiredArgsConstructor
public class WmsOutboundAmendmentService {

    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final WmsRequestFulfillmentRepo fulfillmentRepo;
    private final WmsOutboundAmendmentRepo amendmentRepo;
    private final WmsOutboundAmendmentLineRepo amendmentLineRepo;
    private final WmsRequestAllocationService allocationService;
    private final WmsEnrichmentService enrichmentService;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;

    public WmsOutboundAmendmentDTO create(
            RequestContext context,
            Long requestId,
            WmsOutboundAmendmentRequest request
    ) {
        validatePayload(request);

        WmsOutboundAmendmentDTO result = redisLockService.executeMultiLock(
                buildMutationLockKeys(context, requestId, request.getLines()),
                () -> transactionTemplate.execute(status ->
                        createLocked(context, requestId, request)
                ),
                2,
                100L
        );
        enrichmentService.enrichMasterDataCodes(context, result.getLines());
        return result;
    }

    public WmsOutboundAmendmentDTO decide(
            RequestContext context,
            Long amendmentId,
            WmsOutboundDecisionRequest request
    ) {
        if (request == null || request.getApproved() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_invalid_amendment
            );
        }

        WmsOutboundAmendment amendment = findAmendment(context, amendmentId);
        List<WmsOutboundAmendmentLine> amendmentLines = loadAmendmentLines(
                context,
                amendmentId
        );

        WmsOutboundAmendmentDTO result = redisLockService.executeMultiLock(
                buildDecisionLockKeys(context, amendment, amendmentLines),
                () -> transactionTemplate.execute(status ->
                        decideLocked(context, amendmentId, request)
                ),
                2,
                100L
        );
        enrichmentService.enrichMasterDataCodes(context, result.getLines());
        return result;
    }

    @Transactional(readOnly = true)
    public List<WmsOutboundAmendmentDTO> list(
            RequestContext context,
            Long requestId
    ) {
        List<WmsOutboundAmendment> amendments;
        try (Stream<WmsOutboundAmendment> stream = amendmentRepo
                .streamAllByCompanyIdAndRequestHeaderIdOrderByVersionNoDesc(
                        context.getCompanyId(),
                        requestId
                )) {
            amendments = stream.toList();
        }

        Set<Long> amendmentIds = amendments.stream()
                .map(WmsOutboundAmendment::getId)
                .collect(Collectors.toSet());
        Map<Long, List<WmsOutboundAmendmentLine>> linesByAmendment;

        try (Stream<WmsOutboundAmendmentLine> stream = amendmentIds.isEmpty()
                ? Stream.empty()
                : amendmentLineRepo.streamAllByCompanyIdAndAmendmentIdIn(
                        context.getCompanyId(), amendmentIds)) {
            linesByAmendment = stream.collect(Collectors.groupingBy(
                    WmsOutboundAmendmentLine::getAmendmentId
            ));
        }

        List<WmsOutboundAmendmentDTO> result = amendments.stream()
                .map(amendment -> WmsOutboundAmendmentDTO.from(
                        amendment,
                        linesByAmendment.getOrDefault(amendment.getId(), List.of())
                ))
                .toList();

        enrichmentService.enrichMasterDataCodes(
                context,
                result.stream().flatMap(value -> value.getLines().stream()).toList()
        );
        return result;
    }

    private WmsOutboundAmendmentDTO createLocked(
            RequestContext context,
            Long requestId,
            WmsOutboundAmendmentRequest request
    ) {
        WmsRequestHeader header = findMutableOutboundRequest(context, requestId);

        boolean pendingExists = amendmentRepo
                .existsByCompanyIdAndRequestHeaderIdAndState(
                        context.getCompanyId(),
                        requestId,
                        ApplicationConstants.WmsOutboundDecisionState.PENDING.getCode()
                );
        if (pendingExists) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_pending_amendment
            );
        }

        Map<Long, WmsRequestLine> lineById = loadRequestLines(context, requestId)
                .stream()
                .collect(Collectors.toMap(
                        WmsRequestLine::getId,
                        Function.identity()
                ));
        Map<Long, BigDecimal> claimedByLine = loadClaimedByLine(
                context,
                lineById.keySet()
        );

        Integer nextVersion = amendmentRepo.findMaxVersionNo(
                context.getCompanyId(),
                requestId
        ) + 1;
        WmsOutboundAmendment amendment = amendmentRepo.save(
                WmsOutboundAmendment.pending(
                        context,
                        requestId,
                        nextVersion,
                        request.getReason()
                )
        );

        List<WmsOutboundAmendmentLine> amendmentLines = new ArrayList<>();
        Set<Long> existingLineIds = new LinkedHashSet<>();

        for (WmsOutboundAmendmentRequest.Line requestedLine : request.getLines()) {
            validateRequestedQuantity(requestedLine);

            if (requestedLine.getRequestLineId() != null) {
                if (!existingLineIds.add(requestedLine.getRequestLineId())) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode
                                    .wms_outbound_validate_invalid_amendment
                    );
                }

                WmsRequestLine source = lineById.get(requestedLine.getRequestLineId());
                if (source == null) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode
                                    .wms_request_line_validate_not_found_id,
                            requestedLine.getRequestLineId()
                    );
                }

                BigDecimal minimum = claimedByLine.getOrDefault(
                        source.getId(),
                        BigDecimal.ZERO
                ).max(safe(source.getExecutedQuantity()));

                if (requestedLine.getNewQuantity().compareTo(
                        minimum.subtract(ApplicationConstants.EPSILON)
                ) < 0) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode
                                    .wms_outbound_validate_quantity_below_claimed,
                            source.getId(),
                            minimum
                    );
                }

                amendmentLines.add(WmsOutboundAmendmentLine.existing(
                        context,
                        amendment,
                        source,
                        requestedLine.getNewQuantity(),
                        requestedLine.getDescription()
                ));
                continue;
            }

            validateNewLine(requestedLine);
            amendmentLines.add(WmsOutboundAmendmentLine.newLine(
                    context,
                    amendment,
                    requestedLine.getItemId(),
                    requestedLine.getSiteId(),
                    requestedLine.getWarehouseId(),
                    requestedLine.getLocationId(),
                    requestedLine.getLotId(),
                    requestedLine.getUnit(),
                    requestedLine.getNewQuantity(),
                    requestedLine.getDescription()
            ));
        }

        boolean changed = amendmentLines.stream().anyMatch(line ->
                line.getDeltaQuantity().abs().compareTo(ApplicationConstants.EPSILON) >= 0
        );
        if (!changed) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_invalid_amendment
            );
        }

        amendmentLineRepo.saveAll(amendmentLines);
        return WmsOutboundAmendmentDTO.from(amendment, amendmentLines);
    }

    private WmsOutboundAmendmentDTO decideLocked(
            RequestContext context,
            Long amendmentId,
            WmsOutboundDecisionRequest request
    ) {
        WmsOutboundAmendment amendment = findAmendment(context, amendmentId);
        if (!ApplicationConstants.WmsOutboundDecisionState.PENDING.getCode()
                .equals(amendment.getState())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_invalid_amendment
            );
        }

        List<WmsOutboundAmendmentLine> amendmentLines = loadAmendmentLines(
                context,
                amendmentId
        );

        if (!Boolean.TRUE.equals(request.getApproved())) {
            amendment.decide(
                    context,
                    ApplicationConstants.WmsOutboundDecisionState.REJECTED,
                    request.getReason()
            );
            amendmentRepo.save(amendment);
            return WmsOutboundAmendmentDTO.from(amendment, amendmentLines);
        }

        WmsRequestHeader header = findMutableOutboundRequest(
                context,
                amendment.getRequestHeaderId()
        );
        List<WmsRequestLine> existingLines = loadRequestLines(
                context,
                header.getId()
        );
        Map<Long, WmsRequestLine> lineById = existingLines.stream()
                .collect(Collectors.toMap(
                        WmsRequestLine::getId,
                        Function.identity()
                ));
        Map<Long, BigDecimal> oldQuantityByLine = existingLines.stream()
                .collect(Collectors.toMap(
                        WmsRequestLine::getId,
                        line -> safe(line.getReqQuantity())
                ));
        Map<Long, BigDecimal> claimedByLine = loadClaimedByLine(
                context,
                lineById.keySet()
        );

        List<NewLinePair> newLinePairs = new ArrayList<>();

        for (WmsOutboundAmendmentLine amendmentLine : amendmentLines) {
            if (amendmentLine.getRequestLineId() == null) {
                WmsRequestLine newLine = WmsRequestLine.fromAmendment(
                        context,
                        header,
                        amendmentLine
                );
                newLinePairs.add(new NewLinePair(amendmentLine, newLine));
                continue;
            }

            WmsRequestLine line = lineById.get(amendmentLine.getRequestLineId());
            if (line == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_request_line_validate_not_found_id,
                        amendmentLine.getRequestLineId()
                );
            }

            BigDecimal minimum = claimedByLine.getOrDefault(
                    line.getId(),
                    BigDecimal.ZERO
            ).max(safe(line.getExecutedQuantity()));
            if (amendmentLine.getNewQuantity().compareTo(
                    minimum.subtract(ApplicationConstants.EPSILON)
            ) < 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_outbound_validate_quantity_below_claimed,
                        line.getId(),
                        minimum
                );
            }

            line.setReqQuantity(amendmentLine.getNewQuantity());
        }

        List<WmsRequestLine> newLines = newLinePairs.stream()
                .map(NewLinePair::requestLine)
                .toList();
        requestLineRepo.saveAll(existingLines);
        List<WmsRequestLine> savedNewLines = requestLineRepo.saveAll(newLines);

        for (int index = 0; index < newLinePairs.size(); index++) {
            NewLinePair pair = newLinePairs.get(index);
            WmsRequestLine savedLine = savedNewLines.get(index);
            pair.amendmentLine().setRequestLineId(savedLine.getId());
            oldQuantityByLine.put(savedLine.getId(), BigDecimal.ZERO);
        }
        amendmentLineRepo.saveAll(amendmentLines);

        allocationService.applyQuantityChanges(
                context,
                header,
                oldQuantityByLine
        );

        refreshRequestState(header, existingLines, savedNewLines);
        requestHeaderRepo.save(header);

        amendment.decide(
                context,
                ApplicationConstants.WmsOutboundDecisionState.APPROVED,
                request.getReason()
        );
        amendmentRepo.save(amendment);
        return WmsOutboundAmendmentDTO.from(amendment, amendmentLines);
    }

    private void refreshRequestState(
            WmsRequestHeader header,
            List<WmsRequestLine> existingLines,
            List<WmsRequestLine> newLines
    ) {
        BigDecimal requested = Stream.concat(
                        existingLines.stream(),
                        newLines.stream()
                )
                .map(WmsRequestLine::getReqQuantity)
                .map(this::safe)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal issued = Stream.concat(
                        existingLines.stream(),
                        newLines.stream()
                )
                .map(WmsRequestLine::getExecutedQuantity)
                .map(this::safe)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        header.setState(issued.compareTo(
                requested.subtract(ApplicationConstants.EPSILON)
        ) >= 0
                ? ApplicationConstants.WmsRequestState.COMPLETED.getCode()
                : ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode());
    }

    private Map<Long, BigDecimal> loadClaimedByLine(
            RequestContext context,
            Set<Long> lineIds
    ) {
        if (lineIds.isEmpty()) {
            return Map.of();
        }

        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndRequestLineIdIn(
                        context.getCompanyId(),
                        lineIds
                )) {
            return stream
                    .filter(this::isEffectiveFulfillment)
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getRequestLineId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    fulfillment -> safe(
                                            fulfillment.getClaimedQuantity()
                                    ),
                                    BigDecimal::add
                            )
                    ));
        }
    }

    private boolean isEffectiveFulfillment(WmsRequestFulfillment fulfillment) {
        return !Set.of(
                ApplicationConstants.WmsFulfillmentState.CANCELLED.name(),
                ApplicationConstants.WmsFulfillmentState.RELEASED.name()
        ).contains(fulfillment.getState());
    }

    private List<String> buildMutationLockKeys(
            RequestContext context,
            Long requestId,
            List<WmsOutboundAmendmentRequest.Line> requestedLines
    ) {
        List<WmsRequestLine> existingLines = loadRequestLines(context, requestId);
        Set<String> keys = new LinkedHashSet<>();
        keys.add(RedisLockService.LockKeyBuilder.wmsRequest(
                context.getCompanyId(),
                requestId
        ));

        existingLines.forEach(line -> addStockLock(context, keys, line));
        requestedLines.stream()
                .filter(line -> line.getRequestLineId() == null)
                .forEach(line -> keys.add(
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

    private List<String> buildDecisionLockKeys(
            RequestContext context,
            WmsOutboundAmendment amendment,
            List<WmsOutboundAmendmentLine> amendmentLines
    ) {
        Set<String> keys = new LinkedHashSet<>();
        keys.add(RedisLockService.LockKeyBuilder.wmsRequest(
                context.getCompanyId(),
                amendment.getRequestHeaderId()
        ));
        amendmentLines.forEach(line -> keys.add(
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

    private void addStockLock(
            RequestContext context,
            Set<String> keys,
            WmsRequestLine line
    ) {
        keys.add(RedisLockService.LockKeyBuilder.itemWarehouse(
                context.getCompanyId(),
                line.getItemId(),
                line.getSiteId(),
                line.getWarehouseId(),
                line.getLocationId()
        ));
    }

    private List<WmsRequestLine> loadRequestLines(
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

    private List<WmsOutboundAmendmentLine> loadAmendmentLines(
            RequestContext context,
            Long amendmentId
    ) {
        try (Stream<WmsOutboundAmendmentLine> stream = amendmentLineRepo
                .streamAllByCompanyIdAndAmendmentId(
                        context.getCompanyId(),
                        amendmentId
                )) {
            return stream.toList();
        }
    }

    private WmsRequestHeader findMutableOutboundRequest(
            RequestContext context,
            Long requestId
    ) {
        WmsRequestHeader header = requestHeaderRepo
                .findByCompanyIdAndId(context.getCompanyId(), requestId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_request_validate_not_found_data,
                        requestId
                ));

        boolean valid = ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(header.getType())
                && Objects.equals(
                        header.getStatus(),
                        ApplicationConstants.STATUS_APPROVED
                )
                && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equals(header.getState());

        if (!valid) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_invalid_request,
                    requestId
            );
        }
        return header;
    }

    private WmsOutboundAmendment findAmendment(
            RequestContext context,
            Long amendmentId
    ) {
        return amendmentRepo.findByCompanyIdAndId(
                        context.getCompanyId(),
                        amendmentId
                )
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_outbound_validate_invalid_amendment,
                        amendmentId
                ));
    }

    private void validatePayload(WmsOutboundAmendmentRequest request) {
        if (request == null
                || request.getReason() == null
                || request.getReason().isBlank()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_required_reason
            );
        }
        if (request.getLines() == null || request.getLines().isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_invalid_amendment
            );
        }
    }

    private void validateRequestedQuantity(
            WmsOutboundAmendmentRequest.Line line
    ) {
        if (line == null
                || line.getNewQuantity() == null
                || line.getNewQuantity().signum() < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_invalid_amendment
            );
        }
    }

    private void validateNewLine(WmsOutboundAmendmentRequest.Line line) {
        if (line.getItemId() == null
                || line.getSiteId() == null
                || line.getWarehouseId() == null
                || line.getUnit() == null
                || line.getUnit().isBlank()
                || line.getNewQuantity().compareTo(ApplicationConstants.EPSILON) < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_invalid_amendment
            );
        }
    }

    private BigDecimal safe(BigDecimal quantity) {
        return quantity == null ? BigDecimal.ZERO : quantity;
    }

    private record NewLinePair(
            WmsOutboundAmendmentLine amendmentLine,
            WmsRequestLine requestLine
    ) {
    }
}
