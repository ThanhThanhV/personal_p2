package com.xdp.inv.handler.pipeline.steps;

import com.xdp.inv.dto.GRVoucherContext;
import com.xdp.inv.handler.pipeline.GRPipelineStep;
import com.xdp.inv.model.InvRequestLine;
import com.xdp.inv.repository.InvRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Order(3)
@RequiredArgsConstructor
@Slf4j
public class GrUpdatePlanningStep implements GRPipelineStep {

    private final InvRequestLineRepo requestLineRepo;

    @Override
    public void execute(RequestContext context, GRVoucherContext voContext, TenantWmsConfig config) {
        if (!config.isEnableRequestPlanning()) {
            return;
        }

        log.info("Executing GrUpdatePlanningStep for GR code: {}", voContext.getHeader().getCode());

        for (InvTransactionDTO tx : voContext.getTransactions()) {
            if (tx.getRefCode() == null) continue;

            String tempRequestCode = tx.getRefCode();
            if (!tempRequestCode.startsWith("REQ-")) {
                tempRequestCode = "REQ-GR-" + tempRequestCode;
            }
            final String requestCode = tempRequestCode;

            List<InvRequestLine> requestLines = requestLineRepo.findByCompanyIdAndRequestCode(
                    context.getCompanyId(), requestCode
            );

            requestLines.stream()
                    .filter(line -> line.getItemCode().equals(tx.getItemCode()))
                    .findFirst()
                    .ifPresent(line -> {
                        double currentExecuted = line.getExecutedQuantity() != null ? line.getExecutedQuantity() : 0.0;
                        double receivingQty = tx.getQuantity() != null ? tx.getQuantity() : 0.0;
                        line.setExecutedQuantity(currentExecuted + receivingQty);
                        requestLineRepo.save(line);
                        log.info("Updated InvRequestLine for item {} / request code {}: executed quantity = {}",
                                tx.getItemCode(), requestCode, line.getExecutedQuantity());
                    });
        }
    }
}
