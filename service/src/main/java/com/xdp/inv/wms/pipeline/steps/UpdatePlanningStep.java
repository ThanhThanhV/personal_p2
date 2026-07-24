package com.xdp.inv.wms.pipeline.steps;

import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.pipeline.GRPipelineStep;
import com.xdp.inv.wms.pipeline.WmsPipelineContext;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import java.util.stream.Collectors;

/**
 * Pipeline Step (Layer 3 Update): Updates executed quantities on planning request lines
 * and marks request execution state as COMPLETED once all lines are fully executed.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class UpdatePlanningStep implements GRPipelineStep {

    private final WmsConfigService wmsConfigService;
    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;

    @Override
    public int getOrder() {
        return 100;
    }

    @Override
    public void execute(WmsPipelineContext context) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context.getRequestContext());
        if (config == null || !config.isEnableRequestPlanning()) {
            return;
        }

        Object value = context.getAttribute(WmsPipelineContext.REQUEST_LINES_ATTRIBUTE);
        if (!(value instanceof List<?> rawLines) || rawLines.isEmpty()) return;
        List<WmsRequestLine> lines = rawLines.stream().map(WmsRequestLine.class::cast).toList();
        Map<Long, BigDecimal> incomingByRefId = context.getTransactionDTOs().stream()
                .filter(tx -> tx.getRefId() != null)
                .collect(java.util.stream.Collectors.groupingBy(InvTransactionDTO::getRefId,
                        java.util.stream.Collectors.reducing(BigDecimal.ZERO,
                                tx -> tx.getQuantity() == null ? BigDecimal.ZERO : tx.getQuantity(), BigDecimal::add)));
        for (WmsRequestLine line : lines) {
            line.setExecutedQuantity(
                    (line.getExecutedQuantity() == null ? BigDecimal.ZERO : line.getExecutedQuantity())
                            .add(incomingByRefId.getOrDefault(line.getId(), BigDecimal.ZERO)));
        }
        requestLineRepo.saveAll(lines);
        requestLineRepo.flush();

        Set<Long> headerIds = lines.stream()
                .map(WmsRequestLine::getHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (headerIds.isEmpty()) return;

        List<WmsRequestLine> allHeaderLines;
        try (Stream<WmsRequestLine> stream = requestLineRepo
                .streamAllByCompanyIdAndHeaderIdIn(
                        context.getRequestContext().getCompanyId(),
                        headerIds
                )) {
            allHeaderLines = stream.toList();
        }
        Map<Long, List<WmsRequestLine>> linesByHeaderId = allHeaderLines.stream()
                .collect(Collectors.groupingBy(WmsRequestLine::getHeaderId));
        Set<Long> completedHeaderIds = headerIds.stream()
                .filter(headerId -> {
                    List<WmsRequestLine> headerLines = linesByHeaderId.getOrDefault(headerId, List.of());
                    return !headerLines.isEmpty() && headerLines.stream().allMatch(this::isFullyExecuted);
                })
                .collect(Collectors.toSet());
        if (completedHeaderIds.isEmpty()) return;

        Instant modifiedDate = context.getRequestContext().getRequestTime() != null
                ? context.getRequestContext().getRequestTime() : Instant.now();
        String updater = context.getRequestContext().getRequester() != null
                ? context.getRequestContext().getRequester() : "system";
        List<WmsRequestHeader> completedHeaders;
        try (Stream<WmsRequestHeader> stream = requestHeaderRepo
                .streamAllByCompanyIdAndIdIn(
                        context.getRequestContext().getCompanyId(),
                        completedHeaderIds
                )) {
            completedHeaders = stream
                    .filter(header -> ApplicationConstants.WmsRequestType.REQ_GR
                            .getCode()
                            .equalsIgnoreCase(header.getType()))
                    .filter(header -> !ApplicationConstants.WmsRequestState.COMPLETED
                            .getCode()
                            .equals(header.getState()))
                    .toList();
        }
        for (WmsRequestHeader header : completedHeaders) {
            header.setState(ApplicationConstants.WmsRequestState.COMPLETED.getCode());
            header.setUpdateBy(updater);
            header.setModifiedDate(modifiedDate);
        }
        if (!completedHeaders.isEmpty()) {
            requestHeaderRepo.saveAll(completedHeaders);
            log.info("Completed {} inbound WMS request(s) after GR quantity update", completedHeaders.size());
        }

        // GR batch persistence uses an explicit JDBC commit. Flush the planning
        // updates first so they participate in the active transaction boundary.
        requestHeaderRepo.flush();
    }

    private boolean isFullyExecuted(WmsRequestLine line) {
        BigDecimal requested = line.getReqQuantity() == null ? BigDecimal.ZERO : line.getReqQuantity();
        BigDecimal executed = line.getExecutedQuantity() == null ? BigDecimal.ZERO : line.getExecutedQuantity();
        return executed.compareTo(requested) >= 0;
    }
}
