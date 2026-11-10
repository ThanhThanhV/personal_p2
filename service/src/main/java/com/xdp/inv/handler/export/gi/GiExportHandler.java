package com.xdp.inv.handler.export.gi;

import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.handler.export.AbstractExportHandler;
import com.xdp.inv.handler.export.ExportResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.external.ExecuteErpMdService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_inv.sdk.utils.MoneyUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class GiExportHandler extends AbstractExportHandler<InvHeaderDTO, InvTransactionDTO> {

    final InvHeaderRepo invHeaderRepo;
    final InvTransactionRepo invTransactionRepo;

    final ExecuteErpMdService executeErpMdService;

    @Override
    public ApplicationConstants.BusinessType getType() {
        return ApplicationConstants.BusinessType.GI;
    }

    @Override
    public ApplicationConstants.TemplateType getTemplate() {
        return ApplicationConstants.TemplateType.GI;
    }

    @Override
    protected Long getHeaderId(InvHeaderDTO header) {
        return header.getId();
    }

    @Override
    protected Instant getTransDate(InvHeaderDTO header) {
        return header.getTransDate();
    }

    @Override
    protected Instant getDocumentDate(InvHeaderDTO header) {
        return header.getDocumentDate();
    }

    @Override
    protected String getEntityName() {
        return StringUtils.toEntityName(InvHeader.class);
    }

    @Override
    protected String getRootType() {
        return ApplicationConstants.WorkflowRootType.GI.name();
    }

    @Override
    protected List<InvHeaderDTO> getHeaders(RequestContext context, Set<Long> ids) {
        // Lay du lieu Giao dich
        Map<Long, List<InvTransactionDTO>> transactionByHeaderId = mdCatalog.readCatalogRows(context, invTransactionRepo
                .findByHeaderIds(context.getCompanyId(), ids)).stream()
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
        if (ObjectUtils.isNotEmpty(transaction.getLocationCode())) {
            idCollector.addLocationCode(transaction.getLocationCode());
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

        // Location path name cho Header tu dong dau tien
        List<InvTransactionDTO> transactions = getTransactions(header);
        if (ObjectUtils.isNotEmpty(transactions)) {
            InvTransactionDTO firstTrans = transactions.get(0);
            if (ObjectUtils.isNotEmpty(firstTrans.getLocationCode())) {
                WarehouseLocationDTO warehouseResponse = safeGet(response.getWarehousePathMap(), firstTrans.getLocationCode(), () -> null);
                if (warehouseResponse != null && ObjectUtils.isNotEmpty(warehouseResponse.getPathName())) {
                    data.put("siteAddress", warehouseResponse.getPathName());
                    data.put("location", warehouseResponse.getPathName());
                    data.put("locationPathName", warehouseResponse.getPathName());
                }
            }
        }
    }

    @Override
    protected void bindInfoBusinessTransaction(RequestContext context, Map<String, Object> data, InvHeaderDTO header, InvTransactionDTO transaction, ExportResponse<InvHeaderDTO> response) {
        // Tai khoan ghi no
        AccountRefDTO debitDTO = safeGet(response.getAccountDTOMap(), transaction.getDebit(), () -> null);
        data.put("accountDebitNo", transaction.getDebit());
        data.put("accountDebitName", debitDTO != null && ObjectUtils.isNotEmpty(debitDTO.getAccountName())
                ? String.format("%s - %s", debitDTO.getAccountCode(), debitDTO.getAccountName())
                : (debitDTO != null ? debitDTO.getAccountCode() : null));

        // Tai khoan ghi co
        AccountRefDTO creditDTO = safeGet(response.getAccountDTOMap(), transaction.getCredit(), () -> null);
        data.put("accountCreditNo", transaction.getCredit());
        data.put("accountCreditName", creditDTO != null && ObjectUtils.isNotEmpty(creditDTO.getAccountName())
                ? String.format("%s - %s", creditDTO.getAccountCode(), creditDTO.getAccountName())
                : (creditDTO != null ? creditDTO.getAccountCode() : null));

        // Tham chieu
        DoTransactionDTO doTransactionDTO = safeGet(
                response.getDoTransactionDTOMap(),
                transaction.getRefId(),
                () -> null
        );
        data.put("refQuantity", doTransactionDTO != null ? doTransactionDTO.getQuantity() : null);

        String locationCode = transaction.getLocationCode();
        data.put("locationCode", locationCode);

        WarehouseLocationDTO warehouseResponse = safeGet(
                response.getWarehousePathMap(),
                locationCode,
                () -> null
        );
        data.put("locationPathCode", ObjectUtils.isNotEmpty(warehouseResponse) ? warehouseResponse.getPathCode() : StringUtils.EMPTY);
        data.put("locationPathName", ObjectUtils.isNotEmpty(warehouseResponse) ? warehouseResponse.getPathName() : StringUtils.EMPTY);

        // Don gia
        data.put("unitCost", transaction.getUnitCost());

        // Thanh tien
        data.put("totalAmount", transaction.getTotalAmount());

        // Mo ta
        data.put("description", transaction.getDescription());
    }

    @Override
    protected void loadAdditionalReferences(RequestContext context, IdCollector idCollector, ExportResponse<InvHeaderDTO> response) {
        // ACCOUNT
        response.setAccountDTOMap(executeErpMdService.getAccountByMap(context, idCollector.getAccountCodes()));

        // REF TRANSACTION GI-DO
        response.setDoTransactionDTOMap(getDoTransactionMap(context, idCollector));

        // WAREHOUSE
        response.setWarehousePathMap(getWarehousePathMap(context, idCollector));
    }

}
