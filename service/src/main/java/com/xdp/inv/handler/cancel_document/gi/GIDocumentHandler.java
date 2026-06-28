package com.xdp.inv.handler.cancel_document.gi;

import com.xdp.inv.dto.response.BasicInfoResponse;
import com.xdp.inv.handler.cancel_document.AbstractDocumentHandler;
import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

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
    protected void buildBasicInfoResponse(RequestContext context, BasicInfoResponse resp) {

    }

    @Override
    public void saveBatchOtherAll(RequestContext context, Set<Long> headerIds, List<InvHeaderDTO> headers, DocumentResult result) {

    }

    @Override
    protected boolean isIncrease() {
        // Huy xuat thi ghi nhan Tang len
        return true;
    }

    @Override
    protected void validateRow(
            RequestContext context,
            int count,
            InvHeaderDTO header,
            InvTransactionDTO transaction,
            BasicInfoResponse resp
    ) {
        validateTransaction(count, header, transaction, resp);
    }

    private void validateTransaction(int count, InvHeaderDTO header, InvTransactionDTO transaction, BasicInfoResponse resp) {
        List<LotTransactionDTO> lots = transaction.getLotTransactions();
        if (ObjectUtils.isEmpty(lots)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
        }

        for (LotTransactionDTO lotTransactionDTO : lots) {
            LotMasterDTO lot = Optional.ofNullable(resp.getLotMasterMap().get(lotTransactionDTO.getLotCode()))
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
        saveBatchAll(context, resp.getHeaderIds(), headers, result);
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

        // Xu ly tinh toan ItemSite
        recalculateItemSite(context, resp, result);

        result.setLotMasters(resp.getLotMasterMap().values().stream().toList());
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
        BigDecimal restoreQty = transaction.getQuantity();

        updateLot(context, headerDTO, transaction, restoreQty, resp, result);

        updateItemWarehouse(context, headerDTO, transaction, restoreQty, resp, result);
    }

    private void updateLot(
            RequestContext context,
            InvHeaderDTO headerDTO,
            LotTransactionDTO transaction,
            BigDecimal qty,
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

    protected void recalculateItemSite(
            RequestContext context,
            BasicInfoResponse resp,
            DocumentResult result
    ) {
        Map<Long, List<LotTransactionDTO>> lotMap = resp.getLotTransactionGroupHeaderMap();
        if (ObjectUtils.isEmpty(lotMap)) {
            return;
        }

        for (Map.Entry<Long, List<LotTransactionDTO>> headerEntry : lotMap.entrySet()) {
            Long headerId = headerEntry.getKey();
            InvHeaderDTO headerDTO = resp.getHeaderMap().get(headerId);

            if (ObjectUtils.isEmpty(headerDTO)) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_found);
            }

            Map<String, List<LotTransactionDTO>> lotGroup =
                    headerEntry.getValue().stream()
                            .filter(Objects::nonNull)
                            .collect(Collectors.groupingBy(
                                    lot -> buildKeyItemSite(resp.isCompany(), lot)
                            ));

            for (Map.Entry<String, List<LotTransactionDTO>> entry : lotGroup.entrySet()) {
                String key = entry.getKey();
                List<LotTransactionDTO> lotTxs = entry.getValue();

                BigDecimal quantity = BigDecimal.ZERO;
                List<Long> transactionIds = new ArrayList<>();

                for (LotTransactionDTO tx : lotTxs) {
                    quantity = quantity.add(BigDecimal.valueOf(tx.getQuantity()));

                    if (ObjectUtils.isNotEmpty(tx.getInvTransactionId())) {
                        transactionIds.add(tx.getInvTransactionId());
                    }
                }

                ItemSiteDTO current = resp.getItemSiteMap().get(key);
                if (current == null) continue;

                ItemSiteDTO old = MapperUtils.copy(current, new ItemSiteDTO());

                BigDecimal currentAvailable = BigDecimal.valueOf(current.getAvailable());

                BigDecimal newAvailable = currentAvailable.add(quantity);

                current.setAvailable(newAvailable.doubleValue());
                current.setUpdateBy(context.getRequester());

                resp.getItemSiteMap().put(key, current);

                ItemSiteHistoryDTO history =
                        ItemSiteHistoryDTO.buildHistoryCancelGI(headerDTO, current, old);

                history.setTransactionIds(transactionIds);
                history.setQuantity(quantity.doubleValue());

                result.getItemSiteHistories().add(history);
            }
        }
    }

}
