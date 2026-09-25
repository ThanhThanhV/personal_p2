package com.xdp.inv.handler.import_data.gr;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.product.ProductionProductImportValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** Import GR-PROD va doi soat thanh pham voi lenh san xuat tren MRP. */
@Component
@RequiredArgsConstructor
public class GRProdImportHandler extends GrImportHandler {

    private final ProductionProductImportValidator productValidator;

    @Override
    public ApplicationConstants.TransactionType getType() {
        return ApplicationConstants.TransactionType.GR_PROD;
    }

    @Override
    protected boolean supportsImportTransType(String transType, String transactionType) {
        return ApplicationConstants.TransactionType.GR_PROD.getValue()
                .equalsIgnoreCase(transType);
    }

    @Override
    protected void validatePreparedBatch(
            RequestContext context,
            List<InvHeaderDTO> headers,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        productValidator.validate(context, headers, errors);
    }
}
