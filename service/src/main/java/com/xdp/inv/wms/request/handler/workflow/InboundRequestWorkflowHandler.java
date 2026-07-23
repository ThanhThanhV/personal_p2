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
import org.springframework.core.annotation.Order;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.List;

@Component
@Order(100)
@Slf4j
@RequiredArgsConstructor
public class InboundRequestWorkflowHandler extends AbstractWmsRequestWorkflowHandler {

    private final RefUsagePoProcessor refUsagePoProcessor;
    private final WmsRequestLineRepo requestLineRepo;

    @Override
    public boolean supports(WmsRequestHeader header) {
        return header != null
                && ApplicationConstants.WmsRequestType.REQ_GR.getCode().equalsIgnoreCase(header.getType());
    }

    @Override
    public String getWorkflowRootType(WmsRequestHeader header) {
        return ApplicationConstants.WmsRequestType.REQ_GR.getCode();
    }

    @Override
    public void onStartRequest(RequestContext context, WmsRequestHeader header) {
        log.info("Starting Workflow for Inbound Request REQ-GR: code={}", header.getCode());
        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (hasPoReferences(lines)) {
            recordPoRefUsage(context, header, lines);
        }
    }

    @Override
    public void onApprove(RequestContext context, WmsRequestHeader header) {
        log.info("Approving Inbound Request REQ-GR: code={}", header.getCode());

        validateStatusForApprove(header);
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
        header.setState(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode());
        log.info("Successfully approved Inbound Request REQ-GR: {}", header.getCode());
    }

    @Override
    public void onReject(RequestContext context, WmsRequestHeader header) {
        log.info("Rejecting/Cancelling Inbound Request REQ-GR: code={}", header.getCode());

        validateStatusForReject(header);

        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (hasPoReferences(lines)) {
            releasePoRefUsage(context, header, lines);
        }

        header.setStatus(ApplicationConstants.STATUS_REJECTED);
        header.setState(ApplicationConstants.WmsRequestState.CANCELLED.getCode());
        log.info("Successfully rejected Inbound Request REQ-GR: {}", header.getCode());
    }

    @Override
    public void onClose(RequestContext context, WmsRequestHeader header) {
        log.info("Closing Inbound Request REQ-GR: code={}", header.getCode());

        validateStatusForCancel(header);

        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndRequestCode(context.getCompanyId(), header.getCode());
        if (hasPoReferences(lines)) {
            releasePoRefUsage(context, header, lines);
        }

        header.setStatus(ApplicationConstants.STATUS_CANCELLED);
        header.setState(ApplicationConstants.WmsRequestState.CANCELLED.getCode());
        log.info("Successfully closed Inbound Request REQ-GR: {}", header.getCode());
    }

    private void releasePoRefUsage(RequestContext context, WmsRequestHeader header, List<WmsRequestLine> lines) {
        if (CollectionUtils.isEmpty(lines)) return;

        List<RefUsagePoDTO> cancelUsages = new ArrayList<>();
        for (WmsRequestLine line : lines) {
            if (line.getRefId() != null) {
                RefUsagePoDTO usageDTO = RefUsagePoDTO.builder()
                        .sourceType(ApplicationConstants.WmsRefType.PO.name())
                        .sourceCode(line.getRefHeaderCode())
                        .sourceTransId(line.getRefId())
                        .targetType(ApplicationConstants.WmsRequestType.REQ_GR.getCode())
                        .targetCode(header.getCode())
                        .targetTransId(line.getId())
                        .targetItemId(line.getItemId())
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

    private void recordPoRefUsage(RequestContext context, WmsRequestHeader header, List<WmsRequestLine> lines) {
        if (CollectionUtils.isEmpty(lines)) return;

        List<RefUsagePoDTO> usages = new ArrayList<>();
        for (WmsRequestLine line : lines) {
            if (line.getRefId() != null) {
                RefUsagePoDTO usageDTO = RefUsagePoDTO.builder()
                        .sourceType(ApplicationConstants.WmsRefType.PO.name())
                        .sourceCode(line.getRefHeaderCode())
                        .sourceTransId(line.getRefId())
                        .targetType(ApplicationConstants.WmsRequestType.REQ_GR.getCode())
                        .targetCode(header.getCode())
                        .targetTransId(line.getId())
                        .targetItemId(line.getItemId())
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

    private boolean hasPoReferences(List<WmsRequestLine> lines) {
        return lines.stream()
                .anyMatch(line -> ApplicationConstants.WmsRefType.PO.getCode().equalsIgnoreCase(line.getRefType()));
    }
}
