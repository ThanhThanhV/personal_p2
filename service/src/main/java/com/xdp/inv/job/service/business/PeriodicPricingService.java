package com.xdp.inv.job.service.business;

import com.xdp.inv.dto.PeriodicCostTransaction;
import com.xdp.inv.dto.config.PricingConfigData;
import com.xdp.inv.model.PricingPeriodBalance;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.PricingPeriodBalanceRepo;
import com.xdp.lib.dto.RequestContext;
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

@Service
@RequiredArgsConstructor
@Slf4j
public class PeriodicPricingService {

    private final PricingPeriodBalanceRepo balanceRepo;
    private final InvTransactionRepo invTransactionRepo;
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final int SCALE = 6;
    private static final RoundingMode RM = RoundingMode.HALF_UP;

    public void calculate(RequestContext context, PricingConfigData config, YearMonth period) {

        Instant fromDate = period.atDay(1)
                .atStartOfDay(DateUtils.DEFAULT_ZONE_ID)
                .toInstant();

        Instant toDate = period.atEndOfMonth()
                .atTime(LocalTime.MAX)
                .atZone(DateUtils.DEFAULT_ZONE_ID)
                .toInstant();

        //Load số dư cuối kỳ trước → làm opening balance cho kỳ này
        Map<String, PricingPeriodBalance> previousBalanceByKey = loadPreviousBalance(context, config, period.minusMonths(1));

        Map<String, PricingPeriodBalance> balanceByKey = new HashMap<>();

        processReceipt(context, config, fromDate, toDate, balanceByKey, period);

        processIssue(context, config, fromDate, toDate, balanceByKey, period);

        //Tính toán tồn cuối kỳ
        calculateClosing(previousBalanceByKey, balanceByKey);

        balanceRepo.saveAll(new ArrayList<>(balanceByKey.values())
        );
    }

    private void processReceipt(
            RequestContext context,
            PricingConfigData config,
            Instant fromDate,
            Instant toDate,
            Map<String, PricingPeriodBalance> balanceByKey,
            YearMonth period
    ) {

        List<PeriodicCostTransaction> transactions = loadReceiptTransactions(context, config, fromDate, toDate);

        for (PeriodicCostTransaction tx : transactions) {

            String key = buildCostingKey(config.getConfig().getConfigType().equals("COMPANY"), tx);

            PricingPeriodBalance balance = balanceByKey.computeIfAbsent(key, k -> createBalance(context, config, tx, period));

            BigDecimal currentQty = Optional.ofNullable(balance.getReceiptQty()).orElse(ZERO);
            BigDecimal currentAmt = Optional.ofNullable(balance.getReceiptAmount()).orElse(ZERO);

            balance.setReceiptQty(currentQty.add(tx.getQuantity()));
            balance.setReceiptAmount(currentAmt.add(tx.getAmount()));
        }
    }

    private void processIssue(
            RequestContext context,
            PricingConfigData config,
            Instant fromDate,
            Instant toDate,
            Map<String, PricingPeriodBalance> balanceByKey,
            YearMonth period
    ) {

        List<PeriodicCostTransaction> transactions = loadIssueTransactions(context, config, fromDate, toDate);

        for (PeriodicCostTransaction tx : transactions) {

            String key = buildCostingKey(config.getConfig().getConfigType().equals("COMPANY"), tx);

            PricingPeriodBalance balance = balanceByKey.computeIfAbsent(key, k -> createBalance(context, config, tx, period));

            BigDecimal currentQty = Optional.ofNullable(balance.getIssueQty()).orElse(ZERO);
            balance.setIssueQty(currentQty.add(tx.getQuantity()));
        }
    }

    private void calculateClosing(
            Map<String, PricingPeriodBalance> previousBalanceByKey,
            Map<String, PricingPeriodBalance> balanceByKey
    ) {

        for (Map.Entry<String, PricingPeriodBalance> entry : balanceByKey.entrySet()) {

            PricingPeriodBalance current = entry.getValue();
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

            BigDecimal averageCost = availableQty.compareTo(ZERO) == 0
                    ? ZERO
                    : availableAmount.divide(availableQty, SCALE, RM);

            BigDecimal issueAmount = issueQty.multiply(averageCost);

            BigDecimal closingQty = openingQty.add(receiptQty).subtract(issueQty);
            BigDecimal closingAmount = availableAmount.subtract(issueAmount);

            current.setOpeningQty(openingQty);
            current.setOpeningAmount(openingAmount);

            current.setAverageCost(averageCost);
            current.setIssueAmount(issueAmount);

            current.setClosingQty(closingQty);
            current.setClosingAmount(closingAmount);
        }
    }

    private PricingPeriodBalance createBalance(
            RequestContext context,
            PricingConfigData config,
            PeriodicCostTransaction tx,
            YearMonth period
    ) {

        PricingPeriodBalance balance = new PricingPeriodBalance();

        balance.setPricingConfigId(config.getConfig().getId());

        balance.setPricingMethod(ApplicationConstants.PricingMethod.SC.name());

        balance.setPeriod(period.toString());

        balance.setItemId(tx.getItemId());

        balance.setUnit(tx.getUnit());

        balance.setSiteId(config.getConfig().getConfigType().equals("COMPANY") ? 0L : tx.getSiteId());

        balance.setOpeningQty(ZERO);
        balance.setOpeningAmount(ZERO);

        balance.setReceiptQty(ZERO);
        balance.setReceiptAmount(ZERO);

        balance.setIssueQty(ZERO);
        balance.setIssueAmount(ZERO);

        balance.setClosingQty(ZERO);
        balance.setClosingAmount(ZERO);

        balance.setAverageCost(ZERO);

        return balance;
    }

    private String buildCostingKey(
            boolean isCompany,
            PeriodicCostTransaction tx
    ) {

        return isCompany
                ? StringUtils.buildMultiKey(
                tx.getUnit(),
                tx.getItemId(),
                0
        )
                : StringUtils.buildMultiKey(
                tx.getUnit(),
                tx.getItemId(),
                tx.getSiteId()
        );
    }

    private Map<String, PricingPeriodBalance> loadPreviousBalance(
            RequestContext context,
            PricingConfigData config,
            YearMonth previousPeriod
    ) {

        List<PricingPeriodBalance> previousBalances = balanceRepo.findByPricingConfigIdAndPeriod(
                        config.getConfig().getId(),
                        previousPeriod.toString());

        if (previousBalances == null || previousBalances.isEmpty()) {
            return new HashMap<>();
        }

        return previousBalances.stream()
                .collect(Collectors.toMap(
                        this::buildBalanceKeyFromEntity,
                        b -> b
                ));
    }

    private String buildBalanceKeyFromEntity(PricingPeriodBalance b) {

        return StringUtils.buildMultiKey(
                b.getUnit(),
                b.getItemId(),
                b.getSiteId() == null ? 0L : b.getSiteId()
        );
    }

    private List<PeriodicCostTransaction> loadReceiptTransactions(
            RequestContext context,
            PricingConfigData config,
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
            PricingConfigData config,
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

}
