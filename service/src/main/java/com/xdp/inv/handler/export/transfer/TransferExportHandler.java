package com.xdp.inv.handler.export.transfer;

import com.xdp.inv.handler.export.AbstractExportHandler;
import com.xdp.inv.handler.export.ExportResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.custom.LotTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.IdCollector;
import com.xdp.scm_inv.sdk.utils.MoneyUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * @deprecated Export legacy cho TRN dựa trên lot_transaction. Luồng TRANSFER dùng
 * {@link TransferV2ExportHandler} dựa trên inv_transaction nguồn/đích.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@Deprecated(forRemoval = true)
public class TransferExportHandler extends AbstractExportHandler<InvHeaderDTO, LotTransactionDTO> {

    final InvHeaderRepo invHeaderRepo;

    final LotTransactionCustomRepo lotTransactionCustomRepo;

    @Override
    public ApplicationConstants.BusinessType getType() {
        return ApplicationConstants.BusinessType.TRN;
    }

    @Override
    public ApplicationConstants.TemplateType getTemplate() {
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
        return ApplicationConstants.WorkflowRootType.TRN.name();
    }

    @Override
    protected List<InvHeaderDTO> getHeaders(RequestContext context, Set<Long> ids) {
        // Lay du lieu Giao dich
        Map<Long, List<LotTransactionDTO>> transactionByHeaderId = lotTransactionCustomRepo
                .getListBy(context, ids, ApplicationConstants.LotAction.TRANSFER.name(), Set.of(-1L))
                .stream()
                .collect(Collectors.groupingBy(LotTransactionDTO::getInvHeaderId));

        return invHeaderRepo.getByIds(context.getCompanyId(), ids)
                .peek(header -> header.setLotTransactions(transactionByHeaderId.getOrDefault(header.getId(), Collections.emptyList())))
                .collect(Collectors.toList());
    }

    @Override
    protected List<LotTransactionDTO> getTransactions(InvHeaderDTO header) {
        return header.getLotTransactions();
    }

    @Override
    protected void collectAllId(IdCollector idCollector, InvHeaderDTO header) {

    }

    @Override
    protected void collectAllId(IdCollector idCollector, LotTransactionDTO transaction) {
        if (ObjectUtils.isNotEmpty(transaction.getLocationCode())) {
            idCollector.addLocationCode(transaction.getLocationCode());
        }
        LotTransactionTransferDTO transferDTO = transaction.getLotTransactionTransferDTO();
        if (ObjectUtils.isNotEmpty(transferDTO)) {
            if (ObjectUtils.isNotEmpty(transferDTO.getWarehouseCode())) {
                idCollector.addSiteCode(transferDTO.getSiteCode());
            }
            if (ObjectUtils.isNotEmpty(transferDTO.getWarehouseCode())) {
                idCollector.addWarehouseCode(transferDTO.getWarehouseCode());
            }
            if (ObjectUtils.isNotEmpty(transferDTO.getLocationCode())) {
                idCollector.addLocationCode(transferDTO.getLocationCode());
            }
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
    protected void bindInfoBusinessTransaction(RequestContext context, Map<String, Object> data, InvHeaderDTO header, LotTransactionDTO transaction, ExportResponse<InvHeaderDTO> response) {
        LotTransactionTransferDTO transferDTO = transaction.getLotTransactionTransferDTO();
        if (ObjectUtils.isNotEmpty(transferDTO)) {
            WarehouseDTO toLocationDTO = safeGet(response.getWarehouseDTOMap(), transferDTO.getLocationCode(), WarehouseDTO::new);
            data.put("toLocationCode", toLocationDTO != null ? toLocationDTO.getCode() : null);
            data.put("toLocationName", toLocationDTO != null ? toLocationDTO.getName() : null);

            WarehouseDTO toWarehouseDTO = safeGet(response.getWarehouseDTOMap(), transferDTO.getWarehouseCode(), WarehouseDTO::new);
            data.put("toWarehouseCode", toWarehouseDTO != null ? toWarehouseDTO.getCode() : null);
            data.put("toWarehouseName", toWarehouseDTO != null ? toWarehouseDTO.getName() : null);

            // Lay du lieu Site
            SiteDTO siteDTO = safeGet(response.getSiteDTOMap(), transferDTO.getSiteCode(), SiteDTO::new);
            data.put("toSiteCode", siteDTO != null ? siteDTO.getCode() : null);
            data.put("toSiteName", siteDTO != null ? siteDTO.getName() : null);
            data.put("toSiteAddress", siteDTO != null ? siteDTO.getAddress() : null);
        }

        // Lay du lieu Kho
        if (ObjectUtils.isNotEmpty(transaction.getLocationCode())) {
            WarehouseDTO warehouseDTO = safeGet(response.getWarehouseDTOMap(), transaction.getLocationCode(), WarehouseDTO::new);
            data.put("locationCode", warehouseDTO != null ? warehouseDTO.getCode() : null);
            data.put("locationName", warehouseDTO != null ? warehouseDTO.getName() : null);
        }

        // Ma lo
        data.put("lotCode", transaction.getLotCode());

        // Don gia
        data.put("unitCost", transaction.getUnitCost());

        // Thanh tien
        BigDecimal totalAmount = transaction.getTotalAmount();
        if (totalAmount == null) {
            BigDecimal unitCost = transaction.getUnitCost();
            BigDecimal quantity = transaction.getQuantity();
            totalAmount = (unitCost != null && quantity != null)
                    ? unitCost.multiply(quantity)
                    : BigDecimal.ZERO;
        }
        data.put("totalAmount", totalAmount);
    }

    @Override
    protected void loadAdditionalReferences(RequestContext context, IdCollector idCollector, ExportResponse<InvHeaderDTO> response) {

    }

}
