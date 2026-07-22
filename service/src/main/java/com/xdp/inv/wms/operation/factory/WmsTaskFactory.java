package com.xdp.inv.wms.operation.factory;

import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskDetail;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Factory Method Pattern: Encapsulates creation logic for WMS logistics tasks
 * (PUT_AWAY, PICKING, TRANSFER, AUDIT) and task detail lines.
 */
@Component
public class WmsTaskFactory {

    public WmsTask createHeader(RequestContext context, String taskCode, ApplicationConstants.WmsTaskType taskType,
                                 ApplicationConstants.WmsRefType refType, String refCode, Long siteId, Long warehouseId) {
        return WmsTask.of(context, taskCode, taskType, refType, refCode, siteId, warehouseId);
    }

    public List<WmsTaskDetail> createDetails(RequestContext context, Long taskId, ApplicationConstants.WmsTaskType taskType,
                                              List<InvTransactionDTO> transactions) {
        List<WmsTaskDetail> details = new ArrayList<>();
        for (InvTransactionDTO tx : transactions) {
            details.add(WmsTaskDetail.of(context, taskId, tx));
        }
        return details;
    }
}
