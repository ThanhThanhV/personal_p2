package com.xdp.inv.wms.request.handler.workflow;

import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.request.service.transfer.WmsTransferRequestExecutionService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Workflow riêng của yêu cầu điều chuyển REQ-TRANSFER. */
@Component
@Order(80)
@RequiredArgsConstructor
public class TransferRequestWorkflowHandler extends AbstractWmsRequestWorkflowHandler {

    private final WmsRequestLineRepo requestLineRepo;

    private final WmsTransferRequestExecutionService transferExecutionService;
    private final WmsConfigService wmsConfigService;

    @Override
    public boolean supports(WmsRequestHeader header) {
        return header != null
                && ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode()
                .equalsIgnoreCase(header.getType());
    }

    @Override
    public String getWorkflowRootType(WmsRequestHeader header) {
        return ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode();
    }

    @Override
    public void onStartRequest(RequestContext context, WmsRequestHeader header) {
        if (!wmsConfigService.getWmsConfig(context).isEnableAllocation()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_config_validate_not_equals_enable_allocation
            );
        }
        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndHeaderId(
                context.getCompanyId(),
                header.getId()
        );
        if (CollectionUtils.isEmpty(lines)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_not_blank_lines
            );
        }

        boolean invalidLine = lines.stream().anyMatch(this::isInvalidTransferLine);
        if (invalidLine) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_master_validate_required_data_transfer
            );
        }

        // REQ-TRANSFER giữ tồn nguồn ngay khi gửi duyệt để các chứng từ khác không dùng trùng.
        transferExecutionService.reserve(context, header);
    }

    @Override
    public void onApprove(RequestContext context, WmsRequestHeader header) {
        validateStatusForApprove(header);
        header.setStatus(ApplicationConstants.STATUS_APPROVED);
        header.setState(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode());
    }

    @Override
    public void onReject(RequestContext context, WmsRequestHeader header) {
        validateStatusForReject(header);
        transferExecutionService.release(context, header);
        header.setStatus(ApplicationConstants.STATUS_REJECTED);
        header.setState(ApplicationConstants.WmsRequestState.CANCELLED.getCode());
    }

    @Override
    public void onClose(RequestContext context, WmsRequestHeader header) {
        validateStatusForCancel(header);
        transferExecutionService.release(context, header);
        header.setStatus(ApplicationConstants.STATUS_CANCELLED);
        header.setState(ApplicationConstants.WmsRequestState.CANCELLED.getCode());
    }

    private boolean isInvalidTransferLine(WmsRequestLine line) {
        boolean sourceHasLocation = line.getLocationId() != null;
        boolean targetHasLocation = line.getToLocationId() != null;
        boolean sameStorage = Objects.equals(line.getSiteId(), line.getToSiteId())
                && Objects.equals(line.getWarehouseId(), line.getToWarehouseId())
                && Objects.equals(line.getLocationId(), line.getToLocationId());
        BigDecimal requested = line.getReqQuantity() != null
                ? line.getReqQuantity()
                : BigDecimal.ZERO;
        BigDecimal executed = line.getExecutedQuantity() != null
                ? line.getExecutedQuantity()
                : BigDecimal.ZERO;

        return line.getItemId() == null
                || line.getSiteId() == null
                || line.getWarehouseId() == null
                || line.getToSiteId() == null
                || line.getToWarehouseId() == null
                || line.getLotId() == null
                || sourceHasLocation != targetHasLocation
                || sameStorage
                || requested.compareTo(BigDecimal.ZERO) <= 0
                || executed.abs().compareTo(ApplicationConstants.EPSILON) >= 0;
    }
}
