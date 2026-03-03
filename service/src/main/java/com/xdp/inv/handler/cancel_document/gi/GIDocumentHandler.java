package com.xdp.inv.handler.cancel_document.gi;

import com.xdp.inv.dto.response.BasicInfoResponse;
import com.xdp.inv.handler.cancel_document.AbstractDocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;
import java.util.Optional;

@Component
public class GIDocumentHandler extends AbstractDocumentHandler {

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
    }

    @Override
    protected void afterBuildTransaction(RequestContext context, InvHeaderDTO headerDTO, InvTransactionDTO transaction, InvHeader cancelHeader, InvTransaction newInvTransaction, BasicInfoResponse resp, DocumentResult result) {
        buildLotTransactions(context, transaction, cancelHeader, newInvTransaction, result);
    }

    @Override
    protected boolean isIncrease() {
        return true;
    }

    @Override
    protected void validateRow(
            RequestContext context,
            int count,
            InvTransactionDTO transaction,
            BasicInfoResponse resp
    ) {
        validateTransaction(count, transaction, resp);
    }

    private void validateTransaction(int count, InvTransactionDTO transaction, BasicInfoResponse resp) {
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
    @Transactional
    public void approved(RequestContext context, List<InvHeaderDTO> headers) {
        // Validate
        validateHeaders(headers);

        // Lay thong tin du lieu
        BasicInfoResponse resp = buildBasicInfoResponse(context, headers);

        // Xu ly phe duyet
        DocumentResult result = processApproved(context, resp);

        // Xu ly luu
        saveBatchAll(context, resp.getHeaderCodes(), result);
    }

    private DocumentResult processApproved(
            RequestContext context,
            BasicInfoResponse resp
    ) {
        DocumentResult result = new DocumentResult();

        resp.getTransactionGroupMap().forEach((headerId, transactions) -> {
            InvHeaderDTO headerDTO = resp.getHeaderMap().get(headerId);

            for (InvTransactionDTO transaction : transactions) {
                List<LotTransactionDTO> lotTransactions = transaction.getLotTransactions();
                for (LotTransactionDTO lotTransaction : lotTransactions) {
                    processTransaction(context, headerDTO, lotTransaction, resp, result);
                }
            }
        });

        result.setItemSites(resp.getItemSiteMap().values().stream().toList());
        result.setItemWarehouses(resp.getItemWarehouseMap().values().stream().toList());

        return result;
    }

    private void processTransaction(
            RequestContext context,
            InvHeaderDTO headerDTO,
            LotTransactionDTO transaction,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        double restoreQty = transaction.getQuantity();

        updateLot(context, headerDTO, transaction, restoreQty, resp, result);

        updateItemWarehouse(context, headerDTO, transaction, restoreQty, resp, result);

        updateItemSite(context, headerDTO, transaction, restoreQty, resp, result);
    }

    private void updateLot(
            RequestContext context,
            InvHeaderDTO headerDTO,
            LotTransactionDTO transaction,
            double qty,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        updateLotBase(
                context, headerDTO, transaction, qty,
                resp, result, ApplicationConstants.Command.INCREASE
        );
    }

    private void updateItemWarehouse(
            RequestContext context,
            InvHeaderDTO headerDTO,
            LotTransactionDTO transaction,
            double qty,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        ItemWarehouseDTO oldItemWarehouseDTO = updateItemWarehouseBase(context, transaction, qty, resp);

        ItemWarehouseDTO currentItemWarehouse =
                resp.getItemWarehouseMap()
                        .get(buildKeyItemWarehouse(transaction));

        result.getItemWarehouseHistories().add(
                ItemWarehouseHistoryDTO.buildHistoryCancelGI(
                        headerDTO,
                        transaction,
                        currentItemWarehouse,
                        oldItemWarehouseDTO
                )
        );
    }

    private void updateItemSite(
            RequestContext context,
            InvHeaderDTO headerDTO,
            LotTransactionDTO transaction,
            double qty,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        ItemSiteDTO oldItemSiteDTO =
                updateItemSiteBase(
                        context,
                        transaction,
                        qty,
                        resp,
                        t -> {
                            BigDecimal totalAmount =
                                    Optional.ofNullable(t.getTotalAmount())
                                            .orElse(BigDecimal.ZERO);

                            return totalAmount.multiply(
                                    BigDecimal.valueOf(qty),
                                    MathContext.DECIMAL128
                            );
                        }
                );

        ItemSiteDTO current =
                resp.getItemSiteMap()
                        .get(buildKeyItemSite(resp.isCompany(), transaction));

        result.getItemSiteHistories().add(
                ItemSiteHistoryDTO.buildHistoryCancelGI(
                        headerDTO,
                        current,
                        oldItemSiteDTO
                )
        );
    }

}
