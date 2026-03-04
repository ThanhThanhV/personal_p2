package com.xdp.inv.handler.cancel_document.gr;

import com.xdp.inv.dto.response.BasicInfoResponse;
import com.xdp.inv.handler.cancel_document.AbstractDocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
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
import java.util.Objects;
import java.util.Optional;

@Component
public class GRDocumentHandler extends AbstractDocumentHandler {

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GR.name();
    }

    @Override
    protected boolean isIncrease() {
        return false;
    }

    @Override
    protected void validateRow(
            RequestContext context,
            int count,
            InvTransactionDTO transaction,
            BasicInfoResponse resp
    ) {
        validateTransaction(context, count, transaction, resp);
    }

    @Override
    protected void afterBuildTransaction(RequestContext context, InvHeaderDTO headerDTO, InvTransactionDTO transaction, InvHeader cancelHeader, InvTransaction newInvTransaction, BasicInfoResponse resp, DocumentResult result) {

    }

    protected void validateTransaction(RequestContext context,
                                       int count,
                                       InvTransactionDTO invTransactionDTO,
                                       BasicInfoResponse resp
    ) {
        LotMasterDTO lot = Optional.ofNullable(resp.getLotMasterMap().get(invTransactionDTO.getLotId()))
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.inv_transaction_validate_not_found_check_row_lot
                ));

        if (ObjectUtils.isEmpty(lot.getStatus())
                || Objects.equals(lot.getStatus(), ApplicationConstants.STATUS_INACTIVE)) {
            throw new BusinessException(ValidationCode.inv_transaction_validate_not_found_check_row_lot_status, lot.getCode());
        }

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
                processTransaction(context, headerDTO, transaction, resp, result);
            }
        });

        result.setItemSites(resp.getItemSiteMap().values().stream().toList());
        result.setItemWarehouses(resp.getItemWarehouseMap().values().stream().toList());

        return result;
    }

    private void processTransaction(
            RequestContext context,
            InvHeaderDTO headerDTO,
            InvTransactionDTO transaction,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        ItemDTO itemDTO = resp.getItemMap().get(transaction.getItemId());

        double restoreQty = convertToBase(context, transaction, itemDTO);

        updateLot(context, headerDTO, transaction, restoreQty, resp, result);

        updateItemWarehouse(context, headerDTO, transaction, restoreQty, resp, result);

        updateItemSite(context, headerDTO, transaction, restoreQty, resp, result);
    }

    private void updateLot(
            RequestContext context,
            InvHeaderDTO headerDTO,
            InvTransactionDTO transaction,
            double qty,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        updateLotBase(
                context, headerDTO, transaction, qty,
                resp, result, ApplicationConstants.Command.DECREASE
        );
    }

    private void updateItemWarehouse(
            RequestContext context,
            InvHeaderDTO headerDTO,
            InvTransactionDTO transaction,
            double qty,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        ItemWarehouseDTO oldItemWarehouseDTO = updateItemWarehouseBase(context, transaction, qty, resp);

        ItemWarehouseDTO currentItemWarehouse =
                resp.getItemWarehouseMap()
                        .get(buildKeyItemWarehouse(transaction));

        result.getItemWarehouseHistories().add(
                ItemWarehouseHistoryDTO.buildHistoryCancelGR(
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
            InvTransactionDTO transaction,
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
                        t -> t.getTotalAmount()
                                .divide(BigDecimal.valueOf(qty), MathContext.DECIMAL128)
                );

        ItemSiteDTO current =
                resp.getItemSiteMap()
                        .get(buildKeyItemSite(resp.isCompany(), transaction));

        result.getItemSiteHistories().add(
                ItemSiteHistoryDTO.buildHistoryCancelGR(
                        headerDTO,
                        current,
                        oldItemSiteDTO
                )
        );
    }

}