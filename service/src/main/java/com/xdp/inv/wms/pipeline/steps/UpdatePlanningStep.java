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

        String refCode = context.getHeaderDTO().getRefCode();
        if (refCode == null) return;

        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndCode(context.getRequestContext().getCompanyId(), refCode).orElse(null);
        if (header == null) return;

        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndHeaderId(context.getRequestContext().getCompanyId(), header.getId());
        if (lines.isEmpty()) return;

        boolean allCompleted = true;
        for (WmsRequestLine line : lines) {
            for (InvTransactionDTO tx : context.getTransactionDTOs()) {
                if (line.getItemId() != null && line.getItemId().equals(tx.getItemId())) {
                    BigDecimal executed = line.getExecutedQuantity() != null ? line.getExecutedQuantity() : BigDecimal.ZERO;
                    line.setExecutedQuantity(executed.add(tx.getQuantity()));
                }
            }
            if (line.getExecutedQuantity().compareTo(line.getReqQuantity()) < 0) {
                allCompleted = false;
            }
        }

        requestLineRepo.saveAll(lines);

        if (allCompleted) {
            header.setStatus(ApplicationConstants.STATUS_APPROVED);
            requestHeaderRepo.save(header);
            log.info("Request Header {} fully executed and completed.", header.getCode());
        }
    }
}
