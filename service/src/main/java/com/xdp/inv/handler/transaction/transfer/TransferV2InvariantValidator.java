package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.function.Function;

/**
 * Các bất biến dữ liệu bắt buộc trước khi ghi/gửi duyệt TRANSFER V2.
 *
 * <p>Validator có hai biên: DTO trước batch persist và entity trước workflow.
 * Việc kiểm tra lặp có chủ đích để dữ liệu sửa ngoài API cũng không thể được post.</p>
 */
public final class TransferV2InvariantValidator {

    private TransferV2InvariantValidator() {
    }

    public static void validate(RefTransactionResponse response, List<LotTransactionDTO> lotRows) {
        if (response == null || lotRows == null) {
            invalid(ApplicationConstants.ValidationCode.inv_header_validate_required_transaction);
        }
        if (lotRows.stream().anyMatch(Objects::isNull)) {
            invalid(ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair);
        }
        if (lotRows.stream().anyMatch(row -> row.getInvTransactionId() == null)) {
            invalid(ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_inv_transaction);
        }
        if (lotRows.stream().anyMatch(row -> isBlank(row.getRefCode()))) {
            invalid(ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair);
        }
        Set<Long> changedIds = lotRows.stream()
                .map(LotTransactionDTO::getInvTransactionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (response.getInvTransactionDTOMap() == null) {
            invalid(ApplicationConstants.ValidationCode.inv_transaction_validate_not_found_detail);
        }
        Map<Long, List<LotTransactionDTO>> lotsByTransaction = lotRows.stream()
                .collect(Collectors.groupingBy(LotTransactionDTO::getInvTransactionId));
        List<InvAccountingDTO> accountingRows = response.getInvAccountingDTOs();
        if (accountingRows == null || accountingRows.stream().anyMatch(Objects::isNull)
                || accountingRows.stream().anyMatch(account -> account.getInvTransactionId() == null)) {
            invalid(ApplicationConstants.ValidationCode.inv_accounting_validate_invalid_transfer_pair,
                    TransferMessageContext.describe(null));
        }
        Map<Long, List<InvAccountingDTO>> accountsByTransaction = accountingRows.stream()
                .filter(account -> account.getInvTransactionId() != null)
                .collect(Collectors.groupingBy(InvAccountingDTO::getInvTransactionId));

        for (Long transactionId : changedIds) {
            InvTransactionDTO transaction = response.getInvTransactionDTOMap().get(transactionId);
            if (transaction == null) {
                invalid(ApplicationConstants.ValidationCode.inv_transaction_validate_not_found_detail,
                        transactionId);
            }
            validateTransactionStorage(
                    transaction.getSiteId(), transaction.getWarehouseId(), transaction.getLocationId(),
                    transaction.getToSiteId(), transaction.getToWarehouseId(), transaction.getToLocationId(),
                    transactionId);
            List<LotTransactionDTO> rows = lotsByTransaction.getOrDefault(transactionId, List.of());
            if (value(transaction.getQuantity()).compareTo(BigDecimal.ZERO) <= 0
                    || rows.stream().anyMatch(row -> value(row.getQuantity()).compareTo(BigDecimal.ZERO) <= 0
                    || !Objects.equals(transactionId, row.getInvTransactionId())
                    || !Objects.equals(transaction.getItemId(), row.getItemId())
                    || !Objects.equals(transaction.getUnit(), row.getUnit()))) {
                invalid(ApplicationConstants.ValidationCode.inv_transaction_validate_not_equals_transfer_lot_quantity,
                        transactionId);
            }
            Map<String, List<LotTransactionDTO>> pairs = rows.stream()
                    .collect(Collectors.groupingBy(LotTransactionDTO::getRefCode));
            if (pairs.isEmpty()) {
                invalid(ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_transfer_pair,
                        transactionId);
            }
            for (Map.Entry<String, List<LotTransactionDTO>> entry : pairs.entrySet()) {
                List<LotTransactionDTO> pair = entry.getValue();
                long sourceCount = pair.stream().filter(TransferV2InvariantValidator::isSource).count();
                long targetCount = pair.stream().filter(TransferV2InvariantValidator::isTarget).count();
                if (pair.size() != 2 || sourceCount != 1 || targetCount != 1) {
                    invalid(ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair);
                }
                LotTransactionDTO source = pair.stream().filter(TransferV2InvariantValidator::isSource)
                        .findFirst().orElseThrow();
                LotTransactionDTO target = pair.stream().filter(TransferV2InvariantValidator::isTarget)
                        .findFirst().orElseThrow();
                if (!Objects.equals(source.getItemId(), target.getItemId())
                        || !Objects.equals(source.getUnit(), target.getUnit())
                        || compare(source.getQuantity(), target.getQuantity()) != 0
                        || !Objects.equals(target.getLotId(), 0L)
                        || !matchesStorage(
                        source.getSiteId(), source.getWarehouseId(), source.getLocationId(),
                        transaction.getSiteId(), transaction.getWarehouseId(), transaction.getLocationId())
                        || !matchesStorage(
                        target.getSiteId(), target.getWarehouseId(), target.getLocationId(),
                        transaction.getToSiteId(), transaction.getToWarehouseId(), transaction.getToLocationId())) {
                    invalid(ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair);
                }
            }

            BigDecimal sourceQuantity = rows.stream().filter(TransferV2InvariantValidator::isSource)
                    .map(row -> value(row.getQuantity())).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal targetQuantity = rows.stream().filter(TransferV2InvariantValidator::isTarget)
                    .map(row -> value(row.getQuantity())).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (compare(sourceQuantity, transaction.getQuantity()) != 0
                    || compare(targetQuantity, transaction.getQuantity()) != 0) {
                invalid(ApplicationConstants.ValidationCode.inv_transaction_validate_not_equals_transfer_lot_quantity,
                        transactionId);
            }

            boolean allowsZeroValue = TransferAccountingPolicy.allowsZeroValue(
                    transaction.getPricingMethod(), transaction.getSiteId(), transaction.getToSiteId(),
                    response.getSiteDTOByIdMap());
            if (invalidAmount(allowsZeroValue, transaction.getTotalAmount())) {
                invalid(ApplicationConstants.ValidationCode.inv_accounting_validate_invalid_transfer_amount,
                        TransferMessageContext.describe(transaction));
            }
            List<InvAccountingDTO> accounts = accountsByTransaction.getOrDefault(transactionId, List.of());
            boolean requiresPosting = TransferAccountingPolicy.requiresPosting(
                    transaction.getSiteId(), transaction.getToSiteId());
            if (!requiresPosting) {
                if (!accounts.isEmpty() || !isBlank(transaction.getDebit())
                        || !isBlank(transaction.getCredit())) {
                    invalid(ApplicationConstants.ValidationCode.inv_accounting_validate_invalid_transfer_pair,
                            TransferMessageContext.describe(transaction));
                }
                continue;
            }
            long debitCount = accounts.stream().filter(a -> ApplicationConstants.AccountType.DEBIT.name()
                    .equals(a.getType())).count();
            long creditCount = accounts.stream().filter(a -> ApplicationConstants.AccountType.CREDIT.name()
                    .equals(a.getType())).count();
            boolean invalidAccountData = isBlank(transaction.getDebit())
                    || isBlank(transaction.getCredit())
                    || accounts.stream().anyMatch(account ->
                    !Objects.equals(transactionId, account.getInvTransactionId())
                            || account.getLotTransactionId() != null
                            || isBlank(account.getAccounting())
                            || invalidAmount(allowsZeroValue, account.getAmount())
                            || compare(account.getAmount(), transaction.getTotalAmount()) != 0)
                    || accounts.stream().filter(account ->
                            ApplicationConstants.AccountType.DEBIT.name()
                                    .equals(account.getType()))
                    .anyMatch(account -> !Objects.equals(
                            account.getAccounting(), transaction.getDebit()))
                    || accounts.stream().filter(account ->
                            ApplicationConstants.AccountType.CREDIT.name()
                                    .equals(account.getType()))
                    .anyMatch(account -> !Objects.equals(
                            account.getAccounting(), transaction.getCredit()));
            if (accounts.size() != 2 || debitCount != 1 || creditCount != 1
                    || invalidAccountData) {
                invalid(ApplicationConstants.ValidationCode.inv_accounting_validate_invalid_transfer_pair,
                        TransferMessageContext.describe(transaction));
            }
        }
    }

    public static void validatePersisted(
            List<InvTransaction> transactions,
            List<LotTransaction> lotRows,
            List<InvAccounting> accountingRows
    ) {
        validatePersisted(transactions, lotRows, accountingRows, Map.of(), ignored -> null);
    }

    public static void validatePersisted(
            List<InvTransaction> transactions,
            List<LotTransaction> lotRows,
            List<InvAccounting> accountingRows,
            Map<Long, SiteDTO> sites,
            Function<Long, InvTransactionDTO> detail
    ) {
        if (transactions == null || transactions.isEmpty()) {
            invalid(ApplicationConstants.ValidationCode.inv_header_validate_required_transaction);
        }
        if (lotRows == null || accountingRows == null) {
            invalid(ApplicationConstants.ValidationCode.inv_header_validate_required_transaction);
        }
        if (transactions.stream().anyMatch(Objects::isNull)) {
            invalid(ApplicationConstants.ValidationCode.inv_transaction_validate_not_found_detail);
        }
        if (lotRows.stream().anyMatch(Objects::isNull)) {
            invalid(ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair);
        }
        if (lotRows.stream().anyMatch(row -> row.getInvTransactionId() == null)) {
            invalid(ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_inv_transaction);
        }
        if (lotRows.stream().anyMatch(row -> isBlank(row.getRefCode()))) {
            invalid(ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair);
        }
        if (accountingRows.stream().anyMatch(Objects::isNull)
                || accountingRows.stream().anyMatch(account -> account.getInvTransactionId() == null)) {
            invalid(ApplicationConstants.ValidationCode.inv_accounting_validate_invalid_transfer_pair,
                    TransferMessageContext.describe(null));
        }
        Map<Long, List<LotTransaction>> lotsByTransaction = lotRows.stream()
                .collect(Collectors.groupingBy(LotTransaction::getInvTransactionId));
        Map<Long, List<InvAccounting>> accountsByTransaction = accountingRows.stream()
                .filter(account -> account.getInvTransactionId() != null)
                .collect(Collectors.groupingBy(InvAccounting::getInvTransactionId));

        for (InvTransaction transaction : transactions) {
            Long transactionId = transaction.getId();
            if (value(transaction.getQuantity()).compareTo(BigDecimal.ZERO) <= 0) {
                invalid(ApplicationConstants.ValidationCode.inv_transaction_validate_required_transfer_storage,
                        transactionId);
            }
            validateTransactionStorage(
                    transaction.getSiteId(), transaction.getWarehouseId(), transaction.getLocationId(),
                    transaction.getToSiteId(), transaction.getToWarehouseId(), transaction.getToLocationId(),
                    transactionId);
            List<LotTransaction> rows = lotsByTransaction.getOrDefault(transactionId, List.of());
            if (rows.stream().anyMatch(row -> value(row.getQuantity()).compareTo(BigDecimal.ZERO) <= 0
                    || !Objects.equals(transactionId, row.getInvTransactionId())
                    || !Objects.equals(transaction.getItemId(), row.getItemId())
                    || !Objects.equals(transaction.getUnit(), row.getUnit()))) {
                invalid(ApplicationConstants.ValidationCode.inv_transaction_validate_not_equals_transfer_lot_quantity,
                        transactionId);
            }
            Map<String, List<LotTransaction>> pairs = rows.stream()
                    .collect(Collectors.groupingBy(LotTransaction::getRefCode));
            if (pairs.isEmpty()) {
                invalid(ApplicationConstants.ValidationCode.lot_transaction_validate_not_found_transfer_pair,
                        transactionId);
            }
            for (Map.Entry<String, List<LotTransaction>> entry : pairs.entrySet()) {
                List<LotTransaction> pair = entry.getValue();
                List<LotTransaction> sources = pair.stream().filter(row ->
                        ApplicationConstants.TransferType.SOURCE.getValue().equals(row.getRefType())).toList();
                List<LotTransaction> targets = pair.stream().filter(row ->
                        ApplicationConstants.TransferType.TARGET.getValue().equals(row.getRefType())).toList();
                if (pair.size() != 2 || sources.size() != 1 || targets.size() != 1
                        || !Objects.equals(sources.getFirst().getItemId(), targets.getFirst().getItemId())
                        || !Objects.equals(sources.getFirst().getUnit(), targets.getFirst().getUnit())
                        || compare(sources.getFirst().getQuantity(), targets.getFirst().getQuantity()) != 0
                        || !Objects.equals(targets.getFirst().getLotId(), 0L)
                        || !matchesStorage(
                        sources.getFirst().getSiteId(), sources.getFirst().getWarehouseId(),
                        sources.getFirst().getLocationId(),
                        transaction.getSiteId(), transaction.getWarehouseId(), transaction.getLocationId())
                        || !matchesStorage(
                        targets.getFirst().getSiteId(), targets.getFirst().getWarehouseId(),
                        targets.getFirst().getLocationId(),
                        transaction.getToSiteId(), transaction.getToWarehouseId(),
                        transaction.getToLocationId())) {
                    invalid(ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair);
                }
            }
            BigDecimal sourceQuantity = rows.stream()
                    .filter(row -> ApplicationConstants.TransferType.SOURCE.getValue().equals(row.getRefType()))
                    .map(row -> value(row.getQuantity())).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal targetQuantity = rows.stream()
                    .filter(row -> ApplicationConstants.TransferType.TARGET.getValue().equals(row.getRefType()))
                    .map(row -> value(row.getQuantity())).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (compare(sourceQuantity, transaction.getQuantity()) != 0
                    || compare(targetQuantity, transaction.getQuantity()) != 0) {
                invalid(ApplicationConstants.ValidationCode.inv_transaction_validate_not_equals_transfer_lot_quantity,
                        transactionId);
            }

            boolean allowsZeroValue = TransferAccountingPolicy.allowsZeroValue(
                    transaction.getPricingMethod(), transaction.getSiteId(), transaction.getToSiteId(), sites);
            if (invalidAmount(allowsZeroValue, transaction.getTotalAmount())) {
                invalid(ApplicationConstants.ValidationCode.inv_accounting_validate_invalid_transfer_amount,
                        TransferMessageContext.describe(detail.apply(transactionId)));
            }
            List<InvAccounting> accounts = accountsByTransaction.getOrDefault(transactionId, List.of());
            boolean requiresPosting = TransferAccountingPolicy.requiresPosting(
                    transaction.getSiteId(), transaction.getToSiteId());
            if (!requiresPosting) {
                if (!accounts.isEmpty() || !isBlank(transaction.getDebit())
                        || !isBlank(transaction.getCredit())) {
                    invalid(ApplicationConstants.ValidationCode.inv_accounting_validate_invalid_transfer_pair,
                            TransferMessageContext.describe(detail.apply(transactionId)));
                }
                continue;
            }
            long debitCount = accounts.stream().filter(a -> ApplicationConstants.AccountType.DEBIT.name()
                    .equals(a.getType())).count();
            long creditCount = accounts.stream().filter(a -> ApplicationConstants.AccountType.CREDIT.name()
                    .equals(a.getType())).count();
            boolean invalidAccountData = isBlank(transaction.getDebit())
                    || isBlank(transaction.getCredit())
                    || accounts.stream().anyMatch(account ->
                    !Objects.equals(transactionId, account.getInvTransactionId())
                            || account.getLotTransactionId() != null
                            || isBlank(account.getAccounting())
                            || invalidAmount(allowsZeroValue, account.getAmount())
                            || compare(account.getAmount(), transaction.getTotalAmount()) != 0)
                    || accounts.stream().filter(account ->
                            ApplicationConstants.AccountType.DEBIT.name()
                                    .equals(account.getType()))
                    .anyMatch(account -> !Objects.equals(
                            account.getAccounting(), transaction.getDebit()))
                    || accounts.stream().filter(account ->
                            ApplicationConstants.AccountType.CREDIT.name()
                                    .equals(account.getType()))
                    .anyMatch(account -> !Objects.equals(
                            account.getAccounting(), transaction.getCredit()));
            if (accounts.size() != 2 || debitCount != 1 || creditCount != 1
                    || invalidAccountData) {
                invalid(ApplicationConstants.ValidationCode.inv_accounting_validate_invalid_transfer_pair,
                        TransferMessageContext.describe(detail.apply(transactionId)));
            }
        }
    }

    private static boolean isSource(LotTransactionDTO row) {
        return ApplicationConstants.TransferType.SOURCE.getValue().equals(row.getRefType());
    }

    private static boolean invalidAmount(boolean allowsZeroValue, BigDecimal amount) {
        return amount == null || amount.signum() < 0 || (!allowsZeroValue && amount.signum() == 0);
    }

    private static boolean isTarget(LotTransactionDTO row) {
        return ApplicationConstants.TransferType.TARGET.getValue().equals(row.getRefType());
    }

    private static int compare(BigDecimal left, BigDecimal right) {
        return value(left).compareTo(value(right));
    }

    private static BigDecimal value(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static void validateTransactionStorage(
            Long sourceSiteId,
            Long sourceWarehouseId,
            Long sourceLocationId,
            Long targetSiteId,
            Long targetWarehouseId,
            Long targetLocationId,
            Long transactionId
    ) {
        if (sourceSiteId == null || sourceWarehouseId == null
                || targetSiteId == null || targetWarehouseId == null) {
            invalid(ApplicationConstants.ValidationCode.inv_transaction_validate_required_transfer_storage,
                    transactionId);
        }
        if (!sameStorageLevel(sourceLocationId, targetLocationId)) {
            invalid(ApplicationConstants.ValidationCode.warehouse_location_validate_required);
        }
        if (Objects.equals(sourceSiteId, targetSiteId)
                && Objects.equals(sourceWarehouseId, targetWarehouseId)
                && Objects.equals(normalizeLocation(sourceLocationId), normalizeLocation(targetLocationId))) {
            invalid(ApplicationConstants.ValidationCode.lot_master_validate_transfer_same_storage);
        }
    }

    private static boolean matchesStorage(
            Long actualSiteId,
            Long actualWarehouseId,
            Long actualLocationId,
            Long expectedSiteId,
            Long expectedWarehouseId,
            Long expectedLocationId
    ) {
        return Objects.equals(actualSiteId, expectedSiteId)
                && Objects.equals(actualWarehouseId, expectedWarehouseId)
                && Objects.equals(normalizeLocation(actualLocationId), normalizeLocation(expectedLocationId));
    }

    private static boolean sameStorageLevel(Long sourceLocationId, Long targetLocationId) {
        return (normalizeLocation(sourceLocationId) == null)
                == (normalizeLocation(targetLocationId) == null);
    }

    private static Long normalizeLocation(Long locationId) {
        return locationId == null || locationId == 0L ? null : locationId;
    }

    private static void invalid(
            ApplicationConstants.ValidationCode code,
            Object... arguments
    ) {
        throw new BusinessException(code, arguments);
    }
}
