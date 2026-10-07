package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.lib.dto.RequestContext;

import java.util.List;

/**
 * Strategy/Handler Pattern interface for processing WMS logistics tasks.
 */
public interface WmsTaskProcessSaveHandler {

    boolean supports(WmsTask task);

    /**
     * Chuẩn hóa payload trước validate. Handler có thể loại các execution đã ghi
     * nhận theo idempotency key để retry trả về an toàn, không cộng tồn lần hai.
     */
    default List<WmsTaskExecutionDTO> normalizeExecutions(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> details,
            List<WmsTaskExecutionDTO> executions
    ) {
        return executions;
    }

    void validate(RequestContext context, WmsTask task, List<WmsTaskLine> details, List<WmsTaskExecutionDTO> executions);

    void preProcess(RequestContext context, WmsTask task, List<WmsTaskLine> details, List<WmsTaskExecutionDTO> executions);

    void postProcess(RequestContext context, WmsTask task, List<WmsTaskLine> completedDetails);
}
