package com.xdp.inv.handler.pipeline.steps;

import com.xdp.inv.dto.GIVoucherContext;
import com.xdp.inv.handler.pipeline.GIPipelineStep;
import com.xdp.inv.model.InvRequestLine;
import com.xdp.inv.repository.InvRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
@Order(1)
@RequiredArgsConstructor
@Slf4j
public class ValidateRequestStep implements GIPipelineStep {

    private final InvRequestLineRepo requestLineRepo;

    @Override
    public void execute(RequestContext context, GIVoucherContext voContext, TenantWmsConfig config) {
        if (!config.isEnableRequestPlanning()) {
            log.info("ValidateRequestStep skipped: WMS Request Planning is disabled.");
            return;
        }

        log.info("Executing ValidateRequestStep for GI code: {}", voContext.getHeader().getCode());

        for (InvTransactionDTO tx : voContext.getTransactions()) {
            if (tx.getRefCode() == null) {
                throw new BusinessException(String.format("Reference Code (refCode) is required for item %s to match Planning Request", tx.getItemCode()));
            }

            List<InvRequestLine> requestLines = requestLineRepo.findByCompanyIdAndRequestCode(
                    context.getCompanyId(), tx.getRefCode()
            );

            InvRequestLine matchedLine = requestLines.stream()
                    .filter(line -> line.getItemCode().equals(tx.getItemCode()))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            String.format("No planning request line found for item %s and request code %s", tx.getItemCode(), tx.getRefCode())
                    ));

            BigDecimal currentExecuted = matchedLine.getExecutedQuantity() != null ? matchedLine.getExecutedQuantity() : BigDecimal.ZERO;
            BigDecimal reqQty = matchedLine.getReqQuantity() != null ? matchedLine.getReqQuantity() : BigDecimal.ZERO;
            BigDecimal issuingQty = tx.getQuantity() != null ? tx.getQuantity() : BigDecimal.ZERO;

            if (currentExecuted.add(issuingQty).compareTo(reqQty) > 0) {
                throw new BusinessException(
                        String.format("Quantity limit exceeded for item %s. Requested: %.4f, Already Executed: %.4f, Attempting to issue: %.4f",
                                tx.getItemCode(), reqQty, currentExecuted, issuingQty)
                );
            }
        }
    }
}
