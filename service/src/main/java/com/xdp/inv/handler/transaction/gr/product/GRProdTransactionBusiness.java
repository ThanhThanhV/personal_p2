package com.xdp.inv.handler.transaction.gr.product;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.handler.transaction.gr.BaseGRTransactionBusiness;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Business adapter cua GR-PROD tren pipeline GR hien huu. */
public class GRProdTransactionBusiness extends BaseGRTransactionBusiness {

    private final GRProdTransactionHandler handler;

    GRProdTransactionBusiness(GRProdTransactionHandler handler) {
        this.handler = handler;
    }

    @Override
    protected String generateCode(RequestContext context, InvHeader header) {
        return handler.generateCode(context, header);
    }

    @Override
    protected void afterProcess(
            RequestContext context,
            boolean showError,
            InvTransactionDTO input,
            InvTransactionDTO output,
            RefTransactionResponse response,
            ItemDTO item,
            BigDecimal oldQuantity,
            String oldUnit,
            String oldCode,
            Map<Long, List<InfoMessageDTO>> messages
    ) {
        // Base GR da hoan tat quy doi don vi va chuan hoa kho/vi tri/lot.
    }

    @Override
    public void processDelete(
            RequestContext context,
            InvHeader header,
            Set<Long> ids,
            RefTransactionResponse response,
            Map<Long, List<InfoMessageDTO>> messages
    ) {
        // Base handler xoa dong trong cung transaction.
    }
}
