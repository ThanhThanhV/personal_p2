package com.xdp.inv.handler.export.gr;

import com.xdp.inv.dto.response.WarehouseResponse;
import com.xdp.inv.handler.export.AbstractExportHandler;
import com.xdp.inv.handler.export.ExportResponse;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_inv.sdk.utils.MoneyUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class GrExportHandler extends AbstractExportHandler<InvHeaderDTO, InvTransactionDTO> {

    final InvHeaderRepo invHeaderRepo;

    final InvTransactionRepo invTransactionRepo;

    @Override
    public ApplicationConstants.BusinessType getType() {
        return ApplicationConstants.BusinessType.GR;
    }

    @Override
    public ApplicationConstants.TemplateType getTemplate() {
        return ApplicationConstants.TemplateType.GR;
    }

    @Override
    protected Long getHeaderId(InvHeaderDTO header) {
        return header.getId();
    }

    @Override
    protected Long getSiteId(InvHeaderDTO header) {
        return header.getSiteId();
    }

    @Override
    protected Date getTransDate(InvHeaderDTO header) {
        return header.getTransDate();
    }

    @Override
    protected Date getDocumentDate(InvHeaderDTO header) {
        return header.getDocumentDate();
    }

    @Override
    protected Long getProcessInstanceId(InvHeaderDTO header) {
        return header.getProcessInstanceId();
    }

    @Override
    protected List<InvHeaderDTO> getHeaders(RequestContext context, Set<Long> ids) {
        // Lay du lieu Giao dich
        Map<Long, List<InvTransactionDTO>> transactionByHeaderId = invTransactionRepo
                .findByHeaderIds(context.getCompanyId(), ids)
                .collect(Collectors.groupingBy(InvTransactionDTO::getInvHeaderId));

        return invHeaderRepo.getByIds(context.getCompanyId(), ids)
                .peek(header -> header.setTransactions(transactionByHeaderId.getOrDefault(header.getId(), Collections.emptyList())))
                .collect(Collectors.toList());
    }

    @Override
    protected List<InvTransactionDTO> getTransactions(InvHeaderDTO header) {
        return header.getTransactions();
    }

    @Override
    protected void collectAllId(IdCollector idCollector, InvHeaderDTO header) {

    }

    @Override
    protected void collectAllId(IdCollector idCollector, InvTransactionDTO transaction) {
        if (ObjectUtils.isNotEmpty(transaction.getCredit())) {
            idCollector.addAccountCode(transaction.getCredit());
        }
        if (ObjectUtils.isNotEmpty(transaction.getDebit())) {
            idCollector.addAccountCode(transaction.getDebit());
        }
        if (ObjectUtils.isNotEmpty(transaction.getLocationId())) {
            idCollector.addLocationId(transaction.getLocationId());
        }
    }

    @Override
    protected void bindInfoBusinessHeader(RequestContext context, Map<String, Object> data, InvHeaderDTO header, ExportResponse<InvHeaderDTO> response) {
        // Loai tien te
        UnitInfo unitInfo = safeGet(response.getUnitInfoMap(), header.getCurrency(), UnitInfo::new);
        data.put("currencyCode", unitInfo != null ? unitInfo.getCode() : null);
        data.put("currencyName", unitInfo != null ? unitInfo.getName() : null);

        // So chung tu
        data.put("documentNo", header.getDocumentNo());

        // So hoa don
        data.put("invoiceNo", header.getInvoiceNo());

        // Tong tien
        data.put("totalAmount", MoneyUtils.format(header.getTotalAmount()));
        data.put("totalAmountText", MoneyUtils.toVietnameseWords(header.getTotalAmount()));

        // Mo ta
        data.put("description", header.getDescription());
    }

    @Override
    protected void bindInfoBusinessTransaction(RequestContext context, Map<String, Object> data, InvHeaderDTO header, InvTransactionDTO transaction, ExportResponse<InvHeaderDTO> response) {
        // Tai khoan ghi no
        AccountRefDTO debitDTO = safeGet(response.getAccountDTOMap(), transaction.getDebit(), AccountRefDTO::new);
        data.put("accountDebitNo", transaction.getDebit());
        data.put("accountDebitName", debitDTO != null ? String.format("%s - %s", debitDTO.getAccountCode(), debitDTO.getAccountName()) : null);

        // Tai khoan ghi co
        AccountRefDTO creditDTO = safeGet(response.getAccountDTOMap(), transaction.getCredit(), AccountRefDTO::new);
        data.put("accountCreditNo", transaction.getCredit());
        data.put("accountCreditName", creditDTO != null ? String.format("%s - %s", creditDTO.getAccountCode(), creditDTO.getAccountName()) : null);

        // Tham chieu
        GrTransactionDTO grTransactionDTO = safeGet(response.getGrTransactionDTOMap(), transaction.getRefId(), GrTransactionDTO::new);
        data.put("refQuantity", grTransactionDTO.getQuantity());

        Long locationId = transaction.getLocationId();
        data.put("locationId", locationId);

        WarehouseResponse warehouseResponse = response.getWarehousePathMap().get(locationId);
        data.put("locationPathCode", ObjectUtils.isNotEmpty(warehouseResponse) ? warehouseResponse.getPathCode() : StringUtils.EMPTY);
        data.put("locationPathName", ObjectUtils.isNotEmpty(warehouseResponse) ? warehouseResponse.getPathName() : StringUtils.EMPTY);

        // Don gia
        data.put("unitCost", MoneyUtils.format(transaction.getUnitCost()));

        // Thanh tien
        data.put("totalAmount", MoneyUtils.format(transaction.getTotalAmount()));

        // Mo ta
        data.put("description", transaction.getDescription());
    }

    @Override
    protected List<CompletableFuture<?>> loadAdditionalReferences(RequestContext context, IdCollector idCollector, ExportResponse<InvHeaderDTO> response) {
        // Tai khoan
        CompletableFuture<Map<String, AccountRefDTO>> accountF = referenceLoader.loadAccountMap(context, idCollector);

        // Tai khoan
        CompletableFuture<Map<Long, WarehouseResponse>> warehousePathF = referenceLoader.loadWarehousePathMap(context, idCollector);

        // Tham chieu GR-PO
        CompletableFuture<Map<Long, GrTransactionDTO>> grTransactionF = referenceLoader.loadGrTransactionMap(context, idCollector);

        // Sau khi allOf.join() thi join du lieu tim duoc vao response
        accountF.thenAccept(response::setAccountDTOMap);
        warehousePathF.thenAccept(response::setWarehousePathMap);
        grTransactionF.thenAccept(response::setGrTransactionDTOMap);

        return List.of(accountF, warehousePathF, grTransactionF);
    }

}
