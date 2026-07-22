package com.xdp.inv.wms.request.handler.workflow;

import com.xdp.inv.handler.ref_usage.RefUsagePoProcessor;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.List;

@Component
@Slf4j
@RequiredArgsConstructor
public class InboundRequestWorkflowHandler extends AbstractWmsRequestWorkflowHandler {

    private final RefUsagePoProcessor refUsagePoProcessor;
    private final WmsRequestLineRepo requestLineRepo;

    @Override
    public boolean supports(WmsRequestHeader header) {
        return header != null
                && ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(header.getType())
                && !ApplicationConstants.WmsRefType.PRODUCTION.getCode().equalsIgnoreCase(header.getRefType());
    }

    @Override
    public String getWorkflowRootType(WmsRequestHeader header) {
        return ApplicationConstants.WmsRequestType.REQ_GR.getCode();
    }

    @Override
    public void onStartRequest(RequestContext context, WmsRequestHeader header) {
        log.info("Starting Workflow for Inbound Request REQ-GR: code={}, refType={}", header.getCode(), header.getRefType());
        if (ApplicationConstants.WmsRefType.PO.getCode().equalsIgnoreCase(header.getRefType())) {
            recordPoRefUsage(context, header);
        }
    }

    @Override
    public void onApprove(RequestContext context, WmsRequestHeader header) {
        log.info("Approving Inbound Request REQ-GR: code={}, refType={}, refCode={}",
                header.getCode(), header.getRefType(), header.getRefCode());

        validateStatusForApprove(header);
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
        log.info("Successfully approved Inbound Request REQ-GR: {}", header.getCode());
    }

    @Override
    public void onReject(RequestContext context, WmsRequestHeader header) {
        log.info("Rejecting/Cancelling Inbound Request REQ-GR: code={}, refType={}, refCode={}",
                header.getCode(), header.getRefType(), header.getRefCode());

        validateStatusForReject(header);

        if (ApplicationConstants.WmsRefType.PO.getCode().equalsIgnoreCase(header.getRefType())) {
            releasePoRefUsage(context, header);
        }

        header.setStatus(ApplicationConstants.STATUS_REJECTED);
        log.info("Successfully rejected Inbound Request REQ-GR: {}", header.getCode());
    }

    @Override
    public void onClose(RequestContext context, WmsRequestHeader header) {
        log.info("Closing Inbound Request REQ-GR: code={}", header.getCode());

        validateStatusForCancel(header);

        if (ApplicationConstants.WmsRefType.PO.getCode().equalsIgnoreCase(header.getRefType())) {
            releasePoRefUsage(context, header);
        }

        header.setStatus(ApplicationConstants.STATUS_CANCELLED);
        log.info("Successfully closed Inbound Request REQ-GR: {}", header.getCode());
    }

    private void releasePoRefUsage(RequestContext context, WmsRequestHeader header) {
        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (CollectionUtils.isEmpty(lines)) return;

        List<RefUsagePoDTO> cancelUsages = new ArrayList<>();
        for (WmsRequestLine line : lines) {
            if (line.getRefLineId() != null) {
                RefUsagePoDTO usageDTO = RefUsagePoDTO.builder()
                        .sourceType(ApplicationConstants.WmsRefType.PO.name())
                        .sourceCode(header.getRefCode())
                        .sourceTransId(line.getRefLineId())
                        .targetType(ApplicationConstants.WmsRequestType.REQ_GR.getCode())
                        .targetCode(header.getCode())
                        .targetTransId(line.getId())
                        .quantity(line.getReqQuantity())
                        .unit(line.getUnit())
                        .build();
                cancelUsages.add(usageDTO);
            }
        }

        if (!CollectionUtils.isEmpty(cancelUsages)) {
            refUsagePoProcessor.cancel(context, cancelUsages);
            log.info("Released {} PO ref_usage entries for cancelled request {}", cancelUsages.size(), header.getCode());
        }
    }

    private void recordPoRefUsage(RequestContext context, WmsRequestHeader header) {
        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (CollectionUtils.isEmpty(lines)) return;

        List<RefUsagePoDTO> usages = new ArrayList<>();
        for (WmsRequestLine line : lines) {
            if (line.getRefLineId() != null) {
                RefUsagePoDTO usageDTO = RefUsagePoDTO.builder()
                        .sourceType(ApplicationConstants.WmsRefType.PO.name())
                        .sourceCode(header.getRefCode())
                        .sourceTransId(line.getRefLineId())
                        .targetType(ApplicationConstants.WmsRequestType.REQ_GR.getCode())
                        .targetCode(header.getCode())
                        .targetTransId(line.getId())
                        .quantity(line.getReqQuantity())
                        .unit(line.getUnit())
                        .build();
                usages.add(usageDTO);
            }
        }

        if (!CollectionUtils.isEmpty(usages)) {
            refUsagePoProcessor.save(context, usages);
            log.info("Recorded {} PO ref_usage entries for pending request {}", usages.size(), header.getCode());
        }
    }
}
