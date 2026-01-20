package com.xdp.inv.handler.export.transfer;

import com.xdp.inv.handler.export.AbstractExportHandler;
import com.xdp.inv.handler.export.ExportResponse;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class TransferExportHandler extends AbstractExportHandler<InvHeaderDTO, InvTransactionDTO> {

    final InvHeaderRepo invHeaderRepo;

    final InvTransactionRepo invTransactionRepo;

    @Override
    public ApplicationConstants.BusinessType getType() {
        return ApplicationConstants.BusinessType.TRN;
    }

    @Override
    public ApplicationConstants.TemplateType getTemplate() {
        return ApplicationConstants.TemplateType.TRANSFER;
    }

    @Override
    protected Long getHeaderId(InvHeaderDTO header) {
        return header.getId();
    }

    @Override
    protected Long getSiteId(InvHeaderDTO header) {
        return null;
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
                .collect(Collectors.groupingBy(InvTransactionDTO::getHeaderId));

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

    }

    @Override
    protected void bindInfoBusinessHeader(RequestContext context, Map<String, Object> data, InvHeaderDTO header, ExportResponse<InvHeaderDTO> response) {
        // Loai tien te
        String currency = header.getCurrency();
        UnitInfo unitInfo = ObjectUtils.isEmpty(currency)
                ? new UnitInfo()
                : response.getUnitInfoMap().getOrDefault(currency, new UnitInfo());

        data.put("currencyCode", unitInfo.getCode());
        data.put("currencyName", unitInfo.getName());

        // Ngay giao dich
        data.put("transDate",
                ObjectUtils.isNotEmpty(header.getTransDate())
                        ? DateUtils.formatDate(header.getTransDate(), DateUtils.PATTERN_DATE_FORMAT_DMY)
                        : StringUtils.EMPTY
        );

        // Ngay chung tu
        data.put("documentDate",
                ObjectUtils.isNotEmpty(header.getDocumentDate())
                        ? DateUtils.formatDate(header.getDocumentDate(), DateUtils.PATTERN_DATE_FORMAT_DMY)
                        : StringUtils.EMPTY
        );

        // Tong tien
        data.put("totalAmount", MoneyUtils.format(header.getTotalAmount()));
        data.put("totalAmountText", MoneyUtils.toVietnameseWords(header.getTotalAmount()));

        // Mo ta
        data.put("description", header.getDescription());
    }

    @Override
    protected void bindInfoBusinessTransaction(RequestContext context, Map<String, Object> data, InvHeaderDTO header, InvTransactionDTO transaction, ExportResponse<InvHeaderDTO> response) {
        // Loai tien te
        String unitKey = transaction.getUnit();
        UnitInfo unitInfo = ObjectUtils.isEmpty(unitKey)
                ? new UnitInfo()
                : response.getUnitInfoMap().getOrDefault(unitKey, new UnitInfo());

        data.put("unitCode", unitInfo.getCode());
        data.put("unitName", unitInfo.getName());

        // Don gia
        data.put("unitCost", MoneyUtils.format(transaction.getUnitCost()));

        // Thanh tien
        data.put("totalAmount", MoneyUtils.format(transaction.getTotalAmount()));

        // Mo ta
        data.put("description", transaction.getDescription());
    }

    @Override
    protected List<CompletableFuture<?>> loadAdditionalReferences(RequestContext context, IdCollector idCollector, ExportResponse<InvHeaderDTO> response) {
        return List.of();
    }

}
