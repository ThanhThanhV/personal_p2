package com.xdp.inv.job.service.business;

import com.xdp.inv.dto.PeriodicCostTransaction;
import com.xdp.inv.dto.config.PricingConfigData;
import com.xdp.inv.dto.config.PricingValidationError;
import com.xdp.inv.exception.PricingValidationException;
import com.xdp.inv.model.PricingPeriodBalance;
import com.xdp.inv.model.PricingRun;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.PricingPeriodBalanceRepo;
import com.xdp.inv.service.PricingConfigService;
import com.xdp.inv.service.PricingRunService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class PeriodicPricingService {

    private final PricingConfigService pricingConfigService;
    private final PricingRunService pricingRunService;
    private final PricingPeriodBalanceRepo balanceRepo;
    private final InvTransactionRepo invTransactionRepo;
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final int SCALE = 4;
    private static final RoundingMode RM = RoundingMode.HALF_UP;
    private static final List<String> ORDER = List.of("COMPANY", "SITE", "WAREHOUSE", "LOT");

    //Đơn giá bình quân = (Tồn đầu kỳ + Nhập trong kỳ) / (Số lượng đầu kỳ + Số lượng nhập trong kỳ)

    //Giá trị xuất kho = Số lượng xuất * Đơn giá bình quân

    //Tồn cuối kỳ = Tồn đầu kỳ + Nhập - Xuất

    public void calculate(RequestContext context, YearMonth period, String triggerType) {

        PricingConfigData config = getConfig(context, period);
        String level = config.getConfig().getConfigType();

        // Chi tinh khi config co pp PERIODIC_AVERAGE
        /*if (!config.getPricingMethods().contains("PERIODIC_AVERAGE")){
            throw new BusinessException("Method requires PERIODIC AVERAGE");
        }*/

        PricingRun run = pricingRunService.createRun(context, config.getConfig().getId(), period, triggerType);

        long totalTransactions = 0;

        try {
            Instant fromDate = period.atDay(1).atStartOfDay(DateUtils.DEFAULT_ZONE_ID).toInstant();
            Instant toDate = period.atEndOfMonth().atTime(LocalTime.MAX).atZone(DateUtils.DEFAULT_ZONE_ID).toInstant();

            List<PeriodicCostTransaction> receiptTransactions = loadReceiptTransactions(context, fromDate, toDate);
            List<PeriodicCostTransaction> issueTransactions = loadIssueTransactions(context,fromDate, toDate);

            totalTransactions = receiptTransactions.size() + issueTransactions.size();
            // Validate
            validateTransactions(receiptTransactions, issueTransactions);
            // Load số dư cuối kỳ trước → làm opening balance cho kỳ này
            Map<String, PricingPeriodBalance> previousBalanceByKey = loadPreviousBalance(context,
                    config,
                    period.minusMonths(1), level);

            // Load EXISTING + làm base cho UPDATE
            Map<String, PricingPeriodBalance> balanceByKey = loadCurrentBalance(context, config, period, level);
            // reset số liệu kỳ này (KHÔNG reset opening)
            resetBalances(balanceByKey.values());
            // Xu ly nhap kho
            processReceipt(context, config, balanceByKey, previousBalanceByKey, period, receiptTransactions);
            // Xu ly xuat kho
            processIssue(context, config, balanceByKey, previousBalanceByKey, period, issueTransactions);
            // Tính toán tồn cuối kỳ + avg
            calculateClosing(context, previousBalanceByKey, balanceByKey);
            balanceRepo.saveAll(new ArrayList<>(balanceByKey.values()));
            // run history
            pricingRunService.markSuccess(run.getId(), totalTransactions);
        }catch (PricingValidationException ex) {
            // Loi nghiep vu
            pricingRunService.markValidationFailed(run.getId(), totalTransactions, ex.getErrors());
            throw ex;
        }
        catch (Exception ex) {
            // Loi hệ thong
            pricingRunService.markSystemFailed(run.getId(), totalTransactions, ex);
            throw ex;
        }
    }

    private void processReceipt(
            RequestContext context,
            PricingConfigData config,
            Map<String, PricingPeriodBalance> balanceByKey,
            Map<String, PricingPeriodBalance> previousBalanceByKey,
            YearMonth period,
            List<PeriodicCostTransaction> receiptTransactions
    ) {
        String level = resolveLevel(config);

        for (PeriodicCostTransaction tx : receiptTransactions) {

            String key = buildCostingKey(level, tx);

            PricingPeriodBalance balance = balanceByKey.computeIfAbsent(key, k -> {
                        PricingPeriodBalance prev = previousBalanceByKey.get(k);
                        return createBalance(context, config, tx, period, prev, level);
                    });

            balance.setReceiptQty(Optional.ofNullable(balance.getReceiptQty()).orElse(ZERO).add(tx.getQuantity()));
            balance.setReceiptAmount(Optional.ofNullable(balance.getReceiptAmount()).orElse(ZERO).add(tx.getAmount()));
        }
    }

    private void processIssue(
            RequestContext context,
            PricingConfigData config,
            Map<String, PricingPeriodBalance> balanceByKey,
            Map<String, PricingPeriodBalance> previousBalanceByKey,
            YearMonth period,
            List<PeriodicCostTransaction> issueTransactions
    ) {

        String level = resolveLevel(config);

        for (PeriodicCostTransaction tx : issueTransactions) {

            String key = buildCostingKey(level, tx);

            PricingPeriodBalance balance = balanceByKey.computeIfAbsent(key, k -> {
                PricingPeriodBalance prev = previousBalanceByKey.get(k);
                return createBalance(context, config, tx, period, prev, level);
            });

            balance.setIssueQty(Optional.ofNullable(balance.getIssueQty()).orElse(ZERO).add(tx.getQuantity()));
        }
    }

    private void calculateClosing(
            RequestContext context,
            Map<String, PricingPeriodBalance> previousBalanceByKey,
            Map<String, PricingPeriodBalance> balanceByKey
    ) {

        for (Map.Entry<String, PricingPeriodBalance> entry : balanceByKey.entrySet()) {

            PricingPeriodBalance current = entry.getValue();
            // Lấy tồn tháng trước
            PricingPeriodBalance previous = previousBalanceByKey.get(entry.getKey());

            BigDecimal openingQty = previous == null
                    ? ZERO
                    : Optional.ofNullable(previous.getClosingQty()).orElse(ZERO);

            BigDecimal openingAmount = previous == null
                    ? ZERO
                    : Optional.ofNullable(previous.getClosingAmount()).orElse(ZERO);

            BigDecimal receiptQty = Optional.ofNullable(current.getReceiptQty()).orElse(ZERO);
            BigDecimal receiptAmount = Optional.ofNullable(current.getReceiptAmount()).orElse(ZERO);
            BigDecimal issueQty = Optional.ofNullable(current.getIssueQty()).orElse(ZERO);

            BigDecimal availableQty = openingQty.add(receiptQty);
            BigDecimal availableAmount = openingAmount.add(receiptAmount);

            // Đơn giá bình quân
            BigDecimal averageCost = availableQty.compareTo(ZERO) == 0
                    ? ZERO
                    : availableAmount.divide(availableQty, SCALE, RM);

            // Giá trị xuất
            BigDecimal issueAmount = issueQty.multiply(averageCost);

            // Tồn cuối kỳ
            BigDecimal closingQty = openingQty.add(receiptQty).subtract(issueQty);
            BigDecimal closingAmount = availableAmount.subtract(issueAmount);

            current.setOpeningQty(openingQty);
            current.setOpeningAmount(openingAmount);

            current.setAverageCost(averageCost);
            current.setIssueAmount(issueAmount);

            current.setClosingQty(closingQty);
            current.setClosingAmount(closingAmount);
            current.setCompanyId(context.getCompanyId());
        }
    }

    private void normalizedIds(String level, PeriodicCostTransaction tx, PricingPeriodBalance balance){
        balance.setSiteId(null);
        balance.setWarehouseId(null);
        balance.setLotId(null);

        switch (level) {
            case "COMPANY" -> balance.setSiteId(0L);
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

    private PricingConfigData getConfig(RequestContext context, YearMonth period) {
        // Chi 1 config hieu luc tại 1 thời điểm
        Instant businessDate = period.atEndOfMonth()
                .atTime(LocalTime.MAX)
                .atZone(DateUtils.DEFAULT_ZONE_ID)
                .toInstant();

        List<PricingConfigData> configs = pricingConfigService.getEffectiveConfigs(context, businessDate);

        if (configs.isEmpty()) {
            throw new BusinessException("No configs found");
        }

        if (configs.size() > 1) {
            throw new BusinessException("Multiple pricing configs are effective at the same time");
        }

        PricingConfigData result = configs.getFirst();

        if (result == null){
            throw new BusinessException("No config found");
        }

        return result;
    }

    private PricingPeriodBalance createBalance(
            RequestContext context,
            PricingConfigData config,
            PeriodicCostTransaction tx,
            YearMonth period,
            PricingPeriodBalance previous,
            String level
    ) {

        PricingPeriodBalance balance = new PricingPeriodBalance();

        balance.setPricingConfigId(config.getConfig().getId());
        balance.setPricingMethod(ApplicationConstants.PricingMethod.AVERAGE.name());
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

        balance.setCreateBy(context.getRequester());
        balance.setCompanyId(context.getCompanyId());

        normalizedIds(level, tx, balance);

        return balance;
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

    private boolean isInclude(String level, String target) {
        int levelIndex = ORDER.indexOf(level);
        int targetIndex = ORDER.indexOf(target);

        if (levelIndex == -1 || targetIndex == -1) {
            throw new IllegalArgumentException("Invalid level");
        }

        return targetIndex <= levelIndex;
    }

    private Map<String, PricingPeriodBalance> loadPreviousBalance(
            RequestContext context,
            PricingConfigData config,
            YearMonth previousPeriod,
            String level) {
        return loadBalanceMap(context, config, previousPeriod, level);
    }

    private Map<String, PricingPeriodBalance> loadBalanceMap(
            RequestContext context,
            PricingConfigData config,
            YearMonth period,
            String level
    ) {

        List<PricingPeriodBalance> balances =
                balanceRepo.findByPricingConfigIdAndPeriodAndCompanyId(
                        config.getConfig().getId(),
                        period.toString(),
                        context.getCompanyId()
                );

        if (balances == null || balances.isEmpty()) {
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

    private List<PeriodicCostTransaction> loadReceiptTransactions(
            RequestContext context,
            Instant fromDate,
            Instant toDate
    ) {
        return invTransactionRepo.findAllByTypeAndDateRange(
                context.getCompanyId(),
                fromDate,
                toDate,
                "GR"
        );
    }

    private List<PeriodicCostTransaction> loadIssueTransactions(
            RequestContext context,
            Instant fromDate,
            Instant toDate
    ) {
        return invTransactionRepo.findAllByTypeAndDateRange(
                context.getCompanyId(),
                fromDate,
                toDate,
                "GI"
        );
    }

    private void resetBalances(Collection<PricingPeriodBalance> balances) {

        for (PricingPeriodBalance b : balances) {

            b.setReceiptQty(ZERO);
            b.setReceiptAmount(ZERO);

            b.setIssueQty(ZERO);
            b.setIssueAmount(ZERO);

            b.setClosingQty(ZERO);
            b.setClosingAmount(ZERO);

            b.setAverageCost(ZERO);
        }
    }

    private Map<String, PricingPeriodBalance> loadCurrentBalance(
            RequestContext context,
            PricingConfigData config,
            YearMonth period,
            String level) {
        return loadBalanceMap(context, config, period, level);
    }

    private void validateTransactions(
            List<PeriodicCostTransaction> receiptTransactions,
            List<PeriodicCostTransaction> issueTransactions
    ) {

        List<PricingValidationError> errors = new ArrayList<>();

        Stream.concat(receiptTransactions.stream(), issueTransactions.stream())
                .forEach(tx -> validateTransaction(tx, errors));

        if (!errors.isEmpty()) {
            throw new PricingValidationException(errors);
        }
    }

    private void validateTransaction(
            PeriodicCostTransaction tx,
            List<PricingValidationError> errors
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

        if (tx.getAmount() == null) {
            violations.add("Giá trị không được để trống");
        } else if (tx.getAmount().compareTo(BigDecimal.ZERO) < 0) {
            violations.add("Giá trị không được âm");
        }

        if (tx.getTransDate() == null) {
            violations.add("Ngày giao dịch không được để trống");
        }

        /*if (tx.getTransDate() != null && tx.getPostingDate() != null) {
            if (tx.getPostingDate().isBefore(tx.getTransDate())) {
                violations.add("Ngày ghi sổ không được nhỏ hơn ngày giao dịch");
            }
        }*/

        if (StringUtils.isBlank(tx.getTransType())) {
            violations.add("Loại giao dịch không được để trống");
        }

        if (tx.getSiteId() == null) {
            violations.add("SiteId không được để trống");
        }

        if (tx.getWarehouseId() == null) {
            violations.add("WarehouseId không được để trống");
        }

        if (tx.getLotId() == null) {
            violations.add("LotId không được để trống");
        }

        /*if ("RECEIPT".equals(tx.getTransType()) {

            if (tx.getAmount() == null || tx.getQuantity() == null) {
                violations.add("Phiếu nhập thiếu giá trị tính giá");
            }

            if (tx.getApproved() != null && !tx.getApproved()) {
                violations.add("Phiếu nhập chưa được duyệt");
            }
        }*/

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

    private String resolveLevel(PricingConfigData config) {
        String level = config.getConfig().getConfigType();

        if (level == null || level.isBlank()) {
            throw new BusinessException("config_type is required");
        }

        return switch (level) {
            case "COMPANY", "SITE", "WAREHOUSE", "LOT" -> level;
            default -> throw new BusinessException("Invalid costing level: " + level);
        };
    }
}
