package com.xdp.inv.handler.transaction.gi;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Component
public class GISOTransactionBusiness extends BaseGITransactionBusiness {

    private final GISOTransactionHandler handler;

    public GISOTransactionBusiness(GISOTransactionHandler handler) {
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
            BigDecimal baseQuantity,
            String baseUnit,
            BigDecimal oldQuantity,
            String oldUnit,
            String oldItemCode,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        if (ignoreUpdate) {
            return;
        }
        // Logic dac thu cho GI-SO: validate quantity refCode
        String refCode = inputDTO.getRefCode();
        if (ObjectUtils.isEmpty(refCode)) {
            handleInfoMessages(
                    showError, infoMessages, inputDTO.getCheckId(), "refCode",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_ref_code
            );
            return;
        }

        BaseTransactionDTO baseDTO = refResponse.getBaseTransactionDTOMap().get(refCode);
        if (ObjectUtils.isEmpty(baseDTO)) {
            handleInfoMessages(
                    showError, infoMessages, inputDTO.getCheckId(), "refCode",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_ref_code
            );
            return;
        }

        if (ObjectUtils.isEmpty(baseDTO.getRefHeaderCode())) {
            handleInfoMessages(
                    showError, infoMessages, inputDTO.getCheckId(), "refHeaderCode",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_ref_header_code
            );
            return;
        }

        // Gan du lieu khi xu ly nhap tu GI-SO
        outputDTO.setCode(null);
        outputDTO.setRefId(baseDTO.getRefId());
        outputDTO.setRefCode(baseDTO.getRefCode());
        outputDTO.setRefHeaderCode(baseDTO.getRefHeaderCode());

        /*ItemDTO itemDTO = refResponse.getItemDTOMap().get(inputDTO.getItemCode());
        ItemDTO oldItemDTO = refResponse.getItemDTOMap().get(oldItemId);
        ItemDTO soItemDTO = refResponse.getItemDTOMap().get(baseDTO.getItemCode());*/

        /*double baseNewQuantity = BaseTransactionHandler.convertToBaseQuantity(itemDTO, inputDTO.getUnit(), inputDTO.getQuantity());
        double baseOldQuantity = BaseTransactionHandler.convertToBaseQuantity(oldItemDTO, oldUnit, oldQuantity);
        double baseSoQuantity = BaseTransactionHandler.convertToBaseQuantity(soItemDTO, baseDTO.getUnit(), baseDTO.getQuantity());*/

        /*ValidateUtils.validateAndUpdateQuantity(
                showError, infoMessages, inputDTO.getId(), refCode,
                baseNewQuantity, baseOldQuantity, baseSoQuantity,
                refResponse.getUpdateQuantityOtherMap(), refResponse.getUpdateOtherByMap(),
                ApplicationConstants.ValidationCode.transaction_validate_check_value_do_quantity_exceed
        );*/
    }

    @Override
    public void processDelete(
            RequestContext context,
            InvHeader header,
            Set<Long> deleteIds,
            RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        // if (ObjectUtils.isEmpty(deleteIds)) return;
        // itemWarehouseService().deleteWarehouseQuantity(context, deleteIds, refResponse.getItemWarehouseDTOMap());
    }

}
