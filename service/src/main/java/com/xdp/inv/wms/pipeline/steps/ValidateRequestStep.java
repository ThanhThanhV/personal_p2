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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

        String refCode = context.getHeaderDTO().getRefCode();
        if (refCode == null) return;

        Optional<WmsRequestHeader> headerOpt = requestHeaderRepo.findByCompanyIdAndCode(context.getRequestContext().getCompanyId(), refCode);
        if (headerOpt.isEmpty()) return;

        WmsRequestHeader header = headerOpt.get();
        List<WmsRequestLine> requestLines = requestLineRepo.findByCompanyIdAndHeaderId(context.getRequestContext().getCompanyId(), header.getId());

        Map<Long, BigDecimal> totalReqQtyByItem = requestLines.stream()
                .filter(l -> l.getItemId() != null)
                .collect(Collectors.groupingBy(
                        WmsRequestLine::getItemId,
                        Collectors.reducing(BigDecimal.ZERO, WmsRequestLine::getReqQuantity, BigDecimal::add)
                ));

        Map<Long, BigDecimal> totalExecutedQtyByItem = requestLines.stream()
                .filter(l -> l.getItemId() != null)
                .collect(Collectors.groupingBy(
                        WmsRequestLine::getItemId,
                        Collectors.reducing(BigDecimal.ZERO, l -> l.getExecutedQuantity() != null ? l.getExecutedQuantity() : BigDecimal.ZERO, BigDecimal::add)
                ));

        for (InvTransactionDTO tx : context.getTransactionDTOs()) {
            if (tx.getItemId() == null) continue;
            BigDecimal reqQty = totalReqQtyByItem.getOrDefault(tx.getItemId(), BigDecimal.ZERO);
            BigDecimal executed = totalExecutedQtyByItem.getOrDefault(tx.getItemId(), BigDecimal.ZERO);
            BigDecimal newTotal = executed.add(tx.getQuantity());

            if (reqQty.compareTo(BigDecimal.ZERO) > 0 && newTotal.compareTo(reqQty) > 0) {
                throw new BusinessException(String.format("Quantity %s for item ID %s exceeds planned request quantity %s", newTotal, tx.getItemId(), reqQty));
            }
        }
    }
}
