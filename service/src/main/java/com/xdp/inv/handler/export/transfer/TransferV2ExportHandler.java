package com.xdp.inv.handler.export.transfer;

import com.xdp.inv.dto.response.WarehouseResponse;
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
import com.xdp.scm_inv.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.erp.AccountRefDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_inv.sdk.utils.MoneyUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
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

/**
 * Export riêng cho Inventory Transfer V2. Mỗi dòng xuất tương ứng một
 * inv_transaction và giữ nguyên cặp storage nguồn/đích trên dòng nghiệp vụ.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TransferV2ExportHandler extends AbstractExportHandler<InvHeaderDTO, InvTransactionDTO> {

    private final InvHeaderRepo invHeaderRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final ExecuteErpMdService executeErpMdService;

    @Override
    public ApplicationConstants.BusinessType getType() {
        return ApplicationConstants.BusinessType.TRANSFER;
    }

    @Override
    public ApplicationConstants.TemplateType getTemplate() {
        // V1 và V2 dùng chung mẫu trình bày điều chuyển; chỉ nguồn dữ liệu khác nhau.
        return ApplicationConstants.TemplateType.TRN;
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
        // Workflow hiện quy hoạch TRANSFER dùng chung root nghiệp vụ TRN.
        return ApplicationConstants.WorkflowRootType.TRN.name();
    }

    @Override
    protected List<InvHeaderDTO> getHeaders(RequestContext context, Set<Long> ids) {
        Map<Long, List<InvTransactionDTO>> transactionByHeaderId;
        try (var stream = invTransactionRepo.findTransferByHeaderIds(
                context.getCompanyId(),
                ids,
                ApplicationConstants.TransactionType.TRANSFER.getValue()
        )) {
            transactionByHeaderId = stream.collect(
                    Collectors.groupingBy(InvTransactionDTO::getInvHeaderId));
        }

        try (var stream = invHeaderRepo.getByIds(context.getCompanyId(), ids)) {
            return stream
                    .filter(header -> ApplicationConstants.TransactionType.TRANSFER.getValue()
                            .equalsIgnoreCase(header.getTransaction()))
                    .peek(header -> header.setTransactions(transactionByHeaderId
                            .getOrDefault(header.getId(), Collections.emptyList())))
                    .collect(Collectors.toList());
        }
    }

    @Override
    protected List<InvTransactionDTO> getTransactions(InvHeaderDTO header) {
        return header.getTransactions();
    }

    @Override
    protected void collectAllId(IdCollector idCollector, InvHeaderDTO header) {
        // Header TRANSFER không có thêm master-data ngoài phần dùng chung.
    }

    @Override
    protected void collectAllId(IdCollector idCollector, InvTransactionDTO transaction) {
        idCollector.addAccountCode(transaction.getDebit());
        idCollector.addAccountCode(transaction.getCredit());
        idCollector.addLocationCode(transaction.getLocationCode());
        idCollector.addSiteCode(transaction.getToSiteCode());
        idCollector.addWarehouseCode(transaction.getToWarehouseCode());
        idCollector.addLocationCode(transaction.getToLocationCode());
    }

    @Override
    protected void bindInfoBusinessHeader(
            RequestContext context,
            Map<String, Object> data,
            InvHeaderDTO header,
            ExportResponse<InvHeaderDTO> response
    ) {
        UnitInfo unitInfo = safeGet(response.getUnitInfoMap(), header.getCurrency(), UnitInfo::new);
        data.put("currencyCode", unitInfo != null ? unitInfo.getCode() : null);
        data.put("currencyName", unitInfo != null ? unitInfo.getName() : null);
        data.put("documentNo", header.getDocumentNo());
        data.put("invoiceNo", header.getInvoiceNo());
        data.put("totalAmount", MoneyUtils.format(header.getTotalAmount()));
        data.put("totalAmountText", MoneyUtils.toVietnameseWords(header.getTotalAmount()));
        data.put("description", header.getDescription());
    }

    @Override
    protected void bindInfoBusinessTransaction(
            RequestContext context,
            Map<String, Object> data,
            InvHeaderDTO header,
            InvTransactionDTO transaction,
            ExportResponse<InvHeaderDTO> response
    ) {
        bindAccount(data, "accountDebitNo", "accountDebitName",
                transaction.getDebit(), response.getAccountDTOMap());
        bindAccount(data, "accountCreditNo", "accountCreditName",
                transaction.getCredit(), response.getAccountDTOMap());

        bindLocation(data, "location", transaction.getLocationCode(), response);
        bindTargetStorage(data, transaction, response);

        // Dòng đích danh giữ lotCode; dòng AUTO để trống vì có thể phân bổ nhiều lot.
        data.put("lotCode", transaction.getLotCode());
        data.put("unitCost", transaction.getUnitCost());
        data.put("totalAmount", transaction.getTotalAmount());
        data.put("description", transaction.getDescription());
    }

    private void bindTargetStorage(
            Map<String, Object> data,
            InvTransactionDTO transaction,
            ExportResponse<InvHeaderDTO> response
    ) {
        SiteDTO site = safeGet(response.getSiteDTOMap(), transaction.getToSiteCode(), () -> null);
        data.put("toSiteCode", site != null ? site.getCode() : transaction.getToSiteCode());
        data.put("toSiteName", site != null ? site.getName() : transaction.getToSiteName());
        data.put("toSiteAddress", site != null ? site.getAddress() : null);

        WarehouseDTO warehouse = safeGet(
                response.getWarehouseDTOMap(), transaction.getToWarehouseCode(), () -> null);
        data.put("toWarehouseCode", warehouse != null
                ? warehouse.getCode() : transaction.getToWarehouseCode());
        data.put("toWarehouseName", warehouse != null
                ? warehouse.getName() : transaction.getToWarehouseName());

        bindLocation(data, "toLocation", transaction.getToLocationCode(), response);
    }

    private void bindLocation(
            Map<String, Object> data,
            String prefix,
            String locationCode,
            ExportResponse<InvHeaderDTO> response
    ) {
        WarehouseResponse location = safeGet(
                response.getWarehousePathMap(), locationCode, () -> null);
        data.put(prefix + "Code", location != null ? location.getLocationCode() : locationCode);
        data.put(prefix + "Name", location != null ? location.getName() : null);
        data.put(prefix + "PathCode", location != null ? location.getPathCode() : null);
        data.put(prefix + "PathName", location != null ? location.getPathName() : null);
    }

    private void bindAccount(
            Map<String, Object> data,
            String codeField,
            String nameField,
            String accountCode,
            Map<String, AccountRefDTO> accountMap
    ) {
        AccountRefDTO account = safeGet(accountMap, accountCode, () -> null);
        data.put(codeField, accountCode);
        data.put(nameField, account != null && ObjectUtils.isNotEmpty(account.getAccountName())
                ? String.format("%s - %s", account.getAccountCode(), account.getAccountName())
                : (account != null ? account.getAccountCode() : null));
    }

    @Override
    protected void loadAdditionalReferences(
            RequestContext context,
            IdCollector idCollector,
            ExportResponse<InvHeaderDTO> response
    ) {
        response.setAccountDTOMap(
                executeErpMdService.getAccountByMap(context, idCollector.getAccountCodes()));
        response.setWarehousePathMap(getWarehousePathMap(context, idCollector));
    }
}
