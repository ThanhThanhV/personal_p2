package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.*;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_invoice.sdk.api.SharedInvoiceAPI;
import com.xdp.scm_invoice.sdk.dto.ApInvoiceTransactionDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Nạp một snapshot dữ liệu tối thiểu và chính xác theo ID để kiểm tra/tính hủy.
 * Loader gom transaction, lot, warehouse, site, accounting và AP invoice trước
 * khi handler bắt đầu tạo hay tính toán dữ liệu.
 */
@Service
@RequiredArgsConstructor
public class CancellationSourceLoader {

    private final InvTransactionService transactionService;
    private final InvHeaderRepo headerRepo;
    private final InvAccountingService accountingService;
    private final LotMasterRepo lotMasterRepo;
    private final ItemWarehouseService warehouseService;
    private final ItemSiteService siteService;
    private final ConfigService configService;
    private final SharedInvoiceAPI invoiceApi;

    /**
     * Nạp dữ liệu của toàn bộ header trong một lượt. Với GI_RET hủy, khóa AP được
     * lần ngược hai cấp: transaction hủy -> transaction GI_RET -> transaction GR.
     */
    public CancellationSourceData load(RequestContext context, List<InvHeaderDTO> headers) {
        return load(context, headers, true);
    }

    /**
     * @param includeAccounts chỉ bật khi tạo phiếu hủy vì bước duyệt không tạo bút toán mới.
     */
    public CancellationSourceData load(RequestContext context, List<InvHeaderDTO> headers,
                                       boolean includeAccounts) {
        if (headers == null || headers.isEmpty()) throw new BusinessException(ValidationCode.request_required);
        Map<Long, InvHeaderDTO> headerMap = headers.stream().collect(Collectors.toMap(
                InvHeaderDTO::getId, Function.identity(), (first, ignored) -> first, LinkedHashMap::new));
        List<InvTransactionDTO> transactions = transactionService.getListDTOByHeaderIds(
                context, headerMap.keySet());
        if (transactions.isEmpty()) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
        }
        Map<Long, List<InvTransactionDTO>> transactionsByHeader = transactions.stream()
                .collect(Collectors.groupingBy(InvTransactionDTO::getInvHeaderId, LinkedHashMap::new,
                        Collectors.toList()));

        Set<Long> lotIds = transactions.stream().map(InvTransactionDTO::getLotId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        transactions.stream().map(InvTransactionDTO::getLotTransactions).filter(Objects::nonNull)
                .flatMap(Collection::stream).map(LotTransactionDTO::getLotId)
                .filter(Objects::nonNull).forEach(lotIds::add);
        Map<Long, LotMasterDTO> lots = lotIds.isEmpty() ? Map.of()
                : lotMasterRepo.getLotMasterDTOsByIds(context.getCompanyId(), lotIds, -1)
                .collect(Collectors.toMap(LotMasterDTO::getId, Function.identity()));

        Set<Long> itemIds = transactions.stream().map(InvTransactionDTO::getItemId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> siteIds = transactions.stream().map(InvTransactionDTO::getSiteId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> warehouseIds = transactions.stream().map(InvTransactionDTO::getWarehouseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        transactions.stream().map(InvTransactionDTO::getLotTransactions).filter(Objects::nonNull)
                .flatMap(Collection::stream).forEach(lot -> {
                    if (lot.getItemId() != null) itemIds.add(lot.getItemId());
                    if (lot.getSiteId() != null) siteIds.add(lot.getSiteId());
                    if (lot.getWarehouseId() != null) warehouseIds.add(lot.getWarehouseId());
                });
        Set<String> requiredWarehouseKeys = transactions.stream()
                .flatMap(tx -> Stream.concat(Stream.of(tx),
                        Optional.ofNullable(tx.getLotTransactions()).orElse(List.of()).stream()))
                .map(CancellationSourceData::warehouseKey).collect(Collectors.toSet());
        Map<String, ItemWarehouseDTO> warehouses = warehouseService.getItemWarehouseDTOByIdsMap(
                        context, siteIds, warehouseIds, itemIds).values().stream()
                .filter(warehouse -> requiredWarehouseKeys.contains(
                        CancellationSourceData.warehouseKey(warehouse)))
                .collect(Collectors.toMap(CancellationSourceData::warehouseKey, Function.identity()));
        boolean companyLevel = configService.isCompany(context);
        Set<String> requiredSiteKeys = transactions.stream()
                .flatMap(tx -> Stream.concat(Stream.of(tx),
                        Optional.ofNullable(tx.getLotTransactions()).orElse(List.of()).stream()))
                .map(movement -> CancellationSourceData.siteKey(companyLevel, movement))
                .collect(Collectors.toSet());
        Map<String, ItemSiteDTO> sites = siteService.getItemSiteDTOByIdsMap(context, siteIds, itemIds)
                .values().stream()
                .filter(site -> requiredSiteKeys.contains(
                        CancellationSourceData.siteKey(companyLevel, site)))
                .collect(Collectors.toMap(
                        site -> CancellationSourceData.siteKey(companyLevel, site), Function.identity()));

        Set<Long> transactionIds = transactions.stream().map(InvTransactionDTO::getId)
                .collect(Collectors.toSet());
        Map<Long, List<AccountResponse>> accounts = includeAccounts
                ? accountingService.getAccountByTransactionIds(context, transactionIds)
                .collect(Collectors.groupingBy(AccountResponse::getInvTransactionId))
                : Map.of();

        Set<String> grCodes = new HashSet<>();
        Map<Long, String> invoiceKeyByTransaction = new HashMap<>();
        headers.forEach(header -> {
            List<InvTransactionDTO> headerTransactions = transactionsByHeader
                    .getOrDefault(header.getId(), List.of());
            if ("GR".equals(header.getTransaction())) {
                String grCode = isCancellation(header) ? header.getRefCode() : header.getCode();
                if (grCode != null) grCodes.add(grCode);
                headerTransactions.forEach(tx -> invoiceKeyByTransaction.put(tx.getId(),
                        CancellationSourceData.invoiceKey(grCode,
                                isCancellation(header) ? tx.getRefId() : tx.getId())));
            }
            if ("GI-RET".equals(header.getTransType()) && !isCancellation(header)
                    && header.getRefCode() != null) {
                grCodes.add(header.getRefCode());
                headerTransactions.forEach(tx -> invoiceKeyByTransaction.put(tx.getId(),
                        CancellationSourceData.invoiceKey(header.getRefCode(), tx.getRefId())));
            }
        });

        Set<Long> cancelHeaderIds = headers.stream().filter(this::isCancellation)
                .filter(header -> "GI-RET".equals(header.getTransType()))
                .map(InvHeaderDTO::getId).collect(Collectors.toSet());
        if (!cancelHeaderIds.isEmpty()) {
            List<InvHeaderDTO> sourceHeaders = headerRepo
                    .getRefByIds(context.getCompanyId(), cancelHeaderIds).toList();
            Map<String, InvHeaderDTO> sourceByCode = sourceHeaders.stream()
                    .collect(Collectors.toMap(InvHeaderDTO::getCode, Function.identity()));
            Set<Long> sourceIds = sourceHeaders.stream().map(InvHeaderDTO::getId).collect(Collectors.toSet());
            Map<Long, InvTransactionDTO> sourceTransactions = sourceIds.isEmpty() ? Map.of()
                    : transactionService.getListDTOByHeaderIds(context, sourceIds).stream()
                    .collect(Collectors.toMap(InvTransactionDTO::getId, Function.identity()));
            headers.stream().filter(header -> isCancellation(header)
                    && "GI-RET".equals(header.getTransType())).forEach(cancelHeader -> {
                InvHeaderDTO sourceHeader = sourceByCode.get(cancelHeader.getRefCode());
                if (sourceHeader == null || sourceHeader.getRefCode() == null) return;
                grCodes.add(sourceHeader.getRefCode());
                transactionsByHeader.getOrDefault(cancelHeader.getId(), List.of()).forEach(cancelTx -> {
                    InvTransactionDTO sourceTx = sourceTransactions.get(cancelTx.getRefId());
                    if (sourceTx != null) invoiceKeyByTransaction.put(cancelTx.getId(),
                            CancellationSourceData.invoiceKey(sourceHeader.getRefCode(), sourceTx.getRefId()));
                });
            });
        }
        Map<String, ApInvoiceTransactionDTO> invoices = Optional.ofNullable(grCodes.isEmpty()
                        ? List.<ApInvoiceTransactionDTO>of()
                        : invoiceApi.getApInvoiceTransactionByGR(context, grCodes))
                .orElse(List.of()).stream().collect(Collectors.toMap(
                        invoice -> CancellationSourceData.invoiceKey(
                                invoice.getGrHeaderCode(), invoice.getRefTransactionId()),
                        Function.identity(), (first, ignored) -> first));
        return new CancellationSourceData(headerMap, transactionsByHeader, lots, warehouses, sites,
                accounts, invoices, invoiceKeyByTransaction, companyLevel);
    }

    private boolean isCancellation(InvHeaderDTO header) {
        return "DOCUMENT-CANCEL".equals(header.getRefType());
    }
}
