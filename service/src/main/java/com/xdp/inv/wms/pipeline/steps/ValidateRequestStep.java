package com.xdp.inv.wms.pipeline.steps;

import com.xdp.inv.service.WmsConfigService;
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
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context.getRequestContext());
        if (config == null || !config.isEnableRequestPlanning()) {
            log.info("Layer 3 (Request Planning) is disabled. Bypassing ValidateRequestStep.");
            return;
        }

        Map<Long, BigDecimal> incomingByRefId = context.getTransactionDTOs().stream()
                .filter(tx -> tx.getRefId() != null)
                .collect(Collectors.groupingBy(InvTransactionDTO::getRefId,
                        Collectors.reducing(BigDecimal.ZERO,
                                tx -> tx.getQuantity() == null ? BigDecimal.ZERO : tx.getQuantity(), BigDecimal::add)));
        if (incomingByRefId.isEmpty()) return;

        List<WmsRequestLine> referencedLines = requestLineRepo.findAllByCompanyIdAndIdIn(
                context.getRequestContext().getCompanyId(), incomingByRefId.keySet());
        if (referencedLines.size() != incomingByRefId.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
        }

        Set<Long> headerIds = referencedLines.stream()
                .map(WmsRequestLine::getHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (headerIds.isEmpty() || referencedLines.stream().anyMatch(line -> line.getHeaderId() == null)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_found_data);
        }

        List<WmsRequestHeader> requestHeaders = requestHeaderRepo.findAllByCompanyIdAndIdInForUpdate(
                context.getRequestContext().getCompanyId(), headerIds);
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

        List<WmsRequestLine> lockedHeaderLines = requestLineRepo.findAllByCompanyIdAndHeaderIdInForUpdate(
                context.getRequestContext().getCompanyId(), headerIds);
        Map<Long, WmsRequestLine> lineById = lockedHeaderLines.stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, line -> line));
        List<WmsRequestLine> requestLines = incomingByRefId.keySet().stream()
                .map(lineById::get)
                .filter(Objects::nonNull)
                .toList();
        if (requestLines.size() != incomingByRefId.size()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.data_not_found);
        }
        for (Map.Entry<Long, BigDecimal> entry : incomingByRefId.entrySet()) {
            WmsRequestLine line = lineById.get(entry.getKey());
            BigDecimal executed = line.getExecutedQuantity() == null ? BigDecimal.ZERO : line.getExecutedQuantity();
            BigDecimal requested = line.getReqQuantity() == null ? BigDecimal.ZERO : line.getReqQuantity();
            if (entry.getValue().signum() <= 0 || executed.add(entry.getValue()).compareTo(requested) > 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_check_value_gr_quantity_exceed);
            }
        }
        context.setAttribute(WmsPipelineContext.REQUEST_LINES_ATTRIBUTE, requestLines);
    }
}
