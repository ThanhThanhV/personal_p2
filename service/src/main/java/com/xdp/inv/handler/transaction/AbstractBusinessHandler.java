package com.xdp.inv.handler.transaction;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Slf4j
public abstract class AbstractBusinessHandler<H extends BaseTransactionDTO> implements BusinessHandler<H> {

    @Override
    public void processBusiness(
            RequestContext context,
            InvHeader header,
            TransactionRequest<H> request,
            RefTransactionResponse refResponse,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        boolean showError = request.isShowError();

        for (H record : request.getTransactions()) {
            try {
                validateCommon(header, record, showError, infoMessages);
                processRecord(context, header, record, refResponse, showError, infoMessages);
            } catch (BusinessException e) {
                throw new BusinessException(e.getMessage());
            }
        }
    }

    protected abstract void processRecord(
            RequestContext context,
            InvHeader header,
            H record,
            RefTransactionResponse refResponse,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    );

    protected void validateCommon(
            InvHeader header,
            H record,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages
    ) {
        Long checkId = record.getCheckId();

        if (ObjectUtils.isEmpty(record.getItemCode())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "item",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_item_code
            );
        }
        if (ObjectUtils.isEmpty(record.getSiteCode())) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "site",
                    ApplicationConstants.ValidationCode.inv_header_validate_required_site_code
            );
        }

        //  Kiem tra co phai Loai dieu chinh khong?
        boolean isAdjust = header.getTransaction().contains(ApplicationConstants.TransactionType.ADJ.getValue());

        if (!isAdjust && (ObjectUtils.isEmpty(record.getQuantity()) || record.getQuantity().compareTo(BigDecimal.ZERO) <= 0)) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "quantity",
                    ApplicationConstants.ValidationCode.transaction_validate_not_blank_quantity
            );
        }
    }

    protected String buildGITransactionKey(InvTransactionDTO dto) {
        return StringUtils.buildMultiKey(
                dto.getSiteCode(), dto.getWarehouseCode(), dto.getLocationCode(),
                dto.getItemCode(), dto.getUnit(), dto.getQuantity()
        );
    }

    protected String buildTransactionKey(InvTransactionDTO dto) {
        return StringUtils.buildMultiKey(
                dto.getSiteCode(), dto.getWarehouseCode(),
                dto.getItemCode(), dto.getUnit(), dto.getQuantity()
        );
    }

}
