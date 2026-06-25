package com.xdp.inv.handler.pipeline.steps;

import com.xdp.inv.dto.GIVoucherContext;
import com.xdp.inv.handler.pipeline.GIPipelineStep;
import com.xdp.inv.service.ItemWarehouseAllocationService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@Order(2)
@RequiredArgsConstructor
@Slf4j
public class ConsumeAllocationStep implements GIPipelineStep {

    private final ItemWarehouseAllocationService itemWarehouseAllocationService;

    @Override
    public void execute(RequestContext context, GIVoucherContext voContext, TenantWmsConfig config) {
        if (!config.isEnableAllocation()) {
            log.info("ConsumeAllocationStep skipped: WMS Allocation is disabled.");
            return;
        }

        log.info("Executing ConsumeAllocationStep for GI code: {}", voContext.getHeader().getCode());

        Set<Long> transactionIds = voContext.getTransactions().stream()
                .map(InvTransactionDTO::getId)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseAllocationDTO> giAllocationMap =
                itemWarehouseAllocationService.getAllocationDTOByMap(
                        context,
                        transactionIds,
                        ApplicationConstants.AllocationType.GI.getValue()
                );

        for (InvTransactionDTO tx : voContext.getTransactions()) {
            ItemWarehouseAllocationDTO alloc = giAllocationMap.get(tx.getId());
            if (alloc == null && tx.getRefId() != null) {
                log.warn("No active GI allocation record found for transaction line: {} - Item: {}", tx.getId(), tx.getItemCode());
            }
        }
    }
}
