package com.xdp.inv.handler.sync_calculation.transfer;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.stereotype.Component;

/**
 * Adapter calculation của luồng điều chuyển V1 dùng type {@code TRN}.
 *
 * @deprecated Dùng luồng Transfer V2 với type {@code TRANSFER}.
 */
@Deprecated(since = "Transfer V2", forRemoval = true)
@Component
public class LegacyTransferCalculationHandler extends TransferCalculationHandler {

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.TRN.getValue();
    }
}
