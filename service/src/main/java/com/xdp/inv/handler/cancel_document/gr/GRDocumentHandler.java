package com.xdp.inv.handler.cancel_document.gr;

import com.xdp.inv.dto.response.BasicInfoResponse;
import com.xdp.inv.handler.cancel_document.AbstractDocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Component
public class GRDocumentHandler extends AbstractDocumentHandler {

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GR.name();
    }

    @Override
    protected DocumentResult processBuildCancel(
            RequestContext context,
            List<InvHeaderDTO> headerDTOs,
            BasicInfoResponse resp
    ) {
        DocumentResult result = new DocumentResult();

        for (InvHeaderDTO headerDTO : headerDTOs) {
            InvHeader cancelHeader = InvHeader.ofDocumentCancel(context, headerDTO);
            cancelHeader.setCode(getInvHeaderService().generateCode(context, headerDTO));

            result.getHeaders().add(cancelHeader);

            List<InvTransactionDTO> transactions = resp.getTransactionByHeader().get(headerDTO.getId());

            int count = 1;

            for (InvTransactionDTO transaction : transactions) {
                validate(context, count, transaction, resp);

                InvTransaction newInvTransaction =
                        InvTransaction.ofDocumentCancel(context, headerDTO, cancelHeader, transaction);

                result.getTransactions().add(newInvTransaction);

                buildAccounting(context, transaction, newInvTransaction, resp, result);

                count++;
            }
        }

        return result;
    }

    @Override
    protected void validateRow(
            RequestContext context,
            int count,
            InvTransactionDTO transaction,
            BasicInfoResponse resp
    ) {
        validate(context, count, transaction, resp);
    }

    protected void validate(RequestContext context, int count,
                            InvTransactionDTO invTransactionDTO,
                            BasicInfoResponse resp
    ) {
        LotMasterDTO lot = Optional.ofNullable(resp.getLotMasterMap().get(invTransactionDTO.getLotId()))
                .orElseThrow(() -> new BusinessException(ValidationCode.lot_not_found));

        ItemDTO itemDTO = resp.getItemMap().getOrDefault(invTransactionDTO.getItemId(), new ItemDTO());
        if (ObjectUtils.isEmpty(itemDTO.getUnit())) {
            throw new BusinessException(
                    ValidationCode.inv_transaction_validate_not_found_check_row_item_unit_base,
                    count, invTransactionDTO.getHeaderCode()
            );
        }

        double baseQty = Objects.equals(itemDTO.getUnit(), invTransactionDTO.getUnit())
                ? invTransactionDTO.getQuantity()
                : getItemExchangeService()
                .convertQuantity(
                        context, invTransactionDTO.getItemId(), invTransactionDTO.getUnit(),
                        itemDTO.getUnit(), invTransactionDTO.getQuantity()
                );

        if (lot.getAvailable() < baseQty) {
            throw new BusinessException(
                    ValidationCode.inv_transaction_validate_not_found_check_row_lot_enough_quantity,
                    lot.getCode()
            );
        }
    }

    @Override
    public void approved(RequestContext context, List<InvHeader> headers) {

    }

}