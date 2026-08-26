package com.xdp.inv.handler.sync_calculation.gi;

import com.xdp.inv.handler.sync_calculation.CalculationHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Calculation strategy dedicated to a GI created from completed Picking of REQ-GI.
 *
 * <p>The official inventory ledger (allocation, ItemWarehouse, LotMaster, ItemSite,
 * costing and histories) deliberately reuses the proven GI calculation core. Physical
 * ItemLocation dispatch is executed by InvHeaderService only after this calculation
 * succeeds. Keeping a separate factory key prevents the direct GI flow from acquiring
 * request-picking behavior.</p>
 */
@Component
@RequiredArgsConstructor
public class PickingGICalculationHandler implements CalculationHandler<InvHeaderDTO> {

    public static final String TYPE = "GI_PICKING";

    private final GICalculationHandler giCalculationHandler;

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public Map<String, Object> calculate(
            RequestContext context,
            Integer prevStatus,
            InvHeaderDTO header,
            boolean isThrow
    ) {
        return giCalculationHandler.calculate(context, prevStatus, header, isThrow);
    }

    @Override
    public Map<String, Object> calculateSync(
            RequestContext context,
            HeaderRequest request,
            boolean isThrow
    ) {
        return giCalculationHandler.calculateSync(context, request, isThrow);
    }
}
