package com.xdp.inv.wms.request.service.outbound;

import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Ensures Picking exists after an approved REQ-GI transaction commits.
 *
 * <p>This service is called from the shared request transition so workflow callbacks and the
 * direct approve API have identical outbound behavior.</p>
 */
@Service
@RequiredArgsConstructor
public class WmsAutomaticPickingService {

    private final WmsConfigService wmsConfigService;
    private final ObjectProvider<WmsTaskService> wmsTaskServiceProvider;

    public void ensureAfterApproval(
            RequestContext context,
            WmsRequestHeader approved
    ) {
        if (approved == null
                || !ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(approved.getType())) {
            return;
        }

        TenantWmsConfig config = wmsConfigService.getWmsConfig(
                context,
                approved.getWmsConfigData(),
                approved.getCreateDate()
        );
        // REQ-GI vẫn giữ tồn khi tắt Warehouse Logistics, nhưng GI sẽ claim
        // trực tiếp allocation của request. Không được sinh task Picking ở nhánh này.
        boolean autoCreate = config != null
                && config.isEnableWarehouseLogistics()
                && ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode()
                .equals(config.getPickingCreationMode());
        if (!autoCreate) {
            return;
        }

        // The generator is idempotent: it returns the existing open task when one is present.
        // Do not swallow failures. A successful approve response must mean the automatic Picking
        // plan and its PICKING_PLANNED fulfillments are queryable.
        wmsTaskServiceProvider.getObject()
                .generatePickingTaskFromRequest(context, approved.getCode());
    }
}
