package com.xdp.inv.handler.cancel_document.gi;

/**
 * LUONG HUY CHUNG TU V1 DA DUOC VO HIEU HOA TOAN BO.
 * HE THONG CHI SU DUNG LUONG HUY CHUNG TU PHIEN BAN 2.
 *
 *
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
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.scm_invoice.sdk.dto.ApInvoiceTransactionDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * @deprecated Luồng hủy GI cũ tính theo snapshot/code. Dùng {@link GIDocumentHandlerV2}.
 * /
@Slf4j
@Deprecated
public class GIDocumentHandler extends AbstractDocumentHandler {

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
    }

    @Override
    protected void afterBuildTransaction(RequestContext context, InvHeaderDTO headerDTO, InvTransactionDTO transaction, InvHeader cancelHeader, InvTransaction newInvTransaction, BasicInfoResponse resp, DocumentResult result) {
        buildLotTransactions(context, transaction, cancelHeader, newInvTransaction, result);
    }

    /**
     * Load thêm dữ liệu AP Invoice cho GI_RET để validate không được hủy nếu đã có credit note.
     * refHeaderCodes ở đây là mã phiếu GR gốc (GI_RET tham chiếu tới GR).
     * /
    @Override
    protected void buildBasicInfoResponse(RequestContext context, BasicInfoResponse resp) {
        Set<String> refHeaderCodes = resp.getRefHeaderCodes();
        if (ObjectUtils.isEmpty(refHeaderCodes)) {
            return;
        }

        boolean hasGiRet = resp.getHeaderMap().values().stream()
                .anyMatch(h -> ApplicationConstants.TransactionType.GI_RET.getValue().equals(h.getTransType()));

        if (!hasGiRet) {
            return;
        }

        log.info("---> GIDocumentHandler.buildBasicInfoResponse() ---> load AP invoice for GI_RET, refHeaderCodes={}", refHeaderCodes);

        Map<String, ApInvoiceTransactionDTO> apInvoiceMap =
                Optional.ofNullable(sharedInvoiceAPI.getApInvoiceTransactionByGR(context, refHeaderCodes))
                        .orElse(Collections.emptyList())
                        .stream()
                        .collect(Collectors.toMap(
                                m -> StringUtils.buildMultiKey(m.getGrHeaderCode(), m.getRefTransactionId()),
                                m -> m,
                                (a, b) -> a
                        ));

        resp.setApInvoiceTransactionMap(apInvoiceMap);
        log.info("---> GIDocumentHandler.buildBasicInfoResponse() ---> loaded {} AP invoice entries", apInvoiceMap.size());
    }

    /**
     * Khi hủy phiếu GI_RET (xuất trả NCC):
     * - Sync lại po_receiving_balance để PO service biết hàng trả đã bị hủy
     * /
    @Override
    public void saveBatchOtherAll(RequestContext context, Set<Long> headerIds, List<InvHeaderDTO> headers, DocumentResult result) {
        Set<String> grHeaderCodes = headers.stream()
                .filter(h -> ApplicationConstants.TransactionType.GI_RET.getValue().equals(h.getTransType()))
                .map(InvHeaderDTO::getRefCode)
                .filter(ObjectUtils::isNotEmpty)
                .collect(Collectors.toSet());

        if (ObjectUtils.isNotEmpty(grHeaderCodes)) {
            log.info("---> GIDocumentHandler.saveBatchOtherAll() ---> GI_RET cancel: syncFromGrHeaderCodes={}", grHeaderCodes);
            poReceivingBalanceService.syncFromGrHeaderCodes(context, grHeaderCodes);
        }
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

        // GI_RET: không được hủy nếu giao dịch GR gốc đã có hóa đơn AP (credit note)
        if (ApplicationConstants.TransactionType.GI_RET.getValue().equals(header.getTransType())) {
            log.debug("---> GIDocumentHandler.validateRow() ---> GI_RET: check AP invoice | refHeaderCode={} refId={}",
                    transaction.getRefHeaderCode(), transaction.getRefId());
            validateTransactionInvoice(count, transaction, resp);
        }
    }

    private void validateTransaction(int count, InvHeaderDTO header, InvTransactionDTO transaction, BasicInfoResponse resp) {
        List<LotTransactionDTO> lots = transaction.getLotTransactions();
        if (ObjectUtils.isEmpty(lots)) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
        }

        for (LotTransactionDTO lotTransactionDTO : lots) {
            LotMasterDTO lot = Optional.ofNullable(resp.getLotMasterMap().get(lotTransactionDTO.getLotCode()))
                    .orElseThrow(() -> new BusinessException(ValidationCode.lot_not_found));

            if (lot.getQuantity().compareTo(lotTransactionDTO.getQuantity()) < 0) {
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
        log.info("---> GIDocumentHandler.approved() ---> Start | companyId={} headers={}",
                context.getCompanyId(), headers.stream().map(InvHeaderDTO::getCode).toList());

        // Validate
        validateHeaders(headers);

        // Lay thong tin du lieu
        BasicInfoResponse resp = buildBasicInfoResponse(context, headers);

        // Xu ly phe duyet
        DocumentResult result = processApproved(context, resp);

        log.info("---> GIDocumentHandler.approved() ---> Calculated | companyId={} lots={} " +
                        "itemWarehouses={} itemSites={} lotHistories={} itemWarehouseHistories={} itemSiteHistories={}",
                context.getCompanyId(), result.getLotMasters().size(), result.getItemWarehouses().size(),
                result.getItemSites().size(), result.getLotHistories().size(),
                result.getItemWarehouseHistories().size(), result.getItemSiteHistories().size());

        // Xu ly luu
        saveBatchAll(context, resp.getHeaderIds(), headers, result);

        log.info("---> GIDocumentHandler.approved() ---> Success | companyId={} headerIds={}",
                context.getCompanyId(), resp.getHeaderIds());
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
                if (ObjectUtils.isEmpty(lotTransactions)) {
                    log.warn("---> GIDocumentHandler.processApproved() ---> No lot transaction, inventory reversal skipped | " +
                                    "companyId={} headerId={} headerCode={} transactionId={} itemId={} itemCode={}",
                            context.getCompanyId(), headerId,
                            headerDTO == null ? null : headerDTO.getCode(), transaction.getId(),
                            transaction.getItemId(), transaction.getItemCode());
                    continue;
                }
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
            BigDecimal qty,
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
                    quantity = quantity.add(tx.getQuantity());

                    if (ObjectUtils.isNotEmpty(tx.getInvTransactionId())) {
                        transactionIds.add(tx.getInvTransactionId());
                    }
                }

                ItemSiteDTO current = resp.getItemSiteMap().get(key);
                if (current == null) {
                    log.warn("---> GIDocumentHandler.recalculateItemSite() ---> ItemSite not found, skip recalculation | " +
                                    "companyId={} headerId={} headerCode={} itemSiteKey={} lotTransactionCount={}",
                            context.getCompanyId(), headerId, headerDTO.getCode(), key, lotTxs.size());
                    continue;
                }

                ItemSiteDTO old = MapperUtils.copy(current, new ItemSiteDTO());

                BigDecimal currentAvailable = current.getAvailable();

                BigDecimal newAvailable = currentAvailable.add(quantity);

                current.setAvailable(newAvailable);
                current.setUpdateBy(context.getRequester());

                resp.getItemSiteMap().put(key, current);

                ItemSiteHistoryDTO history =
                        ItemSiteHistoryDTO.buildHistoryCancelGI(headerDTO, current, old);

                history.setTransactionIds(transactionIds);
                history.setQuantity(quantity);

                result.getItemSiteHistories().add(history);
            }
        }
    }

}

 */
