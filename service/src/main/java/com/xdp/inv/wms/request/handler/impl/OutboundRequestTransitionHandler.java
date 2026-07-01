package com.xdp.inv.wms.request.handler.impl;

import com.xdp.inv.model.InvRequestHeader;
import com.xdp.inv.model.InvRequestLine;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.repository.InvRequestLineRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.ItemWarehouseAllocationService;
import com.xdp.inv.service.WmsConfigService;
import com.xdp.inv.wms.request.handler.WmsRequestTransitionHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@Slf4j
@RequiredArgsConstructor
public class OutboundRequestTransitionHandler implements WmsRequestTransitionHandler {

    private final InvRequestLineRepo requestLineRepo;
    private final WarehouseRepo warehouseRepo;
    private final WmsConfigService wmsConfigService;
    private final ItemWarehouseAllocationService itemWarehouseAllocationService;

    @Override
    public boolean supports(InvRequestHeader header) {
        return header != null && "REQ-GI".equalsIgnoreCase(header.getType()) && !"PRODUCTION".equalsIgnoreCase(header.getRefType());
    }

    @Override
    public void onApprove(RequestContext context, InvRequestHeader header) {
        log.info("Approving Outbound Request REQ-GI: {}", header.getCode());
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot approve Outbound Request in state %s", header.getStatus()));
        }

        header.setStatus(ApplicationConstants.STATUS_APPROVED);

        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        if (config != null && config.isEnableAllocation()) {
            log.info("WMS Allocation is enabled for company {}, executing automated allocation for {}", context.getCompanyId(), header.getCode());
            List<InvRequestLine> requestLines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
            List<BaseTransactionDTO> DTOs = new ArrayList<>();

            for (InvRequestLine line : requestLines) {
                Warehouse warehouse = warehouseRepo.findByCompanyIdAndCode(context.getCompanyId(), line.getWarehouseCode())
                        .orElseThrow(() -> new BusinessException(String.format("Warehouse %s not found for planning request line", line.getWarehouseCode())));

                BaseTransactionDTO dto = BaseTransactionDTO.builder()
                        .id(line.getId())
                        .itemCode(line.getItemCode())
                        .warehouseCode(line.getWarehouseCode())
                        .siteCode(warehouse.getSiteCode())
                        .unit(line.getUnit())
                        .quantity(line.getReqQuantity())
                        .headerId(header.getId())
                        .headerCode(header.getCode())
                        .build();
                DTOs.add(dto);
            }

            if (!DTOs.isEmpty()) {
                itemWarehouseAllocationService.processSO(context, "AUTO", DTOs);
            }
        }
    }

    @Override
    public void onReject(RequestContext context, InvRequestHeader header) {
        log.info("Rejecting Outbound Request REQ-GI: {}", header.getCode());
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            throw new BusinessException(String.format("Cannot reject Outbound Request in state %s", header.getStatus()));
        }
        header.setStatus(ApplicationConstants.STATUS_REJECTED);
    }

    @Override
    public void onClose(RequestContext context, InvRequestHeader header) {
        log.info("Closing Outbound Request REQ-GI: {}", header.getCode());
        header.setStatus(ApplicationConstants.STATUS_CANCELLED); // Use STATUS_CANCELLED to represent CLOSED

        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        if (config != null && config.isEnableAllocation()) {
            log.info("Releasing allocations for Outbound Request: {}", header.getCode());
            itemWarehouseAllocationService.cancelAllocation(context, header.getId());
        }
    }
}
