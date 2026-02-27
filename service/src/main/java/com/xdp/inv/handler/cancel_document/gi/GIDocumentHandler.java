package com.xdp.inv.handler.cancel_document.gi;

import com.xdp.inv.dto.response.BasicInfoResponse;
import com.xdp.inv.handler.cancel_document.AbstractDocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class GIDocumentHandler extends AbstractDocumentHandler {

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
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
                validate(count, transaction, resp);

                InvTransaction newInvTransaction =
                        InvTransaction.ofDocumentCancel(
                                context, headerDTO, cancelHeader, transaction
                        );

                result.getTransactions().add(newInvTransaction);

                buildLotTransactions(context, transaction, cancelHeader, newInvTransaction, result);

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
        validate(count, transaction, resp);
    }

    private void validate(int count, InvTransactionDTO transaction, BasicInfoResponse resp) {
        List<LotTransactionDTO> lots = transaction.getLotTransactions();
        if (ObjectUtils.isEmpty(lots)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
        }

        for (LotTransactionDTO lotTransactionDTO : lots) {
            LotMasterDTO lot = Optional.ofNullable(resp.getLotMasterMap().get(lotTransactionDTO.getLotId()))
                    .orElseThrow(() -> new BusinessException(ValidationCode.lot_not_found));

            if (lot.getQuantity() < lotTransactionDTO.getQuantity()) {
                throw new BusinessException(
                        ValidationCode.inv_transaction_validate_not_found_check_row_lot_enough_quantity,
                        lot.getCode()
                );
            }
        }
    }

    protected void buildLotTransactions(
            RequestContext context,
            InvTransactionDTO invTransactionDTO,
            InvHeader cancelHeader,
            InvTransaction newTransaction,
            DocumentResult result
    ) {
        List<LotTransactionDTO> lotDTOs = invTransactionDTO.getLotTransactions();

        if (ObjectUtils.isEmpty(lotDTOs)) {
            return;
        }

        for (LotTransactionDTO lotDTO : lotDTOs) {
            LotTransaction lotTransaction =
                    LotTransaction.ofDocumentCancel(context, cancelHeader, newTransaction, lotDTO);

            result.getLotTransactions().add(lotTransaction);
        }
    }

    @Override
    public void approved(RequestContext context, List<InvHeader> headers) {

    }

}
