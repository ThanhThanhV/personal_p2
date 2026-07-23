package com.xdp.inv.wms.pipeline.steps;

import com.xdp.inv.service.WmsConfigService;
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
import java.util.List;
import java.util.Map;

/**
 * Pipeline Step (Layer 3 Update): Updates executed quantities on planning request lines
 * and transitions request status to COMPLETED once all lines are fully executed.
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
        lines.forEach(line -> line.setExecutedQuantity(
                (line.getExecutedQuantity() == null ? BigDecimal.ZERO : line.getExecutedQuantity())
                        .add(incomingByRefId.getOrDefault(line.getId(), BigDecimal.ZERO))));
        requestLineRepo.saveAll(lines);
    }
}
