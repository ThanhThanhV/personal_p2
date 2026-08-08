package com.xdp.inv.wms.operation.handler.workflow;

import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.lib.dto.RequestContext;

/**
 * Strategy/Handler interface for managing WMS Task Workflows.
 */
public interface WmsTaskWorkflowHandler {

    boolean supports(WmsTask task);

    void startWorkflow(RequestContext context, WmsTask task);

    void cancelWorkflow(RequestContext context, WmsTask task);

    String getWorkflowRootType(WmsTask task);

    void onStartTask(RequestContext context, WmsTask task);

    void onApprove(RequestContext context, WmsTask task);

    void onReject(RequestContext context, WmsTask task);

    void onClose(RequestContext context, WmsTask task);
}
