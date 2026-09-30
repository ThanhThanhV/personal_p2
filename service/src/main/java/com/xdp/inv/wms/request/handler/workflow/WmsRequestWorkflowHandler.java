package com.xdp.inv.wms.request.handler.workflow;

import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.lib.dto.RequestContext;

/**
 * Interface cho việc Xử lý Chuyển đổi Trạng thái Workflow & Giao dịch Phê duyệt
 * theo từng loại Yêu cầu Kho (REQ-GR, REQ-GI, REQ-TRANSFER, REQ-ADJ).
 */
public interface WmsRequestWorkflowHandler {

    boolean supports(WmsRequestHeader header);

    default void onStartRequest(RequestContext context, WmsRequestHeader header) {
    }

    void onApprove(RequestContext context, WmsRequestHeader header);

    void onReject(RequestContext context, WmsRequestHeader header);

    void onClose(RequestContext context, WmsRequestHeader header);

    void startWorkflow(RequestContext context, WmsRequestHeader header);

    void cancelWorkflow(RequestContext context, WmsRequestHeader header);

    String getWorkflowRootType(WmsRequestHeader header);

}
