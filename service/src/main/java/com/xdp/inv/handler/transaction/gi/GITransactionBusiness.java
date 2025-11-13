package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.response.RefTransactionResponse;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class GITransactionBusiness extends BaseGITransactionBusiness {

    private final GITransactionHandler handler;

    @Autowired
    public GITransactionBusiness(GITransactionHandler handler) {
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
            InvTransactionDTO inputDTO,
            InvTransactionDTO outputDTO,
            RefTransactionResponse refResponse,
            boolean ignoreUpdate,
            double baseQuantity,
            String baseUnit,
            double oldQuantity,
            String oldUnit,
            Long oldItemId,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (ignoreUpdate) {
            return;
        }
        itemWarehouseService().updateWarehouseQuantity(
                context, showError, infoMessages, refResponse.getItemWarehouseDTOMap(),
                outputDTO, baseUnit, baseQuantity, oldQuantity
        );
    }

    @Override
    public void processDelete(
            RequestContext context, InvHeader header,
            Set<Long> deleteIds, RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (ObjectUtils.isEmpty(deleteIds)) return;
        itemWarehouseService().deleteWarehouseQuantity(context, deleteIds, refResponse.getItemWarehouseDTOMap());
    }
}
