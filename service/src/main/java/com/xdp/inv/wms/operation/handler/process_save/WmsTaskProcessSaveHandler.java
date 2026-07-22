package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskDetail;
import com.xdp.lib.dto.RequestContext;

import java.util.List;

/**
 * Strategy/Handler Pattern interface for processing WMS logistics tasks.
 */
public interface WmsTaskProcessSaveHandler {

    boolean supports(WmsTask task);

    void validate(RequestContext context, WmsTask task, List<WmsTaskDetail> details, List<WmsTaskExecutionDTO> executions);

    void preProcess(RequestContext context, WmsTask task, List<WmsTaskDetail> details, List<WmsTaskExecutionDTO> executions);

    void postProcess(RequestContext context, WmsTask task, List<WmsTaskDetail> completedDetails);
}
