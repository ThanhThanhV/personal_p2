package com.xdp.inv.wms.request.service.inbound;

import com.xdp.inv.dto.projection.ReferenceQuantityProjection;
import com.xdp.inv.handler.ref_usage.RefUsagePoProcessor;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.request.dto.WmsInboundCloseRequest;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Đóng phần REQ-GR không còn được nhận sau khi đã phát sinh nhập kho một phần. */
@Service
@RequiredArgsConstructor
public class WmsInboundLifecycleService {

    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final RefUsagePoProcessor refUsagePoProcessor;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;

    public WmsRequestHeaderDTO closePartial(
            RequestContext context,
            Long requestId,
            WmsInboundCloseRequest request
    ) {
        validateReason(request);
        return redisLockService.executeMultiLock(
                buildCloseLockKeys(context, requestId),
                () -> transactionTemplate.execute(status ->
                        closePartialLocked(context, requestId, request)
                ),
                2,
                100L
        );
    }

    private List<String> buildCloseLockKeys(
            RequestContext context,
            Long requestId
    ) {
        WmsRequestHeader header = requestHeaderRepo
                .findByCompanyIdAndId(context.getCompanyId(), requestId)
                .orElseThrow(() -> invalidRequest(requestId));
        if (!ApplicationConstants.WmsRequestType.REQ_GR.getCode()
                .equalsIgnoreCase(header.getType())) {
            throw invalidRequest(requestId);
        }

        List<String> keys = new ArrayList<>();
        keys.add(RedisLockService.LockKeyBuilder.wmsRequest(
                context.getCompanyId(),
                requestId
        ));
        keys.add(RedisLockService.LockKeyBuilder.wmsSourceHeader(
                context.getCompanyId(),
                ApplicationConstants.WmsRequestType.REQ_GR.getCode(),
                header.getCode()
        ));
        return keys;
    }

    private WmsRequestHeaderDTO closePartialLocked(
            RequestContext context,
            Long requestId,
            WmsInboundCloseRequest request
    ) {
        WmsRequestHeader header = requestHeaderRepo
                .findByCompanyIdAndId(context.getCompanyId(), requestId)
                .orElseThrow(() -> invalidRequest(requestId));
        if (ApplicationConstants.WmsRequestType.REQ_GR.getCode()
                .equalsIgnoreCase(header.getType())
                && Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                && ApplicationConstants.WmsRequestState.CLOSED_PARTIAL.getCode()
                .equals(header.getState())) {
            return header.toDTO();
        }
        if (!ApplicationConstants.WmsRequestType.REQ_GR.getCode()
                .equalsIgnoreCase(header.getType())
                || !Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                || !ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equals(header.getState())) {
            throw invalidRequest(requestId);
        }

        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndHeaderId(
                context.getCompanyId(),
                requestId
        );
        if (lines.isEmpty()) {
            throw invalidRequest(requestId);
        }

        Map<Long, BigDecimal> pendingByLine = loadPendingGrQuantities(context, lines);
        if (pendingByLine.values().stream().anyMatch(quantity ->
                quantity.compareTo(ApplicationConstants.EPSILON) > 0)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_inbound_validate_active_gr
            );
        }

        BigDecimal executedTotal = lines.stream()
                .map(WmsRequestLine::getExecutedQuantity)
                .map(this::safe)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (executedTotal.compareTo(ApplicationConstants.EPSILON) <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_inbound_validate_no_received_quantity
            );
        }

        boolean hasRemaining = false;
        for (WmsRequestLine line : lines) {
            BigDecimal remaining = safe(line.getReqQuantity())
                    .subtract(safe(line.getExecutedQuantity()))
                    .subtract(safe(line.getCancelledQuantity()))
                    .max(BigDecimal.ZERO);
            if (remaining.compareTo(ApplicationConstants.EPSILON) > 0) {
                line.setCancelledQuantity(
                        safe(line.getCancelledQuantity()).add(remaining)
                );
                hasRemaining = true;
            }
        }
        if (!hasRemaining) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_inbound_validate_no_remaining_quantity
            );
        }

        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        String requester = context.getRequester() != null
                ? context.getRequester()
                : "system";
        lines.forEach(line -> {
            line.setUpdateBy(requester);
            line.setModifiedDate(now);
        });
        requestLineRepo.saveAll(lines);
        requestLineRepo.flush();

        reconcilePoReferenceUsage(context, header, lines);

        header.setState(ApplicationConstants.WmsRequestState.CLOSED_PARTIAL.getCode());
        header.setCloseReasonCode(request.getReasonCode().trim());
        header.setCloseReason(request.getReason().trim());
        header.setClosedBy(requester);
        header.setClosedAt(now);
        header.setUpdateBy(requester);
        header.setModifiedDate(now);
        return requestHeaderRepo.save(header).toDTO();
    }

    private Map<Long, BigDecimal> loadPendingGrQuantities(
            RequestContext context,
            List<WmsRequestLine> lines
    ) {
        Set<Long> lineIds = lines.stream()
                .map(WmsRequestLine::getId)
                .collect(Collectors.toSet());
        try (Stream<ReferenceQuantityProjection> stream =
                     invTransactionRepo.sumActiveQuantityByReferenceIds(
                             context.getCompanyId(),
                             lineIds,
                             ApplicationConstants.TransactionType.GR.getValue(),
                             Set.of(
                                     ApplicationConstants.STATUS_NEW,
                                     ApplicationConstants.STATUS_PENDING
                             )
                     )) {
            return stream.collect(Collectors.toMap(
                    ReferenceQuantityProjection::getRefId,
                    projection -> safe(projection.getQuantity())
            ));
        }
    }

    /**
     * PO service owns ref_usage. Replace the original requested usage with the
     * quantity actually received so only the unreceived remainder is released.
     */
    private void reconcilePoReferenceUsage(
            RequestContext context,
            WmsRequestHeader header,
            List<WmsRequestLine> lines
    ) {
        List<WmsRequestLine> poLines = lines.stream()
                .filter(line -> ApplicationConstants.WmsRefType.PO.getCode()
                        .equalsIgnoreCase(line.getRefType()))
                .filter(line -> line.getRefId() != null)
                .toList();
        if (poLines.isEmpty()) {
            return;
        }

        List<RefUsagePoDTO> originalUsages = poLines.stream()
                .map(line -> toPoUsage(header, line, safe(line.getReqQuantity())))
                .toList();
        refUsagePoProcessor.cancel(context, originalUsages);

        List<RefUsagePoDTO> receivedUsages = poLines.stream()
                .filter(line -> safe(line.getExecutedQuantity())
                        .compareTo(ApplicationConstants.EPSILON) > 0)
                .map(line -> toPoUsage(
                        header,
                        line,
                        safe(line.getExecutedQuantity())
                ))
                .toList();
        if (!receivedUsages.isEmpty()) {
            refUsagePoProcessor.save(context, receivedUsages);
        }
    }

    private RefUsagePoDTO toPoUsage(
            WmsRequestHeader header,
            WmsRequestLine line,
            BigDecimal quantity
    ) {
        return RefUsagePoDTO.builder()
                .sourceType(ApplicationConstants.WmsRefType.PO.name())
                .sourceCode(line.getRefHeaderCode())
                .sourceTransId(line.getRefId())
                .targetType(ApplicationConstants.WmsRequestType.REQ_GR.getCode())
                .targetCode(header.getCode())
                .targetTransId(line.getId())
                .targetItemId(line.getItemId())
                .quantity(quantity)
                .unit(line.getUnit())
                .build();
    }

    private void validateReason(WmsInboundCloseRequest request) {
        if (request == null
                || request.getReasonCode() == null
                || request.getReasonCode().isBlank()
                || request.getReason() == null
                || request.getReason().isBlank()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_inbound_validate_required_reason
            );
        }
    }

    private BusinessException invalidRequest(Long requestId) {
        return new BusinessException(
                ApplicationConstants.ValidationCode
                        .wms_inbound_validate_invalid_request,
                requestId
        );
    }

    private BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
