package com.xdp.inv.wms.request.handler.workflow;

import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.workflow.sdk.service.WorkflowService;
import io.vertx.core.json.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

/**
 * Lớp Cơ Sở Abstract Base Handler cho Chuyển đổi Trạng thái Workflow Yêu cầu Kho WMS (workflow).
 * Gom các chốt chặn trạng thái dùng chung và kiểm tra an toàn cho phiếu đã Phê duyệt.
 */
@Slf4j
public abstract class AbstractWmsRequestWorkflowHandler implements WmsRequestWorkflowHandler {

    @Autowired
    protected WorkflowService workflowService;

    @Override
    public void startWorkflow(RequestContext context, WmsRequestHeader header) {
        String entity = StringUtils.toEntityName(WmsRequestHeader.class);
        Map<String, Object> variables = MapUtils.processMapperData(JsonObject.mapFrom(header).getMap());
        workflowService.startRequest(context, header.getId(), entity, getWorkflowRootType(header), header.getCode(), variables);
    }

    @Override
    public void cancelWorkflow(RequestContext context, WmsRequestHeader header) {
        String entityName = StringUtils.toEntityName(WmsRequestHeader.class);
        workflowService.cancelRequest(context, header.getId(), entityName, getWorkflowRootType(header));
    }

    @Override
    public String getWorkflowRootType(WmsRequestHeader header) {
        if (header != null && header.getType() != null) {
            return header.getType();
        }
        return "WMS_REQUEST";
    }

    protected void validateStatusForApprove(WmsRequestHeader header) {
        if (header == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_blank_header);
        }
        if (!ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            log.error("Failed to approve Request {}: invalid state {}", header.getCode(), header.getStatus());
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_invalid_status, header.getStatus());
        }
    }

    protected void validateStatusForReject(WmsRequestHeader header) {
        validateStatusForCancel(header);
    }

    protected void validateStatusForCancel(WmsRequestHeader header) {
        if (header == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_request_validate_not_blank_header);
        }
        // Safety Guard: Blocking cancellation of APPROVED requests
        if (ApplicationConstants.STATUS_APPROVED.equals(header.getStatus())) {
            log.error("Safety Guard Exception: Blocked cancellation of already APPROVED Request {}", header.getCode());
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_invalid_status, header.getStatus());
        }
        if (!ApplicationConstants.STATUS_NEW.equals(header.getStatus()) && !ApplicationConstants.STATUS_PENDING.equals(header.getStatus())) {
            log.error("Failed to cancel/reject Request {}: invalid state {}", header.getCode(), header.getStatus());
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_invalid_status, header.getStatus());
        }
    }

}
