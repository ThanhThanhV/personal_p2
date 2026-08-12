package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class GITransactionBusiness extends BaseGITransactionBusiness {

    @Autowired
    private GITransactionHandler handler;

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
            BigDecimal baseQuantity,
            String baseUnit,
            BigDecimal oldQuantity,
            String oldUnit,
            String oldItemCode,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        try {
            itemWarehouseService().validateAndConsumeAvailableInMemory(
                    refResponse.getItemWarehouseDTOMap(), outputDTO, baseQuantity);
        } catch (BusinessException e) {
            com.xdp.inv.utils.ValidateUtils.handleInfoMessages(
                    showError, infoMessages, outputDTO.getCheckId(), "available",
                    ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough);
        }
    }

    @Override
    public void processDelete(
            RequestContext context, InvHeader header,
            Set<Long> deleteIds, RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        // if (ObjectUtils.isEmpty(deleteIds)) return;
        // itemWarehouseService().deleteWarehouseQuantity(context, deleteIds, refResponse.getItemWarehouseDTOMap());
    }

}
