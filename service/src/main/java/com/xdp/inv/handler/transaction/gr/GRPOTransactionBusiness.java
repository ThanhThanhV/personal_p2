package com.xdp.inv.handler.transaction.gr;

import com.xdp.inv.model.InvHeader;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.inv.dto.response.RefTransactionResponse;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Component
public class GRPOTransactionBusiness extends BaseGRTransactionBusiness {

    private final GRPOTransactionHandler handler;

    public GRPOTransactionBusiness(GRPOTransactionHandler handler) {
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
            ItemDTO itemDTO,
            BigDecimal oldQuantity,
            String oldUnit,
            String oldItemCode,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        // Logic dac thu cho GR-PO: validate quantity refCode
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

        // Gan du lieu khi xu ly nhap tu GR-PO
        outputDTO.setCode(null);
        outputDTO.setRefId(baseDTO.getRefId());
        outputDTO.setRefCode(baseDTO.getRefCode());
        outputDTO.setRefHeaderCode(baseDTO.getRefHeaderCode());
    }

    @Override
    public void processDelete(
            RequestContext context, InvHeader header,
            Set<Long> deleteIds, RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        // if (ObjectUtils.isEmpty(deleteIds)) return;
    }

}
