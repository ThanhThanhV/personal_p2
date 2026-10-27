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
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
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
@Slf4j
public class CancellationSourceLoader {

    private final InvTransactionService transactionService;
    private final InvHeaderRepo headerRepo;
    private final InvAccountingService accountingService;
    private final LotMasterRepo lotMasterRepo;
    private final ItemWarehouseService warehouseService;
    private final ItemSiteService siteService;
    private final ConfigService configService;
    private final SharedInvoiceAPI invoiceApi;
    private final ItemExchangeService itemExchangeService;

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
        List<InvTransactionDTO> transactions = headers.stream().anyMatch(InvHeaderDTO::isNew)
                ? transactionService.getListDTOByHeaderSnapshots(context, headerMap)
                : transactionService.getListDTOByHeaderIds(context, headerMap.keySet());
        if (transactions.isEmpty()) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
        }
        Set<Long> cancellationHeaderIds = headers.stream()
                .filter(this::isCancellation)
                .map(InvHeaderDTO::getId)
                .collect(Collectors.toSet());
        resolveBaseQuantities(context, transactions.stream()
                .filter(transaction -> !cancellationHeaderIds.contains(transaction.getInvHeaderId()))
                .toList());
        Map<Long, List<InvTransactionDTO>> transactionsByHeader = transactions.stream()
                .collect(Collectors.groupingBy(InvTransactionDTO::getInvHeaderId, LinkedHashMap::new,
                        Collectors.toList()));
        validateCancelSnapshots(context, headers, transactions);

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

    /**
     * Doi chieu snapshot phieu huy voi dung giao dich goc truoc khi tinh ton.
     */
    private void validateCancelSnapshots(
            RequestContext context,
            List<InvHeaderDTO> headers,
            List<InvTransactionDTO> transactions
    ) {
        Set<Long> cancelHeaderIds = headers.stream()
                .filter(this::isCancellation)
                .map(InvHeaderDTO::getId)
                .collect(Collectors.toSet());
        if (cancelHeaderIds.isEmpty()) {
            return;
        }
        List<InvTransactionDTO> cancelTransactions = transactions.stream()
                .filter(transaction -> cancelHeaderIds.contains(transaction.getInvHeaderId()))
                .toList();
        Set<Long> sourceIds = cancelTransactions.stream()
                .map(InvTransactionDTO::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, InvTransactionDTO> sourceById = sourceIds.isEmpty()
                ? Map.of()
                : transactionService.getMapDTOByIds(context, sourceIds, Set.of(-1L));
        resolveBaseQuantities(context, sourceById.values());
        for (InvTransactionDTO cancel : cancelTransactions) {
            InvTransactionDTO source = sourceById.get(cancel.getRefId());
            if (source == null
                    || !Objects.equals(cancel.getItemId(), source.getItemId())
                    || !sameDecimal(cancel.getQuantity(), source.getQuantity())
                    || !sameText(cancel.getUnit(), source.getUnit())) {
                throw new BusinessException(
                        ValidationCode.inv_transaction_cancel_snapshot_mismatch,
                        cancel.getId(), cancel.getRefId());
            }
            if (cancel.getBaseQuantity() == null
                    || cancel.getUnitBase() == null
                    || cancel.getUnitBase().isBlank()) {
                cancel.setBaseQuantity(source.getBaseQuantity());
                cancel.setUnitBase(source.getUnitBase());
            }
            if (!sameNullableDecimal(cancel.getBaseQuantity(), source.getBaseQuantity())
                    || !sameText(cancel.getUnitBase(), source.getUnitBase())) {
                throw new BusinessException(
                        ValidationCode.inv_transaction_cancel_snapshot_mismatch,
                        cancel.getId(), cancel.getRefId());
            }
            validateBaseSnapshot(cancel);
        }
    }

    private boolean sameDecimal(java.math.BigDecimal left, java.math.BigDecimal right) {
        return left != null && right != null && left.compareTo(right) == 0;
    }

    private boolean sameNullableDecimal(java.math.BigDecimal left, java.math.BigDecimal right) {
        return left == null ? right == null : right != null && left.compareTo(right) == 0;
    }

    private boolean sameText(String left, String right) {
        return Objects.equals(
                left == null ? null : left.trim().toUpperCase(Locale.ROOT),
                right == null ? null : right.trim().toUpperCase(Locale.ROOT));
    }

    /**
     * Uu tien snapshot da luu. Giao dich legacy thieu snapshot moi duoc quy doi
     * lai theo cau hinh hien tai va ket qua duoc gan vao DTO de phieu huy luu lai.
     */
    private void resolveBaseQuantities(
            RequestContext context,
            Collection<InvTransactionDTO> transactions
    ) {
        Set<Long> itemIdsMissingBaseUnit = transactions.stream()
                .filter(Objects::nonNull)
                .filter(transaction -> transaction.getUnitBase() == null
                        || transaction.getUnitBase().isBlank())
                .map(InvTransactionDTO::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ItemDTO> itemsById = itemIdsMissingBaseUnit.isEmpty()
                ? Map.of()
                : itemExchangeService.getItemMapWithExchanges(context, itemIdsMissingBaseUnit);

        for (InvTransactionDTO transaction : transactions) {
            if (transaction.getQuantity() == null
                    || transaction.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException(ValidationCode.transaction_validate_quantity_not_positive);
            }
            boolean hasBaseUnit = transaction.getUnitBase() != null
                    && !transaction.getUnitBase().isBlank();
            if (transaction.getBaseQuantity() != null && hasBaseUnit) {
                validateBaseSnapshot(transaction);
                continue;
            }

            ItemDTO item = hasBaseUnit ? null : itemsById.get(transaction.getItemId());
            if (!hasBaseUnit && (item == null || item.getUnit() == null || item.getUnit().isBlank())) {
                throw new BusinessException(ValidationCode.item_validate_not_found_unit_base);
            }
            String baseUnit = hasBaseUnit ? transaction.getUnitBase() : item.getUnit();
            BigDecimal baseQuantity = sameText(transaction.getUnit(), baseUnit)
                    ? transaction.getQuantity()
                    : item == null ? itemExchangeService.convertQuantity(
                    context,
                    transaction.getItemId(),
                    transaction.getUnit(),
                    baseUnit,
                    transaction.getQuantity())
                    : itemExchangeService.convertQuantity(
                    transaction.getItemId(),
                    transaction.getUnit(),
                    baseUnit,
                    transaction.getQuantity(),
                    item);
            transaction.setUnitBase(baseUnit);
            transaction.setBaseQuantity(baseQuantity);
            validateBaseSnapshot(transaction);
            log.warn("Giao dich legacy thieu snapshot quy doi; da tinh lai khi huy: "
                            + "companyId={}, transactionId={}, itemId={}, quantity={}, unit={}, "
                            + "baseQuantity={}, baseUnit={}",
                    context.getCompanyId(), transaction.getId(), transaction.getItemId(),
                    transaction.getQuantity(), transaction.getUnit(), baseQuantity,
                    transaction.getUnitBase());
        }
    }

    private void validateBaseSnapshot(InvTransactionDTO transaction) {
        if (transaction.getBaseQuantity() == null
                || transaction.getBaseQuantity().compareTo(BigDecimal.ZERO) <= 0
                || transaction.getUnitBase() == null
                || transaction.getUnitBase().isBlank()) {
            throw new BusinessException(ValidationCode.transaction_validate_not_blank_base_quantity);
        }
        List<LotTransactionDTO> movements = Optional.ofNullable(
                transaction.getLotTransactions()).orElse(List.of());
        if (movements.isEmpty()) {
            return;
        }
        BigDecimal movementQuantity = movements.stream()
                .map(LotTransactionDTO::getQuantity)
                .filter(Objects::nonNull)
                .map(BigDecimal::abs)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (movementQuantity.compareTo(BigDecimal.ZERO) > 0
                && movementQuantity.compareTo(transaction.getBaseQuantity().abs()) != 0) {
            throw new BusinessException(
                    ValidationCode.inv_transaction_cancel_snapshot_mismatch,
                    transaction.getId(), transaction.getRefId());
        }
    }
}
