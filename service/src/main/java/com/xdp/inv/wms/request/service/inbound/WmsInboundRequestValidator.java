package com.xdp.inv.wms.request.service.inbound;

import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Kiểm tra quan hệ tham chiếu và số lượng còn lại giữa REQ-GR với GR. */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WmsInboundRequestValidator {

    private final WmsConfigService wmsConfigService;

    private final WmsRequestHeaderRepo requestHeaderRepo;

    private final WmsRequestLineRepo requestLineRepo;

    public List<WmsRequestLine> validateAndLoad(
            RequestContext context,
            InvHeaderDTO header,
            List<InvTransactionDTO> transactions
    ) {
        ApplicationConstants.InventoryRequestSource requestSource =
                ApplicationConstants.InventoryRequestSource.fromCode(
                        header.getRequestSourceType()
                );

        if (requestSource == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_invalid_request_source_type,
                    header.getRequestSourceType()
            );
        }

        if (requestSource == ApplicationConstants.InventoryRequestSource.DIRECT) {
            return List.of();
        }

        validateRequestPlanningEnabled(context);
        validateRequiredReferences(transactions);

        Map<Long, BigDecimal> incomingByRefId = sumQuantityByReference(transactions);
        List<WmsRequestLine> referencedLines = loadReferencedLines(
                context,
                incomingByRefId.keySet()
        );

        if (referencedLines.size() != incomingByRefId.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_line_validate_not_found_id
            );
        }

        Set<Long> headerIds = referencedLines.stream()
                .map(WmsRequestLine::getHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (headerIds.isEmpty()
                || referencedLines.stream().anyMatch(line -> line.getHeaderId() == null)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_not_found_data
            );
        }

        List<WmsRequestHeader> requestHeaders = loadRequestHeaders(context, headerIds);
        validateRequestHeaders(requestHeaders, headerIds);

        List<WmsRequestLine> allRequestLines = loadRequestLines(context, headerIds);
        Map<Long, WmsRequestLine> lineById = allRequestLines.stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));

        List<WmsRequestLine> requestLines = incomingByRefId.keySet().stream()
                .map(lineById::get)
                .filter(Objects::nonNull)
                .toList();

        if (requestLines.size() != incomingByRefId.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_line_validate_not_found_id
            );
        }

        Map<Long, WmsRequestHeader> headerById = requestHeaders.stream()
                .collect(Collectors.toMap(WmsRequestHeader::getId, Function.identity()));

        for (InvTransactionDTO transaction : transactions) {
            WmsRequestLine line = lineById.get(transaction.getRefId());
            WmsRequestHeader requestHeader = headerById.get(line.getHeaderId());

            validateReferenceDimensions(transaction, line, requestHeader);
        }

        validateRemainingQuantity(transactions, incomingByRefId, lineById, headerById);
        return requestLines;
    }

    private void validateRequestPlanningEnabled(RequestContext context) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);

        if (config == null || !config.isEnableRequestPlanning()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .inv_header_validate_not_equals_request_planning_enabled
            );
        }
    }

    private void validateRequiredReferences(List<InvTransactionDTO> transactions) {
        if (transactions == null
                || transactions.stream().anyMatch(tx -> tx == null || tx.getRefId() == null)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_line_validate_not_blank_ref_id
            );
        }

        if (transactions.stream().anyMatch(tx -> tx.getRefHeaderCode() == null
                || tx.getRefHeaderCode().isBlank())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_request_line_validate_not_blank_ref_header_code
            );
        }
    }

    private Map<Long, BigDecimal> sumQuantityByReference(List<InvTransactionDTO> transactions) {
        return transactions.stream().collect(Collectors.groupingBy(
                InvTransactionDTO::getRefId,
                Collectors.reducing(
                        BigDecimal.ZERO,
                        transaction -> safe(transaction.getQuantity()),
                        BigDecimal::add
                )
        ));
    }

    private List<WmsRequestLine> loadReferencedLines(
            RequestContext context,
            Set<Long> referenceIds
    ) {
        try (Stream<WmsRequestLine> stream = requestLineRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(),
                referenceIds
        )) {
            return stream.toList();
        }
    }

    private List<WmsRequestHeader> loadRequestHeaders(
            RequestContext context,
            Set<Long> headerIds
    ) {
        try (Stream<WmsRequestHeader> stream =
                     requestHeaderRepo.streamAllByCompanyIdAndIdInOrderById(
                             context.getCompanyId(),
                             headerIds
                     )) {
            return stream.toList();
        }
    }

    private List<WmsRequestLine> loadRequestLines(
            RequestContext context,
            Set<Long> headerIds
    ) {
        try (Stream<WmsRequestLine> stream =
                     requestLineRepo.streamAllByCompanyIdAndHeaderIdInOrderById(
                             context.getCompanyId(),
                             headerIds
                     )) {
            return stream.toList();
        }
    }

    private void validateRequestHeaders(
            List<WmsRequestHeader> requestHeaders,
            Set<Long> headerIds
    ) {
        if (requestHeaders.size() != headerIds.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_not_found_data
            );
        }

        boolean invalidHeader = requestHeaders.stream().anyMatch(header ->
                !ApplicationConstants.WmsRequestType.REQ_GR.getCode()
                        .equalsIgnoreCase(header.getType())
                        || !ApplicationConstants.STATUS_APPROVED.equals(header.getStatus())
                        || !ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                        .equals(header.getState())
        );

        if (invalidHeader) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_invalid_status
            );
        }
    }

    private void validateReferenceDimensions(
            InvTransactionDTO transaction,
            WmsRequestLine line,
            WmsRequestHeader header
    ) {
        if (header == null
                || !header.getCode().equalsIgnoreCase(transaction.getRefHeaderCode())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_request_line_validate_not_equals_ref_header_code,
                    transaction.getRefId()
            );
        }

        requireEquals(
                line.getItemId(),
                transaction.getItemId(),
                ApplicationConstants.ValidationCode.wms_request_line_validate_not_equals_item_id,
                line.getId()
        );

        requireEqualsWhenPlanned(
                line.getSiteId(),
                transaction.getSiteId(),
                ApplicationConstants.ValidationCode.wms_request_line_validate_not_equals_site_id,
                line.getId()
        );

        requireEqualsWhenPlanned(
                line.getWarehouseId(),
                transaction.getWarehouseId(),
                ApplicationConstants.ValidationCode
                        .wms_request_line_validate_not_equals_warehouse_id,
                line.getId()
        );

        requireEqualsWhenPlanned(
                line.getLocationId(),
                transaction.getLocationId(),
                ApplicationConstants.ValidationCode
                        .wms_request_line_validate_not_equals_location_id,
                line.getId()
        );

        requireEqualsWhenPlanned(
                line.getLotId(),
                transaction.getLotId(),
                ApplicationConstants.ValidationCode.wms_request_line_validate_not_equals_lot_id,
                line.getId()
        );

        if (line.getUnit() != null
                && (transaction.getUnit() == null
                || !line.getUnit().equalsIgnoreCase(transaction.getUnit()))) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_line_validate_not_equals_unit,
                    line.getId()
            );
        }
    }

    private void validateRemainingQuantity(
            List<InvTransactionDTO> transactions,
            Map<Long, BigDecimal> incomingByRefId,
            Map<Long, WmsRequestLine> lineById,
            Map<Long, WmsRequestHeader> headerById
    ) {
        for (Map.Entry<Long, BigDecimal> entry : incomingByRefId.entrySet()) {
            WmsRequestLine line = lineById.get(entry.getKey());
            BigDecimal executed = safe(line.getExecutedQuantity());
            BigDecimal cancelled = safe(line.getCancelledQuantity());
            BigDecimal requested = safe(line.getReqQuantity());

            if (entry.getValue().signum() > 0
                    && executed.add(cancelled).add(entry.getValue())
                    .compareTo(requested) <= 0) {
                continue;
            }

            WmsRequestHeader requestHeader = headerById.get(line.getHeaderId());
            Long transactionId = transactions.stream()
                    .filter(tx -> Objects.equals(tx.getRefId(), line.getId()))
                    .map(InvTransactionDTO::getId)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null);
            BigDecimal remaining = requested
                    .subtract(executed)
                    .subtract(cancelled)
                    .max(BigDecimal.ZERO);

            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_request_line_validate_invalid_remaining_quantity,
                    line.getId(),
                    requestHeader != null ? requestHeader.getCode() : null,
                    transactionId,
                    requested,
                    executed,
                    entry.getValue(),
                    remaining
            );
        }
    }

    private void requireEquals(
            Object expected,
            Object actual,
            ApplicationConstants.ValidationCode validationCode,
            Long lineId
    ) {
        if (!Objects.equals(expected, actual)) {
            throw new BusinessException(validationCode, lineId);
        }
    }

    private void requireEqualsWhenPlanned(
            Object expected,
            Object actual,
            ApplicationConstants.ValidationCode validationCode,
            Long lineId
    ) {
        if (expected != null) {
            requireEquals(expected, actual, validationCode, lineId);
        }
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
