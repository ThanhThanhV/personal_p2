package com.xdp.inv.wms.pipeline.steps;

import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.pipeline.GRPipelineStep;
import com.xdp.inv.wms.pipeline.WmsPipelineContext;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Pipeline Step (Layer 3 Check): Validates that actual execution quantities do not exceed
 * approved planning request quantities if Layer 3 (enableRequestPlanning) is enabled.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ValidateRequestStep implements GRPipelineStep {

    private final WmsConfigService wmsConfigService;
    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;

    @Override
    public int getOrder() {
        return 10;
    }

    @Override
    public void execute(WmsPipelineContext context) {
        ApplicationConstants.InventoryRequestSource requestSource =
                ApplicationConstants.InventoryRequestSource.fromCode(
                        context.getHeaderDTO().getRequestSourceType());
        if (requestSource == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_invalid_request_source_type,
                    context.getHeaderDTO().getRequestSourceType());
        }
        if (requestSource == ApplicationConstants.InventoryRequestSource.DIRECT) {
            return;
        }
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context.getRequestContext());
        if (config == null || !config.isEnableRequestPlanning()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_not_equals_request_planning_enabled);
        }

        List<InvTransactionDTO> transactions = context.getTransactionDTOs();
        if (transactions.stream().anyMatch(tx -> tx == null || tx.getRefId() == null)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_line_validate_not_blank_ref_id);
        }
        if (transactions.stream().anyMatch(tx -> tx.getRefHeaderCode() == null
                || tx.getRefHeaderCode().isBlank())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_line_validate_not_blank_ref_header_code);
        }

        Map<Long, BigDecimal> incomingByRefId = transactions.stream()
                .collect(Collectors.groupingBy(InvTransactionDTO::getRefId,
                        Collectors.reducing(BigDecimal.ZERO,
                                tx -> tx.getQuantity() == null ? BigDecimal.ZERO : tx.getQuantity(), BigDecimal::add)));

        List<WmsRequestLine> referencedLines;
        try (java.util.stream.Stream<WmsRequestLine> stream = requestLineRepo.streamAllByCompanyIdAndIdIn(
                context.getRequestContext().getCompanyId(), incomingByRefId.keySet())) {
            referencedLines = stream.toList();
        }
        if (referencedLines.size() != incomingByRefId.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_line_validate_not_found_id);
        }

        Set<Long> headerIds = referencedLines.stream()
                .map(WmsRequestLine::getHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (headerIds.isEmpty() || referencedLines.stream().anyMatch(line -> line.getHeaderId() == null)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data);
        }

        List<WmsRequestHeader> requestHeaders;
        try (java.util.stream.Stream<WmsRequestHeader> stream =
                     requestHeaderRepo.streamAllByCompanyIdAndIdInOrderById(
                             context.getRequestContext().getCompanyId(), headerIds)) {
            requestHeaders = stream.toList();
        }
        if (requestHeaders.size() != headerIds.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data);
        }
        boolean invalidHeader = requestHeaders.stream().anyMatch(header ->
                !ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(header.getType())
                        || !ApplicationConstants.STATUS_APPROVED.equals(header.getStatus())
                        || !ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode().equals(header.getState()));
        if (invalidHeader) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_invalid_status);
        }

        List<WmsRequestLine> requestHeaderLines;
        try (java.util.stream.Stream<WmsRequestLine> stream =
                     requestLineRepo.streamAllByCompanyIdAndHeaderIdInOrderById(
                             context.getRequestContext().getCompanyId(), headerIds)) {
            requestHeaderLines = stream.toList();
        }
        Map<Long, WmsRequestLine> lineById = requestHeaderLines.stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, line -> line));
        List<WmsRequestLine> requestLines = incomingByRefId.keySet().stream()
                .map(lineById::get)
                .filter(Objects::nonNull)
                .toList();
        if (requestLines.size() != incomingByRefId.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_line_validate_not_found_id);
        }
        Map<Long, WmsRequestHeader> headerById = requestHeaders.stream()
                .collect(Collectors.toMap(WmsRequestHeader::getId, header -> header));
        for (InvTransactionDTO transaction : transactions) {
            WmsRequestLine line = lineById.get(transaction.getRefId());
            WmsRequestHeader requestHeader = headerById.get(line.getHeaderId());
            validateReference(transaction, line, requestHeader);
        }
        for (Map.Entry<Long, BigDecimal> entry : incomingByRefId.entrySet()) {
            WmsRequestLine line = lineById.get(entry.getKey());
            BigDecimal executed = line.getExecutedQuantity() == null ? BigDecimal.ZERO : line.getExecutedQuantity();
            BigDecimal requested = line.getReqQuantity() == null ? BigDecimal.ZERO : line.getReqQuantity();
            if (entry.getValue().signum() <= 0 || executed.add(entry.getValue()).compareTo(requested) > 0) {
                WmsRequestHeader requestHeader = headerById.get(line.getHeaderId());
                Long transactionId = transactions.stream()
                        .filter(tx -> Objects.equals(tx.getRefId(), line.getId()))
                        .map(InvTransactionDTO::getId)
                        .filter(Objects::nonNull)
                        .findFirst()
                        .orElse(null);
                BigDecimal remaining = requested.subtract(executed).max(BigDecimal.ZERO);
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_request_line_validate_invalid_remaining_quantity,
                        line.getId(),
                        requestHeader != null ? requestHeader.getCode() : null,
                        transactionId,
                        requested,
                        executed,
                        entry.getValue(),
                        remaining);
            }
        }
        context.setAttribute(WmsPipelineContext.REQUEST_LINES_ATTRIBUTE, requestLines);
    }

    private void validateReference(InvTransactionDTO transaction,
                                   WmsRequestLine line,
                                   WmsRequestHeader header) {
        if (header == null || !header.getCode().equalsIgnoreCase(transaction.getRefHeaderCode())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_line_validate_not_equals_ref_header_code,
                    transaction.getRefId());
        }
        requireEquals(line.getItemId(), transaction.getItemId(),
                ApplicationConstants.ValidationCode.wms_request_line_validate_not_equals_item_id, line.getId());
        requireEqualsWhenPlanned(line.getSiteId(), transaction.getSiteId(),
                ApplicationConstants.ValidationCode.wms_request_line_validate_not_equals_site_id, line.getId());
        requireEqualsWhenPlanned(line.getWarehouseId(), transaction.getWarehouseId(),
                ApplicationConstants.ValidationCode.wms_request_line_validate_not_equals_warehouse_id, line.getId());
        requireEqualsWhenPlanned(line.getLocationId(), transaction.getLocationId(),
                ApplicationConstants.ValidationCode.wms_request_line_validate_not_equals_location_id, line.getId());
        requireEqualsWhenPlanned(line.getLotId(), transaction.getLotId(),
                ApplicationConstants.ValidationCode.wms_request_line_validate_not_equals_lot_id, line.getId());
        if (line.getUnit() != null && (transaction.getUnit() == null
                || !line.getUnit().equalsIgnoreCase(transaction.getUnit()))) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_line_validate_not_equals_unit,
                    line.getId());
        }
    }

    private void requireEquals(Object expected, Object actual,
                               ApplicationConstants.ValidationCode validationCode,
                               Long lineId) {
        if (!Objects.equals(expected, actual)) {
            throw new BusinessException(validationCode, lineId);
        }
    }

    private void requireEqualsWhenPlanned(Object expected, Object actual,
                                          ApplicationConstants.ValidationCode validationCode,
                                          Long lineId) {
        if (expected != null) {
            requireEquals(expected, actual, validationCode, lineId);
        }
    }
}
