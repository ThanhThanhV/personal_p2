package com.xdp.inv.job.service.business;

import com.xdp.inv.dto.PeriodicCostTransaction;
import com.xdp.inv.dto.config.PricingValidationError;
import com.xdp.inv.dto.config.TransferEdge;
import com.xdp.inv.dto.response.RevaluationResult;
import com.xdp.inv.exception.PricingValidationException;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.AccountUsageValidator;
import com.xdp.inv.service.PricingConfigService;
import com.xdp.inv.service.PricingRunService;
import com.xdp.inv.utils.CloneUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class PeriodicPricingService {

    private final PricingConfigService pricingConfigService;
    private final InvHeaderService invHeaderService;
    private final PricingRunService pricingRunService;
    private final IntegrationService integrationService;
    private final AccountUsageValidator accountUsageValidator;
    private final PricingPeriodBalanceRepo balanceRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final MdInventoryCatalog mdCatalog;
    private final InvAccountingRepo invAccountingRepo;
    private final InvHeaderRepo invHeaderRepo;
    private final AverageUpdateHistoryRepo averageUpdateHistoryRepo;
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final int SCALE = 3;
    private static final RoundingMode RM = RoundingMode.HALF_UP;
    private static final String configType = "item_site";
    private final PricingPeriodBalanceRepo pricingPeriodBalanceRepo;
    private final ConfigRepo configRepo;

    public record ItemSiteKey(Long itemId, Long siteId, String level) {

    }

    //Đơn giá bình quân = (Tồn đầu kỳ + Nhập trong kỳ) / (Số lượng đầu kỳ + Số lượng nhập trong kỳ)

    //Giá trị xuất kho = Số lượng xuất * Đơn giá bình quân

    //Tồn cuối kỳ = Tồn đầu kỳ + Nhập - Xuất

    @Async
    @Transactional
    public void calculate(RequestContext context, YearMonth period, String triggerType) {

        long totalTransactions = 0;

        List<String> levels = List.of("COMPANY", "SITE", "WAREHOUSE");

        PricingRun run = pricingRunService.getRun(context, period, triggerType);
        // delete old balance
        pricingPeriodBalanceRepo.deleteByPricingRunIdAndCompanyId(run.getId(), run.getCompanyId());

        try {
            Instant fromDate = period
                    .atDay(1)
                    .atStartOfDay(DateUtils.DEFAULT_ZONE_ID)
                    .toInstant();

            Instant toDate = period
                    .plusMonths(1)
                    .atDay(1)
                    .atStartOfDay(DateUtils.DEFAULT_ZONE_ID)
                    .toInstant();

            List<PeriodicCostTransaction> transactions = invTransactionRepo.findAllByTypesAndDateRange(
                    context.getCompanyId(), fromDate, toDate, Set.of("GR", "GI", "ADJ-OUT", "ADJ-IN"));
            List<LotTransaction> transferCandidates = lotTransactionRepo.findAllByPeriod(
                    context.getCompanyId(), fromDate, toDate);
            List<Object[]> dimensions = new ArrayList<>(transactions.size() + transferCandidates.size());
            for (PeriodicCostTransaction transaction : transactions) {
                dimensions.add(new Object[]{transaction.getItemId(), transaction.getSiteId(), transaction.getWarehouseId(), null});
            }
            for (LotTransaction transaction : transferCandidates) {
                dimensions.add(new Object[]{transaction.getItemId(), transaction.getSiteId(), transaction.getWarehouseId(), null});
            }
            MdInventoryCatalog.CatalogReferences references = mdCatalog.references(context, dimensions);
            mdCatalog.enrichWithReferences(context, transactions, references);
            Map<String, List<PeriodicCostTransaction>> transactionsByType = new HashMap<>();
            for (PeriodicCostTransaction transaction : transactions) {
                ItemDTO item = transaction.getItemId() == null ? null : references.getItems().get(transaction.getItemId());
                if (item != null && item.getItemType() != null && !"service".equals(item.getItemType())
                        && ApplicationConstants.PricingMethod.AVERAGE_PERIOD.name().equals(item.getPricingMethod())
                        && transaction.getSiteId() != null && references.getSites().containsKey(transaction.getSiteId())
                        && transaction.getWarehouseId() != null && references.getWarehouses().containsKey(transaction.getWarehouseId())) {
                    transactionsByType.computeIfAbsent(transaction.getTransType(), ignored -> new ArrayList<>()).add(transaction);
                }
            }
            List<PeriodicCostTransaction> receiptTransactions = transactionsByType.getOrDefault("GR", List.of());
            List<PeriodicCostTransaction> issueTransactions = transactionsByType.getOrDefault("GI", List.of());
            List<PeriodicCostTransaction> adjustOutTransactions = transactionsByType.getOrDefault("ADJ-OUT", List.of());
            List<PeriodicCostTransaction> adjustInTransactions = transactionsByType.getOrDefault("ADJ-IN", List.of());
            List<LotTransaction> transfers = transferCandidates.stream().filter(transaction -> {
                ItemDTO item = transaction.getItemId() == null ? null : references.getItems().get(transaction.getItemId());
                return item != null && ApplicationConstants.PricingMethod.AVERAGE_PERIOD.name().equals(item.getPricingMethod());
            }).toList();

            for (String level : levels) {
                List<TransferEdge> transferTransactions = loadTransferTransactions(transfers, level);

                totalTransactions = receiptTransactions.size() + issueTransactions.size()
                        + adjustOutTransactions.size() + adjustInTransactions.size();
                // Validate every transaction type that contributes to periodic costing.
                validateTransactions(receiptTransactions, issueTransactions, adjustOutTransactions,
                        adjustInTransactions, level);
                // Load số dư cuối kỳ trước → làm opening balance cho kỳ này
                Map<String, PricingPeriodBalance> previousBalanceByKey = loadPreviousBalance(context,
                        period.minusMonths(1), level);

                // Load EXISTING + làm base cho UPDATE
                Map<String, PricingPeriodBalance> balanceByKey = loadCurrentBalance(context, period, level);
                // Load balance không phát sinh kỳ này
                carryForwardBalances(context, balanceByKey, previousBalanceByKey, period);
                // reset số liệu kỳ này (KHÔNG reset opening)
                resetBalances(balanceByKey.values());
                // Tổng hợp nhập
                processReceipt(context, level, balanceByKey, previousBalanceByKey, period, receiptTransactions);
                // Tổng hợp xuất
                processIssue(context, level, balanceByKey, previousBalanceByKey, period, issueTransactions);
                // Tổng hợp điều chỉnh giảm
                processAdjustOut(context, level, balanceByKey, previousBalanceByKey, period, adjustOutTransactions);
                // Tổng hợp điều chỉnh tăng
                processAdjustIn(context, level, balanceByKey, previousBalanceByKey, period, adjustInTransactions);
                //Tổng hợp điều chuyển
                processTransfer(context, level, balanceByKey, previousBalanceByKey, period, transferTransactions);
                // Xác định giá bình quân
                // Xử lý phụ thuộc giá vốn phát sinh từ các giao dịch điều chuyển
                Map<String, BigDecimal> avgCostByKey = determineAverageCost(balanceByKey, transferTransactions);
                //Tính giá trị xuất kho, điều chuyển và tồn cuối kỳ dựa trên giá bình quân đã xác định
                calculateClosing(context, balanceByKey, transferTransactions, avgCostByKey, run);
                balanceRepo.saveAll(new ArrayList<>(balanceByKey.values()));
            }

            // Only mark the run successful after COMPANY, SITE and WAREHOUSE are all saved.
            pricingRunService.markSuccess(run.getId(), totalTransactions);

        } catch (PricingValidationException ex) {
            // Loi nghiep vu
            pricingRunService.markValidationFailed(run.getId(), totalTransactions, ex.getErrors());
            throw ex;
        } catch (Exception ex) {
            // Loi hệ thong
            pricingRunService.markSystemFailed(run.getId(), totalTransactions, ex);
            throw ex;
        }
    }

    @Transactional
    public RevaluationResult reValuation(RequestContext context, YearMonth period) {

        Instant fromDate = period.atDay(1).atStartOfDay(DateUtils.DEFAULT_ZONE_ID).toInstant();
        Instant toDate = period.atEndOfMonth().atTime(LocalTime.MAX).atZone(DateUtils.DEFAULT_ZONE_ID).toInstant();

        // old header failed before
        List<Long> failedHeaders = invHeaderRepo.findAllByTypeInAndPeriodAndCompanyIdAndSyncStatus(
                context.getCompanyId(),
                fromDate,
                toDate,
                List.of("GI")).stream().map(InvHeader::getId).toList();

        List<Long> headerIdsNeedSync = new ArrayList<>(failedHeaders);

        // new header to sync
        List<InvHeader> pendingHeaders = invHeaderRepo.findAllByTypeInAndPeriodAndCompanyId(
                        context.getCompanyId(),
                        fromDate,
                        toDate,
                        List.of("GI"));

        if (!pendingHeaders.isEmpty()) {

            Set<Long> headerIds = pendingHeaders.stream().map(InvHeader::getId).collect(Collectors.toSet());
            List<InvTransaction> invTransactions = invTransactionRepo.findByCompanyIdAndInvHeaderIdInAndPricingMethod(
                    context.getCompanyId(),
                    headerIds,
                    ApplicationConstants.PricingMethod.AVERAGE_PERIOD.getValue());
            List<LotTransaction> lotTransactions = lotTransactionRepo.findByCompanyIdAndInvHeaderIdIn(context.getCompanyId(), headerIds);
            List<InvAccounting> invAccountings = invAccountingRepo.getInvAccountByHeaders(
                    context.getCompanyId(),
                    headerIds);
            List<PricingPeriodBalance> balances = balanceRepo
                    .findByCompanyIdAndPeriod(context.getCompanyId(), period.toString());

            Set<Long> rootCancelHeaderIds = invTransactions.stream()
                    .map(InvTransaction::getInvHeaderId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            // Tạo Cancel type DOCUMENT-REPOST
            invHeaderService.createCancelDocument(context, rootCancelHeaderIds, "repost");

            Set<String> refCodes = pendingHeaders.stream().map(InvHeader::getCode).collect(Collectors.toSet());

            List<Long> cancelHeaderIds = invHeaderRepo.findCancelHeaderIdsByRefCodes(
                    context.getCompanyId(),
                    refCodes
            );

            // Tạo Header mới
            List<Long> newHeaderIds = createNewHeaderAndTransaction(
                    context,
                    pendingHeaders,
                    invTransactions,
                    lotTransactions,
                    invAccountings,
                    balances,
                    period
            );

            // Push Cancel
            headerIdsNeedSync.addAll(cancelHeaderIds);
            // Push Header mới
            headerIdsNeedSync.addAll(newHeaderIds);

        }

        if (headerIdsNeedSync.isEmpty()) {
            throw new BusinessException("InvHeaders to sync GL is empty");
        }

        return new RevaluationResult(headerIdsNeedSync);
    }

    private void cloneAccountings(
            List<InvAccounting> invAccountings,
            Map<Long, InvTransaction> newTransactionMap,
            List<InvAccounting> accountingsToSave,
            List<AverageUpdateHistory> historiesToSave,
            YearMonth period) {

        Map<Long, List<InvAccounting>> accountingMap = invAccountings.stream()
                .collect(Collectors.groupingBy(InvAccounting::getInvTransactionId));

        for (Map.Entry<Long, InvTransaction> entry : newTransactionMap.entrySet()) {

            Long oldTransactionId = entry.getKey();
            InvTransaction newTransaction = entry.getValue();

            List<InvAccounting> accountings = accountingMap.getOrDefault(oldTransactionId, Collections.emptyList());

            for (InvAccounting oldAccounting : accountings) {

                //Long newAccountingId = SnowflakeId.getInstance().nextId();
                //InvAccounting newAccounting = CloneUtils.copy(oldAccounting, InvAccounting::new);
                //newAccounting.setId(newAccountingId);
                //newAccounting.setInvTransactionId(newTransaction.getId());
                oldAccounting.setAmount(newTransaction.getTotalAmount());
                //newAccounting.setHash(null);
                //newAccounting.setVersion(null);

                accountingsToSave.add(oldAccounting);

                AverageUpdateHistory history = new AverageUpdateHistory();
                history.setId(oldAccounting.getId());
                history.setType("InvAccounting");
                history.setReferenceId(oldAccounting.getId());
                //history.setNewEffectiveId(newAccountingId);
                history.setPeriod(period.toString());

                historiesToSave.add(history);
            }
        }
    }

    public void syncGL(RevaluationResult result, RequestContext context) {

        if (result == null || result.getHeaderIdsNeedSync() == null) {
            return;
        }

        List<Long> failed = new ArrayList<>();
        List<Long> success = new ArrayList<>();
        Set<String> postableAccountCodes = accountUsageValidator.loadPostableAccountCodes(
                context, "PeriodicPricingService.syncGL");

        for (Long id : result.getHeaderIdsNeedSync()) {
            try {
                integrationService.syncErpGL(context, id, postableAccountCodes);
                success.add(id);
            } catch (Exception ex) {
                log.error("Sync ERP failed. HeaderId={}", id, ex);
                failed.add(id);
            }
        }

        // update status sync GL success
        invHeaderRepo.updateSyncStatusByIdIn(success, context.getCompanyId(), "SUCCESS");
        // update status sync GL failed
        invHeaderRepo.updateSyncStatusByIdIn(failed, context.getCompanyId(), "FAILED");

        if (!failed.isEmpty()) {
            throw new BusinessException("ERP Sync failed: " + failed);
        }
    }

    private String buildBalanceKey(
            String level,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long lotId
    ) {
        return switch (level) {
            case "COMPANY" ->
                    "COMPANY:" + itemId;
            case "SITE" ->
                    "SITE:" + itemId + ":" + siteId;
            case "WAREHOUSE" ->
                    "WAREHOUSE:" + itemId + ":" + warehouseId;
            case "LOT" ->
                    "LOT:" + itemId + ":" + lotId;
            default ->
                    throw new BusinessException("Unsupported pricing level: " + level);
        };
    }

    private List<Long> createNewHeaderAndTransaction(RequestContext context,
                                                     List<InvHeader> invHeaders,
                                                     List<InvTransaction> invTransactions,
                                                     List<LotTransaction> lotTransactions,
                                                     List<InvAccounting> invAccountings,
                                                     List<PricingPeriodBalance> balances,
                                                     YearMonth period) {

        Config config = configRepo.findTopByCompanyIdAndStatusAndTypeOrderByCreateDateDesc(
                        context.getCompanyId(), ApplicationConstants.STATUS_ACTIVE, configType)
                .orElseThrow(() -> new BusinessException("Config not found"));

        Map<String, Object> configDetail = config.getConfig();
        String level = configDetail.get("type").toString();

        List<InvHeader> headersToSave = new ArrayList<>();
        List<InvTransaction> transactionsToSave = new ArrayList<>();
        List<LotTransaction> lotTransactionsToSave = new ArrayList<>();
        List<AverageUpdateHistory> historiesToSave = new ArrayList<>();
        List<InvAccounting> accountingsToSave = new ArrayList<>();

        Map<String, PricingPeriodBalance> balanceMap = balances.stream()
                .collect(Collectors.toMap(
                        b -> buildBalanceKey(
                                b.getLevel(),
                                b.getItemId(),
                                b.getSiteId(),
                                b.getWarehouseId(),
                                b.getLotId()
                        ),
                        Function.identity(),
                        (a, b) -> {throw new BusinessException("Duplicate pricing balance: level=" + a.getLevel()
                                            + ", itemId=" + a.getItemId());
                        }
                ));

        Map<Long, List<InvTransaction>> transactionMap = invTransactions.stream()
                .collect(Collectors.groupingBy(InvTransaction::getInvHeaderId));
        Map<Long, List<LotTransaction>> lotTransactionMap = lotTransactions.stream()
                .collect(Collectors.groupingBy(LotTransaction::getInvTransactionId));

        for (InvHeader oldHeader : invHeaders) {

            Map<Long, InvTransaction> newTransactionMap = new HashMap<>();

            Long oldHeaderId = oldHeader.getId();
            // create header history
            AverageUpdateHistory headerHistory = new AverageUpdateHistory();
            headerHistory.setId(SnowflakeId.getInstance().nextId());
            headerHistory.setType("InvHeader");
            headerHistory.setReferenceId(oldHeaderId);
            headerHistory.setOldReferenceInfo(oldHeader.getDocumentNo());
            headerHistory.setPeriod(period.toString());
            headerHistory.setOldTotalAmount(oldHeader.getTotalAmount());

            List<InvTransaction> transactions = transactionMap.getOrDefault(oldHeaderId, Collections.emptyList());

            BigDecimal headerAmount = BigDecimal.ZERO;

            for (InvTransaction oldTransaction : transactions) {

                Long oldTransactionId = oldTransaction.getId();

                String balanceKey = buildBalanceKey(
                        level,
                        oldTransaction.getItemId(),
                        oldTransaction.getSiteId(),
                        oldTransaction.getWarehouseId(),
                        oldTransaction.getLotId()
                );

                PricingPeriodBalance balance = balanceMap.get(balanceKey);

                if (balance == null) {
                    throw new BusinessException(String.format("Cannot find pricing balance for item [%s], site [%s]",
                            oldTransaction.getItemId(),
                            oldTransaction.getSiteId()));
                }

                BigDecimal averageCost = balance.getAverageCost();

                if (oldTransaction.getQuantity().compareTo(BigDecimal.ZERO) == 0) {
                    log.warn("Transaction quantity cannot be ZERO. TransactionId: " + oldTransactionId);
                }

                if (averageCost.compareTo(BigDecimal.ZERO) == 0) {
                    log.warn("Average cost cannot be ZERO. ItemId: "  + oldTransaction.getItemId());
                }

                // update price transaction
                oldTransaction.setUnitCost(averageCost);
                oldTransaction.setTotalAmount(averageCost.multiply(oldTransaction.getQuantity()).setScale(SCALE, RM));
                headerAmount = headerAmount.add(oldTransaction.getTotalAmount());

                // create transaction history
                AverageUpdateHistory transactionHistory = new AverageUpdateHistory();
                transactionHistory.setId(SnowflakeId.getInstance().nextId());
                transactionHistory.setType("Transaction");
                transactionHistory.setReferenceId(oldTransactionId);
                transactionHistory.setPeriod(period.toString());

                historiesToSave.add(transactionHistory);
                transactionsToSave.add(oldTransaction);
                newTransactionMap.put(oldTransactionId, oldTransaction);

                // update price lot transaction
                List<LotTransaction> lots = lotTransactionMap.getOrDefault(oldTransactionId, Collections.emptyList());
                for(LotTransaction lotTransaction : lots) {
                    AverageUpdateHistory lotTransactionHistory = new AverageUpdateHistory();
                    lotTransactionHistory.setId(SnowflakeId.getInstance().nextId());
                    lotTransactionHistory.setType("LotTransaction");
                    lotTransactionHistory.setReferenceId(lotTransaction.getId());
                    lotTransactionHistory.setOldTotalAmount(lotTransaction.getUnitCost());

                    lotTransaction.setUnitCost(averageCost);
                    lotTransactionsToSave.add(lotTransaction);
                    lotTransactionHistory.setNewTotalAmount(averageCost);
                    historiesToSave.add(lotTransactionHistory);
                }
            }

            // update amount header
            oldHeader.setTotalAmount(headerAmount);
            headerHistory.setNewTotalAmount(headerAmount);
            headersToSave.add(oldHeader);
            historiesToSave.add(headerHistory);
            cloneAccountings(invAccountings, newTransactionMap, accountingsToSave, historiesToSave, period);
        }

        invHeaderRepo.saveAll(headersToSave);
        invTransactionRepo.saveAll(transactionsToSave);
        lotTransactionRepo.saveAll(lotTransactionsToSave);
        invAccountingRepo.saveAll(accountingsToSave);
        averageUpdateHistoryRepo.saveAll(historiesToSave);
        return headersToSave.stream().map(InvHeader::getId).toList();
    }

    private void processReceipt(
            RequestContext context,
            String level,
            Map<String, PricingPeriodBalance> balanceByKey,
            Map<String, PricingPeriodBalance> previousBalanceByKey,
            YearMonth period,
            List<PeriodicCostTransaction> receiptTransactions
    ) {
        //String level = resolveLevel(config);

        for (PeriodicCostTransaction tx : receiptTransactions) {

            String key = buildCostingKey(level, tx);

            PricingPeriodBalance balance = balanceByKey.computeIfAbsent(key, k -> {
                PricingPeriodBalance prev = previousBalanceByKey.get(k);
                return createBalance(context, tx, period, prev, level);
            });

            balance.setReceiptQty(Optional.ofNullable(balance.getReceiptQty()).orElse(ZERO).add(tx.getQuantity()));
            balance.setReceiptAmount(Optional.ofNullable(balance.getReceiptAmount()).orElse(ZERO).add(tx.getAmount()));
            balance.setLevel(level);
        }
    }

    private void processIssue(
            RequestContext context,
            String level,
            Map<String, PricingPeriodBalance> balanceByKey,
            Map<String, PricingPeriodBalance> previousBalanceByKey,
            YearMonth period,
            List<PeriodicCostTransaction> issueTransactions
    ) {

        //String level = resolveLevel(config);

        for (PeriodicCostTransaction tx : issueTransactions) {

            String key = buildCostingKey(level, tx);

            PricingPeriodBalance balance = balanceByKey.computeIfAbsent(key, k -> {
                PricingPeriodBalance prev = previousBalanceByKey.get(k);
                return createBalance(context, tx, period, prev, level);
            });

            balance.setIssueQty(Optional.ofNullable(balance.getIssueQty()).orElse(ZERO).add(tx.getQuantity()));
            balance.setLevel(level);
        }
    }

    private void processAdjustOut(
            RequestContext context,
            String level,
            Map<String, PricingPeriodBalance> balanceByKey,
            Map<String, PricingPeriodBalance> previousBalanceByKey,
            YearMonth period,
            List<PeriodicCostTransaction> adjustOutTransactions
    ) {

        for (PeriodicCostTransaction tx : adjustOutTransactions) {

            String key = buildCostingKey(level, tx);

            PricingPeriodBalance balance = balanceByKey.computeIfAbsent(key, k -> {
                PricingPeriodBalance prev = previousBalanceByKey.get(k);
                return createBalance(context, tx, period, prev, level);
            });

            balance.setAdjustOutQty(Optional.ofNullable(balance.getAdjustOutQty()).orElse(ZERO)
                    .add(Optional.ofNullable(tx.getQuantity()).orElse(ZERO)));
            balance.setLevel(level);
        }
    }

    private void processAdjustIn(
            RequestContext context,
            String level,
            Map<String, PricingPeriodBalance> balanceByKey,
            Map<String, PricingPeriodBalance> previousBalanceByKey,
            YearMonth period,
            List<PeriodicCostTransaction> adjustInTransactions
    ) {

        for (PeriodicCostTransaction tx : adjustInTransactions) {

            String key = buildCostingKey(level, tx);

            PricingPeriodBalance balance = balanceByKey.computeIfAbsent(key, k -> {
                PricingPeriodBalance prev = previousBalanceByKey.get(k);
                return createBalance(context, tx, period, prev, level);
            });

            balance.setAdjustInQty(Optional.ofNullable(balance.getAdjustInQty()).orElse(ZERO)
                    .add(Optional.ofNullable(tx.getQuantity()).orElse(ZERO)));
            balance.setAdjustInAmount(Optional.ofNullable(balance.getAdjustInAmount()).orElse(ZERO)
                    .add(Optional.ofNullable(tx.getAmount()).orElse(ZERO)));
            balance.setLevel(level);
        }
    }

    private void calculateClosing(
            RequestContext context,
            Map<String, PricingPeriodBalance> balanceByKey,
            List<TransferEdge> transfers,
            Map<String, BigDecimal> avgCostByKey,
            PricingRun run
    ) {

        Map<String, BigDecimal> transferInAmountByKey = buildTransferInAmount(transfers, avgCostByKey);

        for (Map.Entry<String, PricingPeriodBalance> entry : balanceByKey.entrySet()) {

            String key = entry.getKey();
            PricingPeriodBalance balance = entry.getValue();

            BigDecimal avg = avgCostByKey.getOrDefault(key, ZERO);
            BigDecimal openingQty = nz(balance.getOpeningQty());
            BigDecimal openingAmount = nz(balance.getOpeningAmount());
            BigDecimal receiptQty = nz(balance.getReceiptQty());
            BigDecimal adjustInQty = nz(balance.getAdjustInQty());
            BigDecimal receiptAmount = nz(balance.getReceiptAmount());
            BigDecimal adjustInAmount = nz(balance.getAdjustInAmount());
            BigDecimal issueQty = nz(balance.getIssueQty());
            BigDecimal adjustOutQty = nz(balance.getAdjustOutQty());
            BigDecimal transferInQty = nz(balance.getTransferInQty());
            BigDecimal transferOutQty = nz(balance.getTransferOutQty());
            BigDecimal issueAmount = issueQty.multiply(avg).setScale(SCALE, RM);
            BigDecimal adjustOutAmount = adjustOutQty.multiply(avg).setScale(SCALE, RM);
            BigDecimal transferOutAmount = transferOutQty.multiply(avg).setScale(SCALE, RM);
            BigDecimal transferInAmount = transferInAmountByKey.getOrDefault(key, ZERO);
            BigDecimal closingQty = openingQty
                    .add(receiptQty)
                    .add(transferInQty)
                    .add(adjustInQty)
                    .subtract(issueQty)
                    .subtract(adjustOutQty)
                    .subtract(transferOutQty);
            BigDecimal closingAmount = openingAmount
                    .add(receiptAmount)
                    .add(transferInAmount)
                    .add(adjustInAmount)
                    .subtract(issueAmount)
                    .subtract(adjustOutAmount)
                    .subtract(transferOutAmount).setScale(SCALE, RM);
            balance.setAverageCost(avg.setScale(SCALE, RM));
            balance.setIssueAmount(issueAmount);
            balance.setAdjustOutAmount(adjustOutAmount);
            balance.setTransferInAmount(transferInAmount);
            balance.setTransferOutAmount(transferOutAmount);
            balance.setClosingQty(closingQty);
            balance.setClosingAmount(closingAmount);
            balance.setCompanyId(context.getCompanyId());
            balance.setPricingRunId(run.getId());
        }
    }

    private Map<String, BigDecimal> buildTransferInAmount(List<TransferEdge> transfers,
                                                          Map<String, BigDecimal> avgCostByKey) {

        Map<String, BigDecimal> result = new HashMap<>();

        for (TransferEdge edge : transfers) {
            BigDecimal sourceAvg = avgCostByKey.getOrDefault(edge.getSourceKey(), ZERO);
            BigDecimal amount = edge.getQuantity().multiply(sourceAvg).setScale(SCALE, RM);
            result.merge(edge.getTargetKey(), amount, BigDecimal::add);
        }

        return result;
    }

    private void normalizedIds(String level, PeriodicCostTransaction tx, PricingPeriodBalance balance) {
        balance.setSiteId(0L);
        balance.setWarehouseId(0L);
        balance.setLotId(null);

        switch (level) {
            case "COMPANY" -> { }
            case "SITE" -> balance.setSiteId(tx.getSiteId());
            case "WAREHOUSE" -> {
                balance.setSiteId(tx.getSiteId());
                balance.setWarehouseId(tx.getWarehouseId());
            }
            case "LOT" -> {
                balance.setSiteId(tx.getSiteId());
                balance.setWarehouseId(tx.getWarehouseId());
                balance.setLotId(tx.getLotId());
            }
        }
    }



    private PricingPeriodBalance createBalance(
            RequestContext context,
            PeriodicCostTransaction tx,
            YearMonth period,
            PricingPeriodBalance previous,
            String level
    ) {

        PricingPeriodBalance balance = new PricingPeriodBalance();

        balance.setPricingMethod(ApplicationConstants.PricingMethod.AVERAGE_PERIOD.name());
        balance.setPeriod(period.toString());

        balance.setItemId(tx.getItemId());
        balance.setUnit(tx.getUnit());

        if (previous != null) {
            balance.setOpeningQty(previous.getClosingQty());
            balance.setOpeningAmount(previous.getClosingAmount());
        } else {
            balance.setOpeningQty(ZERO);
            balance.setOpeningAmount(ZERO);
        }

        balance.setReceiptQty(ZERO);
        balance.setReceiptAmount(ZERO);

        balance.setIssueQty(ZERO);
        balance.setIssueAmount(ZERO);

        balance.setClosingQty(ZERO);
        balance.setClosingAmount(ZERO);
        balance.setAverageCost(ZERO);
        balance.setTransferInAmount(ZERO);
        balance.setTransferOutAmount(ZERO);
        balance.setTransferInQty(ZERO);
        balance.setTransferOutQty(ZERO);

        balance.setAdjustInQty(BigDecimal.ZERO);
        balance.setAdjustOutQty(BigDecimal.ZERO);
        balance.setAdjustInAmount(BigDecimal.ZERO);
        balance.setAdjustOutAmount(BigDecimal.ZERO);

        balance.setCreateBy(context.getRequester());
        balance.setCompanyId(context.getCompanyId());
        balance.setLevel(level);

        normalizedIds(level, tx, balance);

        return balance;
    }


    private boolean isInclude(String level, String target) {
        List<String> ORDER = Arrays.stream(ApplicationConstants.ConfigKey.values())
                .map(ApplicationConstants.ConfigKey::key)
                .toList();

        int levelIndex = ORDER.indexOf(level);
        int targetIndex = ORDER.indexOf(target);

        if (levelIndex == -1 || targetIndex == -1) {
            throw new IllegalArgumentException("Invalid level");
        }

        return targetIndex <= levelIndex;
    }

    private Map<String, PricingPeriodBalance> loadPreviousBalance(
            RequestContext context,
            YearMonth previousPeriod,
            String level) {
        return loadBalanceMap(context, previousPeriod, level);
    }

    private Map<String, PricingPeriodBalance> loadBalanceMap(
            RequestContext context,
            YearMonth period,
            String level
    ) {

        List<PricingPeriodBalance> balances = balanceRepo.findByPeriodAndCompanyIdAndLevel(
                period.toString(),
                context.getCompanyId(),
                level);

        if (balances == null || balances.isEmpty()) {
            // Lấy từ bảng tồn nếu có (áp dụng cho chạy lần đầu nhưng kỳ trước vẫn có tồn)
            return new HashMap<>();
        }

        return balances.stream()
                .collect(Collectors.toMap(
                        b -> buildBalanceKeyFromEntity(level, b),
                        b -> b
                ));
    }

    private String buildBalanceKeyFromEntity(String level, PricingPeriodBalance b) {

        PeriodicCostTransaction pseudoTx = new PeriodicCostTransaction();

        pseudoTx.setUnit(b.getUnit());
        pseudoTx.setItemId(b.getItemId());
        pseudoTx.setSiteId(b.getSiteId());
        pseudoTx.setWarehouseId(b.getWarehouseId());
        pseudoTx.setLotId(b.getLotId());

        return buildCostingKey(level, pseudoTx);
    }

    /**
    private List<PeriodicCostTransaction> loadReceiptTransactions(
            RequestContext context,
            Instant fromDate,
            Instant toDate
    ) {
        return invTransactionRepo.findAllByTypeAndDateRange(
                context.getCompanyId(),
                fromDate,
                toDate,
                "GR",
                ApplicationConstants.PricingMethod.AVERAGE_PERIOD.name()
        );
    }
    */

    /**
    private List<PeriodicCostTransaction> loadIssueTransactions(
            RequestContext context,
            Instant fromDate,
            Instant toDate
    ) {
        return invTransactionRepo.findAllByTypeAndDateRange(
                context.getCompanyId(),
                fromDate,
                toDate,
                "GI",
                ApplicationConstants.PricingMethod.AVERAGE_PERIOD.name()
        );
    }
    */

    /**
    private List<PeriodicCostTransaction> loadAdjustOutTransactions(
            RequestContext context,
            Instant fromDate,
            Instant toDate
    ) {
        return invTransactionRepo.findAllByTypeAndDateRange(
                context.getCompanyId(),
                fromDate,
                toDate,
                "ADJ-OUT",
                ApplicationConstants.PricingMethod.AVERAGE_PERIOD.name()
        );
    }
    */

    /**
    private List<PeriodicCostTransaction> loadAdjustInTransactions(
            RequestContext context,
            Instant fromDate,
            Instant toDate
    ) {
        return invTransactionRepo.findAllByTypeAndDateRange(
                context.getCompanyId(),
                fromDate,
                toDate,
                "ADJ-IN",
                ApplicationConstants.PricingMethod.AVERAGE_PERIOD.name()
        );
    }
    */

    /**
    private List<PeriodicCostTransaction> loadTransactionsByType(
            RequestContext context,
            Instant fromDate,
            Instant toDate,
            String type
    ) {
        return invTransactionRepo.findAllByTypeAndDateRange(
                context.getCompanyId(),
                fromDate,
                toDate,
                type,
                ApplicationConstants.PricingMethod.AVERAGE_PERIOD.name()
        );
    }
    */

    private void resetBalances(Collection<PricingPeriodBalance> balances) {

        for (PricingPeriodBalance b : balances) {

            b.setReceiptQty(ZERO);
            b.setReceiptAmount(ZERO);

            b.setIssueQty(ZERO);
            b.setIssueAmount(ZERO);

            b.setClosingQty(ZERO);
            b.setClosingAmount(ZERO);

            b.setAverageCost(ZERO);

            b.setTransferInQty(ZERO);
            b.setTransferInAmount(ZERO);

            b.setTransferOutQty(ZERO);
            b.setTransferOutAmount(ZERO);

            b.setAdjustInQty(ZERO);
            b.setAdjustInAmount(ZERO);
            b.setAdjustOutQty(ZERO);
            b.setAdjustOutAmount(ZERO);
        }
    }

    private Map<String, PricingPeriodBalance> loadCurrentBalance(
            RequestContext context,
            YearMonth period,
            String level) {
        return loadBalanceMap(context, period, level);
    }

    private void validateTransactions(
            List<PeriodicCostTransaction> receiptTransactions,
            List<PeriodicCostTransaction> issueTransactions,
            List<PeriodicCostTransaction> adjustOutTransactions,
            List<PeriodicCostTransaction> adjustInTransactions,
            String level
    ) {

        List<PricingValidationError> errors = new ArrayList<>();

        Stream.of(receiptTransactions, issueTransactions, adjustOutTransactions, adjustInTransactions)
                .flatMap(Collection::stream)
                .forEach(tx -> validateTransaction(tx, errors, level));

        if (!errors.isEmpty()) {
            throw new PricingValidationException(errors);
        }
    }

    private void validateTransaction(
            PeriodicCostTransaction tx,
            List<PricingValidationError> errors,
            String level
    ) {

        List<String> violations = new ArrayList<>();

        if (tx.getItemId() == null) {
            violations.add("Item không được để trống");
        }

        if (StringUtils.isBlank(tx.getUnit())) {
            violations.add("Đơn vị tính không được để trống");
        }

        if (tx.getQuantity() == null) {
            violations.add("Số lượng không được để trống");
        } else if (tx.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            violations.add("Số lượng phải lớn hơn 0");
        }

        // ADJ-OUT amount is calculated from the periodic average cost, not read from source data.
        if (!"ADJ-OUT".equals(tx.getTransType())) {
            if (tx.getAmount() == null) {
                violations.add("Giá trị không được để trống");
            } else if (tx.getAmount().compareTo(BigDecimal.ZERO) < 0) {
                violations.add("Giá trị không được âm");
            }
        }

        if (tx.getTransDate() == null) {
            violations.add("Ngày giao dịch không được để trống");
        }

        if (StringUtils.isBlank(tx.getTransType())) {
            violations.add("Loại giao dịch không được để trống");
        }

        if (!"COMPANY".equals(level)) {
            if (tx.getSiteId() == null) {
                violations.add("SiteId không được để trống");
            }

            if (tx.getWarehouseId() == null) {
                violations.add("WarehouseId không được để trống");
            }

            if ("GR".equals(tx.getTransType()) && tx.getLotId() == null) {
                violations.add("LotId không được để trống");
            }
        }

        if (!violations.isEmpty()) {

            errors.add(
                    PricingValidationError.builder()
                            .transactionId(tx.getTransactionId())
                            .description(tx.getDescription())
                            .itemId(tx.getItemId())
                            .errorMessage(String.join("; ", violations))
                            .build()
            );
        }
    }

    private List<TransferEdge> loadTransferTransactions(List<LotTransaction> txs, String level) {
        if (txs.isEmpty()) {
            return Collections.emptyList();
        }

        Map<String, List<LotTransaction>> grouped =
                txs.stream()
                        .collect(Collectors.groupingBy(LotTransaction::getRefCode));

        List<TransferEdge> result = new ArrayList<>();

        if ("COMPANY".equals(level)) {
            return result;
        }

        for (Map.Entry<String, List<LotTransaction>> entry : grouped.entrySet()) {

            String refCode = entry.getKey();
            List<LotTransaction> group = entry.getValue();
            List<LotTransaction> sources = group.stream()
                    .filter(tx -> ApplicationConstants.RefTypeLot.SOURCE.key().equals(tx.getRefType()))
                    .toList();
            List<LotTransaction> targets = group.stream()
                    .filter(tx -> ApplicationConstants.RefTypeLot.TARGET.key().equals(tx.getRefType()))
                    .toList();

            if (sources.size() != 1 || targets.size() != 1) {
                throw new BusinessException("Invalid transfer pair for refCode=" + refCode
                        + ": expected exactly one source and one target, found source="
                        + sources.size() + ", target=" + targets.size());
            }

            LotTransaction source = sources.get(0);
            LotTransaction target = targets.get(0);

            if (!Objects.equals(source.getItemId(), target.getItemId())) {
                throw new BusinessException("Transfer item mismatch for refCode=" + refCode);
            }

            BigDecimal sourceQty = source.getQuantity() == null ? ZERO : source.getQuantity().abs();
            BigDecimal targetQty = target.getQuantity() == null ? ZERO : target.getQuantity().abs();
            if (sourceQty.compareTo(ZERO) <= 0 || sourceQty.compareTo(targetQty) != 0) {
                throw new BusinessException("Transfer quantity mismatch for refCode=" + refCode
                        + ": source=" + sourceQty + ", target=" + targetQty);
            }

            // Same-site transfers do not affect SITE-level costing.
            if ("SITE".equals(level) && Objects.equals(source.getSiteId(), target.getSiteId())) {
                continue;
            }

            TransferEdge edge = new TransferEdge();
            PeriodicCostTransaction fromSource = new PeriodicCostTransaction(source);
            PeriodicCostTransaction fromTarget = new PeriodicCostTransaction(target);

            edge.setItemId(source.getItemId());

            // normalize quantity (KHÔNG đổi class nên xử lý tại đây)
            edge.setQuantity(fromSource.getQuantity().abs());

            edge.setSourceKey(buildBalanceKey(source, level));
            edge.setTargetKey(buildBalanceKey(target, level));


            edge.setSourceNode(fromSource);
            edge.setTargetNode(fromTarget);

            result.add(edge);
        }

        return result;
    }

    private String buildBalanceKey(LotTransaction tx, String level) {
        PeriodicCostTransaction wrapper = new PeriodicCostTransaction(tx);
        return buildCostingKey(level, wrapper);
    }

    private String buildCostingKey(String level, PeriodicCostTransaction tx) {

        List<Object> parts = new ArrayList<>();

        parts.add(tx.getUnit());
        parts.add(tx.getItemId());

        if (isInclude(level, "SITE")) {
            parts.add(tx.getSiteId());
        }

        if (isInclude(level, "WAREHOUSE")) {
            parts.add(tx.getWarehouseId());
        }

        if (isInclude(level, "LOT")) {
            parts.add(tx.getLotId());
        }

        return StringUtils.buildMultiKey(parts.toArray());
    }

    private BigDecimal nz(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private Map<String, BigDecimal> solveTransferAverage(Map<String, PricingPeriodBalance> balances,
                                                         List<TransferEdge> transfers) {

        // Validate transfer có hợp lệ khong để tính toán
        validateTransferEdges(transfers);

        // Nodes without transfer edges are independent and use the simple weighted average.
        Map<String, BigDecimal> result = calculateSimpleAverage(balances);

        Map<Long, List<String>> keysByItem = balances.entrySet().stream()
                .collect(Collectors.groupingBy(
                        e -> e.getValue().getItemId(),
                        Collectors.mapping(Map.Entry::getKey, Collectors.toList())));

        for (Map.Entry<Long, List<String>> itemEntry : keysByItem.entrySet()) {
            Set<String> itemKeys = new HashSet<>(itemEntry.getValue());
            List<TransferEdge> itemEdges = transfers.stream()
                    .filter(edge -> itemKeys.contains(edge.getSourceKey())
                            && itemKeys.contains(edge.getTargetKey()))
                    .toList();
            if (itemEdges.isEmpty()) {
                continue;
            }

            Map<String, Set<String>> graph = new HashMap<>();
            for (TransferEdge edge : itemEdges) {
                graph.computeIfAbsent(edge.getSourceKey(), ignored -> new HashSet<>()).add(edge.getTargetKey());
                graph.computeIfAbsent(edge.getTargetKey(), ignored -> new HashSet<>()).add(edge.getSourceKey());
            }

            Set<String> visited = new HashSet<>();
            for (String start : graph.keySet()) {
                if (!visited.add(start)) {
                    continue;
                }

                List<String> componentKeys = new ArrayList<>();
                Deque<String> queue = new ArrayDeque<>();
                queue.add(start);
                while (!queue.isEmpty()) {
                    String current = queue.removeFirst();
                    componentKeys.add(current);
                    for (String next : graph.getOrDefault(current, Collections.emptySet())) {
                        if (visited.add(next)) {
                            queue.addLast(next);
                        }
                    }
                }

                Set<String> componentSet = new HashSet<>(componentKeys);
                List<TransferEdge> componentEdges = itemEdges.stream()
                        .filter(edge -> componentSet.contains(edge.getSourceKey())
                                && componentSet.contains(edge.getTargetKey()))
                        .toList();

                validateOneItem(componentKeys, balances, componentEdges);
                solveOneItem(componentKeys, balances, componentEdges, result);
            }
        }

        return result;
    }

    private void processTransfer(
            RequestContext context,
            String level,
            Map<String, PricingPeriodBalance> balanceByKey,
            Map<String, PricingPeriodBalance> previousBalanceByKey,
            YearMonth period,
            List<TransferEdge> transfers
    ) {

        //String level = resolveLevel(config);

        for (TransferEdge edge : transfers) {
            // Duyệt từng giao dịch điều chuyển từ source → target
            PricingPeriodBalance source = balanceByKey.computeIfAbsent(
                    edge.getSourceKey(),
                    k -> createBalance(context, edge.getSourceNode(),
                            period, previousBalanceByKey.get(k), level));

            PricingPeriodBalance target = balanceByKey.computeIfAbsent(
                    edge.getTargetKey(),
                    k -> createBalance(context, edge.getTargetNode(),
                            period, previousBalanceByKey.get(k), level));
            //Cộng dồn số lượng điều chuyển
            source.setTransferOutQty(nz(source.getTransferOutQty()).add(edge.getQuantity()));
            target.setTransferInQty(nz(target.getTransferInQty()).add(edge.getQuantity()));
        }
    }

    private Map<String, BigDecimal> determineAverageCost(Map<String, PricingPeriodBalance> balances,
                                                         List<TransferEdge> transfers) {

        if (transfers == null || transfers.isEmpty()) {
            return calculateSimpleAverage(balances);
        }

        // Giải hệ phụ thuộc giữa các site
        return solveTransferAverage(balances, transfers);
    }

    private Map<String, BigDecimal> calculateSimpleAverage(Map<String, PricingPeriodBalance> balances) {

        Map<String, BigDecimal> result = new HashMap<>();

        for (Map.Entry<String, PricingPeriodBalance> entry : balances.entrySet()) {

            PricingPeriodBalance balance = entry.getValue();

            BigDecimal availableQty = nz(balance.getOpeningQty()).add(nz(balance.getReceiptQty())
                    .add(nz(balance.getAdjustInQty())));

            BigDecimal availableAmount = nz(balance.getOpeningAmount()).add(nz(balance.getReceiptAmount())
                    .add(nz(balance.getAdjustInAmount())));

            BigDecimal avg = availableQty.compareTo(ZERO) == 0
                    ? ZERO
                    : availableAmount.divide(availableQty, 16, RM);

            result.put(entry.getKey(), avg);
        }

        return result;
    }

    private void solveOneItem(
            List<String> keys,
            Map<String, PricingPeriodBalance> balances,
            List<TransferEdge> transfers,
            Map<String, BigDecimal> result
    ) {

        // Số node (site/kho/lô) của 1 item -> tương ứng số ẩn trong hệ phương trình
        int n = keys.size();
        // Ma trận hệ số (A) của hệ phương trình tuyến tính
        // A * X = B
        // trong đó X = vector giá bình quân cần tìm
        BigDecimal[][] matrix = new BigDecimal[n][n];
        // Vector vế phải (B): tổng giá trị (amount)
        BigDecimal[] rhs = new BigDecimal[n];
        // Khởi tạo toàn bộ hệ số về 0 đảm bảo không bị null khi cộng/trừ
        for (int r = 0; r < n; r++) {
            Arrays.fill(matrix[r], ZERO);
            rhs[r] = ZERO;
        }
        // Map ánh xạ: balanceKey -> index trong ma trận
        Map<String, Integer> index = new HashMap<>();
        // Gán index cho từng node
        for (int i = 0; i < n; i++) {
            index.put(keys.get(i), i);
        }

        for (int i = 0; i < n; i++) {

            PricingPeriodBalance balance = balances.get(keys.get(i));

            BigDecimal openingQty = nz(balance.getOpeningQty());
            BigDecimal receiptQty = nz(balance.getReceiptQty());
            BigDecimal adjustInQty = nz(balance.getAdjustInQty());
            BigDecimal openingAmount = nz(balance.getOpeningAmount());
            BigDecimal receiptAmount = nz(balance.getReceiptAmount());
            BigDecimal adjustInAmount = nz(balance.getAdjustInAmount());
            BigDecimal transferInQty = nz(balance.getTransferInQty());
            // tổng "khối lượng cần định giá" của node
            // Hệ số đường chéo chính: tổng lượng hàng vào node i = opening + receipt + transfer-in
            matrix[i][i] = openingQty.add(receiptQty).add(transferInQty).add(adjustInQty);
            // Vế phải: tổng giá trị đầu kỳ + nhập trong kỳ (chưa bao gồm transfer vì transfer là nội bộ hệ)
            rhs[i] = openingAmount.add(receiptAmount).add(adjustInAmount);
        }

        for (TransferEdge edge : transfers) {

            Integer source = index.get(edge.getSourceKey());
            Integer target = index.get(edge.getTargetKey());

            if (source == null || target == null) {
                continue; // Nếu edge không thuộc item hiện tại thì bỏ qua
            }
            // giá trị của target phụ thuộc một phần vào source nên cần trừ quantity để biểu diễn dòng chuyển nội bộ
            matrix[target][source] = matrix[target][source].subtract(edge.getQuantity());
        }

        // Tìm giá bình quân cho từng node
        BigDecimal[] avg = gaussianSolve(matrix, rhs);

        for (int i = 0; i < n; i++) {
            // key -> average cost của node tương ứng
            result.put(keys.get(i), avg[i]);
        }
    }

    private BigDecimal[] gaussianSolve(BigDecimal[][] a, BigDecimal[] b) {
        // Số ẩn của hệ phương trình (số node cần giải giá)
        int n = b.length;

        // Chọn dòng pivot tốt nhất (partial pivoting) giảm sai số số học và tránh chia cho số quá nhỏ
        for (int pivot = 0; pivot < n; pivot++) {

            int maxRow = pivot;
            // Tìm dòng có giá trị tuyệt đối lớn nhất tại cột pivot
            for (int r = pivot + 1; r < n; r++) {
                if (a[r][pivot].abs().compareTo(a[maxRow][pivot].abs()) > 0) {
                    maxRow = r;
                }
            }

            if (a[maxRow][pivot].compareTo(ZERO) == 0) {
                //Nếu pivot = 0 => hệ suy biến hoặc không đủ dữ kiện để giải
                //=> không thể tính được giá bình quân theo transfer
                throw new BusinessException("Cannot solve transfer average cost matrix");
            }
            // Hoán đổi dòng để đưa pivot tốt nhất lên trên
            swapRows(a, b, pivot, maxRow);

            for (int r = pivot + 1; r < n; r++) {

                BigDecimal factor = a[r][pivot].divide(a[pivot][pivot], 16, RM);

                for (int c = pivot; c < n; c++) {
                    a[r][c] = a[r][c].subtract(factor.multiply(a[pivot][c]));
                }

                b[r] = b[r].subtract(factor.multiply(b[pivot]));
            }
        }

        // Nghiệm (average cost của các node)
        BigDecimal[] x = new BigDecimal[n];

        // Tìm nghiệm
        for (int r = n - 1; r >= 0; r--) {

            // Khởi tạo bằng giá trị vế phải của phương trình
            BigDecimal sum = b[r];

            // Trừ đi phần đóng góp của các nghiệm đã biết ở phía sau
            for (int c = r + 1; c < n; c++) {
                sum = sum.subtract(a[r][c].multiply(x[c]));
            }

            // Tính nghiệm của ẩn tại dòng hiện tại
            x[r] = sum.divide(a[r][r], 16, RM);
        }

        // Trả về average cost của các node trong nhóm transfer
        return x;
    }

    private void swapRows(BigDecimal[][] a, BigDecimal[] b, int r1, int r2) {

        if (r1 == r2) {
            return;
        }

        BigDecimal[] tmpRow = a[r1];
        a[r1] = a[r2];
        a[r2] = tmpRow;

        BigDecimal tmp = b[r1];
        b[r1] = b[r2];
        b[r2] = tmp;
    }

    private void validateTransferEdges(List<TransferEdge> transfers) {

        if (transfers == null || transfers.isEmpty()) {
            return;
        }

        for (TransferEdge edge : transfers) {

            if (edge.getSourceKey() == null
                    || edge.getTargetKey() == null
                    || edge.getQuantity() == null
                    || edge.getQuantity().compareTo(ZERO) <= 0) {

                throw new BusinessException("Invalid transfer edge.");
            }
        }
    }

    private void validateOneItem(
            List<String> keys,
            Map<String, PricingPeriodBalance> balances,
            List<TransferEdge> transfers
    ) {
        // Build transfer graph
        Map<String, Set<String>> graph = new HashMap<>();

        for (String key : keys) {
            graph.put(key, new HashSet<>());
        }

        if (transfers != null) {

            for (TransferEdge edge : transfers) {

                // Skip transfer of other items
                if (!graph.containsKey(edge.getSourceKey())
                        || !graph.containsKey(edge.getTargetKey())) {
                    continue;
                }

                // Connect transfer nodes
                graph.get(edge.getSourceKey()).add(edge.getTargetKey());
                graph.get(edge.getTargetKey()).add(edge.getSourceKey());
            }
        }

        Set<String> visited = new HashSet<>();

        // Validate each transfer group
        for (String start : keys) {

            if (!visited.add(start)) {
                continue;
            }

            boolean hasSource = false;

            Deque<String> stack = new ArrayDeque<>();
            stack.push(start);

            while (!stack.isEmpty()) {

                String current = stack.pop();

                PricingPeriodBalance balance = balances.get(current);

                if (balance != null) {

                    // Opening/Receipt is the cost source
                    BigDecimal sourceQty = nz(balance.getOpeningQty())
                            .add(nz(balance.getReceiptQty()))
                            .add(nz(balance.getAdjustInQty()));

                    if (sourceQty.compareTo(ZERO) > 0) {
                        hasSource = true;
                    }
                }

                // Traverse connected nodes
                for (String next : graph.getOrDefault(current, Collections.emptySet())) {
                    if (visited.add(next)) {
                        stack.push(next);
                    }
                }
            }

            // Every transfer group must have a cost source
            if (!hasSource) {
                throw new BusinessException(
                        "Cannot determine average cost because a connected transfer group has no opening or receipt quantity."
                );
            }
        }
    }

    private void carryForwardBalances(
            RequestContext context,
            Map<String, PricingPeriodBalance> balanceByKey,
            Map<String, PricingPeriodBalance> previousBalanceByKey,
            YearMonth period
    ) {
        if (previousBalanceByKey == null || previousBalanceByKey.isEmpty()) {
            return;
        }

        for (Map.Entry<String, PricingPeriodBalance> entry : previousBalanceByKey.entrySet()) {

            String key = entry.getKey();
            PricingPeriodBalance previous = entry.getValue();

            // Kỳ hiện tại đã có balance thì không tạo lại
            if (balanceByKey.containsKey(key)) {
                continue;
            }

            PricingPeriodBalance balance = new PricingPeriodBalance();

            balance.setPricingMethod(
                    ApplicationConstants.PricingMethod.AVERAGE_PERIOD.name()
            );
            balance.setPeriod(period.toString());

            /*
             * Nếu balance có các dimension khác dùng để build key thì copy thêm từ previous:
             */
            // Copy costing dimensions
            balance.setItemId(previous.getItemId());
            balance.setUnit(previous.getUnit());
            balance.setSiteId(previous.getSiteId());
            balance.setWarehouseId(previous.getWarehouseId());
            balance.setLotId(previous.getLotId());

            /*
             * Nếu balance có các dimension khác dùng để build key
             * thì copy thêm từ previous:
             */

            // Opening kỳ này = Closing kỳ trước
            balance.setOpeningQty(Optional.ofNullable(previous.getClosingQty()).orElse(ZERO));
            balance.setOpeningAmount(Optional.ofNullable(previous.getClosingAmount()).orElse(ZERO));

            // Không có transaction trong kỳ
            balance.setReceiptQty(ZERO);
            balance.setReceiptAmount(ZERO);

            balance.setIssueQty(ZERO);
            balance.setIssueAmount(ZERO);

            balance.setTransferInQty(ZERO);
            balance.setTransferInAmount(ZERO);

            balance.setTransferOutQty(ZERO);
            balance.setTransferOutAmount(ZERO);

            balance.setAdjustInQty(ZERO);
            balance.setAdjustInAmount(ZERO);

            balance.setAdjustOutQty(ZERO);
            balance.setAdjustOutAmount(ZERO);

            balance.setClosingQty(ZERO);
            balance.setClosingAmount(ZERO);

            balance.setAverageCost(Optional.ofNullable(previous.getAverageCost()).orElse(ZERO));

            balance.setCreateBy(context.getRequester());
            balance.setCompanyId(context.getCompanyId());
            balance.setLevel(previous.getLevel());

            balanceByKey.put(key, balance);
        }
    }

}
