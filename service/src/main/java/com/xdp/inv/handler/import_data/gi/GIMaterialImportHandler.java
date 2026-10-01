package com.xdp.inv.handler.import_data.gi;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.import_data.dto.ImportErrors;
import com.xdp.inv.handler.import_data.material.ProductionMaterialImportValidator;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** Import phieu xuat NVL san xuat va doi soat tung dong voi BOM tren MRP. */
@Component
@RequiredArgsConstructor
public class GIMaterialImportHandler extends GiImportHandler {

    private final ProductionMaterialImportValidator materialValidator;

    @Override
    public ApplicationConstants.TransactionType getType() {
        return ApplicationConstants.TransactionType.GI_MATERIAL;
    }

    @Override
    protected boolean supportsImportTransType(String transType, String transactionType) {
        return ApplicationConstants.TransactionType.GI_MATERIAL.getValue()
                .equalsIgnoreCase(transType);
    }

    @Override
    protected void validatePreparedBatch(
            RequestContext context,
            List<InvHeaderDTO> headers,
            RefTransactionResponse response,
            ImportErrors errors
    ) {
        materialValidator.validate(context, headers, errors, false);
    }
}
